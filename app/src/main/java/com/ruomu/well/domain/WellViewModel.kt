package com.ruomu.well.domain

import android.app.Application
import android.os.SystemClock
import android.util.Base64
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.ruomu.well.data.AppData
import com.ruomu.well.data.APP_VERSION
import com.ruomu.well.data.ChatMessage
import com.ruomu.well.data.CYCLE_DEFAULT_DAYS
import com.ruomu.well.data.CYCLE_HISTORY_MAX
import com.ruomu.well.data.CYCLE_MAX_DAYS
import com.ruomu.well.data.CYCLE_MIN_DAYS
import com.ruomu.well.data.CheckIn
import com.ruomu.well.data.CycleConfig
import com.ruomu.well.data.CycleSlot
import com.ruomu.well.data.CycleTaskSetting
import com.ruomu.well.data.DEFAULT_SETTLE
import com.ruomu.well.data.decodeQuotaHits
import com.ruomu.well.data.encodeQuotaHits
import com.ruomu.well.data.FIELD_CHECK_INS
import com.ruomu.well.data.FIELD_POINTS
import com.ruomu.well.data.FIELD_TASKS
import com.ruomu.well.data.Identity
import com.ruomu.well.data.ImageStore
import com.ruomu.well.data.LoadOutcome
import com.ruomu.well.data.Net
import com.ruomu.well.data.Note
import com.ruomu.well.data.Partner
import com.ruomu.well.data.PointMiss
import com.ruomu.well.data.Pomo
import com.ruomu.well.data.PomodoroEngine
import com.ruomu.well.data.Profile
import com.ruomu.well.data.SyncHashes
import com.ruomu.well.data.customServer
import com.ruomu.well.data.hasServer
import com.ruomu.well.data.resolveFeedbackUrl
import com.ruomu.well.data.resolveUpdateBase
import com.ruomu.well.data.serverBase
import com.ruomu.well.data.MAX_CHECKIN_TOMBSTONES
import com.ruomu.well.data.MAX_TASK_IMAGES
import com.ruomu.well.data.TASK_COLORS
import com.ruomu.well.data.Task
import com.ruomu.well.data.TaskKind
import com.ruomu.well.data.UiState
import com.ruomu.well.data.WellStore
import com.ruomu.well.data.Wire
import com.ruomu.well.service.PomodoroService
import com.ruomu.well.service.TaskReminder
import java.util.Date
import java.util.UUID
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * 同步状态，只用来在「我的」页显示一行字。OFF = 还没身份或不该同步。
 */
enum class SyncState { OFF, SYNCING, OK, ERROR }

/**
 * 「消息」页 / 聊天页里的轻量拉取节奏（成 3 秒 + 只在这两页里跑）。
 *
 * [POLL_INTERVAL_MS]：在**消息页和聊天页**里每 3 秒一次（原来是 5 秒、且前台所有页面常驻）。
 * 聊天最怕隔半天才看到回复，3 秒是体感上「几乎同步」的水位；20 次/分钟也远低于
 * 服务端 600 次/分钟的上限。其他页面不起循环，只在打开应用或切换页面时拉一次
 * （[pollNow]）——停在那儿不自动刷新，省电、省流量。
 *
 * [POLL_BACKOFF_AFTER] / [POLL_BACKOFF_MS]：**连续**失败这么多次之后把间隔拉到 20 秒。
 * 断网时每 3 秒重连一次只会耗电和发热（每次都等满连接超时，循环几乎不停地重试），
 * 而一旦成功一次（`got == true`）立刻回到 3 秒——恢复要快，退避只在真连不上时生效。
 */
private const val POLL_INTERVAL_MS = 3_000L
private const val POLL_BACKOFF_AFTER = 3
private const val POLL_BACKOFF_MS = 20_000L

/** 「退出当前账号 / 移除账号」前最后一次补传最多等这么久：没网也不能让人退不出去。 */
private const val FINAL_UPLOAD_TIMEOUT_MS = 3_000L

/** 还没归属任何账号的本机记录（登录页用来提醒：「这些会跟着新账号」或「这些会被清掉」）。 */
data class OrphanData(val tasks: Int, val checkIns: Int) {
    val hasAny: Boolean get() = tasks > 0 || checkIns > 0
}

/**
 * 唯一的状态持有者：UI 只读 [data]、只调这里的方法。
 *
 * 所有写操作都走 [commit]：先更新内存里的 State（界面立刻变），再落盘。
 * 优点是打卡不需要“保存”按钮、也没有中间态；代价是全量重写 JSON，
 * 但数据量是几十条，SharedPreferences 完全扛得住。
 *
 * 两条通道（调了 poll 的节奏）：
 * - **sync**（[startSync]）：只在「进前台 / 退后台 / 用户改了东西」时推，两次之间至少隔 5 秒；
 * - **poll**（[startPoll] / [pollNow]）：**只在「消息」页和聊天页**每 3 秒拉一次聊天 / 通知 / 申请，
 *   回包里没有伙伴视图。其他页面不起循环，只在打开应用、切换页面时各拉一次（[pollNow]）。
 *   这是「朋友发来消息能收到」的唯一通道（没有系统推送）；伙伴的完成率 / 连续天数
 *   只在 sync 里刷新（进「消息」页时会补一次完整 sync）。
 *
 * **poll 与上传（sync）互不依赖**：poll 只读不写同步信号（见 pollOnce 的四条红线），
 * poll 变慢 / 变少不会让本机改动传不上去。上传走三条路：[commit] 被用户改动触发 → sync 推；
 * 退到后台由 [stopSync] 补推一次；退出账号前由 [afterFinalUpload] 再传一次「允许上传的数据」。
 */
class WellViewModel(private val app: Application) : AndroidViewModel(app) {

    var data by mutableStateOf(AppData())
        private set

    var syncState by mutableStateOf(SyncState.OFF)
        private set
    /** 同步出错时显示的原因；成功或未同步时是空串。 */
    var syncMessage by mutableStateOf("")
        private set
    /**
     * 「服务器这边已经拉不动了」：连续 [POLL_OFFLINE_AFTER] 轮 poll 都失败。
     *
     * **为什么不复用 [syncState]**：poll 的四条红线（见 `PollQuietGuardTest`）要求它完全不碰
     * 同步信号——poll 把 `syncState` 改成 ERROR，会让界面在「同步其实成功过」的情况下显示
     * 「同步失败」，还会把同步循环叫醒。但绿灯只认 sync 又走到另一个极端：服务器停了 45 秒，
     * 消息页那行字照样是绿的。
     *
     * 所以单独一格、只给状态行用：判据见纯函数 [nextPollOffline]，成功一轮立刻回落。
     * `syncState == OK` 时界面不看它（sync 成功本身就证明服务器活着）。
     */
    var pollOffline by mutableStateOf(false)
        private set
    /**
     * 这台服务器到底认不认识 `/api/poll`。
     *
     * 老服务端回 404「没有这个接口」，那**不是掉线**——
     * 不挡这一条，老服务器上每 15 秒就会被判一次掉线、永远红灯。
     * 由 [pollOnce] 每次失败时按回包文案更新（和 `Net.register` 判 `unsupported` 同一口径）。
     */
    private var pollUnsupported = false
    /**
     * 「有一类记录超了服务器上限，这一类暂时不上传」的说明。
     *
     * 单独一格、不复用 [syncMessage]：这时候同步其实**是成功的**（消息、伙伴都给回来了），
     * 塞进 syncMessage 会让界面显示成红色的「同步失败」，把人吓一跳还以为网络坏了。
     */
    var quotaNotice by mutableStateOf("")
        private set
    /**
     * 图片相关的一行提示：上传被拒（空间满了 / 格式不对等）时给用户看的原因。
     * 空串 = 没有。图片上传成功或用户点掉后清空。
     */
    var imageNotice by mutableStateOf("")
        private set
    /**
     * 图片文件版本号：本机新增 / 下载完 / 删除一张图就 +1。
     * 界面读它来触发头像 / 缩略图重新解码（文件是 side effect，Compose 不知道它变了）。
     */
    var imageVersion by mutableStateOf(0)
        private set

    fun clearImageNotice() {
        imageNotice = ""
    }
    /** 正在登录 / 生成身份 / 保存密码，按钮要变灰防连点。 */
    var busy by mutableStateOf(false)
        private set

    /** 这台手机上用过的账号（最近用过的在前），登录页和「我的」都读它。 */
    var accounts by mutableStateOf<List<AccountSlot>>(emptyList())
        private set

    /** 当前账号编号；空串 = 还没登录，界面应该停在整个登录页。 */
    var currentId by mutableStateOf("")
        private set

    /**
     * 被别的手机顶下线了（同一账号在另一台设备登录，服务器只认最新那张通行证）。
     * 界面拿到 true 就弹一层「这个账号在另一台手机上登录了」，确认后回登录页。
     */
    var kicked by mutableStateOf(false)
        private set

    /**
     * 启动时本地数据读不出来（JSON 被截断、乱码）。
     * 非空 = 原文已另存到这个键下，界面上要提示一次，别让用户以为记录凭空消失。
     */
    var brokenDataBackup by mutableStateOf("")
        private set

    /** 用户看过「本地数据读不出来」的提示了。只清内存状态，不落盘：下次真坏了还会说一次。 */
    fun ackBrokenData() { brokenDataBackup = "" }

    /** 切账号失败的原因（目前只有「本机那份数据读不出来」这一种）。空串 = 没出错。 */
    var switchError by mutableStateOf("")
        private set

    fun clearSwitchError() { switchError = "" }

    /**
     * 上次退出时停在哪（tab / 正在聊的人 / 草稿）。
     *
     * 读一次给界面当初始值，退到后台时由界面调 [rememberUi] 写回来。
     * 靠它才能在进程被系统回收后回到原处 —— `rememberSaveable` 在真机上实测没恢复（见 [com.ruomu.well.data.UiState]）。
     */
    var ui by mutableStateOf(UiState())
        private set

    fun rememberUi(next: UiState) {
        ui = next
        WellStore.writeUi(app, next)
    }

    /**
     * 番茄钟状态（单独存一个文件，不走 [AppData]）。
     * 前台服务是「到点推进」的执行者，这里每秒读盘一次跟上它，同时兼作备用推进者。
     */
    var pomo by mutableStateOf(WellStore.loadPomo(app))
        private set

    private var syncJob: Job? = null
    private val syncSignal = Channel<Unit>(Channel.CONFLATED)
    private var pomoJob: Job? = null

    /**
     * 上一次 sync 请求**结束**的时刻（`SystemClock.elapsedRealtime()` 口径，见 [syncDelayMs]）。
     * 0 = 还没推过。只在主线程读写，但会从几个不同的协程里写（同步循环 / 手动同步），
     * Long 的读写在 JVM 上是原子的，最坏情形是「差几毫秒才开始」，不影响 5 秒这个量级。
     */
    private var lastSyncAtMs = 0L

    /** 前台轻量拉取的循环（见 [startPoll]）。和 [syncJob] 分开，两条通道互不干扰。 */
    private var pollJob: Job? = null

    /**
     * 上一次把 `pollSince` 往前推的时刻（`SystemClock.elapsedRealtime()`）；0 = 这次运行还没推过。
     *
     * 只在内存里，不进盘：它的唯一用途是「游标落后多久了」这个兜底判断
     * （见 [shouldAdvancePollSince]）。进程重启后归零，第一轮 poll 会推进一次基线，这是对的。
     */
    private var lastPollAdvanceAtMs = 0L

    /**
     * 上一次 poll **结束**的时刻（`elapsedRealtime`）；0 = 这次运行还没拉过。
     *
     * 只干一件事：[pollNow] 的单次轻拉与 [startPoll] 的 3 秒循环共用它做 [POLL_MIN_GAP_MS] 去重，
     * 避免「打开应用：首推 + 首拉」「切到消息页：完整同步 + 循环首拉」这种同瞬间两次请求。
     */
    private var lastPollAtMs = 0L

    init {
        // 多账号：先把老版本那份单槽数据迁进账号槽，再读当前是谁
        WellStore.bootstrap(app)
        accounts = accountsSorted(WellStore.accounts(app))
        currentId = WellStore.currentId(app)
        // 界面状态是「这个账号上次停在哪」。切过账号就作废，免得把 A 的聊天对象和草稿带进 B
        val savedUi = WellStore.readUi(app)
        ui = if (savedUi.account == currentId) savedUi else UiState()

        // 读盘：**区分「没存过」和「坏了」**。坏了要先另存一份再按空数据起来，
        // 否则迁移那一步会把空白写回去，原数据永久消失。
        val outcome = WellStore.read(app)
        val stored = (outcome as? LoadOutcome.Ok)?.value
        if (outcome is LoadOutcome.Broken) {
            // 留档挪到 IO：这里是 `init`，在主线程上；坏掉那份可能是几百 KB 的整份 JSON，
            // 同步写盘会卡在「数据刚坏、最需要 App 打开」的时刻。
            // 提示框晚半秒出现没关系，先把界面显示出来。
            val raw = outcome.raw
            viewModelScope.launch {
                brokenDataBackup = WellStore.quarantineBroken(app, raw)
            }
        }
        val base = if (stored == null) {
            // 首次启动：给个默认昵称和「从今天起才判漏做」，不追算历史
            AppData(profile = Profile("我", DEFAULT_SETTLE, false), pointsSince = todayStr())
        } else {
            stored.copy(
                profile = stored.profile ?: Profile("我", DEFAULT_SETTLE, false),
                pointsSince = stored.pointsSince.ifBlank { todayStr() },
            )
        }
        // 老数据里可能有一条没有到期日的一次性待办：那种任务在今日页会三栏都不出现，
        // 等于建完就消失。这里统一补成「今天到期」，让它至少能被看见、被处理。
        val migrated = base.copy(
            tasks = base.tasks.map { t ->
                if (t.kind == TaskKind.TODO && t.dueDate.isNullOrBlank()) {
                    t.copy(dueDate = todayStr())
                } else {
                    t
                }
            },
        )
        data = migrated
        // 只在「读出来了」的情况下才回写。读坏的时候绝不能写：一写就把原文件覆盖了。
        if (stored != null && migrated != stored) WellStore.save(app, migrated)

        // 上次退出时还在计时：把前台服务接上，并开始盯「到点」。
        // 服务如果没能起来（部分系统限制后台启动），这个循环自己也会补记完成，不会漏。
        // 没登录（在登录页）时不接：番茄钟属于当前账号，登录页上不该有倒计时在跑。
        if (pomo.running && currentId.isNotBlank()) {
            PomodoroService.startQuietly(app)
            watchPomo()
        }
    }

    // ------------------------------------------------------------ 基础

    private fun commit(next: AppData, quiet: Boolean = false) {
        data = next
        WellStore.save(getApplication(), next)
        // 任务 / 打卡 / 周期一变，任务快结束提醒的闹钟跟着重排（2026-12-22）
        if (WellStore.taskRemindOn(app)) TaskReminder.sync(app, next)
        // 有身份又正在前台同步：立刻推一次，不等下一个 5 秒
        if (!quiet && next.profile?.code?.isNotBlank() == true) syncSignal.trySend(Unit)
    }

    private fun newId(): String = UUID.randomUUID().toString()

    /**
     * 实际生效的结算时间：用了自定义就跟自定义，否则跟小组；
     * 小组没设才退回个人设置，最后兜底 23:00。
     */
    fun effectiveSettle(): String = effectiveSettleOf(data)

    // ------------------------------------------------------------ 查询

