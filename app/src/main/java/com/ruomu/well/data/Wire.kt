package com.ruomu.well.data

import com.ruomu.well.domain.todayStr
import com.ruomu.well.domain.tzMinutes

/**
 * 与服务器之间的字段映射。**职责只有一件事**：把本地的数据结构翻成服务器认识的 JSON 文本。
 *
 * 有三处命名不一样，改的时候容易踩：
 * 1. 任务的种类：本地是枚举 `DAILY` / `TODO`，服务器要小写 `daily` / `todo`；
 * 2. 扣分记录：本地叫 `misses`，服务器的字段叫 `points`；
 * 3. 结算时间：本地叫 `settleTime`，服务器的 `me.settle`。
 *
 * 这些函数不碰 Android、不碰 org.json，所以能直接写单测。
 */
object Wire {

    fun wireKind(kind: TaskKind): String = when (kind) {
        TaskKind.TODO -> "todo"
        TaskKind.CYCLE -> "cycle"
        else -> "daily"
    }

    fun kindOf(raw: String?): TaskKind = when (raw) {
        "todo" -> TaskKind.TODO
        "cycle" -> TaskKind.CYCLE
        else -> TaskKind.DAILY
    }

    /** 一份打卡周期设置 → 服务器认识的 JSON（服务端 API 7 起保存）。 */
    fun cycle(c: CycleConfig): String = Json.obj(
        "modeId" to Json.str(c.modeId),
        "from" to Json.str(c.from),
        "days" to Json.num(c.days),
        "anchor" to Json.num(c.anchor),
        "slots" to Json.arr(
            c.slots.map { s ->
                Json.obj(
                    "day" to Json.num(s.day),
                    "taskId" to Json.str(s.taskId),
                    "time" to Json.str(s.time),
                    "enabled" to Json.bool(s.enabled),
                )
            },
        ),
    )

    /**
     * 一条任务。 [includeDayImages] = false 时**不发** `dayImages`：
     * 只有已经确认对面是旧服务端（`apiVersion == 4`）才这样，那时任务图片照旧只在本机显示。
     * 旧服务端不认识 `dayImages`，平时发过去也只是被忽略；但按「不硬传新字段」的约定省掉。
     */
    fun task(t: Task, includeDayImages: Boolean = true): String {
        val fields = mutableListOf(
            "id" to Json.str(t.id),
            "title" to Json.str(t.title),
            "kind" to Json.str(wireKind(t.kind)),
            "color" to Json.str(t.color),
            "weekdays" to Json.arr(t.weekdays.map { Json.num(it) }),
            "deadline" to Json.nullableStr(t.deadline),
            "dueDate" to Json.nullableStr(t.dueDate),
            "archived" to Json.bool(t.archived),
            // 结束时间：旧服务端不认识这个字段，会随任务原样存下、不认也不影响；
            // 新服务端留着它，换手机恢复时「什么时候结束的」不丢
            "endedAt" to Json.nullableStr(t.endedAt),
            "createdAt" to Json.str(t.createdAt),
        )
        if (includeDayImages) {
            // 按天挂的图片：日期 → 编号数组。空对象照发：服务器会清掉这条任务上旧的图片引用。
            val map = t.dayImages.toSortedMap().entries.joinToString(",") { (day, ids) ->
                "${Json.str(day)}:${Json.arr(ids.map { Json.str(it) })}"
            }
            fields += "dayImages" to "{$map}"
        }
        return Json.obj(fields)
    }

    fun checkIn(c: CheckIn): String = Json.obj(
        "id" to Json.str(c.id),
        "taskId" to Json.str(c.taskId),
        "date" to Json.str(c.date),
        "at" to Json.str(c.at),
        "makeup" to Json.bool(c.makeup),
        "points" to (c.points?.let { Json.num(it) } ?: "null"),
        // 迟到标签快照：null = 老记录没有快照
        "late" to (c.late?.let { Json.bool(it) } ?: "null"),
    )

    /** 本地 PointMiss → 服务器的 points 数组。 */
    fun miss(m: PointMiss): String = Json.obj(
        "id" to Json.str(m.id),
        "taskId" to Json.str(m.taskId),
        "date" to Json.str(m.date),
        "points" to Json.num(m.points),
        "at" to Json.str(m.at),
    )

