package com.ruomu.well.data

/**
 * 每条任务固定值 2 分。放在数据层，UI 只能引用这个常量，不允许写死 2.0。
 */
const val DEFAULT_POINTS = 2.0

/** 小组 / 个人都没设结算时间时的兜底。 */
const val DEFAULT_SETTLE = "23:00"

/**
 * 版本号。和 `app/build.gradle.kts` 里的 versionName 必须一致：
 * 「我的」页底部显示它，问题反馈也带它，改了版本记得两处一起改。
 */
const val APP_VERSION = "Well-1.0"

/**
 * 数字版本号。和 `app/build.gradle.kts` 里的 versionCode 必须一致。
 *
 * 检查更新要拿它和站点清单里的 `latest_code` 比（站点没给这个字段时降级成按版本名逐段比）。
 * 不用 `BuildConfig.VERSION_CODE`：这个工程没开 `buildConfig` 特性，
 * 而且 [APP_VERSION] 一直是手写常量，两个数放在一起比分开取更不容易漏改。
 */
const val APP_VERSION_CODE = 1

/**
 * 服务器那套字段名（`tasks` / `checkIns` / `points`），和服务端 `applyDelta` 的 field 一一对应。
 *
 * 抽成常量是因为它出现在三处、含义各不相同却必须逐字一致：上行报文的键名（`Wire.syncBody`）、
 * 配额回包里的 `quota.field`、以及本机「暂停上传哪一类」的记录（`AppData.quotaField`）。
 * 写错一个字母不会报错，只会变成「提示说打卡满了、实际停的是任务」。
 */
const val FIELD_TASKS = "tasks"
const val FIELD_CHECK_INS = "checkIns"
const val FIELD_POINTS = "points"

/**
 * 这一版客户端支持的接口版本（和服务端 `server.mjs` 的 `API_VERSION` 对齐）。
 *
 * 3：`share` 多了 `points`（给不给伙伴看积分）。
 * 4：新增图片接口（`/api/imageUpload` / `/api/imageGet` / `/api/imageDelete`）、
 *   任务 `images` 与资料 `avatarImage`。客户端只在对面 `apiVersion >= 4` 时才会上传图片；
 *   老服务器上图片只留本机（能正常显示，不强行上传）。
 * 5：任务图片改为按天归属 `dayImages`（日期 → 编号列表），伙伴只拿得到当天那组，
 *   `imageGet` 也带 `today` / `tz` 让服务器核对「这张图是不是对方今天的任务图」。
 *   客户端只在对面 `apiVersion >= 5`（或还不知道版本）时才发 `dayImages`；
 *   已知对面是 4 时不硬传新字段，图片照旧只在本机显示、伙伴看不到。
 * 6：打卡记录支持用户选择性删除；同步带 `deletedCheckIns` 删除墓碑，
 *   换机恢复时不会把已删记录又从服务器/旧副本并回来。服务端只在 >= 6 时才保存墓碑（老服务端忽略该字段，
 *   删除仍靠整份打卡数组生效）。
 * 7：自定义打卡周期——任务多了第三种类型 `cycle`、打卡多了冻结的迟到标签 `late`，
 *   同步顶层多了 `cycle` / `cycleHistory`（服务端据此按同一周期规则只给伙伴下发对方今日页要做的任务）。
 *   老服务端忽略这些字段；新客户端只对 `>= 7` 的服务端按新口径展示伙伴任务（旧服务端行为照旧）。
 * 服务端只按 `>= 2` 判断能不能省略身份码，所以升到 7 不影响老服务端。
 */
const val CLIENT_API_VERSION = 7

/**
 * 一条任务最多挂多少张图片（和服务端 `MAX_TASK_IMAGES` 一致）。
 * 单张压缩到 [TARGET_IMAGE_BYTES] 以内，最长边 [MAX_IMAGE_EDGE]。
 */
const val MAX_TASK_IMAGES = 20

/** 每条任务**每天**最多多少张图（按天分组后，上限按天算，不是整条任务共用 20）。 */
const val MAX_DAY_IMAGES = MAX_TASK_IMAGES