    fun checkOf(taskId: String, date: String): CheckIn? =
        data.checkIns.lastOrNull { it.taskId == taskId && it.date == date }

    fun isChecked(taskId: String, date: String = todayStr()): Boolean =
        checkOf(taskId, date) != null

    /** 一次性待办：任意一条打卡就算做过（补卡也算）。 */
    fun todoDone(taskId: String): Boolean = data.checkIns.any { it.taskId == taskId }

    /** 最近一次打卡，用来渲染待办「上次做完是几号」。 */
    fun lastCheckOf(taskId: String): CheckIn? =
        data.checkIns.filter { it.taskId == taskId }.maxByOrNull { it.at }

    /**
     * 今天要出现在「今日待办」栏里：到期日已经到了（含今天）的。
     *
     * **不再包含「今天提前做完的未来任务」**：那种属于「以后要做」，
     * 今天打勾只是提前做了，不该算进今天的待办数，也不该在栏里跳来跳去。
     * 今天到期又今天做完的会留着——它在下面按「已完成」沉底显示。
     */
    fun isTodoForToday(t: Task, today: String = todayStr()): Boolean {
        if (t.kind != TaskKind.TODO || t.archived) return false
        // 没有到期日的老数据当作今天到期（init 里已经迁移过，这里只是兜底）
        val due = t.dueDate ?: today
        return due <= today
    }

    /**
     * 参与计算的打卡：只看起算日之后。
     *
     * 起算日（`pointsSince`）在有了第二个用途：用户打开积分时选「从今天开始」，
     * 就把旧的都挡在门外，总分从 0 起；选「计算所有」则把起算日挪到最早一条打卡那天。
     * 积分关着时一律返回空——界面本来就不显示，这里保持一致，免得别处偷偷算出来。
     */
    private fun countedCheckIns(): List<CheckIn> {
        val d = data
        if (!d.pointsEnabled) return emptyList()
        val since = d.pointsSince
        return if (since.isBlank()) d.checkIns else d.checkIns.filter { it.date >= since }
    }

    /** 参与计算的扣分：积分关着、或用户选了「不扣分」，都不计入（已有记录仍留在盘上）。 */
    private fun countedMisses(): List<PointMiss> {
        val d = data
        if (!d.pointsEnabled || !d.deductScore) return emptyList()
        val since = d.pointsSince
        return if (since.isBlank()) d.misses else d.misses.filter { it.date >= since }
    }

    fun pointsSummary(today: String = todayStr()): PointSummary =
        sumPoints(countedCheckIns(), countedMisses(), today)

    /** 积分明细（已按起算日 / 扣分开关过滤）。界面只用这个，别再自己去拿原始数组。 */
    fun pointEntriesAll(limit: Int = POINTS_LIST_LIMIT): List<PointEntry> =
        pointEntries(countedCheckIns(), countedMisses(), data.tasks, effectiveSettle(), limit)

    fun pointEntryCountAll(): Int = countedCheckIns().size + countedMisses().size

    /**
     * 连续打卡天数。
     * 这里显式写全限定名：本类也有个同名方法，避免调用时被解析成自己。
     */
    fun streakFor(taskId: String): Streak {
        val t = data.tasks.firstOrNull { it.id == taskId }
        if (t != null && t.kind == TaskKind.CYCLE) {
            return cycleStreakFor(t, data.cycleHistory, data.cycle, data.checkIns, todayStr())
        }
        return com.ruomu.well.domain.streakFor(taskId, data.checkIns)
    }

    fun deadlineFor(t: Task): String = deadlineOf(t, effectiveSettle())

    fun isLateNow(c: CheckIn, t: Task?): Boolean = isLateCheck(c, t, effectiveSettle())

    // ------------------------------------------------------------ 日历 / 补卡

    // 下面几个方法名和顶层纯函数同名，必须写全限定名，否则会解析成自己（无限递归）。

    fun checkCountOn(date: String): Int =
        com.ruomu.well.domain.checkCountOn(data.checkIns, date)

    fun hasPendingTodoOn(date: String): Boolean =
        com.ruomu.well.domain.hasPendingTodoOn(data.tasks, data.checkIns, date)

    /** 那天该做的每一行 + 状态，供日历的「那天清单」面板用。 */
    fun itemsOn(date: String): List<DayItem> =
        dayItems(
            data.tasks,
            data.checkIns,
            date,
            todayStr(),
            effectiveSettle(),
            cycleHistory = data.cycleHistory,
            cycle = data.cycle,
        )

    /** 最近两周能补的卡（普通任务不含今天；周期任务过了截止 + 3 小时窗口的今天这次也能补）。 */
    fun makeupItems(today: String = todayStr()): List<MakeupItem> =
        makeupCandidates(
            data.tasks,
            data.checkIns,
            today,
            data.pointsSince,
            effectiveSettle(),
            cycleHistory = data.cycleHistory,
            cycle = data.cycle,
        )

    fun bestStreak(): Int =
        bestStreakAcross(
            data.tasks,
            data.checkIns,
            todayStr(),
            cycleHistory = data.cycleHistory,
            cycle = data.cycle,
        )

    /** 今日完成率：口径与今日页概览卡一致。 */
    fun todayProgress(): DayStats =
        com.ruomu.well.domain.todayProgress(
            data.tasks,
            data.checkIns,
            todayStr(),
            cycleHistory = data.cycleHistory,
            cycle = data.cycle,
        )

    /** 统计页 / 数据面板的每个任务统计（带周期设置）。 */
    fun taskLines(): List<TaskLine> =
        taskLines(
            data.tasks,
            data.checkIns,
            todayStr(),
            effectiveSettle(),
            cycleHistory = data.cycleHistory,
            cycle = data.cycle,
        )

    // ------------------------------------------------------------ 打卡

    /**
     * 打卡 / 取消打卡。
     * 取消只删 CheckIn，**不删对应的 PointMiss**：漏做记录一旦产生就是历史事实，
     * 否则「先扣 2 分再补卡」就能把扣分洗白，积分规则会被绕过。
     *
     * 取消时把「同一天同一任务」的记录全部删掉，而不是只删第一条：
     * 历史数据里可能因为重复点击留下两条，只删一条会出现「点了没反应、要点两次」。
     */
    fun toggleCheck(taskId: String, date: String = todayStr()) {
        val d = data
        val existing = d.checkIns.filter { it.taskId == taskId && it.date == date }
        if (existing.isNotEmpty()) {
            val ids = existing.mapTo(HashSet()) { it.id }
            commit(
                d.copy(
                    checkIns = d.checkIns.filterNot { it.id in ids },
                    deletedCheckIns = withTombstones(d.deletedCheckIns, ids),
                ),
            )
            return
        }
        val task = d.tasks.firstOrNull { it.id == taskId }
        val draft = CheckIn(
            id = newId(),
            taskId = taskId,
            date = date,
            at = isoNow(),
            makeup = false,
            points = null,
        )
        val late = isLateCheck(draft, task, effectiveSettle())
        commit(d.copy(checkIns = d.checkIns + draft.copy(points = pointsForCheck(task, late), late = late)))
    }

    /**
     * 选择性删除一条历史打卡记录。
     *
     * 只删这条打卡记录本身：
     *  - 积分随之少掉这条的分（sumPoints 直接按 checkIns 算，没有另一份总分要改）；
     *  - **不删**已经生成的漏做扣分（扣过就是扣过，和取消打卡同一口径）、任务和当天的图片；
     *  - 记下墓碑编号：同步时整份打卡数组送回服务器覆盖，换机恢复 / 合并时也不会被旧副本并回来。
     */
    fun deleteCheckIn(id: String) {
        val d = data
        if (d.checkIns.none { it.id == id }) return
        commit(
            d.copy(
                checkIns = d.checkIns.filterNot { it.id == id },
                deletedCheckIns = withTombstones(d.deletedCheckIns, listOf(id)),
            ),
        )
    }

    /** 把删掉的打卡编号并进墓碑表，去重、只留最近 [MAX_CHECKIN_TOMBSTONES] 个。 */
    private fun withTombstones(current: List<String>, ids: Collection<String>): List<String> {
        if (ids.isEmpty()) return current
        val merged = (current + ids).distinct()
        return if (merged.size <= MAX_CHECKIN_TOMBSTONES) merged else merged.takeLast(MAX_CHECKIN_TOMBSTONES)
    }

    /**
     * 补卡：已经有的记录不覆盖（补过就补过）。算 1 分还是 0 分看用户设置。
     * [images] 是补卡确认框里可选挂的图：**归上传当天（今天）**，不是被补的那天；
     * 往天本来就不给伙伴看，所以这些图只挂在这条任务的「今天」这组里。
     */
    fun makeUpCheck(taskId: String, date: String, images: List<String> = emptyList()) {
        val d = data
        if (d.checkIns.any { it.taskId == taskId && it.date == date }) return
        val today = todayStr()
        val target = d.tasks.firstOrNull { it.id == taskId }
        val want = sanitizeTaskImages(images)
        var addedIds = emptyList<String>()
        var nextTasks = d.tasks
        if (target != null && want.isNotEmpty()) {
            val cur = dayImagesOn(target.dayImages, today)
            val slots = (MAX_TASK_IMAGES - cur.size).coerceAtLeast(0)
            val take = want.filterNot { it in cur }.take(slots)
            val drop = want.filterNot { it in take }
            // 今天这组已经满了 / 重复的草稿图：本机文件删掉，不留孤儿
            if (drop.isNotEmpty()) ImageStore.deleteIds(app, drop)
            if (take.isNotEmpty()) {
                addedIds = take
                val nextDay = setDayImages(target.dayImages, today, cur + take)
                nextTasks = d.tasks.map { if (it.id == taskId) it.copy(dayImages = nextDay) else it }
            }
        } else if (want.isNotEmpty()) {
            ImageStore.deleteIds(app, want)
        }
        commit(
            d.copy(
                tasks = nextTasks,
                checkIns = d.checkIns + CheckIn(
                    id = newId(),
                    taskId = taskId,
                    date = date,
                    at = isoNow(),
                    makeup = true,
                    points = if (d.makeupScore) 1.0 else 0.0,
                    late = true,
                ),
                pendingImages = queueUpload(d.pendingImages, addedIds),
            ),
        )
    }

    /**
     * 一次性待办勾选：有任意记录就全删（撤销），否则新建今天的打卡。
     *
     * 勾上（完成）时把这条待办各天的图统一挪到**完成当天**（今天）——
     * 计划任务是提前做完 / 延后做完都算在实际完成那天，不再挂在排期日。
     */
    fun toggleTodo(taskId: String) {
        val d = data
        val records = d.checkIns.filter { it.taskId == taskId }
        if (records.isNotEmpty()) {
            val ids = records.map { it.id }.toHashSet()
            commit(
                d.copy(
                    checkIns = d.checkIns.filterNot { it.id in ids },
                    deletedCheckIns = withTombstones(d.deletedCheckIns, ids),
                ),
            )
            return
        }
        val task = d.tasks.firstOrNull { it.id == taskId }
        val today = todayStr()
        val moved = task?.let { moveTaskImagesTo(it.dayImages, today) } ?: emptyMap()
        val nextTasks = if (task != null && moved != task.dayImages) {
            d.tasks.map { if (it.id == taskId) it.copy(dayImages = moved) else it }
        } else {
            d.tasks
        }
        val draft = CheckIn(
            id = newId(),
            taskId = taskId,
            date = today,
            at = isoNow(),
            makeup = false,
            points = null,
        )
        val late = isLateCheck(draft, task, effectiveSettle())
        commit(
            d.copy(
                tasks = nextTasks,
                checkIns = d.checkIns + draft.copy(points = pointsForCheck(task, late), late = late),
            ),
        )
    }

    /**
     * 自定义打卡周期任务打卡 / 取消。
     *
     * 记录归到「计划日」[date]；是否迟到按当前时刻和这次截止时刻比：
     * 截止前 / 截止时 +2，过了截止 3 小时内 +1，并把迟到标签冻结在记录里。
     * 已有记录再点就是取消（和普通打卡同一口径，不删已生成的扣分）。
     */
    fun toggleCycleCheck(taskId: String, date: String) {
        val d = data
        val existing = d.checkIns.filter { it.taskId == taskId && it.date == date }
        if (existing.isNotEmpty()) {
            val ids = existing.mapTo(HashSet()) { it.id }
            commit(
                d.copy(
                    checkIns = d.checkIns.filterNot { it.id in ids },
                    deletedCheckIns = withTombstones(d.deletedCheckIns, ids),
                ),
            )
            return
        }
        val occ = cycleOccurrenceOf(d.cycleHistory, d.cycle, d.tasks, taskId, date) ?: return
        val now = Date()
        val late = cycleLateAt(occ, now.time)
        commit(
            d.copy(
                checkIns = d.checkIns + CheckIn(
                    id = newId(),
                    taskId = taskId,
                    date = date,
                    at = isoNow(now),
                    makeup = false,
                    points = cyclePointsAt(occ, now.time),
                    late = late,
                ),
            ),
        )
    }

    /**
     * 结算：把「已经过截止还没做」的补成扣分记录。
     * 没有新增就不写盘——这个方法每分钟会被调一次，空写会带来无意义的 IO 和重组。
     */
    fun settlePoints(now: Date = Date()) {
        val d = data
        // 积分关着就不判漏做：关着的那段不该留下扣分
        if (!d.pointsEnabled || !d.deductScore) return
        val added = newMisses(
            tasks = d.tasks,
            checkIns = d.checkIns,
            misses = d.misses,
            now = now,
            settle = effectiveSettle(),
            since = deductionFrom(d),
            cycleHistory = d.cycleHistory,
            cycle = d.cycle,
        )
        if (added.isEmpty()) return
        commit(d.copy(misses = d.misses + added))
    }

    // ------------------------------------------------------------ 任务增删改

