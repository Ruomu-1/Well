package com.ruomu.well.domain

import com.ruomu.well.data.CYCLE_EARLY_HOURS
import com.ruomu.well.data.CYCLE_LATE_HOURS
import com.ruomu.well.data.CheckIn
import com.ruomu.well.data.CycleConfig
import com.ruomu.well.data.CycleSlot
import com.ruomu.well.data.DEFAULT_POINTS
import com.ruomu.well.data.PointMiss
import com.ruomu.well.data.Task
import com.ruomu.well.data.TaskKind
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * 「自定义打卡周期」的纯函数。
 *
 * 规则（用户 2026-12-21 定）：
 *  - 一个循环 N 天（2..N），保存当天锚定为「今天 = 第 anchor 天」；任意一天按天数差推算循环第几天。
 *    修改周期时新设置从保存当天起生效，过去的日期仍按 [AppData.cycleHistory] 里当时那份推算。
 *  - 循环里每一天可以安排多个任务，每条（循环日 × 任务）有自己的打卡时间与独立开关；
 *    开关关掉 = 休息：没有任务、不显示、不扣分、不算连续。
 *  - 显示与结算按「本次的截止时刻」（计划日 + 当天打卡时间）比较，不按手机自然日：
 *      · 截止前 [CYCLE_EARLY_HOURS] 小时起出现在今日页，可以提前打卡（算计划日、+2 分）；
 *      · (截止, 截止 + [CYCLE_LATE_HOURS] 小时] 内打卡算「迟到完成」+1；
 *      · 超过截止 + 3 小时没打 → 从今日页移除，结算「超时」−2（记在计划日）；
 *      · 之后只能补卡 +1（补卡不算连续）。
 *  - 连续天数：只数开关开着的计划日，休息日跳过；迟到算有卡，补卡不算有卡，超时断连；
 *    当前这次还没到截止/窗口没结束不算断。
 *
 * 不碰存储与 Android API，时间点全部可注入，方便 JVM 单测。
 */

const val CYCLE_EARLY_MS = CYCLE_EARLY_HOURS * 3_600_000L
const val CYCLE_LATE_MS = CYCLE_LATE_HOURS * 3_600_000L

/** 规范化 "HH:mm"：非法值兜底为 00:00。 */
fun normalizeHm(raw: String): String {
    val m = hmToMinutes(raw).coerceIn(0, 23 * 60 + 59)
    return String.format(Locale.US, "%02d:%02d", m / 60, m % 60)
}

/** 某天 [date] 的 [hm] 时刻（本地时区）的毫秒时间戳；解析失败返回 0。 */
fun localTimeMs(date: String, hm: String): Long {
    val d = parseDate(date) ?: return 0L
    val mins = hmToMinutes(hm).coerceIn(0, 23 * 60 + 59)
    val c = Calendar.getInstance().apply {
        time = d
        set(Calendar.HOUR_OF_DAY, mins / 60)
        set(Calendar.MINUTE, mins % 60)
        set(Calendar.SECOND, 0)
        set(Calendar.MILLISECOND, 0)
    }
    return c.timeInMillis
}

/**
 * 这份周期设置里，[date] 是循环第几天（1..days）；未配置 / 早于生效日返回 0。
 * 锚点：生效日就是「第 anchor 天」。
 */
fun cycleDayAt(cfg: CycleConfig, date: String): Int {
    if (!cfg.ready || date.isBlank() || date < cfg.from) return 0
    val anchor = cfg.anchor.coerceIn(1, cfg.days)
    val diff = daysBetween(cfg.from, date)
    return Math.floorMod((anchor - 1) + diff, cfg.days) + 1
}

/** 所有生效快照（历史 + 当前），同一「模式 + 生效日」留最后一份，按生效日升序。 */
fun cycleSnapshots(history: List<CycleConfig>, current: CycleConfig): List<CycleConfig> {
    val byKey = LinkedHashMap<Pair<String, String>, CycleConfig>()
    for (c in history + current) {
        if (!c.ready) continue
        byKey[c.modeId to c.from] = c
    }
    return byKey.values.sortedWith(compareBy<CycleConfig> { it.from }.thenBy { it.modeId })
}

/** 现在存在的循环模式（每个模式取最近生效的那份快照），按生效日升序。 */
fun cycleModesNow(history: List<CycleConfig>, current: CycleConfig): List<CycleConfig> {
    val byMode = LinkedHashMap<String, CycleConfig>()
    for (c in cycleSnapshots(history, current)) byMode[c.modeId] = c
    return byMode.values.toList()
}

/** 在已排好序的快照表里找 [taskId] 在 [date] 套用的那份（调用方先算好快照表，避免逐日重排）。 */
internal fun cycleSnapshotForTaskIn(snapshots: List<CycleConfig>, taskId: String, date: String): CycleConfig? {
    var best: CycleConfig? = null
    for (c in snapshots) {
        if (c.from > date) break
        if (c.slots.any { it.taskId == taskId }) best = c
    }
    return best
}