/** 删除打卡记录留下的「墓碑」最多留多少个。 */
const val MAX_CHECKIN_TOMBSTONES = 5000

/**
 * 任务配色候选。存成 "#rrggbb" 字符串而不是 Compose 的 Color，
 * 是为了这份 JSON 能直接丢给服务器，前端/安卓/iOS 都能复用同一份数据。
 */
val TASK_COLORS = listOf("#4f46e5", "#0ea5e9", "#16a34a", "#f59e0b", "#ec4899", "#8b5cf6")

/** 每日任务（按星期重复）/ 一次性待办（有到期日，做完就归档）/ 自定义打卡周期（按周期日排班）。 */
enum class TaskKind { DAILY, TODO, CYCLE }

/** 自定义打卡周期：一个循环最少 / 最多几天。 */
const val CYCLE_MIN_DAYS = 2
const val CYCLE_MAX_DAYS = 31
/** 新建一套循环模式时的默认循环天数（7 天）。 */
const val CYCLE_DEFAULT_DAYS = 7
/** 提前多少小时显示（截止前 20 小时起出现在今日页、可以提前打卡）。 */
const val CYCLE_EARLY_HOURS = 20
/** 超过截止多少小时内打卡算「迟到完成」，再往后就结算「超时」。 */
const val CYCLE_LATE_HOURS = 3
/** 周期设置快照最多保留多少份（多套模式 × 各自历史；和服务器 CYCLE_MAX_HISTORY 同口径）。 */
const val CYCLE_HISTORY_MAX = 200

/** 任务快结束前提醒（2026-12-22）：默认提前 15 分钟，档位 5/10/15/30/60，也可自己填 1..720 分钟。 */
const val REMINDER_DEFAULT_MIN = 15
const val REMINDER_MIN_MINUTES = 1
const val REMINDER_MAX_MINUTES = 720
val REMINDER_PRESET_MINUTES = listOf(5, 10, 15, 30, 60)

/**
 * 自定义打卡周期里的一条安排：循环第 [day] 天（1..N）做 [taskId] 这条任务，
 * 打卡时间 [time]（HH:mm），[enabled] 是这个「循环日 × 任务」自己的独立开关。
 *
 * 关掉（false）= 那天这条任务休息：不显示、没有任务、不扣分、不算连续。
 * 同一个任务可以出现在循环的多天里，每天各有自己的时间与开关。
 */
data class CycleSlot(
    val day: Int,
    val taskId: String,
    val time: String,
    val enabled: Boolean = true,
)

/**
 * 一份自定义打卡周期设置快照。
 *
 * - [modeId]：分组编号。每条周期任务各用一份独立设置（`t-<任务 id>`），互不共用；
 *   保留这个字段是为了存储 / 同步协议兼容（老数据里的共享模式快照仍能解析）。
 * - [from] 是生效日（保存当天，yyyy-MM-dd），同时是 [anchor] 的锚定日：
 *   「今天 = 第 [anchor] 天」。推算任意一天 d 是循环第几天：
 *   `((anchor - 1) + daysBetween(from, d)) mod days + 1`。
 * - [slots]：这条周期任务在这 N 天里每天的时间与独立开关。
 *
 * 修改时旧的一份留在 `AppData.cycleHistory` 里，过去的日子仍按当时那份推算
 * （「修改从保存时刻往后生效，过去按当时快照」）。
 * [days] = 0 表示还没配置过。
 */
data class CycleConfig(
    val from: String = "",
    val days: Int = 0,
    val anchor: Int = 1,
    val slots: List<CycleSlot> = emptyList(),
    val modeId: String = "",
) {
    val ready: Boolean
        get() = days in CYCLE_MIN_DAYS..CYCLE_MAX_DAYS && from.length == 10
}

/**
 * 任务面板保存「自定义打卡周期」时交上来的草稿（配置入口在任务页里，只属于这条任务）。
 *
 * [days] = 循环几天（默认 7 天），[anchor] = 「今天 = 第几天」（默认第 1 天），
 * [slots] = 这条任务每天的时间与开关（taskId 由 ViewModel 填）。
 */