    /**
     * 新建任务。[images] 归**上传当天（今天）**。
     * 计划中的待办（到期日在未来）完成的那一刻会把它的图统一挪到完成当天（见 [toggleTodo]）。
     */
    fun addTask(
        title: String,
        kind: TaskKind,
        color: String,
        weekdays: List<Int> = emptyList(),
        deadline: String? = null,
        dueDate: String? = null,
        images: List<String> = emptyList(),
        cycle: CycleTaskSetting? = null,
    ) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        // 只收本机真有的图；当天最多 20 张、去重、编号合法
        val cleanImages = sanitizeTaskImages(images)
        val today = todayStr()
        val task = Task(
            id = newId(),
            title = trimmed,
            kind = kind,
            color = color,
            weekdays = if (kind == TaskKind.DAILY) weekdays.distinct().sorted() else emptyList(),
            deadline = if (kind == TaskKind.DAILY) deadline?.ifBlank { null } else null,
            dueDate = if (kind == TaskKind.TODO) dueDate?.ifBlank { today } ?: today else null,
            archived = false,
            createdAt = isoNow(),
            dayImages = if (cleanImages.isEmpty()) emptyMap() else mapOf(today to cleanImages),
        )
        var out = data.copy(
            tasks = data.tasks + task,
            pendingImages = queueUpload(data.pendingImages, cleanImages),
        )
        // 自定义打卡周期任务：按任务页交上来的天数 / 今天第几天 / 这条任务每天的打卡时间与开关，
        // 写成它自己独立的周期设置，从今天起生效；没传就按默认「7 天循环、今天第 1 天、每天 23:00 开」。
        if (kind == TaskKind.CYCLE) {
            out = applyCycleSetting(out, task.id, cycle ?: CycleTaskSetting(), today)
        }
        commit(out)
    }

    /** 某条周期任务今天生效的那份周期设置（不是周期任务 / 还没配置返回 null）。 */
    fun cycleOfTask(taskId: String): CycleConfig? {
        val t = data.tasks.firstOrNull { it.id == taskId } ?: return null
        if (t.kind != TaskKind.CYCLE || t.archived) return null
        return cycleSnapshotForTask(data.cycleHistory, data.cycle, taskId, todayStr())
    }

    /**
     * 把一份快照写进周期设置：同一「模式 + 生效日」只留这一份（同一天多次保存以最后一次为准），
     * 其余快照去重后留在 [AppData.cycleHistory]；最近写的这份放 [AppData.cycle]。
     */
    private fun applyCycleSnapshot(d: AppData, snap: CycleConfig): AppData {
        val n = snap.days.coerceIn(CYCLE_MIN_DAYS, CYCLE_MAX_DAYS)
        val clean = snap.copy(
            modeId = snap.modeId.take(64),
            days = n,
            anchor = snap.anchor.coerceIn(1, n),
            slots = snap.slots.distinctBy { it.day to it.taskId },
        )
        val rest = (d.cycleHistory + d.cycle)
            .filter { it.ready && !(it.modeId == clean.modeId && it.from == clean.from) }
            .distinctBy { it.modeId to it.from }
            .sortedBy { it.from }
            .takeLast(CYCLE_HISTORY_MAX - 1)
        return d.copy(cycle = clean, cycleHistory = rest)
    }

    /** 把草稿里的槽位收成「这条任务」在 1..days 每天一条（缺的天默认 23:00 开）。 */
    private fun cleanCycleTaskSlots(taskId: String, days: Int, slots: List<CycleSlot>): List<CycleSlot> {
        val byDay = HashMap<Int, CycleSlot>()
        for (s in slots) {
            if (s.day !in 1..days || byDay.containsKey(s.day)) continue
            byDay[s.day] = CycleSlot(day = s.day, taskId = taskId, time = normalizeHm(s.time), enabled = s.enabled)
        }
        return (1..days).map { day ->
            byDay[day] ?: CycleSlot(day = day, taskId = taskId, time = "23:00", enabled = true)
        }
    }

    /**
     * 给一条自定义打卡周期任务写入它**自己独立**的周期设置（2026-12-22：不再共用循环模式）：
     * - 循环天数 / 今天第几天 / 每天的时间与开关全部只属于这条任务，用草稿 [setting] 里的值
     *   （默认 7 天 / 今天第 1 天 / 每天 23:00 开）；
     * - 从今天起生效：写一份 `from = today` 的快照（同一任务当天多次保存后者覆盖前者），
     *   过去日期仍按 [AppData.cycleHistory] 里它当时那份快照推算，其它任务不受影响；
     * - 若这条任务之前还挂在老的共享模式里，从那个模式的今天快照里把它摘掉。
     */
    private fun applyCycleSetting(d: AppData, taskId: String, setting: CycleTaskSetting, today: String): AppData {
        val days = setting.days.coerceIn(CYCLE_MIN_DAYS, CYCLE_MAX_DAYS)
        val anchor = setting.anchor.coerceIn(1, days)
        val mySlots = cleanCycleTaskSlots(taskId, days, setting.slots)
        val modeId = ("t-" + taskId).take(64)
        var out = d
        for (m in cycleModesNow(d.cycleHistory, d.cycle)) {
            if (m.modeId == modeId) continue
            if (m.slots.none { it.taskId == taskId }) continue
            // 重发快照时锚点跟着「今天在旧周期里的第几天」，否则同模式的其它任务会整体错位（2026-12-22）
            val slots = m.slots.filterNot { it.taskId == taskId }
            out = applyCycleSnapshot(out, cycleReissueFrom(m, today, slots))
        }
        val cfg = CycleConfig(
            from = today,
            days = days,
            anchor = anchor,
            slots = mySlots,
            modeId = modeId,
        )
        return applyCycleSnapshot(out, cfg)
    }

    /** 把一条任务从它之前的周期设置里摘掉（改成非周期类型时；从今天起，过去快照不动）。 */
    private fun detachCycleTask(d: AppData, taskId: String, today: String): AppData {
        var out = d
        for (m in cycleModesNow(d.cycleHistory, d.cycle)) {
            if (m.slots.none { it.taskId == taskId }) continue
            val slots = m.slots.filterNot { it.taskId == taskId }
            out = applyCycleSnapshot(out, cycleReissueFrom(m, today, slots))
        }
        return out
    }

    /** 一天图片收口：编号合法、本机有文件、去重、最多 20 张。 */
    private fun sanitizeTaskImages(raw: List<String>): List<String> {
        val out = ArrayList<String>(minOf(raw.size, MAX_TASK_IMAGES))
        for (id in raw) {
            if (out.size >= MAX_TASK_IMAGES) break
            if (!isValidImageId(id) || id in out) continue
            if (ImageStore.has(app, id)) out += id
        }
        return out
    }

    private fun queueUpload(current: List<String>, ids: List<String>): List<String> =
        ids.fold(current) { acc, id -> if (id in acc) acc else acc + id }

    /**
     * 编辑任务（**改了任务名称 = 按新任务算**）。
     *
     * - 名称没变：原地编辑，保留 id / createdAt / archived / endedAt，只改用户能改的那几个字段；
     * - 名称变了：旧任务连同它的打卡、积分、图片历史转为「已结束」（archived + endedAt，
     *   不再出现在今日页 / 补卡 / 扣漏分 / 伙伴视图里），另起一条新 id、新 createdAt 的任务重新开始。
     *   「跑步」改叫「晨跑」之后，两段记录分开统计，旧的那段不会跟着改名，也不会混进新任务。
     *
     * [images] 是**今天这组**图片（按天归属）：
     * - 不传表示「今天这组不动」；
     * - 传了（哪怕空列表）就按新列表替换今天这组，往天的组原样保留；
     * - 被移掉的今天旧图删本机文件，并在待传 / 待删队列里排好。
     * 改名时同一份草稿按同一口径拆：原来就在的今天图片留在旧任务名下（历史留全，
     * 草稿里删掉的照常删），这次新加进草稿的图归新任务的今天，两边不共用编号。
     */
    fun updateTask(
        id: String,
        title: String,
        kind: TaskKind,
        color: String,
        weekdays: List<Int> = emptyList(),
        deadline: String? = null,
        dueDate: String? = null,
        images: List<String>? = null,
        cycle: CycleTaskSetting? = null,
    ) {
        val trimmed = title.trim()
        if (trimmed.isEmpty()) return
        val target = data.tasks.firstOrNull { it.id == id } ?: return
        val today = todayStr()
        val oldToday = dayImagesOn(target.dayImages, today)
        val cleanToday = images?.let { sanitizeTaskImages(it) } ?: oldToday
        val removed = oldToday.filterNot { it in cleanToday }
        val added = cleanToday.filterNot { it in oldToday }
        val nextDayImages = if (images == null) target.dayImages else setDayImages(target.dayImages, today, cleanToday)
        var pending = data.pendingImages
        var deletes = data.pendingImageDeletes
        for (img in removed) {
            if (img in pending) {
                // 还没传上去过：直接从待传里去掉就行，不用再让服务器删
                pending = pending.filterNot { it == img }
            } else if (isValidImageId(img) && img !in deletes) {
                deletes = deletes + img
            }
            ImageStore.delete(app, img)
        }
        val cleanWeekdays = if (kind == TaskKind.DAILY) weekdays.distinct().sorted() else emptyList()
        val cleanDeadline = if (kind == TaskKind.DAILY) deadline?.ifBlank { null } else null
        val cleanDue = if (kind == TaskKind.TODO) dueDate?.ifBlank { today } ?: today else null

        if (trimmed == target.title) {
            val tasks = data.tasks.map { t ->
                if (t.id != id) {
                    t
                } else {
                    t.copy(
                        kind = kind,
                        color = color,
                        weekdays = cleanWeekdays,
                        deadline = cleanDeadline,
                        dueDate = cleanDue,
                        dayImages = nextDayImages,
                    )
                }
            }
            pending = queueUpload(pending, added)
            var out = data.copy(
                tasks = tasks,
                pendingImages = pending,
                pendingImageDeletes = deletes,
            )
            out = when {
                kind == TaskKind.CYCLE && cycle != null -> applyCycleSetting(out, id, cycle, today)
                kind == TaskKind.CYCLE && target.kind != TaskKind.CYCLE -> applyCycleSetting(out, id, CycleTaskSetting(), today)
                kind != TaskKind.CYCLE && target.kind == TaskKind.CYCLE -> detachCycleTask(out, id, today)
                else -> out
            }
            commit(out)
            return
        }

        // 改了名称：旧任务到此结束（打卡 / 扣分 / 图片原样保留），新任务从头开始
        val now = isoNow()
        val keptForOld = oldToday.filterNot { it in removed }
        val oldDayImages = if (images == null) target.dayImages else setDayImages(target.dayImages, today, keptForOld)
        val addedForNew = if (images == null) emptyList() else added
        val newTask = Task(
            id = newId(),
            title = trimmed,
            kind = kind,
            color = color,
            weekdays = cleanWeekdays,
            deadline = cleanDeadline,
            dueDate = cleanDue,
            archived = false,
            endedAt = null,
            createdAt = now,
            dayImages = if (addedForNew.isEmpty()) emptyMap() else mapOf(today to addedForNew),
        )
        val tasks = data.tasks.map { t ->
            if (t.id != id) t else t.copy(archived = true, endedAt = now, dayImages = oldDayImages)
        } + newTask
        pending = queueUpload(pending, addedForNew)
        var out = data.copy(
            tasks = tasks,
            pendingImages = pending,
            pendingImageDeletes = deletes,
        )
        // 周期任务改名 = 另起一条新任务：新任务从今天开始用草稿里的周期设置（自己独立的）；
        // 旧任务的历史排班和过去日期仍留在旧快照里不跟着改名。
        if (kind == TaskKind.CYCLE) {
            val carry = cycle ?: cycleSnapshotForTask(data.cycleHistory, data.cycle, id, today)?.let { c ->
                val nd = c.days.coerceIn(CYCLE_MIN_DAYS, CYCLE_MAX_DAYS)
                CycleTaskSetting(
                    days = nd,
                    anchor = cycleDayAt(c, today).let { if (it in 1..nd) it else c.anchor.coerceIn(1, nd) },
                    slots = c.slots.filter { it.taskId == id },
                )
            } ?: CycleTaskSetting()
            out = applyCycleSetting(out, newTask.id, carry, today)
        } else if (target.kind == TaskKind.CYCLE) {
            out = detachCycleTask(out, id, today)
        }
        commit(out)
    }

    /**
     * 删除任务。
     *
     * 任务标记为已结束（archived + endedAt），不再出现在今日页 / 补卡 / 扣漏分 / 伙伴视图里；
     * 但它的打卡记录、扣分与积分、所有天的图片**全部保留**，在「统计 → 我的每个任务」、
     * 「我的 → 数据 → 本地任务」和积分明细里还能看到。
     * 真正要把这些历史清掉，只有「清空所有数据」和「注销账号」。
     */
    fun deleteTask(id: String) {
        val d = data
        val target = d.tasks.firstOrNull { it.id == id } ?: return
        if (target.archived) return
        val now = isoNow()
        commit(
            d.copy(
                tasks = d.tasks.map {
                    if (it.id == id) it.copy(archived = true, endedAt = now) else it
                },
            ),
        )
    }

    /**
     * 彻底删掉一个任务连同它的全部记录（「我的 → 数据 → 本地任务」里的「删除全部记录」）。
     *
     * 删掉：任务本身、它所有的打卡记录（记入 `deletedCheckIns` 墓碑，同步时服务器也会一起删）、
     * 由这些打卡带来的积分、它的漏做扣分记录、以及所有天的图片（本机文件删掉；
     * 传过的排队让服务器删，没传过的从待传队列去掉）。不能恢复。
     */
    fun deleteTaskCompletely(id: String) {
        val d = data
        val target = d.tasks.firstOrNull { it.id == id } ?: return
        val removedChecks = d.checkIns.filter { it.taskId == id }
        val imageIds = target.dayImages.values.flatten().distinct()
        var pending = d.pendingImages
        var deletes = d.pendingImageDeletes
        for (imgId in imageIds) {
            if (imgId in pending) {
                pending = pending.filterNot { it == imgId }
            } else if (isValidImageId(imgId) && imgId !in deletes) {
                deletes = deletes + imgId
            }
            ImageStore.delete(app, imgId)
        }
        if (imageIds.isNotEmpty()) imageVersion += 1
        commit(
            d.copy(
                tasks = d.tasks.filterNot { it.id == id },
                checkIns = d.checkIns.filterNot { it.taskId == id },
                deletedCheckIns = withTombstones(d.deletedCheckIns, removedChecks.map { it.id }),
                misses = d.misses.filterNot { it.taskId == id },
                pendingImages = pending,
                pendingImageDeletes = deletes,
            ),
        )
    }

    /**
     * 在任务面板里新加了一张图（还没保存任务）：文件已经导入到本机，先不进待传队列；
     * 等用户点保存才由 addTask / updateTask 登记。面板取消时界面调 [discardDraftImages] 删掉。
     */
    fun discardDraftImages(ids: List<String>) {
        ids.forEach { ImageStore.delete(app, it) }
        if (ids.isNotEmpty()) imageVersion += 1
    }

    /**
     * 历史明细里删某天的一张图：只动那天的图片，不影响打卡记录。
     * 本机文件删掉；传过的排队让服务器删，没传过的从待传队列去掉。往天 / 今天的图都能删。
     */
    fun removeDayImage(taskId: String, date: String, imageId: String) {
        val d = data
        val target = d.tasks.firstOrNull { it.id == taskId } ?: return
        if (dayImagesOn(target.dayImages, date).none { it == imageId }) return
        val next = removeTaskImage(target.dayImages, date, imageId)
        var pending = d.pendingImages
        var deletes = d.pendingImageDeletes
        if (imageId in pending) {
            pending = pending.filterNot { it == imageId }
        } else if (isValidImageId(imageId) && imageId !in deletes) {
            deletes = deletes + imageId
        }
        ImageStore.delete(app, imageId)
        imageVersion += 1
        commit(
            d.copy(
                tasks = d.tasks.map { if (it.id == taskId) it.copy(dayImages = next) else it },
                pendingImages = pending,
                pendingImageDeletes = deletes,
            ),
        )
    }

    // ------------------------------------------------------------ 身份与同步

    val hasIdentity: Boolean
        get() = currentId.isNotBlank() && data.profile?.id == currentId

    /**
     * 有没有填服务器地址。空 = 单机模式：什么都不连，界面显示「未配置服务器」。
     * 两条循环（sync / poll）在启动前都要看这一位，否则每 5 秒失败一次，白耗电还刷状态。
     */
    val hasServer: Boolean
        // 全限定调用：本类有一个同名属性，直接用简单名会和它撞（属性没有 invoke，编译器报的是
        // 「Boolean 不能被调用」而不是「你要找的函数在 data 包里」，很难看懂）
        get() = com.ruomu.well.data.hasServer(data.serverUrl)

    /** 实际生效的更新站点：用户填了什么就是什么；空串 = 未配置（不内置任何站点）。 */
    val updateBase: String
        get() = resolveUpdateBase(data.updateBase)

    /** 实际生效的反馈页地址：空串 = 未配置，界面不显示「问题反馈」入口。 */
    val feedbackPage: String
        get() = resolveFeedbackUrl(data.feedbackPage)

    val hasPassword: Boolean
        get() = data.profile?.password?.isNotBlank() == true

    /** 当前账号在账号列表里的那一条（登录页和「我的」显示用）。 */
    val currentSlot: AccountSlot?
        get() = accounts.firstOrNull { it.id == currentId }

    /**
     * 还没归属任何账号的本机记录（老版本升级上来、或者没登录时记的）。
     *
     * 有值时登录页要提醒一声：生成身份码会把这些归到新账号；
     * 登录别人的账号则会被清掉——不能让人以为「我记的东西自己消失了」。
     */
    val orphan: OrphanData?
        get() {
            if (data.profile?.id?.isNotBlank() == true) return null
            if (data.tasks.isEmpty() && data.checkIns.isEmpty()) return null
            return OrphanData(tasks = data.tasks.size, checkIns = data.checkIns.size)
        }

    /**
     * 身份到手 / 换账号 / 清空数据之后接上后台那一条：**sync 循环 + 一次轻拉**。
     *
     * 为什么不再在这里 `startPoll()`：3 秒轮询**只属于「消息」页和聊天页**，
     * 由界面按当前所在页面起停（`WellApp` 的 `pollActive` → [startPoll] / [stopPoll]）。
     * 登录成功时界面刚回到「今日」页，这里若起循环就会在今日页白刷整晚——正是这版要治的毛病。
     * 仍然要 `pollNow()` 一次：登录前没有身份时那次轮询空转返回了，这里补拉一次把消息带回来。
     */
    private fun resumeLoops() {
        startSync()
        pollNow()
    }

    /**
     * 进前台开始同步：先立刻推一次，之后**只在有信号时**推。
     *
     * 以前的写法是 `withTimeoutOrNull(5_000) { syncSignal.receive() }`：5 秒收不到信号就超时，
     * 于是每 5 秒无条件推一次——本机什么都没改也要把整份数据和指纹发一遍。
     * 现在没有信号就**一直等**（`receive()` 不带超时），信号只来自 [commit]（用户真改了东西）
     * 和进前台的那一次。
     *
     * 两次请求之间仍然至少隔 [SYNC_MIN_GAP_MS]：信号可能连着来（连点几个任务打勾），
     * 收到信号后先算「距上一次请求结束过了多久」，不够就补一段 delay 再推。
     *
     * 连续操作合并：`syncSignal` 是 `Channel.CONFLATED`，delay 期间来的多个信号本来就只留一个，
     * 所以不需要另写「攒批」的逻辑——第一个信号把循环叫醒，后面几个只是把桶里那一个盖掉。
     *
     * 只在 App 打开着时跑（退到后台由 [stopSync] 停掉），和网页版口径一致。
     */
    fun startSync() {
        if (syncJob?.isActive == true) return
        if (!hasIdentity) {
            syncState = SyncState.OFF
            return
        }
        if (!hasServer) {
            // 没填服务器地址 = 单机模式：不起循环。
            // 不然每 5 秒一次「还没填服务器地址」，既白耗电又把状态行刷成红的。
            syncState = SyncState.OFF
            return
        }
        syncJob = viewModelScope.launch {
            // 先把桶里可能残留的信号倒掉（P2-a）：[stopSync] 只 cancel、不 close 这个 channel，
            // 若 cancel 那一刻桶里正好留着一个（`Channel.CONFLATED` 里有值就会被 cancel 打断在
            // receive 上），重新 startSync 后除了首推还会立刻再取到它 → 又多推一次。
            // 丢掉**不会**丢改动：首推本身带的就是最新的 data。
            while (syncSignal.tryReceive().isSuccess) {
                // 倒空为止（CONFLATED 最多一个，循环只是让语义更明确）
            }
            // 进前台推一次（保留原行为）：用户刚打开 App 就要看到别人的新消息，不能等下一个信号。
            // 但要**先过一次节流**（P2-b）：App 上次停在「消息」页时，`WellApp` 的
            // `LaunchedEffect(tab)` 会先跑 syncNowIfStale()，同一帧里 startSync 再无条件推一次
            // 就是背靠背两次请求。lastSyncAtMs = 0（本次运行还没推过）时 syncDelayMs 返回 0，照常首推。
            val now = SystemClock.elapsedRealtime()
            if (syncDelayMs(lastSyncAtMs, now) == 0L) {
                // 先占住时间戳再推：推的过程中 syncNowIfStale 看到的就是这个值，不会插一次
                lastSyncAtMs = now
                runCatching { pushOnce() }
                lastSyncAtMs = SystemClock.elapsedRealtime()
            }
            while (isActive) {
                // **不带超时**：没有信号就一直等，这是我们这次改造的核心目的
                syncSignal.receive()
                // 距上一次请求**结束**的时间不够 5 秒就补足，够就立刻推（syncDelayMs 返回 0）
                val wait = syncDelayMs(lastSyncAtMs, SystemClock.elapsedRealtime())
                if (wait > 0L) delay(wait)
                runCatching { pushOnce() }
                lastSyncAtMs = SystemClock.elapsedRealtime()
            }
        }
    }

    /** 退到后台：先补送一次自己的最新状态，再停掉循环。 */
    fun stopSync() {
        syncJob?.cancel()
        syncJob = null
        // 没填服务器地址 = 单机模式：**一次请求都不发**。
        // 这里少一道守卫的后果和 [startSync] / [syncNow] 不一样——那两个只是「循环早退」，
        // 而这里是 `hasIdentity` 为真就无条件补推一次，于是老用户（以前登录过）退到后台
        // 照样发一次注定失败的请求，把 syncState 刷成 ERROR、syncMessage 写成「还没填地址」。
        // 界面上以前看不见（先判 !hasServer），现在消息页会显示 syncMessage，这行假错误就露出来了。
        // 取消 syncJob 放在守卫之前，是为了「不管有没有地址，回来时都不该还留着旧循环」。
        if (!hasServer) {
            syncState = SyncState.OFF
            syncMessage = ""
            return
        }
        // 注意：这一发在 viewModelScope 里，不受上面 cancel 影响——正是要它照常推完。
        if (hasIdentity) {
            viewModelScope.launch {
                runCatching { pushOnce() }
                lastSyncAtMs = SystemClock.elapsedRealtime()
            }
        } else {
            syncState = SyncState.OFF
        }
    }

    /**
     * 用户**主动**要同步：长按「已连接服务器」、保存服务器地址。
     *
     * **不受 [SYNC_MIN_GAP_MS] 节流限制**，立刻推：这两处都是「我刚改了这件事，现在就要它生效」，
     * 让用户等 5 秒才看到结果等于按钮失灵。节流只约束「系统自己发起的推送」。
     * 但推完仍然记下结束时刻，好让随后的信号驱动那一轮继续守住 5 秒间隔。
     */
    fun syncNow() {
        // 单机模式（没填服务器地址）**不联网**：这个入口被十几处「用户刚改了一条数据」
        // 调着，不拦的话每改一条都真发一次请求，回来把状态刷成「同步失败：还没填服务器地址」——
        // 用户明明是自己选的不连服务器，却天天看到一条红色失败，纯噪音。
        if (!hasServer) return
        viewModelScope.launch {
            runCatching { pushOnce() }
            lastSyncAtMs = SystemClock.elapsedRealtime()
        }
    }

    /**
     * 「进入消息页补一次完整 sync」用的入口：距上一次请求结束不足 [SYNC_MIN_GAP_MS] 就**跳过**。
     *
     * 为什么不用 [syncNow]：切 tab 会连点（消息 → 今日 → 消息），每次组合都会触发一次
     * `LaunchedEffect(tab)`，一秒内能按出五六次——那就等于自己把自己刷爆，而刚拉过的数据
     * 本来也不用再拉。这里先把窗口占住（立刻写时间戳），连点第二次就一定跳过了。
     */
    fun syncNowIfStale() {
        if (!hasIdentity) return
        // 单机模式：切到「消息」页也一样不联网，连节流窗口都不用占。
        if (!hasServer) return
        val now = SystemClock.elapsedRealtime()
        if (lastSyncAtMs > 0L && now - lastSyncAtMs < SYNC_MIN_GAP_MS) return
        // 先占窗口，防止两次调用都读到旧时间戳、各推一次
        lastSyncAtMs = now
        syncNow()
    }

    // ------------------------------------------------------------ 前台轻量拉取

    /**
     * 在「消息」页 / 聊天页开始轮询：先拉一次，之后每 3 秒一次（成 3 秒；
     * 原来 5 秒且前台所有页面常驻）。**只由界面在进入这两个页面时调**，离开就 [stopPoll]。
     *
     * 这是「朋友发消息能收到」的唯一通道（没有系统推送），只带聊天 / 通知 / 待处理申请 /
     * 我发出的申请，回包里没有伙伴视图（那是流量大头，只在 sync 里给）。
     *
     * 连续失败退避：连续失败 3 次后间隔拉到 [POLL_BACKOFF_MS]（20 秒），成功一次立刻回 3 秒。
     * 断网时每 3 秒一次重连没有意义，还费电——而用户重新联网后最多等 20 秒就能恢复。
     *
     * `hasIdentity` 为假（在登录页）时不起循环：那时没有通行证，拉也只会被服务器拒绝。
     */
    fun startPoll() {
        if (pollJob?.isActive == true) return
        if (!hasIdentity) return
        // 没填服务器地址 = 单机模式：不拉（同 startSync 的理由）
        if (!hasServer) return
        pollJob = viewModelScope.launch {
            var fails = 0
            while (isActive) {
                // 与上一次 poll（单次轻拉或上一轮循环）至少隔 POLL_MIN_GAP_MS：
                // 切到消息页时「完整同步 + 循环首拉」、打开应用时「首推 + 首拉」不会背靠背连发
                val wait = syncDelayMs(lastPollAtMs, SystemClock.elapsedRealtime(), POLL_MIN_GAP_MS)
                if (wait > 0L) delay(wait)
                val got = runCatching { pollOnce() }.getOrDefault(false)
                lastPollAtMs = SystemClock.elapsedRealtime()
                fails = if (got) 0 else fails + 1
                // 掉线判据单独算：不写进 pollOnce，那里有四条红线不许碰状态
                // 3 秒节奏下连续 3 轮 ≈ 9–15 秒翻红（不通时一轮要等满连接超时）
                pollOffline = nextPollOffline(fails = fails, got = got, unsupported = pollUnsupported)
                delay(if (fails >= POLL_BACKOFF_AFTER) POLL_BACKOFF_MS else POLL_INTERVAL_MS)
            }
        }
    }

    /**
     * 单次轻拉：打开应用、切到「今日 / 统计 / 我的」等非轮询页面时拉一次。
     *
     * 为什么单独一个入口而不复用 [startPoll]：那些页面不需要持续刷新，拉一次就停；
     * 用常驻循环就等于又回到「停在哪页都在刷」。失败不改任何状态（poll 静默红线不变）。
     * 时间戳先占住（同 [syncNowIfStale] 的手法），两次紧挨着的调用只会发出去一次。
     */
    fun pollNow() {
        if (!hasIdentity) return
        if (!hasServer) return
        val now = SystemClock.elapsedRealtime()
        if (lastPollAtMs > 0L && now - lastPollAtMs < POLL_MIN_GAP_MS) return
        lastPollAtMs = now
        viewModelScope.launch {
            runCatching { pollOnce() }
            lastPollAtMs = SystemClock.elapsedRealtime()
        }
    }

    /** 离开「消息」页 / 聊天页、或退到后台：停掉 poll。没有「补拉一次」的必要——没人看着界面了。 */
    fun stopPoll() {
        pollJob?.cancel()
        pollJob = null
    }

    /**
     * 拉一次并合并。返回 true = 这一轮拿到回包（不管有没有写盘）。
     *
     * **失败一律静默**（见 `Net.poll` 的 KDoc）：不改 [syncState]、不弹提示、
     * 不写 `kicked` / `authFailed`。老服务端没有这个接口，那只是「这一轮没新消息」。
     *
     * **没有新内容时完全不碰 [data]**：这一条是省资源的关键，不能退回「无脑 commit」。
     * 原因是 poll 成功时 `serverTime` 必然非空 → `pollSince` 必然前进 → `merged != data` 恒成立，
     * 于是每 5 秒都会 `data = merged` + 落盘一次：
     * 1. [data] 是 `mutableStateOf`，每 5 秒变一次 → 所有读 `data` 的 Composable 全量重组；
     * 2. 每 5 秒一次 SharedPreferences 全量 JSON 写入。
     * 改造前 sync 每 5 秒也是这样（继承来的老毛病），但 sync 已经不轮询了，
     * 这笔开销现在全压在 poll 上，等于把「省资源」这件事原样保留下来。
     *
     * 所以：只有「除 `pollSince` 之外真有变化」或者「游标落后超过 [POLL_SINCE_MAX_LAG_MS]」
     * 才写盘（判据在纯函数 [shouldAdvancePollSince] 里）。其余情况就是**什么都不做**，
     * 下一轮用同一个（更早的）`since` 去拉，服务端多扫一遍已经返回过的内容而已——
     * 个人服务器这个量级远比每 5 秒重组 + 写盘便宜。这不是漏写。
     */
    private suspend fun pollOnce(): Boolean {
        if (!hasIdentity) return false
        val sent = data
        if (sent.token.isBlank()) return false
        val reply = Net.poll(serverBase(sent.serverUrl), Wire.pollBody(sent))
        if (!reply.ok) {
            // 只记「对面认不认识这个接口」，不改任何同步信号
            pollUnsupported = reply.unsupported
            return false
        }
        pollUnsupported = false
        // 合并基于「此刻的 data」而不是发请求时那份：请求期间用户可能刚把某条聊天标成已读，
        // 拿旧快照去合并会把「已读」抹回未读（和 pushOnce 同一个道理）。
        val base = data
        val merged = mergePoll(base, reply)
        // 除 pollSince 之外有没有真变化。token 也算：通行证续期/变化要落盘，不能漏。
        val hasNews = merged.chats != base.chats ||
            merged.messages != base.messages ||
            merged.requests != base.requests ||
            merged.outgoing != base.outgoing ||
            merged.token != base.token
        val now = SystemClock.elapsedRealtime()
        val sinceLastAdvance = if (lastPollAdvanceAtMs > 0L) now - lastPollAdvanceAtMs else -1L
        if (shouldAdvancePollSince(hasNews, sinceLastAdvance)) {
            // quiet = true 是**硬要求**：poll 自己的写盘绝不能把同步循环叫醒，
            // 否则每 5 秒一次的 poll 会唤醒 sync 一次，流量直接回到改造前。
            commit(merged, quiet = true)
            lastPollAdvanceAtMs = now
        }
        return true
    }

    /**
     * 推一次。返回空串表示成功，否则是可以直接显示给人看的原因。
     * 不抛异常：网络层已经把各种失败翻成人话了。
     *
     * 增量：本地指纹和「服务器已收下的指纹」一样就只报指纹、不带数组；
     * 不一样（或 [forceFull]）就把三份数组整套带上。服务器指纹对不上会回 needFull，
     * 这时自动整套重传一次——这一轮从增量降级成全量，用户看不到任何提示。
     */
    private suspend fun pushOnce(forceFull: Boolean = false): String {
        val d0 = data
        val p0 = d0.profile ?: return ""
        if (p0.code.isBlank()) return ""
        // 图片队列：确认对面 >= 4 才传；老服务器上图片只留本机（等它升级后再传）
        if (hasServer && d0.token.isNotBlank() && d0.serverApiVersion >= 4 &&
            (d0.pendingImages.isNotEmpty() || d0.pendingImageDeletes.isNotEmpty())
        ) {
            runCatching { flushImageQueue() }
        }
        val d = data
        val p = d.profile ?: return ""
        if (p.code.isBlank()) return ""
        syncState = SyncState.SYNCING
        val sum = pointsSummary()
        val hashes = SyncHashes(
            tasks = SyncHash.ofTasks(d.tasks),
            checkIns = SyncHash.ofCheckIns(d.checkIns),
            points = SyncHash.ofMisses(d.misses),
        )
        /**
         * 撞过服务器配额上限的那一类先暂停上行。
         *
         * 那一类在服务器上一条也没存进去（本机条数超了上限），指纹永远对不上，
         * 于是每一轮都会把几 MB 的数组重传一次——5 万条打卡就是几 MB，每 5 秒一次，
         * 既不可能成功又把同步拖慢、手机还费流量。所以暂停：连指纹都不带
         * （服务器那边「什么都没带 = 没变化」，不会回 needFull），
         * 直到本机这一类条数降下来（用户删了任务、连带清掉旧记录）再整套补一次。
         */
        // 暂停上传的那几类（可能不止一类，见 QuotaPause 的说明）
        val pausedHits = decodeQuotaHits(d.quotaPaused)
        val suppressed = pausedHits.mapTo(HashSet()) { it.field }
        fun bodyOf(full: Boolean): String = Wire.syncBody(
            data = d,
            settle = effectiveSettle(),
            todayPoints = sum.today,
            totalPoints = sum.total,
            today = todayStr(),
            nowHm = nowHM(),
            tzMinutes = tzMinutes(),
            hashes = hashes,
            includeTasks = full || forceFull || hashes.tasks != d.ackedTasks,
            includeCheckIns = full || forceFull || hashes.checkIns != d.ackedCheckIns,
            includeMisses = full || forceFull || hashes.points != d.ackedPoints,
            suppressed = suppressed,
        )
        var r = Net.sync(serverBase(d.serverUrl), bodyOf(full = false))
        if (!r.ok && r.needFull && !forceFull) {
            // 服务器说指纹对不上：整套重传。还失败就按普通失败处理。
            r = Net.sync(serverBase(d.serverUrl), bodyOf(full = true))
        }
        if (r.ok) {
            // quiet = true：这次写入是同步自己的结果，不能再触发一次同步。
            // 合并基于「此刻的 data」而不是发请求时那份：请求期间用户可能已经打了卡。
            val payload = r.payload
            val merged = if (payload != null) {
                mergeSync(data, payload)
            } else {
                data.copy(
                    token = r.token.ifBlank { data.token },
                    serverSince = r.serverTime.ifBlank { data.serverSince },
                )
            }
            // 服务器已经收下这三个指纹；下次同样的数据就只报指纹。
            // 请求期间数据又变了也不会错：新指纹对不上，下一轮自然整套传。
            // 同时记下「服务器已经收下这个手机号和散列」：下一轮如果没变就不再带上行
            //
            // 但「已上传」只记在本机是有坑的：服务器那份被删掉 / 回滚到更早的备份时，
            // 本机还以为传过了，于是永远不再补 —— 等到换手机恢复，才听到「这个身份没设过密码」。
            // 所以每次同步都拿服务器的实际情况对一遍。
            val phoneNow = merged.profile?.phone.orEmpty()
            val pwNow = merged.profile?.password.orEmpty()
            val lostPhone = SyncHash.phoneLost(payload?.hasPhone, payload?.phoneHash.orEmpty(), phoneNow)
            val lostPw = payload?.hasPw == false && pwNow.isNotEmpty()
            val hits = payload?.quotas.orEmpty()
            /**
             * 配额：这一轮撞上限了吗？暂停状态要不要解除？
             *
             * - 这轮服务器说撞了 → 记下是哪一类、当时报了多少条，下一轮开始不上行；
             * - 正在暂停、这轮没撞 → 看本机条数是不是真的降了，降了就解除暂停，
             *   让下一轮把这一类整套补一次；还没降就继续暂停。
             *
             * 解除的两个条件缺一不可：**条数确实比上次报上去的少**（说明用户动过手），
             * 并且**已经降到上限以内**。只看「变少了」会在用户每删一条时都重传一次几 MB，
             * 而那次必然还是超限、必然再失败——白传。
             */
            // 判据全在纯函数里（`QuotaPause` / `nextQuotaPause`），单测能逐条覆盖
            val pause = nextQuotaPause(
                before = pausedHits,
                hits = hits,
                countOf = { field -> countOfField(merged, field) },
            )
            val next = merged.copy(
                // 清成空串 → 解除暂停后 hashes != ackedX 自然成立，整套重传一次，不用另加开关。
                // pendingUpload 包含「这一轮被抑制的」：解除暂停那一轮 pausedNext 已经是空串，
                // 但这一轮确实没传上去，照旧记成当前指纹的话下一轮就判定「没变化」、
                // 永远不再上传，那些记录会悄悄丢在服务器之外（发现并修掉）。
                ackedTasks = if (FIELD_TASKS in pause.pendingUpload) "" else hashes.tasks,
                ackedCheckIns = if (FIELD_CHECK_INS in pause.pendingUpload) "" else hashes.checkIns,
                ackedPoints = if (FIELD_POINTS in pause.pendingUpload) "" else hashes.points,
                // 清成空串 = 下一轮 me() 会把这个字段重新带上去
                sentPhone = if (lostPhone) "" else phoneNow,
                sentPw = if (lostPw) "" else pwNow,
                // 身份码：同样记下"服务器已经收下这一份"，之后就只在变化时上行
                sentCode = merged.profile?.code.orEmpty(),
                // 接口版本：只有 >= 2 的服务端才敢省略身份码
                serverApiVersion = payload?.apiVersion ?: d.serverApiVersion,
                quotaPaused = encodeQuotaHits(pause.paused),
            )
            // 每次 5 秒都写一次盘没有意义：内容一样就不 commit，省 IO 也省重组
            if (next != data) commit(next, quiet = true)
            syncState = SyncState.OK
            syncMessage = ""
            // sync 成功本身就是「服务器活着」最硬的证据：
            // 长按重连、进消息页补 sync 只要成功，就不用等下一轮 poll 才把红灯熄掉。
            pollOffline = false
            // 撞上限不是「同步失败」，单独一条提示（见 quotaNotice 的说明）
            quotaNotice = quotaMessage(pause.paused)
            // 第一次同步才拿到对面版本：确认 >= 4 且有图要传 / 要删，立刻处理，不等下一次同步
            val apiNow = payload?.apiVersion ?: data.serverApiVersion
            if (apiNow >= 4 && (data.pendingImages.isNotEmpty() || data.pendingImageDeletes.isNotEmpty())) {
                runCatching { flushImageQueue() }
            }
            return ""
        }
        if (r.authFailed) {
            commit(data.copy(token = ""), quiet = true)
            // 同一账号在另一台手机登录：服务器只留最新那张通行证，这台的就作废了。
            // 停掉同步并让界面弹一层提示，别让它每隔 5 秒报一次「登录已失效」。
            if (r.kicked) {
                syncJob?.cancel()
                syncJob = null
                syncState = SyncState.OFF
                kicked = true
                // 顺手把这个账号标成「要重新登录」：就算用户直接杀进程，
                // 下次在登录页点它也不会傻乎乎地带旧通行证再撞一次。
                WellStore.markNeedLogin(app, currentId)
                accounts = accountsSorted(WellStore.accounts(app))
            }
        }
        syncState = SyncState.ERROR
        syncMessage = r.error
        // 身份码只在变化时才上行，于是多了一个坑：
        // 服务器那边如果把这个身份弄没了（重装 / 回滚 data.json），它会当成新账号、
        // 要求必须有身份码，而本机以为"早就传过了"就不再带 —— 同步会一直卡在这句话上。
        // 判据在 [shouldResendCode] 里（只认「格式不对 / 缺少编号」两句话）：
        // 命中就把「已上传」清成空串，下一轮重带一次，自愈，不需要用户做什么。
        if (shouldResendCode(r.error)) commit(data.copy(sentCode = ""), quiet = true)
        return r.error
    }

    // ---- 登录 / 恢复 ----

    /** 身份码 + 密码恢复。返回空串表示成功。 */
    suspend fun loginWithCode(rawCode: String, password: String): String {
        val code = Identity.normalizeCode(rawCode)
        if (!Identity.isValidCode(code)) return "身份码是 8 位字母或数字"
        if (password.length < 6) return "密码至少 6 位"
        return restore(code = code, phone = "", password = password)
    }

    /** 手机号 + 密码恢复。返回空串表示成功。 */
    suspend fun loginWithPhone(rawPhone: String, password: String): String {
        val phone = rawPhone.trim()
        if (!Identity.isValidPhone(phone)) return "手机号格式不对（11 位）"
        if (password.length < 6) return "密码至少 6 位"
        return restore(code = "", phone = phone, password = password)
    }

    private suspend fun restore(code: String, phone: String, password: String): String {
        // 先把 busy 举起来再算散列：10 万轮 PBKDF2 要几百毫秒到几秒，
        // 这段时间按钮还没变灰的话，连点两下就会发两次登录、两张通行证互相作废。
        if (busy) return "正在处理，等一下"
        busy = true
        try {
            // 本地也存一份同样格式的散列：以后再在这台手机上用身份码进来，不用连服务器也能核对
            // 10 万轮 PBKDF2 是实打实的几百毫秒到几秒：suspend 不等于切线程，
            // 从界面按钮发起时协程还在主线程上，直接算会卡住界面（严重的会被系统判成无响应）。
            val hash = withContext(Dispatchers.Default) { Identity.hashPassword(password) }
            val r = Net.login(serverBase(data.serverUrl), Wire.loginBody(code, phone, password, hash))
            if (!r.ok) return r.error
            val remote = r.remote ?: return "服务器没带回数据"

            // 先停掉当前账号的同步和计时：接下来要换「这台手机是谁」，
            // 不停的话旧账号的循环可能把旧数据推到新账号头上去。
            syncJob?.cancel()
            syncJob = null
            stopPomoForSwitch()

            // 本机已经有这个账号 → 和它自己那份合并（离线期间记的东西不能丢）；
            // 本机没有 → 直接用服务器那份，**不碰**这台手机上别的账号。
            val existing = WellStore.loadAccount(app, remote.id)
            val base = existing ?: AppData(
                profile = Profile("我", DEFAULT_SETTLE, false),
                pointsSince = todayStr(),
                serverUrl = data.serverUrl,
            )
            val merged = mergeRemote(base, remote)
            val next = merged.copy(
                profile = merged.profile?.copy(password = hash),
                token = r.token.ifBlank { merged.token },
                // 登录也要记下接口版本：换手机 / 重装后第一轮同步就得决定「敢不敢省略身份码」，
                // 等同步回来再记会让那一轮先被老服务端拒一次
                serverApiVersion = r.apiVersion,
            )
            data = next
            currentId = next.profile?.id.orEmpty()
            // addAccount 会写这份数据、把它设为当前、并刷新账号索引
            WellStore.addAccount(app, next)
            accounts = accountsSorted(WellStore.accounts(app))
            kicked = false
            // 恢复完立刻同步一次：把本机多出来的记录也送上去，两端对齐；
            // 并且把登录前空转的那两条循环（sync / poll）接上。
            //
            // 这两步必须放进 viewModelScope，**不能**直接挂在调用方的协程上。
            // 上面刚把 data / currentId 换成了这个身份，登录页立刻离开组合，而登录按钮用的
            // rememberCoroutineScope 会随之销毁——直接 await pushOnce() 会被当成
            // 「协程作用域已离开组合」在请求半路取消：服务器已经收到这一轮，本机却停在
            // 「正在同步…」、拿不到回包里的对照快照，后面的 resumeLoops() 也永远轮不到，
            // 登录后整条同步循环就此不转（新打的卡传不上去）。
            viewModelScope.launch {
                runCatching { pushOnce() }
                lastSyncAtMs = SystemClock.elapsedRealtime()
                resumeLoops()
            }
            return ""
        } finally {
            busy = false
        }
    }

    /**
     * 第一次用：生成身份码并登记。返回空串表示成功。
     *
     * **先让服务器确认，再写本机**。
     *
     * 以前是「先写本机 → 再靠第一次 sync 建号 → 失败就摘掉本机这份」。问题出在中间那段：
     * sync 超时时服务器可能已经把号建好了，客户端却按「没建成」把本机账号摘掉——
     * 服务器上留一个孤儿身份，要密码才能注销，而本机已经没有这个人了。
     *
     * 现在分三路：
     * - **没填服务器地址**（单机）→ 本机就是全部，直接落地。以前这里也会去 pushOnce，
     *   被 Net 那句「还没填服务器地址」打回来，于是「不填就一直单机用」配了个建不了号的按钮；
     * - **服务器认识 register**→ 拿到通行证才写本机，失败什么都不留；
     * - **老服务器**（404 没有这个接口）→ 退回老路径，那条路上的毛病在老服务端上无法消除。
     */
    suspend fun createIdentity(nickname: String, phone: String, password: String): String {
        if (hasIdentity) return "这台手机上已经有账号了，要换用「切换账号」"
        val name = nickname.trim().ifBlank { "我" }
        val tel = phone.trim()
        if (tel.isNotEmpty() && !Identity.isValidPhone(tel)) return "手机号格式不对（11 位）"
        if (password.length < 6) return "密码至少 6 位"
        // 同理：先把 busy 举起来再算散列，否则连点两下会在同一台手机上建出两个身份
        if (busy) return "正在处理，等一下"
        busy = true
        try {
            // 10 万轮 PBKDF2 是实打实的几百毫秒到几秒：suspend 不等于切线程，
            // 从界面按钮发起时协程还在主线程上，直接算会卡住界面（严重的会被系统判成无响应）。
            val hash = withContext(Dispatchers.Default) { Identity.hashPassword(password) }
            // 8 位身份码有 32^8 种，撞车极少；真撞上了换一个再登记，最多试 5 次
            repeat(5) {
                // 从盘上取一份「登录页期间记的东西」（可能没有），归到这个新账号名下
                val seed = WellStore.load(app) ?: data
                val next = seed.copy(
                    profile = (seed.profile ?: Profile()).copy(
                        id = newId(),
                        code = Identity.generateCode(),
                        nickname = name,
                        phone = tel,
                        password = hash,
                    ),
                    pointsSince = seed.pointsSince.ifBlank { todayStr() },
                )
                // 单机：没有服务器可登记，本机这份就是全部
                if (!hasServer(next.serverUrl)) {
                    data = next
                    currentId = next.profile?.id.orEmpty()
                    WellStore.addAccount(app, next)
                    accounts = accountsSorted(WellStore.accounts(app))
                    resumeLoops()
                    return ""
                }
                val reg = Net.register(
                    serverBase(next.serverUrl),
                    Wire.registerBody(next, password, effectiveSettle(), todayStr(), tzMinutes()),
                )
                if (reg.ok) {
                    // 服务器已经建好并且写进磁盘了，这时写本机才是安全的
                    val registered = next.copy(
                        token = reg.token,
                        serverApiVersion = if (reg.apiVersion > 0) reg.apiVersion else next.serverApiVersion,
                    )
                    data = registered
                    currentId = registered.profile?.id.orEmpty()
                    WellStore.addAccount(app, registered)
                    accounts = accountsSorted(WellStore.accounts(app))
                    // 登录页期间记下的任务 / 打卡这时补传上去；失败不影响账号成立，
                    // 下一轮同步会再传（这时账号在两边都已经存在，不再是孤儿）。
                    // 和 restore 一样交给 viewModelScope：data / 身份一落地，生成页就离开组合，
                    // 调用方的 rememberCoroutineScope 会被销毁，挂在上面的 pushOnce /
                    // resumeLoops 会被半路取消。
                    viewModelScope.launch {
                        runCatching { pushOnce() }
                        lastSyncAtMs = SystemClock.elapsedRealtime()
                        resumeLoops()
                    }
                    return ""
                }
                if (!reg.unsupported) return reg.error
                // 老服务器：只认 sync 建号。写本机 → 推一次 → 失败摘掉（老路径原样）
                data = next
                currentId = next.profile?.id.orEmpty()
                WellStore.addAccount(app, next)
                accounts = accountsSorted(WellStore.accounts(app))
                val err = pushOnce()
                if (err.isEmpty()) {
                    resumeLoops()
                    return ""
                }
                // 没成：把这个半成品账号从本机摘掉，别在账号列表里留一条登不进去的。
                // 注意用 dropHalfAccount 而不是 removeAccount：后者会把镜像清成空白，
                // 连登录页期间记下的任务/打卡一起抹掉。
                WellStore.dropHalfAccount(app, next.profile?.id.orEmpty(), seed)
                accounts = accountsSorted(WellStore.accounts(app))
                data = seed
                currentId = ""
                if (!err.contains("身份码")) return err
            }
            return "生成身份码时连续撞车，过一会儿再试"
        } finally {
            busy = false
        }
    }

    /** 设置 / 修改身份码密码。返回空串表示成功。 */
    suspend fun setPassword(password: String): String {
        if (password.length < 6) return "密码至少 6 位"
        val p = data.profile ?: return "还没有身份"
        if (p.code.isBlank()) return "还没有身份"
        // 这个函数以前全程不置 busy，可界面上又拿 !vm.busy 当开关：
        // 结果按钮永远不会因为这件事变灰，连点两次就是两轮 PBKDF2 + 两次推送。
        if (busy) return "正在处理，等一下"
        busy = true
        try {
            // 10 万轮 PBKDF2 是实打实的几百毫秒到几秒：suspend 不等于切线程，
            // 从界面按钮发起时协程还在主线程上，直接算会卡住界面（严重的会被系统判成无响应）。
            val hash = withContext(Dispatchers.Default) { Identity.hashPassword(password) }
            commit(data.copy(profile = p.copy(password = hash)), quiet = true)
            // 单机模式（没填服务器地址）：本机记下就算成功，不联网、不提示填服务器
            if (!hasServer) return ""
            return pushOnce()
        } finally {
            busy = false
        }
    }

    /** 绑定 / 换绑 / 解绑手机号（传空串就是解绑）。返回空串表示成功。 */
    suspend fun setPhone(phone: String): String {
        val tel = phone.trim()
        if (tel.isNotEmpty() && !Identity.isValidPhone(tel)) return "手机号格式不对（11 位）"
        val p = data.profile ?: return "还没有身份"
        if (p.code.isBlank()) return "还没有身份"
        if (busy) return "正在处理，等一下"
        busy = true
        try {
            commit(data.copy(profile = p.copy(phone = tel)), quiet = true)
            if (!hasServer) return ""
            return pushOnce()
        } finally {
            busy = false
        }
    }

    /**
     * 回到登录页（不再「是」这台手机上的当前账号）。
     *
     * 数据**不删**：这个账号的那一份留在 `acct_<id>` 里，账号列表上还点得回来。
     * 这就是「多账号、各记各的」——换账号不是清数据，是换一个账本。
     *
     * 退出前自动补传一次**允许上传的数据**（见 [afterFinalUpload]）。
     * 不然用户刚记完就点退出、距上一次同步没到 5 秒节流窗口的那点改动，
     * 本机虽然在但服务器没有，下次换手机恢复就会少一截。
     */
    fun logout() {
        if (currentId.isBlank()) {
            kicked = false
            return
        }
        afterFinalUpload {
            clearCurrentAccount()
            kicked = false
        }
    }

    /**
     * 退出前最后一次补传：只传「允许上传」的那一份——
     * 有身份、有服务器地址、有通行证（被顶下线后 token 已清空就不传了）；
     * 内容就是 sync 正常发的那份：任务 / 打卡 / 扣分 / 身份资料 / 分享许可；
     * 随手记、番茄钟这些本来就只存本机的数据不在 `syncBody` 里，自然不会出去。
     * 最多等 [FINAL_UPLOAD_TIMEOUT_MS]，失败或超时都照常继续——退出不能因为没网卡住人。
     */
    private fun afterFinalUpload(proceed: () -> Unit) {
        if (!hasServer || !hasIdentity || data.token.isBlank()) {
            proceed()
            return
        }
        syncJob?.cancel()
        syncJob = null
        viewModelScope.launch {
            runCatching {
                withTimeoutOrNull(FINAL_UPLOAD_TIMEOUT_MS) { pushOnce() }
            }
            proceed()
        }
    }

    /** 真正清掉「现在是谁」这一格（[logout] / [forgetAccount] 共用；不再触发任何网络）。 */
    private fun clearCurrentAccount() {
        if (currentId.isNotBlank()) {
            syncJob?.cancel()
            syncJob = null
            syncState = SyncState.OFF
            syncMessage = ""
            stopPomoForSwitch()
            WellStore.clearCurrent(app, data.serverUrl)
            currentId = ""
            data = AppData(
                profile = Profile("我", DEFAULT_SETTLE, false),
                pointsSince = todayStr(),
                serverUrl = data.serverUrl,
            )
            accounts = accountsSorted(WellStore.accounts(app))
        }
    }

    /** 切到本机另一个账号（不联网、不清数据；那个账号要是不在服务器上了，同步时会报出来）。 */
    suspend fun switchAccount(id: String): Boolean {
        if (id == currentId) return true
        switchError = ""
        // 被别的手机顶下去的账号：本机通行证已经作废，进去也同步不上，
        // 只会又弹一次「在另一台手机上登录了」。让登录页带它去密码登录。
        if (accounts.firstOrNull { it.id == id }?.needLogin == true) return false
        val outcome = WellStore.loadAccountOutcome(app, id)
        if (outcome is LoadOutcome.Broken) {
            // 这个账号在本机那份读不出来：留档，并给一句能读懂的下一步。
            // 以前这里是 `?: return false`，界面上点了没反应。
            // 留档在 IO 线程，副本键带账号编号，不跟镜像那份混在一起。
            val key = WellStore.quarantineBroken(app, outcome.raw, WellStore.accountStorageKey(id))
            switchError = if (key.isBlank()) {
                "这个账号在本机的数据读不出来。可以用身份码 + 密码从服务器恢复。"
            } else {
                "这个账号在本机的数据读不出来（原始内容已另存为 $key，没有删掉）。可以点「添加账号」，用身份码 + 密码从服务器恢复。"
            }
            return false
        }
        val stored = (outcome as? LoadOutcome.Ok)?.value ?: return false
        syncJob?.cancel()
        syncJob = null
        syncState = SyncState.OFF
        syncMessage = ""
        stopPomoForSwitch()
        val loaded = WellStore.switchAccount(app, id) ?: stored
        data = loaded
        currentId = id
        // 换人就把「上次停在哪」清掉：否则会带着上一个账号的聊天对象和草稿进来
        ui = UiState()
        accounts = accountsSorted(WellStore.accounts(app))
        kicked = false
        // 换了账号 = 换了通行证：两条循环都按新身份重起（sync 会自己换基线，poll 也一样）
        resumeLoops()
        return true
    }

    /** 从这台手机上移除一个账号（服务器上那份不动，以后还能用身份码登回来）。 */
    fun forgetAccount(id: String) {
        // 移除的是当前账号：和 logout 一样先补传一次再清。
        // 移除别的账号：那个账号没在前台，没有「刚改完还没传」的东西，直接摘掉。
        if (id == currentId) {
            afterFinalUpload {
                clearCurrentAccount()
                kicked = false
                WellStore.removeAccount(app, id)
                accounts = accountsSorted(WellStore.accounts(app))
            }
            return
        }
        WellStore.removeAccount(app, id)
        accounts = accountsSorted(WellStore.accounts(app))
    }

    /** 被顶下线后点「知道了」：回登录页，账号还留在列表上。 */
    fun acknowledgeKick() {
        kicked = false
        logout()
    }

    /** 换账号 / 退出 / 清空时统一收尾：番茄钟属于账号，不能跟着跑到下一个账号去。 */
    private fun stopPomoForSwitch() {
        pomoJob?.cancel()
        pomoJob = null
        PomodoroService.stop(getApplication())
        WellStore.clearPomo(getApplication())
        pomo = Pomo()
    }

    /**
     * 清空这个账号的数据：**本机和服务器一起清**，但账户信息和伙伴关系留着。
     *
     * 服务器先清：失败就整个中止并返回原因，避免只清了一半——
     * 手机上没了、服务器上还在，下次登录又全回来，比不清更让人糊涂。
     *
     * 保留：身份码、昵称、手机号、密码、头像、主题色、伙伴关系与许可、服务器地址。
     * 清掉：任务、打卡、扣分、积分、随手记、番茄钟记录、聊天、通知、申请。
     * 清完积分从今天重新算（pointsSince = 今天），旧账不再扣。
     */
    suspend fun clearAllData(): String = withContext(NonCancellable) {
        val p = data.profile
        if (p == null || p.id.isBlank()) return@withContext "还没有账号"
        syncJob?.cancel()
        syncJob = null
        syncState = SyncState.OFF
        syncMessage = ""

        var remoteErr = ""
        if (data.token.isNotBlank()) {
            busy = true
            try {
                val r = Net.clear(serverBase(data.serverUrl), Wire.clearBody(data))
                if (!r.ok) {
                    remoteErr = if (r.authFailed) "登录已失效，先重新登录再清空" else r.error
                }
            } finally {
                busy = false
            }
        }
        if (remoteErr.isNotEmpty()) {
            // 服务器没清成，本机也别动：两边保持一致，用户再试一次就行
            resumeLoops()
            return@withContext remoteErr
        }

        stopPomoForSwitch()
        val before = data
        val cleared = AppData(
            profile = data.profile,
            group = data.group,
            pointsSince = todayStr(),
            token = data.token,
            serverUrl = data.serverUrl,
            // 伙伴是「人和人的关系」，不算这个账号的内容，留着
            partners = data.partners,
            share = data.share,
            // 图片：任务图清掉；头像照留（和服务器 /api/clear 的口径一致）
            pendingImages = before.pendingImages.filter { it == before.profile?.avatarImage },
        )
        // 本机也删掉任务图文件；头像文件保留
        val removable = clearableImageIds(before)
        ImageStore.deleteIds(app, removable)
        if (removable.isNotEmpty()) imageVersion += 1
        data = cleared
        WellStore.save(app, cleared)
        // 隔离下来的坏数据副本里是整份个人信息的明文，清空就当它一起清掉
        WellStore.purgeCorrupt(app)
        accounts = accountsSorted(WellStore.accounts(app))
        resumeLoops()
        return@withContext ""
    }

    /**
     * 保存「服务器地址」。**空串合法** = 回到单机模式（App 只走无线，不再有默认地址）。
     *
     * 地址变了要重问一遍对面是谁（[serverApiVersion] / [quotaPaused] 都清掉），但**不清通行证**：
     * 换地址不等于被踢下线，同一个账号在另一台服务器上重新登记时，服务器那边的老通行证照样有效。
     * 清 token 会把人莫名踢回登录页，这个行为不能新引入。
     */
    fun setServerUrl(url: String): Boolean {
        val raw = url.trim()
        /**
         * 先校验**用户原样输入**，再走 [customServer] 的存量迁移。
         *
         * 顺序很重要：`customServer` 会把「等于存量兜底值」的输入吞成空串，于是用户手打一遍
         * `http://127.0.0.1:8787` 会被当成「清空地址」静默成功——面板一关、输入框还是空的，
         * 用户以为没保存上。先按真填的内容判一遍：本机地址或格式不对就明确拒绝，
         * 界面拿 [serverUrlErrorText] 告诉他该填什么。
         */
        if (raw.isNotBlank() && !isUsableServerUrl(raw)) return false
        val v = customServer(raw)
        /**
         * 换服务器 = 换了「对面是谁」，接口版本和配额都得重新问一遍（发现，报告没提）。
         *
         * 不重置的话有个真实的坑：本机记着上一台服务端报的 `apiVersion = 2`，用户把地址改到一台
         * 老服务端之后，客户端仍然省略身份码 —— 每轮都被判「身份码格式不对」，
         * 也就是那个「成功一次、失败一次」又回来了。配额上限同理：那是上一台机器的规矩。
         */
        commit(
            data.copy(
                serverUrl = v,
                serverApiVersion = 0,
                quotaPaused = "",
            ),
            quiet = true,
        )
        if (v.isBlank()) {
            // 清空 = 单机模式：两条循环都停掉（否则每 5 秒一次「还没填服务器地址」）。
            // 状态写成「未配置服务器」而不是「同步失败」——没配不是错，是用户的选择。
            syncJob?.cancel()
            syncJob = null
            pollJob?.cancel()
            pollJob = null
            syncState = SyncState.OFF
            syncMessage = "未配置服务器"
            return true
        }
        // 填了 / 换了地址：两条循环按新地址接上（没地址时它们启动即空转返回），并立刻推一次。
        // 先把时间戳占住，让 startSync 的首推看到「刚推过」而跳过——否则「保存」一次会连发两个请求。
        if (hasIdentity) {
            lastSyncAtMs = SystemClock.elapsedRealtime()
            syncNow()
            resumeLoops()
        }
        return true
    }

    /**
     * 保存更新站点地址（Well-1.0）。**空串合法** = 清除配置（检查更新不发请求，界面提示去填）。
     *
     * 非空必须是 `http://` 或 `https://` 开头，且能被 `URL()` 解析；否则返回 false，由界面提示。
     * **不强制 https**：用户可能把自己内网的镜像站填进来（浏览器打得开就该能用）。
     * 但要清楚代价——自动「下载并安装」那条链路仍然只认 https（见 `downloadUrlAllowed`），
     * 所以 http 站点只能查到「有新版本」，真装还得用户自己下载。**http 只适合内网**。
     */
    fun setUpdateBase(url: String): Boolean {
        val v = url.trim()
        if (v.isNotBlank() && !wellFormedSiteUrl(v)) return false
        commit(data.copy(updateBase = v), quiet = true)
        // 每次打开 App 都查一次、没有节流了，换站点后不必再清什么时间戳
        return true
    }

    /**
     * 保存问题反馈页地址（Well-1.0，选填）。**空串合法** = 清除配置、不显示问题反馈入口。
     *
     * 填的是完整网页地址（不是站点前缀）；非空同样要求 `http://` 或 `https://` 开头且能被解析。
     * 这一项只影响「我的 → 问题反馈」能不能点，与检查更新互不影响。
     */
    fun setFeedbackPage(url: String): Boolean {
        val v = url.trim()
        if (v.isNotBlank() && !wellFormedSiteUrl(v)) return false
        commit(data.copy(feedbackPage = v), quiet = true)
        return true
    }

    /** 地址是否成形：`http://` 或 `https://` 开头且能被 `URL()` 解析。 */
    private fun wellFormedSiteUrl(v: String): Boolean =
        (v.startsWith("http://", ignoreCase = true) || v.startsWith("https://", ignoreCase = true)) &&
            runCatching { java.net.URL(v) }.isSuccess

    /**
     * 注销账号：服务器上真的删掉这个身份，本机也删掉这一份，然后回登录页。
     *
     * 和「清空所有数据」不是一回事：清空只清活儿（任务 / 打卡 / 聊天），身份、密码、伙伴都还在；
     * 注销是连人和记录一起删掉，**不能恢复**。所以要多一道密码确认，服务器也要再核一遍。
     * 服务器删成功之后才动本机——反过来会留下「本机没了、服务器还在」的孤儿账号。
     *
     * 三种情况分开处理，判据见 [deleteScopeOf]：
     * - 有通行证 → 先求服务器删（它删成功才动本机）；
     * - **以前同步过、但现在没有通行证**（被别的手机顶下线会把 token 清成空串）→
     *   直接拒绝，让用户先重新登录。绝不能静默只删本机：那样用户会看到「注销成功」，
     *   而服务器上的任务、打卡、聊天、反馈原样留着，比明确失败更糟；
     * - 四个「已同步」标记全空、也没有通行证 → 纯单机账号，本机这份就是全部，直接删。
     *
     * 单机那一支**不在本地硬核对散列**：本机那份散列万一坏了，用户就永远删不掉自己的数据，
     * 而「随时能注销」是政策里写死的承诺。宁可少一道仪式，也要保证这个出口通畅。
     */
    suspend fun deleteAccount(password: String): String {
        if (password.length < 6) return "密码至少 6 位"
        val p = data.profile ?: return "还没有身份"
        if (p.code.isBlank()) return "还没有身份"
        busy = true
        try {
            when (deleteScopeOf(data)) {
                DeleteScope.ServerThenLocal -> {
                    // 核对密码的人是服务器（它手上才有那份散列的可信副本）
                    val r = Net.deleteAccount(serverBase(data.serverUrl), Wire.deleteAccountBody(data, password))
                    if (!r.ok) return if (r.authFailed) "登录已失效，先重新登录再注销" else r.error
                }
                DeleteScope.NeedLoginFirst ->
                    return "这个账号之前在服务器上同步过，这台手机现在没登录。" +
                        "先重新登录再注销，否则服务器上那份删不掉"
                // 纯单机：一个字节都没出去过，删本机就等于删干净
                DeleteScope.LocalOnly -> Unit
            }
            syncJob?.cancel()
            syncJob = null
            syncState = SyncState.OFF
            syncMessage = ""
            stopPomoForSwitch()
            // 不保留上一个账号的服务器地址：注销是「这个人走了」，下一个在这台手机上注册的
            // 可能是另一个人，不能让他一登录就把数据推到别人那台机器上
            WellStore.resetPrivacyAgreed(app)
            // 名下本机图片（头像 + 任务图 + 待在传的）一起删；服务器那边注销时已经删了
            val ownedImages = ownedImageIds(data)
            WellStore.removeAccount(app, p.id)
            ImageStore.deleteIds(app, ownedImages)
            if (ownedImages.isNotEmpty()) imageVersion += 1
            imageNotice = ""
            currentId = ""
            data = AppData(
                profile = Profile("我", DEFAULT_SETTLE, false),
                pointsSince = "",
            )
            accounts = accountsSorted(WellStore.accounts(app))
            return ""
        } finally {
            busy = false
        }
    }

    // ------------------------------------------------------------ 伙伴

    /** 底栏红点用的三格数字。 */
    val unread: Unread
        get() = unreadOf(data)

    fun unreadChatsOf(partnerId: String): Int = unreadChatsWith(data, partnerId)

    fun partnerById(id: String): Partner? = data.partners.firstOrNull { it.id == id }

    /** 今日完成率（排行里我那一行）。 */
    fun myRate(): Int = todayProgress().percent

    /** 排行用的连续天数：取所有每日任务里当前连续的最大值（和网页版一致）。 */
    fun myStreak(): Int = data.tasks
        .filter { (it.kind == TaskKind.DAILY || it.kind == TaskKind.CYCLE) && !it.archived }
        .maxOfOrNull { streakFor(it.id).current } ?: 0

    fun ranking(): List<RankRow> {
        val p = data.profile
        return todayRanking(
            meName = p?.nickname.orEmpty().ifBlank { "我" },
            meColor = p?.avatarColor.orEmpty().ifBlank { "#4f46e5" },
            mePercent = myRate(),
            meStreak = myStreak(),
            mePoints = pointsSummary().total,
            partners = data.partners,
            meAvatarImage = p?.avatarImage.orEmpty(),
        )
    }

    /** 我的排名 / 总人数，给统计页那张卡用。 */
    fun myRank(): Pair<Int, Int> {
        val rows = ranking()
        val i = rows.indexOfFirst { it.me }
        return (if (i >= 0) i + 1 else 1) to rows.size
    }

    /** 通知面板打开时调：收到的全部标为已读（自己发出的本来就不是未读）。 */
    fun markNoticesRead() {
        if (data.messages.none { !it.outgoing && !it.read }) return
        commit(
            data.copy(messages = data.messages.map { if (it.outgoing) it else it.copy(read = true) }),
            quiet = true,
        )
    }

    /** 进聊天室就调：这个人的未读清零。 */
    fun markChatRead(partnerId: String) {
        val ids = chatIdsToRead(data, partnerId)
        if (ids.isEmpty()) return
        commit(
            data.copy(chats = data.chats.map { if (it.id in ids) it.copy(read = true) else it }),
            quiet = true,
        )
    }

    /**
     * 申请加伙伴。[by] 是 `code` 或 `phone`。
     * 本地先查格式（不用等服务器转一圈），再交给服务器找人。
     */
    suspend fun addPartner(by: String, rawKey: String): ActResult {
        val key = if (by == "phone") rawKey.trim() else Identity.normalizeCode(rawKey)
        if (by == "phone" && !Identity.isValidPhone(key)) return ActResult(false, "手机号格式不对（11 位）")
        if (by == "code" && !Identity.isValidCode(key)) return ActResult(false, "身份码是 8 位字母或数字，检查一下")
        if (!hasIdentity) return ActResult(false, "先到「我的」生成身份码，才能加伙伴")
        busy = true
        try {
            val r = Net.requestPartner(serverBase(data.serverUrl), Wire.requestPartnerBody(data, by, key))
            if (!r.ok) {
                if (r.authFailed) commit(data.copy(token = ""), quiet = true)
                return ActResult(false, r.error.ifBlank { "没发出去，检查一下网络" })
            }
            val name = r.body?.optString("nickname", "").orEmpty().ifBlank { "对方" }
            val accepted = r.body?.optBoolean("accepted", false) == true
            pushOnce()
            return if (accepted) {
                ActResult(true, "$name 也向你发了申请，你们已经是伙伴了", accepted = true)
            } else {
                ActResult(true, "已向 $name 发送申请，等对方同意")
            }
        } finally {
            busy = false
        }
    }

    /** 同意 / 拒绝别人的申请。 */
    suspend fun respondRequest(requestId: String, accept: Boolean): ActResult {
        busy = true
        try {
            val r = Net.respondRequest(
                serverBase(data.serverUrl),
                Wire.respondRequestBody(data, requestId, accept),
            )
            if (!r.ok) {
                if (r.authFailed) commit(data.copy(token = ""), quiet = true)
                return ActResult(false, r.error.ifBlank { "没处理成功，检查一下网络" })
            }
            val name = r.body?.optString("nickname", "").orEmpty().ifBlank { "对方" }
            pushOnce()
            return if (accept) {
                ActResult(true, "已同意，你和 $name 现在是伙伴了", accepted = true)
            } else {
                ActResult(true, "已拒绝 $name 的申请")
            }
        } finally {
            busy = false
        }
    }

    suspend fun removePartner(partnerId: String): ActResult {
        val name = partnerById(partnerId)?.nickname ?: "对方"
        busy = true
        try {
            val r = Net.removePartner(serverBase(data.serverUrl), Wire.removePartnerBody(data, partnerId))
            if (!r.ok) {
                if (r.authFailed) commit(data.copy(token = ""), quiet = true)
                return ActResult(false, r.error.ifBlank { "没解除成功，检查一下网络" })
            }
            // 立刻把本地那份也摘掉，不等下一轮同步；服务器随后也不会再带这个人
            commit(
                data.copy(
                    partners = data.partners.filterNot { it.id == partnerId },
                    chats = data.chats.filterNot { it.partnerId == partnerId },
                    share = data.share.copy(partners = data.share.partners - partnerId),
                ),
                quiet = true,
            )
            pushOnce()
            return ActResult(true, "已和 $name 解除伙伴")
        } finally {
            busy = false
        }
    }

    /**
     * 发一句鼓励 / 夸奖。
     *
     * 冷却先在本机拦一次（依据是「我上一次发给他的时间」），服务端还会再拦一次；
     * 这样连点不会发出去两条，关掉重开冷却也还在。
     */
    suspend fun urgePartner(partner: Partner, seed: Int = System.currentTimeMillis().toInt()): ActResult {
        val left = urgeCooldownLeft(data, partner.id, System.currentTimeMillis())
        if (left > 0) return ActResult(false, "刚发过一句，过一会儿再说")
        val praise = partnerAllDone(partner)
        val line = pickLine(praise, seed)
        val clientId = newId()
        val text = if (praise) {
            "你夸了 ${partner.nickname}：$line"
        } else {
            "你给 ${partner.nickname} 打了个气：$line"
        }
        // 先放进本地：界面立刻能看到「已经发过去了」，失败再撤掉
        commit(
            data.copy(
                messages = data.messages + com.ruomu.well.data.AppMessage(
                    id = clientId,
                    kind = if (praise) "praise" else "urge",
                    fromId = partner.id,
                    fromName = "你",
                    text = text,
                    at = isoNow(),
                    read = true,
                    outgoing = true,
                ),
            ),
            quiet = true,
        )
        val r = Net.urge(
            serverBase(data.serverUrl),
            Wire.urgeBody(data, partner.id, praise, line, text, clientId),
        )
        if (!r.ok) {
            // 没发出去就撤掉，不在记录里留一个「已发出」的假象
            commit(data.copy(messages = data.messages.filterNot { it.id == clientId }), quiet = true)
            if (r.authFailed) commit(data.copy(token = ""), quiet = true)
            return ActResult(false, r.error.ifBlank { "没发出去，检查一下网络" })
        }
        return ActResult(true, if (praise) "已经夸过去了" else "已经发过去了")
    }

    /**
     * 发一条聊天。先上屏再发，失败从记录里撤掉（4.11）。
     * 返回空串表示成功；否则是能直接显示的原因。
     *
     * **整段用 NonCancellable 包住**：界面用的是 rememberCoroutineScope，用户点完发送
     * 立刻按返回离开聊天室，那个 scope 就被取消了。取消点如果落在网络请求上，
     * 下面的回滚分支不会执行——那条乐观插入的消息会永久留在本机、显示成"已发出"。
     */
    suspend fun sendChat(partnerId: String, rawText: String): String = withContext(NonCancellable) {
        val text = rawText.trim()
        if (text.isEmpty()) return@withContext "写点什么再发"
        if (text.codePointLen() > 200) return@withContext "一条最多 200 字"
        val clientId = newId()
        commit(
            data.copy(
                chats = data.chats + ChatMessage(
                    id = clientId,
                    partnerId = partnerId,
                    mine = true,
                    text = text,
                    at = isoNow(),
                    read = true,
                ),
            ),
            quiet = true,
        )
        val r = Net.chat(serverBase(data.serverUrl), Wire.chatBody(data, partnerId, text, clientId))
        if (r.ok) return@withContext ""
        commit(data.copy(chats = data.chats.filterNot { it.id == clientId }), quiet = true)
        if (r.authFailed) commit(data.copy(token = ""), quiet = true)
        return@withContext r.error.ifBlank { "没发出去，检查一下网络" }
    }

    // ---- 许可 ----

    /** 系统默认：对所有「没单独设置过」的伙伴生效。 */
    fun setShareGlobal(on: Boolean) {
        if (data.share.global == on) return
        commit(data.copy(share = data.share.copy(global = on)))
    }

    /** 给某个人单独开 / 关；[on] 传 null 表示删掉单独设置、回到跟随系统默认。 */
    fun setShareFor(partnerId: String, on: Boolean?) {
        val partners = if (on == null) {
            data.share.partners - partnerId
        } else {
            data.share.partners + (partnerId to on)
        }
        commit(data.copy(share = data.share.copy(partners = partners)))
    }

    fun shareFor(partnerId: String): Boolean = data.share.forPartner(partnerId)

    fun hasCustomShare(partnerId: String): Boolean = data.share.isCustom(partnerId)

    // ---- 积分配置 ----

    /** 判漏做从哪天起算：起算日和「扣分起算日」取更晚的那个。 */
    private fun deductionFrom(d: AppData): String {
        val a = d.pointsSince
        val b = d.deductSince
        return when {
            b.isBlank() -> a
            a.isBlank() -> b
            b > a -> b
            else -> a
        }
    }

    /**
     * 打开 / 关闭积分计算。
     *
     * 打开时选起算：[fromAll] = 从最早一条打卡那天算（历史全算进去），
     * 否则从今天算（旧账不进总分、也不补扣）。起算日存在 `pointsSince`，
     * 计分和明细都按它过滤，所以「从今天」不需要删任何历史记录。
     *
     * 关掉时同时把「给伙伴看积分」关掉：任务进度照常共享，积分不再下发。
     */
    fun setPointsEnabled(on: Boolean, fromAll: Boolean = false) {
        val d = data
        if (on) {
            val since = if (fromAll) {
                d.checkIns.minOfOrNull { it.date } ?: todayStr()
            } else {
                todayStr()
            }
            commit(
                d.copy(
                    pointsEnabled = true,
                    pointsSince = since,
                    // 扣分也从同一个起点算：选「从今天」就不该把昨天的漏做追着扣回来
                    deductSince = since,
                    share = d.share.copy(points = true),
                ),
            )
            // 选「计算所有」且允许扣分：立刻把历史漏做补成扣分记录，不然要等下一分钟
            if (fromAll && d.deductScore) settlePoints()
        } else {
            commit(d.copy(pointsEnabled = false, share = d.share.copy(points = false)))
        }
    }

    /** 补卡算不算分：只影响之后补的卡（历史记录保留当时的分值）。 */
    fun setMakeupScore(on: Boolean) {
        if (data.makeupScore == on) return
        commit(data.copy(makeupScore = on))
    }

    /** 漏做扣不扣分：关掉后不再生成新扣分；重新打开从当天起算，不追溯关着的那段。 */
    fun setDeductScore(on: Boolean) {
        val d = data
        if (d.deductScore == on) return
        commit(
            d.copy(
                deductScore = on,
                deductSince = if (on) todayStr() else d.deductSince,
            ),
        )
    }

    /**
     * 统计页「今日排名」显不显示。
     * 没设置过（-1）时跟随「让伙伴看我的任务和积分」；没伙伴时无论怎么设都不显示。
     */
    fun rankingVisible(): Boolean {
        val d = data
        if (d.partners.isEmpty()) return false
        return if (d.rankShow < 0) d.share.global else d.rankShow == 1
    }

    fun setRankShow(on: Boolean) {
        commit(data.copy(rankShow = if (on) 1 else 0), quiet = true)
    }

    // ------------------------------------------------------------ 外观

    /** 换主题色。只存本机（服务器身份资料里没有这个字段）。 */
    fun setThemeColor(hex: String) {
        val p = data.profile ?: Profile()
        val clean = normalizeHex(hex) ?: DEFAULT_THEME
        if (p.themeColor == clean) return
        commit(data.copy(profile = p.copy(themeColor = clean)), quiet = true)
    }

    /**
     * 换头像（底色 + 一个 emoji）。这两项会随同步上服务器，伙伴那边能看到。
     * 底色固定从候选里选，emoji 留空表示「用名字首字」。
     */
    fun setAvatar(color: String, emoji: String, photo: String = data.profile?.avatarImage.orEmpty()) {
        val p = data.profile ?: Profile()
        // 照片编号要合法且本机真有文件；空串 = 恢复默认（用底色 + 表情）
        val cleanPhoto = when {
            photo.isBlank() -> ""
            isValidImageId(photo) && ImageStore.has(app, photo) -> photo
            else -> p.avatarImage
        }
        if (color == p.avatarColor && emoji.take(8) == p.avatarEmoji && cleanPhoto == p.avatarImage) return
        var pending = data.pendingImages
        if (cleanPhoto != p.avatarImage) {
            val old = p.avatarImage
            if (old.isNotBlank()) {
                // 旧头像：没传过就从待传里去掉；传过的服务器在 upsertUser 里看到 avatarImage 变了会自己删
                pending = pending.filterNot { it == old }
                ImageStore.delete(app, old)
            }
            if (cleanPhoto.isNotEmpty() && cleanPhoto !in pending) pending = pending + cleanPhoto
        }
        commit(
            data.copy(
                profile = p.copy(avatarColor = color, avatarEmoji = emoji.take(8), avatarImage = cleanPhoto),
                pendingImages = pending,
            ),
        )
    }

    // ------------------------------------------------------------ 图片

    /** 正在下载的图片编号 + 最近失败的时刻（同一个编号 10 秒内不反复撞）。 */
    private val imageLoading = HashSet<String>()
    private val imageFailedAt = HashMap<String, Long>()

    /**
     * 界面发现某张图本机没有时调它（自己的图换手机恢复后、伙伴的头像 / 任务图）。
     * 从服务器取回来存到本机，成功后 [imageVersion] +1 让界面重新解码。
     * **失败静默**：伙伴没有开放 / 图片过期 / 网络不通都只是「这次看不到」，不弹错也不改同步状态。
     */
    fun requestImage(id: String) {
        if (!isValidImageId(id)) return
        if (ImageStore.has(app, id)) return
        if (!hasIdentity || !hasServer) return
        if (data.token.isBlank()) return
        val now = SystemClock.elapsedRealtime()
        val lastFail = imageFailedAt[id]
        if (lastFail != null && now - lastFail < 10_000L) return
        synchronized(imageLoading) {
            if (id in imageLoading) return
            imageLoading += id
        }
        viewModelScope.launch {
            try {
                val r = Net.imageGet(serverBase(data.serverUrl), Wire.imageGetBody(data, id))
                if (r.ok && r.base64.isNotBlank()) {
                    val bytes = runCatching { Base64.decode(r.base64, Base64.DEFAULT) }.getOrNull()
                    if (bytes != null && bytes.isNotEmpty() && ImageStore.save(app, id, bytes)) {
                        imageFailedAt.remove(id)
                        imageVersion += 1
                    } else {
                        imageFailedAt[id] = SystemClock.elapsedRealtime()
                    }
                } else {
                    imageFailedAt[id] = SystemClock.elapsedRealtime()
                }
            } catch (e: Exception) {
                imageFailedAt[id] = SystemClock.elapsedRealtime()
            } finally {
                synchronized(imageLoading) { imageLoading -= id }
            }
        }
    }

    /** 面板里直接选 / 拍了一张图：压缩保存到本机，返回新编号（失败返回 null）。 */
    suspend fun importImage(uri: android.net.Uri): String? {
        val id = ImageStore.importUri(app, uri)
        if (id != null) imageVersion += 1
        return id
    }

    suspend fun importCameraImage(file: java.io.File): String? {
        val id = ImageStore.importFile(app, file.path)
        if (id != null) imageVersion += 1
        return id
    }

    /** 把待传的图传给服务器、把待删的图让服务器删掉。只在对面 `apiVersion >= 4` 时调用。 */
    private suspend fun flushImageQueue() {
        val start = data
        if (!hasServer || start.token.isBlank()) return
        if (start.serverApiVersion < 4) return

        // 1) 先删（用户已经不要的图，不占服务器配额）
        val dels = start.pendingImageDeletes
        if (dels.isNotEmpty()) {
            var remaining = dels
            for (id in dels) {
                if (!isValidImageId(id)) {
                    remaining = remaining.filterNot { it == id }
                    continue
                }
                val cur = data
                val r = Net.imageDelete(serverBase(cur.serverUrl), Wire.imageDeleteBody(cur, id))
                if (r.ok || imageDeleteDrop(r.error)) {
                    remaining = remaining.filterNot { it == id }
                } else {
                    // 网络类失败（或登录失效）：后面的先不试了，下一轮再来
                    break
                }
            }
            if (remaining != data.pendingImageDeletes) {
                commit(data.copy(pendingImageDeletes = remaining), quiet = true)
            }
        }

        // 2) 再传（头像优先：当前头像排在最前面，伙伴那边能先看到）
        val pending0 = data.pendingImages
        if (pending0.isEmpty()) return
        val avatar = data.profile?.avatarImage.orEmpty()
        val ordered = if (avatar in pending0) listOf(avatar) + pending0.filterNot { it == avatar } else pending0
        var remainingUp = pending0
        for (id in ordered) {
            if (!isValidImageId(id)) {
                remainingUp = remainingUp.filterNot { it == id }
                continue
            }
            val cur = data
            val kind = when {
                cur.profile?.avatarImage == id -> "avatar"
                cur.tasks.any { t -> t.dayImages.values.any { id in it } } -> "task"
                else -> ""
            }
            if (kind.isEmpty()) {
                // 已经没人引用了（任务删了 / 头像换了）：本地文件删掉，不用传
                ImageStore.delete(app, id)
                remainingUp = remainingUp.filterNot { it == id }
                continue
            }
            val bytes = ImageStore.read(app, id)
            if (bytes == null || bytes.isEmpty()) {
                remainingUp = remainingUp.filterNot { it == id }
                continue
            }
            val b64 = Base64.encodeToString(bytes, Base64.NO_WRAP)
            val r = Net.imageUpload(serverBase(cur.serverUrl), Wire.imageUploadBody(cur, id, kind, b64))
            when {
                r.ok -> {
                    remainingUp = remainingUp.filterNot { it == id }
                    if (imageNotice.isNotBlank()) imageNotice = ""
                }
                imageUploadDrop(r.error) -> {
                    // 服务器明确不收（太大 / 不是 JPG / 编号被占）：留着也传不上去，去掉并告诉用户
                    remainingUp = remainingUp.filterNot { it == id }
                    imageNotice = r.error
                }
                imageQuotaFull(r.error) -> {
                    // 账号图片空间满了：图留在待传里，用户删掉一些以后下一轮再传
                    imageNotice = r.error
                    break
                }
                else -> {
                    if (r.authFailed) imageNotice = r.error
                    // 网络类失败：保持待传，下一轮再试
                    break
                }
            }
        }
        if (remainingUp != data.pendingImages) {
            commit(data.copy(pendingImages = remainingUp), quiet = true)
        }
    }

    // ------------------------------------------------------------ 随手记

    /** 记一条。空白不存；超过 2000 个字（码点，emoji 算一个）截断。返回是否真的记下了。 */
    fun addNote(text: String): Boolean {
        val t = text.trim()
        if (t.isEmpty()) return false
        val note = Note(id = newId(), text = t.takeCodePoints(2000), at = isoNow())
        // 随手记不传服务器，quiet = true 不触发同步
        commit(data.copy(notes = data.notes + note), quiet = true)
        return true
    }

    fun deleteNote(id: String) {
        if (data.notes.none { it.id == id }) return
        commit(data.copy(notes = data.notes.filterNot { it.id == id }), quiet = true)
    }

    // ------------------------------------------------------------ 反馈

    /**
     * 提交问题反馈。返回空串表示成功。
     * 服务器只认通行证（`/api/feedback` 走 auth），所以必须先有身份——
     * 这一点在界面文案里写清楚了，不是偷偷失败。
     *
     * **界面不再调它**：「我的 → 问题反馈」改成打开更新与反馈站点上的反馈页
     * （见 `UpdateCenter.openFeedback`），反馈不再经过用户自己的服务器。
     * 这里和服务器那条 `/api/feedback` 留着不删：老版本还在用它，
     * 而且哪天要回到「App 内提交」也不用重写一遍报文格式。
     */
    suspend fun sendFeedback(text: String): String {
        val t = text.trim()
        if (t.isEmpty()) return "写点什么再发"
        if (t.length > 500) return "最多 500 字"
        if (!hasIdentity) return "反馈要先有身份：到「我的」生成身份码或登录一下再来"
        // 通行证可能过期了：先推一次换一张，再发
        if (data.token.isBlank()) {
            val err = pushOnce()
            if (err.isNotEmpty()) return "连不上服务器：$err"
        }
        val r = Net.feedback(serverBase(data.serverUrl), Wire.feedbackBody(data, t, APP_VERSION))
        if (r.ok) return ""
        if (r.authFailed) {
            commit(data.copy(token = ""), quiet = true)
            return "登录已失效，去「我的」用身份码重新登录后再发"
        }
        return r.error.ifBlank { "没发出去，检查一下网络" }
    }

    // ------------------------------------------------------------ 番茄钟

    /** 开始 / 继续。 */
    fun startPomo() {
        if (pomo.running) return
        applyPomo(com.ruomu.well.domain.pomoStart(pomo, System.currentTimeMillis()))
    }

    fun pausePomo() {
        if (!pomo.running) return
        applyPomo(com.ruomu.well.domain.pomoPause(pomo, System.currentTimeMillis()))
    }

    fun resetPomo() = applyPomo(com.ruomu.well.domain.pomoReset(pomo))

    fun skipPomo() = applyPomo(com.ruomu.well.domain.pomoSkip(pomo))

    fun setPomoFocus(minutes: Int) =
        applyPomo(com.ruomu.well.domain.pomoSetFocus(pomo, minutes))

    fun setPomoBreak(minutes: Int) =
        applyPomo(com.ruomu.well.domain.pomoSetBreak(pomo, minutes))

    /** 写盘 + 上屏 + 起停前台服务，三件事永远一起做。 */
    private fun applyPomo(next: Pomo) {
        if (next == pomo) return
        WellStore.savePomo(getApplication(), next)
        pomo = next
        if (next.running) {
            PomodoroService.start(getApplication())
            watchPomo()
        } else {
            pomoJob?.cancel()
            pomoJob = null
            PomodoroService.stop(getApplication())
        }
    }

    /**
     * 每秒跟一次盘：前台服务在后台把「到点」推进了，这里要跟上；
     * 服务没起来（系统不让后台启动）时，这个循环自己也能补记完成，不会漏掉一个番茄。
     */
    private fun watchPomo() {
        if (pomoJob?.isActive == true) return
        pomoJob = viewModelScope.launch {
            while (isActive) {
                delay(1000)
                val (next, _) = PomodoroEngine.advance(getApplication())
                if (next != pomo) pomo = next
                if (!next.running) break
            }
        }
    }

    // ------------------------------------------------------------ 其他

    /**
     * 改昵称：只动 profile.nickname，其余身份字段原样保留。
     * 空串按「我」存；最多 12 个字（码点，与生成身份码时的上限一致）。
     * 用非 quiet 的 commit：会立刻触发一次同步，服务器以手机上的昵称为准。
     */
    fun setNickname(name: String) {
        val p = data.profile ?: return
        val clean = name.trim().takeCodePoints(12).ifBlank { "我" }
        if (p.nickname == clean) return
        commit(data.copy(profile = p.copy(nickname = clean)))
    }

    fun updateProfile(nickname: String, settleTime: String, useCustomSettle: Boolean) {
        // 只改这三项，身份、密码散列、手机号必须原样留着
        val p = data.profile ?: Profile()
        commit(
            data.copy(
                profile = p.copy(
                    nickname = nickname.ifBlank { "我" },
                    settleTime = settleTime.ifBlank { DEFAULT_SETTLE },
                    useCustomSettle = useCustomSettle,
                ),
            ),
        )
    }

    fun updateGroup(name: String, settleTime: String) {
        commit(
            data.copy(
                group = data.group.copy(
                    name = name.ifBlank { "我的小组" },
                    settleTime = settleTime.ifBlank { DEFAULT_SETTLE },
                ),
            ),
        )
    }
}