    /**
     * 「我是谁」。带上 share（伙伴许可）：服务器按它判断
     * 「这个伙伴能不能看我的任务和积分」，**不给看就不下发**，不是界面藏。
     * 老版本 App 不带这一项，服务器按「全局关」处理。
     */
    fun me(data: AppData, settle: String, todayPoints: Double, totalPoints: Double): String {
        val p = data.profile ?: Profile()
        val fields = mutableListOf(
            "id" to Json.str(p.id),
            "nickname" to Json.str(p.nickname.ifBlank { "我" }),
            "avatarColor" to Json.str(p.avatarColor),
            // 头像表情：服务器有 avatarEmoji 字段（最长 8 个字符），伙伴那边能直接看到
            "avatarEmoji" to Json.str(p.avatarEmoji),
            // 头像照片编号：带空串 = 恢复默认（用底色 + 表情），服务器看到变了会删旧头像文件
            "avatarImage" to Json.str(p.avatarImage),
        )
        // 手机号和密码散列**只在变了的时候才发**：以前每 5 秒重发一次，
        // 局域网里被嗅探到就等于拿到能离线爆破的散列。
        // 发空串会覆盖服务器上的值，所以这里干脆不带这个键；解绑手机号属于「变了」，照常带。
        if (data.sentPhone != p.phone) fields += "phone" to Json.str(p.phone)
        if (data.sentPw != p.password) fields += "pw" to Json.str(p.password)
        // 身份码同理：它是「恢复身份」凭据的一半，和密码散列一个级别。
        // 局域网 http 下每 5 秒重发一次，等于每 5 秒多送半把钥匙；而它一辈子只变一次
        // （生成身份码那一刻），所以只在变化时上行。服务器「没带 = 沿用原值」。
        //
        // 但「没带就沿用」要较新的服务端才有：老服务端收到不带 code
        // 的请求会直接判「身份码格式不对」。所以只有确认对面是较新的（apiVersion >= 2）
        // 才敢省略，否则会出现「成功一次、失败一次」的交替。
        //
        // **判据写死 2，不能用 CLIENT_API_VERSION**：那个常量会随客户端能力往上走
        // 拿它当门槛的话，一台较新的服务器
        // 明明支持省略，客户端却会退回去每 5 秒重发一次身份码。
        // 空身份码一律不上行：本机还没有身份时（登录页期间）`code` 就是空串，
        // 发过去在老服务端上会被判「身份码格式不对」，新服务端也只是原样回一句没用的话
        if (p.code.isNotBlank() && (data.serverApiVersion < 2 || data.sentCode != p.code)) {
            fields += "code" to Json.str(p.code)
        }
        fields += listOf(
            "settle" to Json.str(settle),
            "useCustomSettle" to Json.bool(p.useCustomSettle),
            "points" to Json.obj(
                "today" to Json.num(todayPoints),
                "total" to Json.num(totalPoints),
            ),
            "pointsSince" to Json.str(data.pointsSince),
            "share" to Json.obj(
                "global" to Json.bool(data.share.global),
                // 给不给伙伴看积分：积分功能关着时一律不给。
                // 不直接信存盘那个值，两个条件都满足才算——新手机刚登录时
                // pointsEnabled 是默认的 false，而 share.points 读出来是 true。
                "points" to Json.bool(data.share.points && data.pointsEnabled),
                // 键是身份编号，**不能再套一层 Json.str**：Json.obj 会自己转义键名，
                // 再包一次就变成 "\"8bb2…\""，服务器按 id 查不到，等于没开（踩过）
                "partners" to Json.obj(
                    data.share.partners.map { (id, on) -> id to Json.bool(on) },
                ),
            ),
        )
        return Json.obj(fields)
    }