data class CycleTaskSetting(
    val days: Int = CYCLE_DEFAULT_DAYS,
    val anchor: Int = 1,
    val slots: List<CycleSlot> = emptyList(),
)

/**
 * 一条任务。
 * weekdays 空表示「每天」，否则是 0=周日..6=周六 的子集。
 * deadline 只对每日任务有意义（HH:mm）；dueDate 只对一次性待办有意义（yyyy-MM-dd）。
 * createdAt 用带时区偏移的 ISO 8601 存，跨时区同步时不丢信息。
 */
data class Task(
    val id: String,
    val title: String,
    val kind: TaskKind,
    val color: String,
    val weekdays: List<Int> = emptyList(),
    val deadline: String? = null,
    val dueDate: String? = null,
    val archived: Boolean = false,
    /**
     * 这条任务「结束」的时间：删除任务、或改名把旧任务顶替掉时写下，[archived] 同时置 true。
     * 结束时**不删**打卡、扣分和图片：历史记录全部留着，只是这条任务不再出现在今日页 / 补卡 / 扣漏分 / 伙伴视图里。
     * null = 还在进行（或老版本里就处于 archived 的历史数据，按归档处理）。
     */
    val endedAt: String? = null,
    val createdAt: String,
    /**
     * 这条任务按天挂的图片（日期 `yyyy-MM-dd` → 图片编号列表，每天最多 20 张）。
     * 普通传图 / 补卡传图归上传当天；计划中的待办完成后统一归到完成当天。
     * 文件本身存在本机（`filesDir/images/<id>.jpg`），随同步上服务器（`apiVersion >= 5`）；
     * 服务器按上传时间只保留最近 3 天，但**本机文件不自动删**，你可以在历史明细里自己删。
     * 空 map = 没图。
     */
    val dayImages: Map<String, List<String>> = emptyMap(),
)

/**
 * 一次打卡。date 是「这次打卡算在哪一天」，不一定等于 at 的本地日期
 * （补卡时 date 是被补的那天，at 是点下去的那一刻）。
 * points 是打卡当时按规则算好的快照，之后改结算时间也不会改写历史分。
 */
data class CheckIn(
    val id: String,
    val taskId: String,
    val date: String,
    val at: String,
    val makeup: Boolean = false,
    val points: Double? = null,
    /**
     * 打卡当时是不是「迟到完成」的冻结标签：
     * 生成那一刻定死，之后改截止时间 / 改周期 / 改规则都不再重算旧记录的标签与分数。
     * null = 老版本存下的记录（没有快照），仍按当时规则推。
     */
    val late: Boolean? = null,
)

/** 一条「没做」的扣分。同一条任务同一天最多一条，靠 taskId@date 去重。 */
data class PointMiss(
    val id: String,
    val taskId: String,
    val date: String,
    val points: Double,
    val at: String,
)

/**
 * 「让伙伴看我的任务和积分」的许可设置。
 *
 * - [global] 是系统默认，只对「没单独设置过」的伙伴生效；
 * - [partners] 是单独设置，键是对方的身份编号（服务器认的那个 id，不是 8 位码）。
 *
 * 判定顺序：单独设置过 → 按单独设置；没设过 → 按 [global]；都没有 → 不给看。
 * 这份设置随每次同步送给服务器，**由服务器拦截**（没许可就不下发任务和积分），
 * 不是只在界面上藏起来。
 */
data class PartnerShare(
    val global: Boolean = false,
    val partners: Map<String, Boolean> = emptyMap(),
    /**
     * 允许伙伴看到我的积分。**只在「积分计算」开着时才可能为 true**：
     * 积分功能关着，任务进度照常共享，但服务器连积分字段都不下发，
     * 对方看到的是「未开放积分」，不是界面上藏起来。
     *
     * 老版本没有这个字段，读成 true —— 那时候「给不给看」和任务同一个开关，
     * 升级后不该突然把已经开了的人弄成不给看。
     */
    val points: Boolean = true,
) {
    /** 我对某个伙伴实际生效的许可。 */
    fun forPartner(partnerId: String): Boolean = partners[partnerId] ?: global

    /** 这个伙伴有没有被我单独设置过（决定界面显示「跟随系统默认」还是「已单独设置」）。 */
    fun isCustom(partnerId: String): Boolean = partners.containsKey(partnerId)
}