/**
 * 主机名是不是「手机自己」。
 *
 * 「只能无线」之后，本机地址对用户没有任何意义：手机上的 127.0.0.1 指的是手机自己，
 * 8787 端口上什么都没有，填了既连不上，又会被 [customServer] 当成「存量兜底值」吞成空
 * ——面板上看着像没保存成功。所以索性明确拒绝，让用户改成服务器地址。
 *
 * 认三种写法：`localhost`、IPv6 的 `::1`（`URI.host` 对 `http://[::1]:8787` 会带方括号，
 * 所以先削掉），以及整个 127/8 段（`127.0.0.1`、`127.1.2.3` 都是环回）。
 */
internal fun isLoopbackHost(host: String): Boolean {
    val h = host.trim().removePrefix("[").removeSuffix("]").lowercase()
    if (h == "localhost" || h == "::1") return true
    val parts = h.split('.')
    if (parts.size != 4 || parts[0] != "127") return false
    return parts.all { p -> (p.toIntOrNull() ?: -1) in 0..255 }
}

/**
 * 服务器地址能不能用：必须是 http/https，**主机名不能是空的，也不能是手机自己**。
 *
 * 以前只判断「以 http:// 开头」，于是 `http://` 也能存进去、面板还会关掉，
 * 之后所有同步永久失败，报的原因也和真实原因对不上。
 * 追加环回地址这一条（见 [isLoopbackHost] 的理由）。
 * 抽成顶层纯函数是为了能单测（这个判断不需要 Context）。
 */