    /**
     * 一次同步的完整请求体。
     *
     * 是**增量**的：
     * - `tasksHash / checkInsHash / pointsHash` 每次都带，是「我这份数据」的指纹；
     * - 数组只在 [includeTasks] 等为 true 时才带——本地指纹和「服务器已收下的指纹」一样就不带，
     *   服务器核对无误后什么都不做；
     * - 带了数组时服务器会连指纹一起存，所以两边始终对得上。
     *
     * 服务器发现指纹和它存的不一样（另一台设备改过、或者上次没传完）会回 needFull，
     * 调用方收到后把三个 include 全部置 true 再传一次。
     *
     * [since] 是上一次服务器回的时间，只影响它推给我的新消息。
     *
     * [suppressed] 是**临时不上行**的类（服务器那边这类记录已经超了配额上限，见 `AppData.quotaField`）。
     * 这些类的数组**和指纹都不带**：「什么都没带 = 没变化」是服务器那边的原始语义，
     * 只带指纹会让它回 needFull，于是又变成每 5 秒重传一次几 MB 的数组。
     */
    fun syncBody(
        data: AppData,
        settle: String,
        todayPoints: Double,
        totalPoints: Double,
        today: String,
        nowHm: String,
        tzMinutes: Int,
        hashes: SyncHashes,
        includeTasks: Boolean = true,
        includeCheckIns: Boolean = true,
        includeMisses: Boolean = true,
        suppressed: Set<String> = emptySet(),
    ): String {
        val fields = ArrayList<Pair<String, String>>()
        // 「我是第几代客户端」也要上行：服务端靠它决定要不要给手机号明文回声，
        // 只按「请求带没带 phone」判断会让老客户端「发一次、停一次」，重传频率只减半。
        fields += "apiVersion" to Json.num(CLIENT_API_VERSION)
        fields += "today" to Json.str(today)
        fields += "now" to Json.str(nowHm)
        fields += "tz" to Json.num(tzMinutes)
        fields += "token" to Json.str(data.token)
        fields += "since" to Json.str(data.serverSince)
        fields += "me" to me(data, settle, todayPoints, totalPoints)
        // 暂停中的那一类：指纹也不带（见 [suppressed] 的说明）
        if (FIELD_TASKS !in suppressed) fields += "tasksHash" to Json.str(hashes.tasks)
        if (FIELD_CHECK_INS !in suppressed) fields += "checkInsHash" to Json.str(hashes.checkIns)
        if (FIELD_POINTS !in suppressed) fields += "pointsHash" to Json.str(hashes.points)
        // 任务按天图片：确认对面是旧服务端（4）时不硬传，图片只在本机显示
        val includeDayImages = data.serverApiVersion >= 5 || data.serverApiVersion == 0
        if (includeTasks && FIELD_TASKS !in suppressed) fields += "tasks" to Json.arr(data.tasks.map { task(it, includeDayImages) })
        if (includeCheckIns && FIELD_CHECK_INS !in suppressed) fields += "checkIns" to Json.arr(data.checkIns.map { checkIn(it) })
        if (includeMisses && FIELD_POINTS !in suppressed) fields += "points" to Json.arr(data.misses.map { miss(it) })
        // 已删除打卡记录的墓碑：有才带；老服务端忽略这个字段，
        // 删除仍由上面的整份 checkIns 数组生效，新服务端还会记下它防止旧副本把记录并回来。
        if (data.deletedCheckIns.isNotEmpty()) {
            fields += "deletedCheckIns" to Json.arr(data.deletedCheckIns.map { Json.str(it) })
        }
        // 自定义打卡周期：当前设置 + 历史设置。位置在顶层，老服务端直接忽略；
        // 新服务端（API 7）保存后，伙伴视图按同一套周期规则只下发对方「今日页」里的任务。
        fields += "cycle" to cycle(data.cycle)
        fields += "cycleHistory" to Json.arr(data.cycleHistory.map { cycle(it) })
        return Json.obj(fields)
    }

    /**
     * `/api/poll` 的请求体：只要通行证和 poll **自己的**游标。
     *
     * `since` 必须是 `pollSince` 而不是 `serverSince`：两条通道各推各的基线，
     * 共用一份就会互相把对方的时间推走、漏消息（见 `AppData.pollSince` 的说明）。
     */
    fun pollBody(data: AppData): String = Json.obj(
        "token" to Json.str(data.token),
        "since" to Json.str(data.pollSince),
    )

    /**
     * 恢复身份的请求体：身份码和手机号二选一，密码必填。
     * 同时带上本地算好的新散列，服务器核对通过后会换成它（盐不同也能对上）。
     */
    /**
     * 登记新身份。
     *
     * 和 [syncBody] 的区别：建号这一步服务器手上什么都没有，所以昵称 / 头像 / 结算时间 /
     * 减分起点得一次带全，不能只报指纹等下一次同步再补。
     * `password` 给明文（服务器只在「这个身份码已经存在」时用它核对是不是同一人），
     * `me.pw` 才是要落库的散列——`me()` 会带上它（第一次登记 sentPw 还是空的）。
     */
    fun registerBody(data: AppData, password: String, settle: String, today: String, tzMinutes: Int): String {
        val fields = ArrayList<Pair<String, String>>()
        fields += "apiVersion" to Json.num(CLIENT_API_VERSION)
        fields += "password" to Json.str(password)
        fields += "tz" to Json.num(tzMinutes)
        fields += "pointsSince" to Json.str(data.pointsSince.ifBlank { today })
        fields += "me" to me(data, settle, 0.0, 0.0)
        return Json.obj(fields)
    }

    fun loginBody(code: String, phone: String, password: String, pwHash: String): String {
        val fields = ArrayList<Pair<String, String>>()
        // 同上：登录回包里也可能带手机号明文回声，服务端得先知道我是第几代客户端
        fields += "apiVersion" to Json.num(CLIENT_API_VERSION)
        if (phone.isNotBlank()) fields += "phone" to Json.str(phone)
        if (code.isNotBlank()) fields += "code" to Json.str(code)
        fields += "password" to Json.str(password)
        fields += "pw" to Json.str(pwHash)
        return Json.obj(fields)
    }