/** 伙伴今天的一条任务。服务器算好发过来，这里只负责显示，不带 id（点不了）。 */
data class PartnerTask(
    val title: String,
    val color: String,
    val done: Boolean = false,
    val late: Boolean = false,
    val deadline: String = "",
    val doneAt: String = "",
    /** 对方这条任务挂的图片编号（只有对方允许看任务、且服务器版本足够时才有）。 */
    val images: List<String> = emptyList(),
)

/**
 * 一个伙伴 + 对方今天的视图。
 *
 * [tasksHidden] = 对方没让我看任务和积分。这时服务器**不下发** points，
 * [points] 为 null，[tasks] 为空，[streak] 也是 0——所以判断「没开放」只能看这个标记，
 * 不能靠「任务为空」推断（对方可能真的今天没任务）。
 */
data class Partner(
    val id: String,
    val nickname: String,
    val avatarColor: String = "",
    /** 对方选的头像表情（一个 emoji，最长 8 个字符）；没选过是空串。 */
    val avatarEmoji: String = "",
    /** 对方头像照片的图片编号；空 = 没传照片，用底色 + 表情。 */
    val avatarImage: String = "",
    val code: String = "",
    val streak: Int = 0,
    val points: Double? = null,
    val tasks: List<PartnerTask> = emptyList(),
    val lastActive: String = "",
    val tasksHidden: Boolean = false,
    /**
     * 对方允许我看任务、但不让看积分（对方的「积分计算」关着）。
     * 这时服务器照常下发任务、**不下发 points** —— 和 [tasksHidden] 是两件事：
     * 那是「什么都看不到」，这是「只看进度、看不到积分」。
     */
    val pointsHidden: Boolean = false,
) {
    val doneCount: Int get() = tasks.count { it.done }
    val totalCount: Int get() = tasks.size
    val lateCount: Int get() = tasks.count { it.late }
}

/** 一条 App 内通知：打气（urge）、夸奖（praise）、申请结果 / 被解除（result）。 */
data class AppMessage(
    val id: String,
    val kind: String,
    val fromId: String,
    val fromName: String,
    val text: String,
    val at: String,
    val read: Boolean = false,
    /** 自己发出去的记录。**永远不算未读**，灰底显示。 */
    val outgoing: Boolean = false,
)

/** 一条聊天。[partnerId] 是「跟谁聊」，跟发没发出去无关。 */
data class ChatMessage(
    val id: String,
    val partnerId: String,
    val mine: Boolean,
    val text: String,
    val at: String,
    val read: Boolean = false,
)

/** 别人发给我的、还没处理的加伙伴申请。 */
data class PartnerRequest(
    val id: String,
    val fromId: String,
    val fromName: String,
    val avatarColor: String = "",
    val at: String = "",
    /** 申请人头像照片编号，空 = 没传。 */
    val avatarImage: String = "",
)

/** 我发出去的、还在等对方同意的申请。 */
data class OutgoingRequest(
    val id: String,
    val toId: String,
    val nickname: String,
    val at: String = "",
)

/**
 * 还不知道对方叫什么时的占位名。
 *
 * 服务器**不在「等对方同意」里下发昵称**：加伙伴这个动作本身就是
 * 「我要把这个人拉进我的伙伴列表」，在对方同意之前没有哪个界面非要知道他叫什么；
 * 而以前「发一条申请 → 再同步一次」就能把任意身份码 / 手机号换成真名，配合枚举就是一份通讯录。
 * 所以本机用这个名字兜底，界面看到它就显示「已发送申请」而不是一个假名字。
 */
const val UNKNOWN_PARTNER_NAME = "对方"

