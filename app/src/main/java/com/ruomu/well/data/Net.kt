package com.ruomu.well.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException

/** 一次请求的结果。错误一律翻成人话，界面上直接显示，不吞掉原因。 */
data class NetReply(
    val ok: Boolean,
    val error: String = "",
    /** 服务器明确说「登录失效 / 密码不对」，调用方要把通行证清掉。 */
    val authFailed: Boolean = false,
    /**
     * 同一账号在另一台手机上登录了（服务器只留最新一张通行证，这张作废）。
     * 和普通「失效」分开：这种情况要让旧手机明确看到「你被顶下线了」，而不是默默清掉通行证。
     */
    val kicked: Boolean = false,
    val body: JSONObject? = null,
)

/** 恢复身份的返回：资料 + 整份数据 + 新通行证。 */
data class LoginReply(
    val ok: Boolean,
    val error: String = "",
    val token: String = "",
    val remote: RemoteData? = null,
    /** 服务器报的接口版本（缺省 0 = 老服务器）。登录成功也要记下来。 */
    val apiVersion: Int = 0,
)

/**
 * 登记新身份的返回。
 *
 * `unsupported = true` 表示对面是不认识这个接口的老服务器（回 404「没有这个接口」），
 * 调用方要退回「靠第一次 sync 隐式建号」的老路径——老服务器上那条路本来就能用。
 */
data class RegisterReply(
    val ok: Boolean,
    val error: String = "",
    val token: String = "",
    val id: String = "",
    val apiVersion: Int = 0,
    val unsupported: Boolean = false,
)

/** 同步的返回：新通行证 + 服务器时间 + 伙伴那一套。 */
data class SyncReply(
    val ok: Boolean,
    val error: String = "",
    val authFailed: Boolean = false,
    /** 被另一台手机顶下线（同一账号只允许一台在线）。 */
    val kicked: Boolean = false,
    /**
     * 服务器说「你报的指纹和我这边对不上」：调用方要把任务 / 打卡 / 扣分整套重传一次。
     * 只在增量同步的指纹对不上时出现，属于正常的自愈流程，不是错误。
     */
    val needFull: Boolean = false,
    val token: String = "",
    val serverTime: String = "",
    val payload: SyncPayload? = null,
)

/** 一次同步从服务器带回来的全部内容。解析在 [SyncParser]，合并是纯函数。 */
data class SyncPayload(
    val token: String = "",
    val serverTime: String = "",
    val partners: List<Partner> = emptyList(),
    val messages: List<AppMessage> = emptyList(),
    val chats: List<ChatMessage> = emptyList(),
    val requests: List<PartnerRequest> = emptyList(),
    val outgoing: List<OutgoingRequest> = emptyList(),
    /**
     * 服务器上到底有没有这个身份的密码。默认 true（老服务器不回这个字段，
     * 当成「有」才安全：否则会一直重传密码散列）。
     */
    val hasPw: Boolean = true,
    /**
     * 服务器上到底有没有这个身份的手机号。**null = 服务器没说**（早期服务器
     * 的回复里没有这个字段）。
     *
     * 三态是必须的：老服务器缺字段时如果当成「没有」，本机会以为服务器把手机号弄丢了，
     * 于是每轮都重传一次手机号明文 —— 正好把少传手机号省下来的暴露量又还回去。
     */
    val hasPhone: Boolean? = null,
    /**
     * 服务器上那个手机号的**指纹**（FNV-1a 64 位，前缀 `phone:`），空串 = 没绑。
     * 只用来和本机算出来的对一下，不回明文。
     */
    val phoneHash: String = "",
    /**
     * 服务器报的接口版本（缺省 0 = 老服务器）。
     * 只有 `>= 2` 才敢省略身份码，见 `AppData.serverApiVersion`。
     */
    val apiVersion: Int = 0,
    /**
     * 这次同步**哪些类**超了服务器上限、没存进去。
     * 空 = 没超。以前这种情况会让整个接口失败，连聊天和通知都拿不到。
     *
     * 是列表而不是单值：任务和打卡可能同时超，只报一个的话客户端的暂停会在两类之间横跳。
     */
    val quotas: List<QuotaHit> = emptyList(),
    /**
     * 服务器那份的份量。**null = 服务器没回这一项**（老服务器），
     * 不能当成「全是 0」——那样会把「看不到」说成「服务器上一条都没有」。
     */
    val serverCopy: ServerCopy? = null,
)