    // ---------------------------------------------------------------- 伙伴动作
    //
    // 这几个接口只认通行证（服务器 auth(body)），所以每个都要带 token。
    // clientId 是给「鼓励 / 聊天」去重用的：网络超时重发时，服务器按 id 认，
    // 不会变成两条一样的消息。

    /** 申请加伙伴：[by] 只能是 `code` 或 `phone`。 */
    fun requestPartnerBody(data: AppData, by: String, key: String): String = Json.obj(
        "token" to Json.str(data.token),
        "by" to Json.str(by),
        "key" to Json.str(key),
    )

    fun respondRequestBody(data: AppData, requestId: String, accept: Boolean): String = Json.obj(
        "token" to Json.str(data.token),
        "requestId" to Json.str(requestId),
        "accept" to Json.bool(accept),
    )

    fun removePartnerBody(data: AppData, partnerId: String): String = Json.obj(
        "token" to Json.str(data.token),
        "partnerId" to Json.str(partnerId),
    )

    fun urgeBody(
        data: AppData,
        toId: String,
        praise: Boolean,
        line: String,
        text: String,
        clientId: String,
    ): String = Json.obj(
        "token" to Json.str(data.token),
        "toId" to Json.str(toId),
        "kind" to Json.str(if (praise) "praise" else "urge"),
        "line" to Json.str(line),
        "text" to Json.str(text),
        "clientId" to Json.str(clientId),
    )

    fun chatBody(data: AppData, toId: String, text: String, clientId: String): String = Json.obj(
        "token" to Json.str(data.token),
        "toId" to Json.str(toId),
        "text" to Json.str(text),
        "clientId" to Json.str(clientId),
    )

    /**
     * 问题反馈。服务器只认通行证（所以要带 token），
     * 它自己会记下是谁、什么版本、什么设备，App 只送正文和版本号。
     */
    fun feedbackBody(data: AppData, text: String, version: String): String = Json.obj(
        "token" to Json.str(data.token),
        "text" to Json.str(text),
        "version" to Json.str(version),
        "platform" to Json.str("android"),
    )

    /**
     * 清空服务器内容：只带通行证。
     * 不做成「把空数组传上去」——那样得依赖增量指纹的判断，边界多；
     * 单独一个动作，服务器那边一目了然：清内容、留账户、留伙伴。
     */
    fun clearBody(data: AppData): String = Json.obj(
        "token" to Json.str(data.token),
    )

    /**
     * 注销账号：通行证 + 密码明文。
     * 密码是让服务器确认「是本人要删」，不是用来登录的（登录那条路走 /api/login）。
     */
    fun deleteAccountBody(data: AppData, password: String): String = Json.obj(
        "token" to Json.str(data.token),
        "password" to Json.str(password),
    )

    // ---------------------------------------------------------------- 图片
    //
    // 三个接口都只认通行证（服务器 auth(body)）。kind 只有 "avatar" / "task"：
    // 头像照不清（伙伴也能看），任务图跟「让伙伴看我的任务」开关走，且只保留最近三天。
    // 任务图按天归属：伙伴只能取到「对方今天」那组，往天的取不到。
    // data 是整张 JPG 的 Base64（客户端已压到 300KB 以内）；服务器自己去核对 JPG 头和体积。

    fun imageUploadBody(data: AppData, id: String, kind: String, base64: String): String = Json.obj(
        "token" to Json.str(data.token),
        "id" to Json.str(id),
        "kind" to Json.str(kind),
        "data" to Json.str(base64),
    )

    /**
     * 取图请求（带上 `today` / `tz`）：服务器按看的人的「今天」核对
     * 任务图是不是对方今天那组图 —— 往天的图哪怕还在服务器 3 天保留期内，伙伴也取不到。
     */
    fun imageGetBody(
        data: AppData,
        id: String,
        today: String = todayStr(),
        tz: Int = tzMinutes(),
    ): String = Json.obj(
        "token" to Json.str(data.token),
        "id" to Json.str(id),
        "today" to Json.str(today),
        "tz" to Json.num(tz),
    )

    fun imageDeleteBody(data: AppData, id: String): String = Json.obj(
        "token" to Json.str(data.token),
        "id" to Json.str(id),
    )
}

/** 三个数组各自的指纹。 */
data class SyncHashes(
    val tasks: String,
    val checkIns: String,
    val points: String,
)