/** 某条任务在 [date] 当天套用的循环模式快照（from ≤ date 且含这条任务槽位里最近的一份）。 */
fun cycleSnapshotForTask(history: List<CycleConfig>, current: CycleConfig, taskId: String, date: String): CycleConfig? =
    cycleSnapshotForTaskIn(cycleSnapshots(history, current), taskId, date)

/**
 * 在历史里找出 [date] 生效的那份周期设置（没有返回 null）。
 * 单套模式（老数据）时就是「最近生效的一份」；多套模式请按任务用 [cycleSnapshotForTask]。
 */
fun cycleConfigAt(history: List<CycleConfig>, current: CycleConfig, date: String): CycleConfig? {
    var best: CycleConfig? = null
    for (c in history) {
        if (c.ready && c.from <= date && (best == null || c.from >= best.from)) best = c
    }
    if (current.ready && current.from <= date && (best == null || current.from >= best.from)) best = current
    return best
}

/**
 * 把一份周期设置从 [today] 起重新发布（改槽位 / 摘掉某条任务时用）：
 * 新快照的锚点取「[today] 在旧设置里是第几天」，否则同模式里其它任务过完今天会整体错位。
 * 未就绪或今天早于生效日时退回原锚点。
 */
fun cycleReissueFrom(src: CycleConfig, today: String, slots: List<CycleSlot> = src.slots): CycleConfig {
    if (!src.ready) return src.copy(from = today, slots = slots)
    val day = cycleDayAt(src, today)
    val anchor = if (day in 1..src.days) day else src.anchor.coerceIn(1, src.days)
    return src.copy(from = today, anchor = anchor, slots = slots)
}

/** 一次「计划打卡」：计划日 [date] 的循环第 [day] 天，任务 [task]，截止时刻 [deadlineMs]。 */
data class CycleOccurrence(
    val task: Task,
    val date: String,
    val day: Int,
    val time: String,
    val deadlineMs: Long,
) {
    /** 迟到窗口结束（截止 + 3h）：超过它就算超时，从今日页移除并结算 −2。 */
    val windowEndMs: Long get() = deadlineMs + CYCLE_LATE_MS
    /** 最早出现的时刻（截止前 20h）。 */
    val showFromMs: Long get() = deadlineMs - CYCLE_EARLY_MS
}

/**
 * 某一份周期设置下，计划日 [date] 有哪些安排（只含开关开着、任务还在做、且建任务当天及以后）。
 * 同一个任务同一天只保留第一条（避免重复行）。按截止时刻排序，同刻按创建时间。
 */
fun cycleOccurrencesOn(cfg: CycleConfig, tasks: List<Task>, date: String): List<CycleOccurrence> {
    val day = cycleDayAt(cfg, date)
    if (day == 0) return emptyList()
    val byId = tasks.associateBy { it.id }
    val seen = HashSet<String>()
    val out = ArrayList<CycleOccurrence>()
    for (s in cfg.slots) {
        if (s.day != day || !s.enabled) continue
        val t = byId[s.taskId] ?: continue
        if (t.archived || t.kind != TaskKind.CYCLE) continue
        if (!seen.add(t.id)) continue
        if (localDateOf(t.createdAt) > date) continue
        val time = normalizeHm(s.time)
        out += CycleOccurrence(task = t, date = date, day = day, time = time, deadlineMs = localTimeMs(date, time))
    }
    return out.sortedWith(compareBy<CycleOccurrence> { it.deadlineMs }.thenBy { it.task.createdAt })
}

/** 历史感知版：按每条任务在 [date] 当天套用的那份周期模式列出安排（多套模式互不影响）。 */
fun cycleOccurrencesForDate(
    history: List<CycleConfig>,
    current: CycleConfig,
    tasks: List<Task>,
    date: String,
): List<CycleOccurrence> = cycleOccurrencesForDateIn(cycleSnapshots(history, current), tasks, date)

/** 已预计算快照表的 [cycleOccurrencesForDate]（[cycleVisibleAt] 跨天复用同一份快照表）。 */
private fun cycleOccurrencesForDateIn(
    snapshots: List<CycleConfig>,
    tasks: List<Task>,
    date: String,
): List<CycleOccurrence> {
    val out = ArrayList<CycleOccurrence>()
    for (t in tasks) {
        if (t.kind != TaskKind.CYCLE || t.archived) continue
        cycleOccurrenceForTaskIn(snapshots, t, date)?.let { out += it }
    }
    return out.sortedWith(compareBy<CycleOccurrence> { it.deadlineMs }.thenBy { it.task.createdAt })
}