/**
 * 昵称 + 结算时间 + 身份。
 * useCustomSettle=false 时跟小组结算时间走。
 *
 * 身份四项都是空字符串表示「这台手机上还没有身份」：
 * - [id] 是服务器认的编号，由 App 生成，一次生成不再变；
 * - [code] 是给人抄的 8 位身份码，别把 I、O、0、1 混进去；
 * - [phone] 绑过手机号才有，用来多一条找回路径；
 * - [password] 存的是散列串（v2.迭代.盐.散列），**不存明文**，格式与服务器一致。
 */
data class Profile(
    val nickname: String = "我",
    val settleTime: String = DEFAULT_SETTLE,
    val useCustomSettle: Boolean = false,
    val id: String = "",
    val code: String = "",
    val phone: String = "",
    val password: String = "",
    /** 头像底色（"#rrggbb"）。选过才不是空串，空着界面上按品牌色画。 */
    val avatarColor: String = "",
    /** 头像表情（一个 emoji）。和底色一起随同步上服务器，伙伴能看到。 */
    val avatarEmoji: String = "",
    /**
     * 头像照片的图片编号。空 = 没传照片，用底色 + 表情；
     * 传了显示照片，伙伴也能看到（对方关掉任务许可也还能看到头像）。
     */
    val avatarImage: String = "",
    /**
     * 主题色（"#rrggbb"）。
     * **只存本机**：服务器的身份资料里没有这个字段，换手机不会跟着回来，
     * 也不会因为同步被覆盖（同步只送 nickname / avatarColor / avatarEmoji 等已知字段）。
     */
    val themeColor: String = "",
)

/** 小组设置。阶段 2 只有一个默认小组，字段先留好，接服务器时不用改结构。 */
data class Group(
    val name: String = "我的小组",
    val settleTime: String = DEFAULT_SETTLE,
)

/**
 * 老兜底写进存盘的那个地址。
 *
 * **不再用它做任何兜底**：用户没填地址 = 单机模式，什么都不连
 * （见 [serverBase]）。这个常量只留一个用途——[customServer] 用它认出「存量数据里被
 * 兜底写进去的值」，把它当成「没配过」处理，否则老用户升级上来会一直去连一台
 * 屏幕上根本没有、也已经连不上的机器。
 */
const val DEFAULT_SERVER = "http://127.0.0.1:8787"

/**
 * 用户**自己填过**的服务器地址；空串 = 从来没配过（= 单机模式）。
 *
 * 为什么需要这一层：以前存盘时用 [DEFAULT_SERVER] 兜底，于是「服务器地址」面板
 * 永远预填着 `http://127.0.0.1:8787`——一个从没配过服务器的人打开那个面板，
 * 看到一串真实地址，会以为 App 已经连着某台机器。
 * 现在只记用户真正输入过的东西，没配过就是空的，输入框只显示灰色提示。
 *
 * 存量数据读进来时如果正好等于默认值，视为「没配过」：
 * 那个值只可能是兜底写进去的，用户自己不会去手打一遍一模一样的默认地址。
 * **这条迁移更重要**：数据线那套方案已经去掉，留着它等于让所有老用户
 * 都去连一个连不上的地址（每 5 秒失败一次），换成一进来就是干净的单机模式。
 */
fun customServer(raw: String): String {
    val t = raw.trim()
    return if (t == DEFAULT_SERVER) "" else t
}

/**
 * 真正要拨的地址：**没配过就是空串**。
 *
 * 以前这里 `.ifBlank { DEFAULT_SERVER }`，等于「谁都默认连 127.0.0.1:8787」。
 * 现在 App 只走无线，没填地址就是单机模式：不连任何东西，等用户自己填。
 * 空值会被 `Net.post` 在发请求之前拦住并给出一句人话（不是让 `URL()` 去抛英文异常）。
 * 所有联网调用都走这里。
 */
fun serverBase(raw: String): String = customServer(raw)

/** 有没有可用的服务器地址（空 = 单机模式）。界面和两个循环用它决定要不要联网。 */
fun hasServer(raw: String): Boolean = serverBase(raw).isNotBlank()

/**
 * 服务器「恢复身份」返回的一整份数据。
 * 解析动作在网络层做，这里只放结构，方便合并逻辑写成纯函数。
 */