/**
 * 服务器配额超限的实情：哪一类、上限多少、这次请求里报了多少条。
 *
 * 字段名用服务器那套（`tasks` / `checkIns` / `points`，见 [FIELD_TASKS] 等常量），
 * 客户端拿它决定「暂停上传哪一类」和提示文案。
 */
data class QuotaHit(
    val field: String,
    val limit: Int,
    val current: Int,
)

/**
 * 把回包里的 `quota` 对象翻成 [QuotaHit]。
 *
 * 认不出的字段名一律当「没有这件事」：老服务器根本不带这个键，
 * 而将来服务器加了第四类记录时，这一版客户端也不该去猜。
 * 抽成纯函数是为了能在 JVM 单测里跑——`org.json` 在单测里是空壳（见 `QuotaTest`）。
 */
internal fun quotaHitOf(field: String, limit: Int, current: Int): QuotaHit? {
    val known = field == FIELD_TASKS || field == FIELD_CHECK_INS || field == FIELD_POINTS
    return if (known && limit > 0 && current > 0) QuotaHit(field, limit, current) else null
}

/**
 * 把「暂停上传的类」存成一个字符串（`field:limit:current`，多条用 `,` 连接）。
 *
 * 为什么不用 JSON：这份东西要进 `AppData` 的整份 JSON 里，但解码那一步发生在
 * 启动读盘的最早期——用自带的简单格式，解码是纯字符串运算，单测直接跑得动
 * （`org.json` 在 JVM 上是桩，真用 JSON 就没法在单测里覆盖这一层）。
 * 字段名是固定几个英文标识（任务 / 打卡 / 扣分），不含 `:` 和 `,`，所以格式无歧义。
 */
internal fun encodeQuotaHits(hits: List<QuotaHit>): String =
    hits.joinToString(",") { "${it.field}:${it.limit}:${it.current}" }

/** [encodeQuotaHits] 的反向操作。认不出的段落直接丢掉：宁可当「没暂停」，也不能让同步卡死。 */
internal fun decodeQuotaHits(raw: String): List<QuotaHit> {
    if (raw.isBlank()) return emptyList()
    return raw.split(',').mapNotNull { part ->
        val p = part.split(':')
        if (p.size != 3) return@mapNotNull null
        quotaHitOf(p[0], p[1].toIntOrNull() ?: 0, p[2].toIntOrNull() ?: 0)
    }
}

/** 取一张图片的返回：Base64 原文。失败原因同样翻成人话。 */
data class ImageReply(
    val ok: Boolean,
    val error: String = "",
    val authFailed: Boolean = false,
    /** 整张 JPG 的 Base64（无换行）。 */
    val base64: String = "",
)

/** 伙伴动作（申请 / 同意 / 解除 / 鼓励 / 聊天）的返回。错误同样翻成人话。 */
data class ActReply(
    val ok: Boolean,
    val error: String = "",
    val authFailed: Boolean = false,
    /** 服务器这次回的原文，调用方按需取字段（比如申请是否直接互认）。 */
    val body: JSONObject? = null,
)

/**
 * 一次 `/api/poll` 的返回：**只有**四份列表 + 通行证 + 服务器时间。
 *
 * 刻意不复用 [SyncPayload]：那个类型带着 `partners` / `hasPw` / `apiVersion` / `quotas` 一堆字段，
 * 复用的话调用方很容易顺手 `mergeSync(data, payload)`——而 poll 根本没有伙伴视图，
 * 那份「空 partner 列表」会把用户所有伙伴和聊天清空（见 `domain/Partners.kt` 的 `mergePoll`）。
 * 类型分开，这种错就编不过。
 */