/** 某个任务在某天有没有排班（开关开着且不是休息日）。 */
fun cycleScheduledOn(
    history: List<CycleConfig>,
    current: CycleConfig,
    task: Task,
    date: String,
): Boolean = cycleOccurrenceForTask(history, current, task, date) != null

/**
 * 今日页此刻该显示的自定义周期任务：截止前 20 小时起，到截止 + 3 小时止。
 * 只看手机今天的前后一天（提前窗口 20h < 24h，跨天最多跨到相邻一天）。
 */
fun cycleVisibleAt(
    history: List<CycleConfig>,
    current: CycleConfig,
    tasks: List<Task>,
    now: Date = Date(),
): List<CycleOccurrence> {
    val nowMs = now.time
    val today = todayStr(now)
    val snaps = cycleSnapshots(history, current)
    val out = ArrayList<CycleOccurrence>()
    for (offset in -1..1) {
        val date = addDays(today, offset)
        for (occ in cycleOccurrencesForDateIn(snaps, tasks, date)) {
            if (occ.deadlineMs <= 0L) continue
            if (nowMs >= occ.showFromMs && nowMs <= occ.windowEndMs) out += occ
        }
    }
    return out.sortedWith(compareBy<CycleOccurrence> { it.deadlineMs }.thenBy { it.task.createdAt })
}

/** 找回某条任务在某个计划日的那次安排（打卡 / 取消 / 结算用）。 */
fun cycleOccurrenceOf(
    history: List<CycleConfig>,
    current: CycleConfig,
    tasks: List<Task>,
    taskId: String,
    date: String,
): CycleOccurrence? {
    val t = tasks.firstOrNull { it.id == taskId } ?: return null
    return cycleOccurrenceForTask(history, current, t, date)
}

/** 这次打卡算不算「迟到完成」：按当前时刻和本次截止时刻比（严格晚于截止才晚）。 */
fun cycleLateAt(occ: CycleOccurrence, nowMs: Long): Boolean = nowMs > occ.deadlineMs

/** 周期任务在 [nowMs] 打卡能得的分：截止前/截止时 +2，截止后 3 小时内 +1。 */
fun cyclePointsAt(occ: CycleOccurrence, nowMs: Long): Double =
    if (cycleLateAt(occ, nowMs)) 1.0 else DEFAULT_POINTS

/**
 * 结算自定义周期任务的「超时」：截止 + 3 小时还没有打卡记录的，生成一条 −2（记在计划日）。
 *
 * 按历史分段算：每份周期设置只管它生效的那段日期，所以改周期不会把过去的日子按新规则重算。
 * 建任务时那次的窗口已经过了（建出来就已经超时）不算漏，和普通任务的 bornAfterDeadline 同口径。
 * [since] 之前的日期不判；已有打卡 / 已有扣分的不重复生成。
 */
fun cycleNewMisses(
    history: List<CycleConfig>,
    current: CycleConfig,
    tasks: List<Task>,
    checkIns: List<CheckIn>,
    misses: List<PointMiss>,
    now: Date,
    since: String,
): List<PointMiss> {
    val nowMs = now.time
    val today = todayStr(now)
    val has = misses.mapTo(HashSet()) { "${it.taskId}@${it.date}" }
    val checked = checkIns.mapTo(HashSet()) { "${it.taskId}@${it.date}" }
    val stamp = isoNow(now)
    val latest = addDays(today, 1)

    // 每套循环模式自己一条时间线（按生效日分段）；不同模式互不影响
    val chains = cycleSnapshots(history, current).groupBy { it.modeId }.values.toList()
    if (chains.isEmpty()) return emptyList()
    val sinceDate = if (YMD_RE.matches(since)) since else today
    val out = ArrayList<PointMiss>()

    for (chain in chains) {
        chain.forEachIndexed { index, cfg ->
            val nextFrom = chain.getOrNull(index + 1)?.from
            var end = if (nextFrom != null) addDays(nextFrom, -1) else latest
            if (end > latest) end = latest
            var start = if (cfg.from > sinceDate) cfg.from else sinceDate
            if (daysBetween(start, end) > 3660) start = addDays(end, -3660)
            if (start > end) return@forEachIndexed
            var date = start
            while (date <= end) {
                for (occ in cycleOccurrencesOn(cfg, tasks, date)) {
                    if (nowMs <= occ.windowEndMs) continue
                    val key = "${occ.task.id}@$date"
                    if (key in checked || !has.add(key)) continue
                    // 任务建出来时这次的窗口已经过了：不追扣
                    val bornMs = parseIso(occ.task.createdAt)?.time ?: 0L
                    if (bornMs > occ.windowEndMs) continue
                    out += PointMiss(
                        id = UUID.randomUUID().toString(),
                        taskId = occ.task.id,
                        date = date,
                        points = DEFAULT_POINTS,
                        at = stamp,
                    )
                }
                date = addDays(date, 1)
            }
        }
    }
    return out
}