data class RemoteData(
    val id: String = "",
    val code: String = "",
    val nickname: String = "",
    val phone: String = "",
    val avatarColor: String = "",
    val avatarEmoji: String = "",
    /** 头像照片编号，换手机恢复时带回。 */
    val avatarImage: String = "",
    val settleTime: String = "",
    val useCustomSettle: Boolean = false,
    val tasks: List<Task> = emptyList(),
    val checkIns: List<CheckIn> = emptyList(),
    val misses: List<PointMiss> = emptyList(),
    val pointsSince: String = "",
    /** 服务器上已删除的打卡记录编号；老服务器没有这个字段 → 空列表。 */
    val deletedCheckIns: List<String> = emptyList(),
    /**
     * 自定义打卡周期设置。每条周期任务各自一份独立设置（`modeId = "t-<任务id>"`）；
     * 旧设置按生效日存在 [cycleHistory]，过去的日子按当时那份算。
     */
    val cycle: CycleConfig = CycleConfig(),
    val cycleHistory: List<CycleConfig> = emptyList(),
)

/**
 * 一条随手记。**只存本机**，不上服务器、不进伙伴页、不被任何统计读到。
 * 没有标题和分类：写一句话就完，[at] 是写下的时刻。
 */
data class Note(
    val id: String,
    val text: String,
    val at: String,
)

/**
 * 番茄钟的计时状态。存在**单独一个** SharedPreferences 文件里，不掺进 [AppData]：
 * 前台服务每秒都要读写它，塞进那份大 JSON 里会每秒重写一遍任务和聊天。
 *
 * 计时用「结束时间戳」而不是每秒减一：锁屏、切页面、进程被杀都准。
 * - [started] = 这一段有没有开始过（false 时显示整段时长）；
 * - [running] = 正在走（true 时以 [endsAt] 为准，[remainMs] 不参与）；
 * - [remainMs] = 暂停时停住的剩余毫秒；
 * - [doneDate]/[doneCount] = 哪一天完成了几个番茄（跨天自动归零）。
 */
data class Pomo(
    val mode: String = "focus",
    val focusMin: Int = 25,
    val breakMin: Int = 5,
    val started: Boolean = false,
    val running: Boolean = false,
    val endsAt: Long = 0L,
    val remainMs: Long = 0L,
    val doneDate: String = "",
    val doneCount: Int = 0,
)

/**
 * 全量数据。整份 JSON 存 SharedPreferences，读写一次拿全量，
 * 阶段 1 数据量（几十条任务）下比增量存储更不容易出错。
 * pointsSince：从这天起才开始判「没做」，避免刚装完就补算几个月的历史扣分。
 * token：服务器发的通行证，30 天不用会失效；失效后要重新用身份码/手机号登录。
 * serverSince：上一次同步时服务器回的时间，只取这之后的新消息。
 * partners / messages / chats / requests / outgoing：伙伴那一套，**存本机**，
 *   这样断网也能看名单、未读红点重启不丢、聊天翻得回去。
 * share：我的许可设置，随同步送给服务器。
 */
/**
 * 服务器那份数据的份量（「我的 → 数据」明细里和本机并排对照用）。
 *
 * 来自 `/api/sync` 回包的 `serverCopy`：服务器**落完这次增量之后**实际存着的
 * 任务 / 打卡条数、积分两个数、伙伴数。老服务器回包里没有这一项，
 * 解析成 null；客户端据此显示「服务器版本较老，看不到条数」，不拿本机数字冒充服务器。
 *
 * [at] 不是服务器回的字段，而是合并时从同一个回包的 `serverTime` 抄来的
 * （「服务器那份是什么时候的」）。存盘后离线也能看到上次对上的份量。
 */
data class ServerCopy(
    val tasks: Int = 0,
    val checkIns: Int = 0,
    val pointsToday: Double = 0.0,
    val pointsTotal: Double = 0.0,
    val partners: Int = 0,
    val at: String = "",
)