data class PollReply(
    val ok: Boolean,
    val error: String = "",
    val token: String = "",
    /** 服务器时间，写进 `AppData.pollSince` 当下一轮的游标。 */
    val serverTime: String = "",
    val chats: List<ChatMessage> = emptyList(),
    val messages: List<AppMessage> = emptyList(),
    val requests: List<PartnerRequest> = emptyList(),
    val outgoing: List<OutgoingRequest> = emptyList(),
    /**
     * 对面是不认识 `/api/poll` 的老服务端（回 404「没有这个接口」）——**不是掉线**。
     *
     * 为什么必须区分：老服务器上 poll 永远失败，若把这种失败也当掉线，
     * 消息页那行字会在 15 秒后变成红的「未连接服务器」，而同步其实一直是好的。
     * 判据和 `RegisterReply.unsupported` 同一口径（都靠服务端那句文案）。
     */
    val unsupported: Boolean = false,
)

/**
 * 服务器通信：`/api/sync`（同步 / 第一次登记）、`/api/poll`（前台轻量拉取）
 * 和 `/api/login`（换手机恢复）。
 *
 * 全部在 IO 线程跑；超时给得短（连 5 秒、读 8 秒），服务器没开时界面几秒内就能给出提示，
 * 不会让人以为按钮卡死。
 */
object Net {

    private const val CONNECT_TIMEOUT_MS = 5_000
    private const val READ_TIMEOUT_MS = 8_000
    /** 图片上传 / 下载放宽到 20 秒（300KB Base64 约 400KB，弱网下 8 秒不够）。 */
    private const val IMAGE_TIMEOUT_MS = 20_000

    suspend fun sync(base: String, body: String): SyncReply {
        val reply = post(base, "/api/sync", body)
        if (!reply.ok) {
            return SyncReply(
                ok = false,
                error = reply.error,
                authFailed = reply.authFailed,
                kicked = reply.kicked,
                needFull = reply.body?.optBoolean("needFull", false) == true,
            )
        }
        val o = reply.body
            ?: return SyncReply(false, "服务器返回的内容看不懂")
        val payload = runCatching { SyncParser.parse(o) }.getOrNull()
            ?: return SyncReply(false, "服务器返回的内容看不懂")
        return SyncReply(
            ok = true,
            token = payload.token,
            serverTime = payload.serverTime,
            payload = payload,
        )
    }

    /**
     * 前台轻量拉取：只拿聊天 / 通知 / 待处理申请 / 我发出的申请。
     *
     * **失败一律静默**，这是这条通道的硬要求：
     * - 不改 `syncState`、不弹提示、不把 `kicked` / `authFailed` 往上报；
     * - 老服务端根本没有这个接口，会回 404 / `{ok:false}`——
     *   对客户端就只是「这一轮没有新消息」，其它一切照常（打卡、同步、界面都不受影响）；
     * - 通行证真的失效时，`/api/sync` 那条通道会自己发现并处理（它会清 token、弹被顶下线），
     *   poll 不该抢这个活，否则一个 404 就能把人踢回登录页。
     *
     * 超时沿用 [post] 的口径（连 5 秒、读 8 秒）。
     */
    suspend fun poll(base: String, body: String): PollReply {
        val reply = post(base, "/api/poll", body)
        if (!reply.ok) {
            return PollReply(
                ok = false,
                error = reply.error,
                // 只有「没有这个接口」才算「对面不认识 poll」；超时 / 连不上 / 被拒都不算
                unsupported = reply.error.contains("没有这个接口"),
            )
        }
        val o = reply.body ?: return PollReply(false, "服务器返回的内容看不懂")
        return runCatching { SyncParser.parsePoll(o) }.getOrElse {
            PollReply(false, "服务器返回的内容看不懂")
        }
    }

    // ---- 伙伴动作：都只认通行证，失败原因原样带回去 ----

    suspend fun requestPartner(base: String, body: String): ActReply =
        act(base, "/api/requestPartner", body)