private val YMD_RE = Regex("""\d{4}-\d{2}-\d{2}""")

/**
 * 自定义周期任务的连续天数。
 *
 * - 只数这个任务「开关开着的计划日」；休息日直接跳过，不算断；
 * - 有卡 = 计划日有非补卡打卡记录（迟到卡也算）；补卡不算有卡；
 * - 过了窗口还没卡（超时）= 断；
 * - 当前这次窗口还没结束（未到截止，或还在 3 小时迟到窗口里）且没卡时不算断，继续往前数；
 * - best = 历史最长的一段。
 */
fun cycleStreakFor(
    task: Task,
    history: List<CycleConfig>,
    current: CycleConfig,
    checkIns: List<CheckIn>,
    today: String,
    now: Date = Date(),
): Streak {
    if (task.kind != TaskKind.CYCLE) return Streak(0, 0)
    val nowMs = now.time
    val endedOn = task.endedAt?.let { localDateOf(it) }?.takeIf { YMD_RE.matches(it) }
    val end = if (endedOn != null && endedOn < today) endedOn else today
    val born = localDateOf(task.createdAt).ifBlank { today }
    if (born > end) return Streak(0, 0)

    // 只数非补卡的打卡（迟到卡也算有卡）
    val valid = checkIns.filter { it.taskId == task.id && !it.makeup }.mapTo(HashSet()) { it.date }

    // 快照表只算一次：以前逐日调用会天天重排一遍（2026-12-22）
    val snaps = cycleSnapshots(history, current)
    val plan = ArrayList<CycleOccurrence>()
    var date = born
    var guard = 0
    while (date <= end && guard <= 3660) {
        // 含归档：已结束任务的连续纪录也是历史成绩（Reports.taskLines / Calendar.bestStreakAcross 照算）
        val occ = cycleOccurrenceForTaskIn(snaps, task, date, includeArchived = true)
        if (occ != null) plan += occ
        date = addDays(date, 1)
        guard++
    }
    if (plan.isEmpty()) return Streak(0, 0)

    // 当前连续：从最近一个计划日往前数；窗口还没结束且没卡 → 跳过不算断
    var currentRun = 0
    for (occ in plan.asReversed()) {
        when {
            occ.date in valid -> currentRun++
            occ.windowEndMs > nowMs -> Unit
            else -> break
        }
    }

    // 历史最长：从最早往前扫；未结束且没卡的计划日不打断
    var best = 0
    var run = 0
    for (occ in plan) {
        when {
            occ.date in valid -> {
                run++
                if (run > best) best = run
            }
            occ.windowEndMs > nowMs -> Unit
            else -> run = 0
        }
    }
    return Streak(current = currentRun, best = maxOf(best, currentRun))
}

/**
 * 某天（计划日）的周期安排里有没有 [task]（用于完成率 / 日历 / 补卡）。
 * 每次只算一条任务，避免把全表任务反复扫。
 *
 * [includeArchived] = true 时把已结束（删除 / 改名留下）的任务也算进来：
 * 今日页 / 补卡不传（已结束不出现），统计完成率与连续天数传 true（历史成绩要保留）。
 */
fun cycleOccurrenceForTask(
    history: List<CycleConfig>,
    current: CycleConfig,
    task: Task,
    date: String,
    includeArchived: Boolean = false,
): CycleOccurrence? =
    cycleOccurrenceForTaskIn(cycleSnapshots(history, current), task, date, includeArchived)

/** 已预计算快照表的 [cycleOccurrenceForTask]（逐日循环里复用同一份快照表）。 */
internal fun cycleOccurrenceForTaskIn(
    snapshots: List<CycleConfig>,
    task: Task,
    date: String,
    includeArchived: Boolean = false,
): CycleOccurrence? {
    if (task.kind != TaskKind.CYCLE) return null
    if (task.archived && !includeArchived) return null
    val cfg = cycleSnapshotForTaskIn(snapshots, task.id, date) ?: return null
    val day = cycleDayAt(cfg, date)
    if (day == 0) return null
    if (localDateOf(task.createdAt) > date) return null
    for (s in cfg.slots) {
        if (s.day != day || !s.enabled || s.taskId != task.id) continue
        val time = normalizeHm(s.time)
        return CycleOccurrence(task = task, date = date, day = day, time = time, deadlineMs = localTimeMs(date, time))
    }
    return null
}

/** 某份设置里今天（[date]）的任务条数摘要（周期设置面板展示用）。 */
fun cycleSlotsOfDay(c: CycleConfig, day: Int): List<CycleSlot> = c.slots.filter { it.day == day }