data class AppData(
    val version: Int = 1,
    val profile: Profile? = null,
    val tasks: List<Task> = emptyList(),
    val checkIns: List<CheckIn> = emptyList(),
    val misses: List<PointMiss> = emptyList(),
    val group: Group = Group("我的小组", DEFAULT_SETTLE),
    val pointsSince: String = "",
    val token: String = "",
    val serverSince: String = "",
    /**
     * `/api/poll` **专用**的游标，和同步的 [serverSince] 分开存。
     *
     * 为什么不共用一个：两条通道各有各的节奏，共用一份基线就会互相推着走。
     * poll 每 5 秒把游标推到「刚才」，紧接着那次 sync 就会以为「这段时间没有新内容」，
     * 于是它该带回来的通知 / 聊天被吞掉；反过来 sync 推进之后，poll 也会漏一段。
     * 分开存之后，两个通道各按自己的 serverTime 前进，谁也不会把对方的基线挪走。
     *
     * 空串 = 还没有 poll 过（第一次全量带），旧版本数据缺这个键时也读成空串。
     */
    val pollSince: String = "",
    val serverUrl: String = "",
    /**
     * 「更新与反馈站点」地址（Well-1.0 起）；**空串 = 未配置**，应用里不内置任何站点。
     *
     * 站点由使用该项目的人自行搭建（版本清单 /products.json 同类路径、版本详情页、反馈页），
     * 客户端只存用户填的原文，取值口径统一走 `resolveUpdateBase`（只做 trim，空就是空）。
     * 单独一列、不和 [serverUrl] 混在一起：一个是「我的数据存在哪」，
     * 一个是「App 从哪查新版 / 打开反馈页」，两者的主机、协议要求、隐私含义都不一样。
     */
    val updateBase: String = "",
    /**
     * 问题反馈页地址（Well-1.0，选填）：空串 = 不显示「我的 → 问题反馈」入口。
     *
     * 和 [updateBase] 分开：更新站点可以只放版本清单与安装包、不提供反馈页；
     * 这里存的是完整网页地址（不是站点前缀），留空不影响检查更新。
     */
    val feedbackPage: String = "",
    val partners: List<Partner> = emptyList(),
    val messages: List<AppMessage> = emptyList(),
    val chats: List<ChatMessage> = emptyList(),
    val requests: List<PartnerRequest> = emptyList(),
    val outgoing: List<OutgoingRequest> = emptyList(),
    val share: PartnerShare = PartnerShare(),
    val notes: List<Note> = emptyList(),
    /**
     * 积分计算总开关，**默认关**。
     *
     * 关着时：不结算漏做扣分、界面上所有积分数字都收起来（「我的 → 数据 → 积分」那一行留着，
     * 开关本身就在里面），伙伴那边也收不到积分。打卡本身照常记，分值快照照常按规则算好
     * ——这样重新打开、选「计算所有」时历史分数还在，不会因为中间关过一段就变成空白。
     */
    val pointsEnabled: Boolean = false,
    /** 补卡算不算分：true = 算 1 分，false = 0 分。只影响**之后**补的卡。 */
    val makeupScore: Boolean = true,
    /** 漏做扣不扣分：false 时不再生成扣分记录（已有的保留，重新打开后按这份设置重新计入）。 */
    val deductScore: Boolean = true,
    /**
     * 扣分从哪天起算（空串 = 跟 [pointsSince]）。
     *
     * 和 [pointsSince] 分开是因为「积分开着、但扣分关过一段」：重新打开扣分时，
     * 那段关着的日子不该被追溯扣回来。打开扣分时把它设成当天，
     * 判漏做就从这一天往后算。
     */
    val deductSince: String = "",
    /**
     * 「今日排名」显不显示：-1 = 没设置过（跟随「让伙伴看我的任务和积分」）、
     * 0 = 用户手动关、1 = 用户手动开。没伙伴时一律不显示，不看这个值。
     */
    val rankShow: Int = -1,
    /**
     * 上一次同步时，服务器**已经收下**的任务 / 打卡 / 扣分指纹。
     * 本地指纹和它一样就只报指纹、不传数组（增量同步）；不一样就整套传。
     * 服务器回 needFull（说明它那边的指纹对不上）时，下一次强制整套传。
     */
    val ackedTasks: String = "",
    val ackedCheckIns: String = "",
    val ackedPoints: String = "",
    /**
     * 上一次同步成功时，服务器收下的手机号、密码散列和身份码。
     * 没变就不再上行：这几个字段原本每 5 秒重发一次，局域网被嗅探的话
     * 等于把「可离线暴力破解的散列」和「恢复身份凭据的一半」反复广播——
     * 所以把身份码也纳进来。
     */
    val sentPhone: String = "",
    val sentPw: String = "",
    val sentCode: String = "",
    /**
     * 服务器报的接口版本。**0 = 不知道 / 老服务器**。
     *
     * 身份码只在变化时才上行，但只有较新的服务端有「没带就沿用原值」
     * 这条兜底；老服务端会把不带 `code` 的请求判成「身份码格式不对」，于是出现
     * 「成功一次、失败一次」的交替。所以「能不能省略」必须看对面是谁：`>= 2` 才敢省。
     * 落盘（`serverApiVer`）：重启后第一轮就得用对，否则又会先失败一次。
     */
    val serverApiVersion: Int = 0,
    /**
     * 撞到服务器配额上限时**暂停上传**的那几类，编码成一个字符串（空串 = 没暂停）。
     *
     * 格式 `field:limit:current`，多条用 `,` 连接（`encodeQuotaHits` / `decodeQuotaHits`）。
     * 存成字符串而不是三个单值字段，是因为**可能同时有两类超限**（任务 + 打卡）：
     * 单值只能表达一个，暂停就会在两类之间横跳、每 5 秒重传几 MB（实测）。
     *
     * 被暂停的类在服务器上一条都没存进去，指纹永远对不上，于是每轮都想重传整个数组。
     * 暂停之后连指纹都不带（服务器「什么都没带 = 没变化」，不会回 needFull），
     * 等本机条数降到上限以内再各自补一次。
     *
     * 老版本读到这个键当没有（`optString` 缺省空串）；现在读到老版本那三个单值字段也一样当没有——
     * 两边都按「没暂停」处理，不会崩。
     */
    val quotaPaused: String = "",
    /**
     * 服务器那份的份量。null = 还没同步过，或对面是老服务器（回包没有这项）。
     * 只读快照：每次 sync 成功由回包更新，本机怎么改都不动它（所以能看出「本机有改动，还没同步」）。
     */
    val serverCopy: ServerCopy? = null,
    /**
     * 还没传到服务器的图片编号。**只存本机**，不上行：
     * 每次同步（或同步成功后对面确认 `apiVersion >= 4`）按这张表逐个上传，成功一个删一个。
     * 老服务器（`serverApiVersion` 为 1..3）不上传，图片只留本机；以后服务器升级了会接着传。
     */
    val pendingImages: List<String> = emptyList(),
    /**
     * 等着让服务器删掉的图片编号（例如从任务里移除 / 删任务）。
     * 头像换掉不用排队：服务器在 `upsertUser` 里看到 `avatarImage` 变了会自己删旧文件。
     * 同样只存本机。
     */
    val pendingImageDeletes: List<String> = emptyList(),
    /**
     * 用户删掉的历史打卡记录编号。**只存编号**，给「历史打卡记录可选择性删除」用：
     * 同步时把整份打卡数组换成不含这条的版本；留墓碑是为了换机恢复 / 合并时，
     * 不会把已删记录从服务器旧副本或另一份本机副本里又并回来。最多留最近 [MAX_CHECKIN_TOMBSTONES] 个。
     */
    val deletedCheckIns: List<String> = emptyList(),
    /**
     * 自定义打卡周期设置。每条周期任务各自一份独立设置（`modeId = "t-<任务id>"`）；
     * 旧设置按生效日存在 [cycleHistory]，过去的日子按当时那份算。
     */
    val cycle: CycleConfig = CycleConfig(),
    val cycleHistory: List<CycleConfig> = emptyList(),
)