internal fun isUsableServerUrl(raw: String): Boolean {
    val u = runCatching { java.net.URI(raw.trim()) }.getOrNull() ?: return false
    val scheme = u.scheme?.lowercase() ?: return false
    if (scheme != "http" && scheme != "https") return false
    val host = u.host?.trim() ?: return false
    if (host.isBlank()) return false
    return !isLoopbackHost(host)
}

/**
 * 保存服务器地址失败时要显示哪句话。返回空串 = 这个地址没问题。
 *
 * 分成两句是因为两种错的**改法完全不同**：写成 `http://` 是格式没写对；
 * 填 `127.0.0.1` 是概念搞错（那是手机自己），提示必须直接告诉他该填服务器地址（部署服务器的人给的那个），
 * 否则用户会以为自己格式写错了，一直改格式。
 */
internal fun serverUrlErrorText(raw: String): String {
    // 这里**不能**先过 [customServer]：它会把「等于存量兜底值」的输入吞成空串，
    // 于是「用户手打了 127.0.0.1」会被当成「没填地址」而一句提示都不给。
    val v = raw.trim()
    if (v.isBlank() || isUsableServerUrl(v)) return ""
    val host = runCatching { java.net.URI(v).host }.getOrNull().orEmpty()
    return if (isLoopbackHost(host)) {
        "不能填手机自己的地址；请填服务器地址，比如 https://well.example.com"
    } else {
        "地址要写成 https://域名 的样子，比如 https://well.example.com"
    }
}