    suspend fun respondRequest(base: String, body: String): ActReply =
        act(base, "/api/respondRequest", body)

    suspend fun removePartner(base: String, body: String): ActReply =
        act(base, "/api/removePartner", body)

    suspend fun urge(base: String, body: String): ActReply = act(base, "/api/urge", body)

    suspend fun chat(base: String, body: String): ActReply = act(base, "/api/chat", body)

    /** 问题反馈：服务器只认通行证，所以必须先有身份。 */
    suspend fun feedback(base: String, body: String): ActReply = act(base, "/api/feedback", body)

    /**
     * 清空服务器上这个账号的内容（任务 / 打卡 / 积分 / 聊天 / 通知 / 申请）。
     * 账户信息和伙伴关系由服务器保留，不在这里的删除范围内。
     */
    suspend fun clear(base: String, body: String): ActReply = act(base, "/api/clear", body)

    /** 注销账号：服务器删掉这个身份和与它有关的聊天 / 申请 / 反馈。不可恢复。 */
    suspend fun deleteAccount(base: String, body: String): ActReply =
        act(base, "/api/deleteAccount", body, requireTls = true)

    // ---- 图片：上传 / 取 / 删。老服务器没有这三个接口，调用方按版本先拦住 ----

    /** 上传一张 JPG。读超时放宽（压好的图最大 300KB，慢网络下 8 秒不够）。 */
    suspend fun imageUpload(base: String, body: String): ActReply {
        val r = post(base, "/api/imageUpload", body, readTimeoutMs = IMAGE_TIMEOUT_MS)
        return ActReply(r.ok, r.error, r.authFailed, r.body)
    }

    suspend fun imageGet(base: String, body: String): ImageReply {
        val r = post(base, "/api/imageGet", body, readTimeoutMs = IMAGE_TIMEOUT_MS)
        if (!r.ok) return ImageReply(false, r.error, r.authFailed)
        return ImageReply(true, base64 = r.body?.optString("data", "").orEmpty())
    }

    suspend fun imageDelete(base: String, body: String): ActReply {
        val r = post(base, "/api/imageDelete", body)
        return ActReply(r.ok, r.error, r.authFailed, r.body)
    }

    private suspend fun act(
        base: String,
        path: String,
        body: String,
        requireTls: Boolean = false,
    ): ActReply {
        val r = post(base, path, body, requireTls = requireTls)
        return ActReply(r.ok, r.error, r.authFailed, r.body)
    }

    /**
     * 登记新身份：**服务器确认了，本机才算有这个账号**。
     *
     * 为什么要先问服务器：以前靠第一次 `sync` 隐式建号，响应丢在路上时服务器已经建好了、
     * 客户端却以为没建成，把本机账号一摘，服务器上就留一个谁也删不掉的孤儿身份。
     *
     * 老服务器上没有这个接口（回 404「没有这个接口」），这时 `unsupported = true`，
     * 调用方退回原来那条路——老服务器上建号只能靠 sync，那条路的毛病在老服务端上无法消除。
     */
    suspend fun register(base: String, body: String): RegisterReply {
        val r = post(base, "/api/register", body, requireTls = true)
        if (!r.ok) return RegisterReply(false, r.error, unsupported = r.error.contains("没有这个接口"))
        val o = r.body ?: return RegisterReply(false, "服务器返回的内容看不懂")
        return RegisterReply(
            ok = true,
            token = o.optString("token", ""),
            id = o.optString("id", ""),
            apiVersion = o.optInt("apiVersion", 0),
        )
    }

    suspend fun login(base: String, body: String): LoginReply {
        val reply = post(base, "/api/login", body, requireTls = true)
        if (!reply.ok) return LoginReply(false, reply.error)
        val o = reply.body ?: return LoginReply(false, "服务器返回的内容看不懂")
        val p = o.optJSONObject("profile")
        val remote = RemoteData(
            id = p?.optString("id", "") ?: "",
            code = p?.optString("code", "") ?: "",
            nickname = p?.optString("nickname", "") ?: "",
            phone = p?.optString("phone", "") ?: "",
            avatarColor = p?.optString("avatarColor", "") ?: "",
            avatarEmoji = p?.optString("avatarEmoji", "") ?: "",
            avatarImage = p?.optString("avatarImage", "") ?: "",
            settleTime = p?.optString("settle", "") ?: "",
            useCustomSettle = p?.optBoolean("useCustomSettle", false) ?: false,
            tasks = o.optJSONArray("tasks").mapObjects { WellStore.taskFromJson(it) },
            checkIns = o.optJSONArray("checkIns").mapObjects { WellStore.checkInFromJson(it) },
            misses = o.optJSONArray("points").mapObjects { WellStore.missFromJson(it) },
            pointsSince = o.optString("pointsSince", ""),
            // 已删除打卡记录的墓碑：老服务器没有这个字段 → 空列表
            deletedCheckIns = o.optJSONArray("deletedCheckIns").let { arr ->
                if (arr == null) emptyList() else (0 until arr.length()).mapNotNull { arr.optString(it, "").takeIf(String::isNotBlank) }
            },
            // 自定义打卡周期：老服务器没有这两个字段 → 未配置
            cycle = WellStore.cycleFromJson(o.optJSONObject("cycle")),
            cycleHistory = o.optJSONArray("cycleHistory").mapObjects { WellStore.cycleFromJson(it) },
        )
        return LoginReply(
            ok = true,
            token = o.optString("token", ""),
            remote = remote,
            // 登录成功也回 apiVersion：换手机登录之后如果拿不到版本，第一轮同步又会省略身份码
            apiVersion = o.optInt("apiVersion", 0),
        )
    }

    // ------------------------------------------------------------ 底层

    private suspend fun post(
        base: String,
        path: String,
        body: String,
        readTimeoutMs: Int = READ_TIMEOUT_MS,
        /**
         * 这一趟要不要**带密码**（登录 / 注册 / 注销三个接口）：
         * 带密码的请求明文只留给环回（localhost / 127.x），私网 http 也不放行——
         * 同一个 Wi-Fi 里的任何人抓包就能看到密码明文；同步 / 打卡不送密码，照旧允许私网明文。
         */
        requireTls: Boolean = false,
    ): NetReply =
        withContext(Dispatchers.IO) {
            /**
             * 没填服务器地址 = 单机模式：**必须在这一层拦住**。
             *
             * 不放给调用方逐个判：这条路有十几个调用点（同步 / 拉取 / 登录 / 伙伴动作 / 反馈 /
             * 清空 / 注销），漏一个就是一次英文异常弹给用户。而且空 base 会拼出 `/api/sync`
             * 这种相对路径，`URL()` 直接抛 MalformedURLException，翻成人话也还是「连不上服务器：no protocol」。
             */
            if (base.isBlank()) {
                return@withContext NetReply(
                    false,
                    "还没填服务器地址：去「我的 → 服务器」填上服务器地址（不填就一直单机用）",
                )
            }
            val url = base.trim().trimEnd('/') + path
            var conn: HttpURLConnection? = null
            try {
                val target = URL(url)
                // 明文只留给「自己家」：环回和私网。域名 / 公网 IP 走 http 直接拒绝，
                // 否则身份码和密码会在公网上裸奔（私网明文的风险见 network_security_config.xml 的说明）。
                if (target.protocol.equals("http", ignoreCase = true) && !cleartextAllowed(target.host)) {
                    return@withContext NetReply(
                        false,
                        "这个地址不能用 http 连接；请把服务器地址改成 https://…",
                    )
                }
                // 再收紧一档：带密码的请求连私网明文也不走，只认环回。
                // 判据单独放在 [loopbackHost]（纯函数，单测钉死），不放行条件写在这儿
                // 是为了和上面那条「公网禁明文」保持同一处可见。
                if (target.protocol.equals("http", ignoreCase = true) && requireTls && !loopbackHost(target.host)) {
                    return@withContext NetReply(
                        false,
                        "带密码的操作（登录 / 注册 / 注销）只能走 https 或本机 127.0.0.1；请把服务器地址改成 https://…（打卡同步不受影响）",
                    )
                }
                conn = (target.openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = CONNECT_TIMEOUT_MS
                    readTimeout = readTimeoutMs
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json; charset=utf-8")
                }
                conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
                val status = conn.responseCode
                val stream = if (status in 200..299) conn.inputStream else conn.errorStream
                val text = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() } ?: ""
                val o = runCatching { JSONObject(text) }.getOrNull()
                    ?: return@withContext NetReply(false, "服务器返回的内容看不懂（HTTP $status）")
                if (!o.optBoolean("ok", false)) {
                    return@withContext NetReply(
                        ok = false,
                        error = o.optString("error", "服务器拒绝了这次请求").ifBlank { "服务器拒绝了这次请求" },
                        authFailed = o.has("auth") && !o.optBoolean("auth", true),
                        kicked = o.optBoolean("kicked", false),
                        body = o,
                    )
                }
                NetReply(true, body = o)
            } catch (e: Exception) {
                NetReply(false, friendly(e))
            } finally {
                conn?.disconnect()
            }
        }

    /**
     * 网络异常翻成人话：告诉人「哪里不通」，而不是甩一个 java.net 异常名。
     *
     * 注意措辞：**不要写成「看看电脑上的服务器窗口/数据线」**。这个 App 的定位是
     * 不同网络下的人用同一台服务器当媒介，用户看不到服务器在哪、也不该被要求去检查
     * 某台「自己的电脑」。
     */
    private fun friendly(e: Exception): String = when (e) {
        is SocketTimeoutException -> "服务器没响应（超时了）"
        is ConnectException -> "连不上服务器：检查网络，或确认「服务器地址」填对了"
        is UnknownHostException -> "这个服务器地址解析不了"
        else -> e.message?.takeIf { it.isNotBlank() }?.let { "连不上服务器：$it" } ?: "连不上服务器"
    }
}

/**
 * 这个主机名是不是**环回**（localhost / ::1 / 127.0.0.0/8）。
 *
 * 「带密码的请求」的明文只留给这一档：私网（192.168.x 等）虽是「自己家」，
 * 但同一网络里的任何人都能抓到明文密码；环回是真正的「本机到本机」，抓不到。
 * 纯函数，单测里直接跑；[Net.post] 是它唯一的调用方。
 */
internal fun loopbackHost(rawHost: String): Boolean {
    val host = rawHost.trim().lowercase().removePrefix("[").removeSuffix("]")
    if (host == "localhost" || host == "::1") return true
    val parts = host.split('.')
    if (parts.size != 4) return false
    if (parts[0] != "127") return false
    return parts.drop(1).all { it.toIntOrNull() in 0..255 }
}

/**
 * 这个主机名能不能用明文 http 连。
 *
 * 只认「自己家」的地址：环回（localhost / 127.0.0.0/8 / ::1）和私网
 * （10/8、172.16/12、192.168/16、169.254/16）。域名一律不行——
 * 一个域名解析到哪儿由 DNS 说了算，只有 https 才能保证中途没人改包。
 *
 * 纯函数，单测里直接跑；[Net.post] 是它唯一的调用方。
 */
internal fun cleartextAllowed(rawHost: String): Boolean {
    val host = rawHost.trim().lowercase().removePrefix("[").removeSuffix("]")
    if (host.isEmpty()) return false
    if (host == "localhost" || host == "::1") return true
    val parts = host.split('.')
    if (parts.size != 4) return false
    val n = IntArray(4)
    for (i in 0 until 4) {
        val v = parts[i].toIntOrNull() ?: return false
        if (v < 0 || v > 255) return false
        n[i] = v
    }
    return when {
        n[0] == 127 -> true
        n[0] == 10 -> true
        n[0] == 192 && n[1] == 168 -> true
        n[0] == 172 && n[1] in 16..31 -> true
        n[0] == 169 && n[1] == 254 -> true
        else -> false
    }
}
