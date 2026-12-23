package com.ruomu.well.domain

import com.ruomu.well.data.CheckIn
import com.ruomu.well.data.CycleConfig
import com.ruomu.well.data.DEFAULT_POINTS
import com.ruomu.well.data.PointMiss
import com.ruomu.well.data.Task
import com.ruomu.well.data.TaskKind
import java.util.Date

/**
 * 统计页与「数据」面板用的纯函数。
 *
 * 和 Points.kt 一样：不碰存储、不碰 Android API，所有「今天」都由调用方传进来，
 * 这样趋势图、积分明细、近 30 天完成率都能直接喂 JVM 单测。
 *
 * 三块的关系：
 *  - [trendBars] 是日历的横向版本（每天几条卡），给趋势图用；
 *  - [pointEntries] 把打卡和扣分合成一条时间线，统计页 5.6 与数据面板共用；
 *  - [taskLines] 是「我的每个任务」，也是数据面板「本地任务」那一行的数据源。
 */

/** 趋势图的两个跨度。7 天看得清每根柱，30 天看走势。 */
const val TREND_DAYS_WEEK = 7
const val TREND_DAYS_MONTH = 30

/** 积分明细最多显示多少条（网页版口径：只显示最近 100 条）。 */
const val POINTS_LIST_LIMIT = 100

/** 「近 30 天完成率」的窗口。 */
const val TASK_RATE_DAYS = 30

/** 任务删了以后，明细里仍要留一条记录，标题写这个。 */
const val DELETED_TASK_TITLE = "（已删除的任务）"

private val REPORT_YMD = Regex("""\d{4}-\d{2}-\d{2}""")

// ------------------------------------------------------------------ 趋势

/** 趋势图上的一根柱：那天的日期 + 打了几个卡。 */
data class TrendBar(val date: String, val count: Int)

/**
 * 近 [days] 天每天打了几条卡，按日期正序（最后一根是今天）。
 *
 * **没打卡的日子也要占一格**（count = 0）：柱子跳过空白就看不出中断，
 * 而中断恰恰是这张图要告诉人的事。
 */
fun trendBars(checkIns: List<CheckIn>, today: String, days: Int): List<TrendBar> {
    if (days <= 0 || !REPORT_YMD.matches(today)) return emptyList()
    val counts = HashMap<String, Int>()
    for (c in checkIns) counts[c.date] = (counts[c.date] ?: 0) + 1
    val start = addDays(today, -(days - 1))
    return List(days) { i ->
        val date = addDays(start, i)
        TrendBar(date = date, count = counts[date] ?: 0)
    }
}

// ------------------------------------------------------------------ 积分明细

/** 一条积分记录的四种来源。 */
enum class PointKind {
    ON_TIME,
    LATE,
    MAKEUP,
    MISS;

    /**
     * 明细里那行小字。
     *
     * 补卡的分值可以由用户选（1 分或不算分），所以不能再固定写「算一半」——
     * 按这条记录实际的分值说话。迟到固定 +1（满分 2 分的一半），照旧。
     */
    fun label(points: Double): String = when (this) {
        ON_TIME -> "按时完成"
        LATE -> "迟到完成 · 算一半"
        MAKEUP -> if (points > 0) "补卡 · 算一半" else "补卡 · 不算分"
        MISS -> "没做 · 已扣分"
    }
}

/**
 * 积分明细里的一行。
 * points 已带方向：打卡为正、扣分为负；[signed] 直接给界面显示（正数带 +，负数带全角减号）。
 */
data class PointEntry(
    val date: String,
    val at: String,
    val title: String,
    val kind: PointKind,
    val points: Double,
    /** 打卡记录的编号（「打卡记录」面板按它删某条历史记录）；扣分记录为空串。 */
    val checkInId: String = "",
) {
    val signed: String get() = signedPoints(points)
}

/**
 * 这一条打卡属于哪种。
 *
 * 判「迟到」有两条路，缺一不可：
 *  - 正常的按时刻比（[isLateCheck]）；
 *  - 任务已经被删（拿不到截止时间）时，用快照分兜底——分只有 1 分那一定不是满分。
 *    不兜底的话，删掉的任务会显示成「按时完成 +1」，自相矛盾。
 */
fun checkKind(c: CheckIn, t: Task?, settle: String): PointKind = when {
    c.makeup -> PointKind.MAKEUP
    // 生成时冻结的标签优先，之后规则 / 时间怎么改都不影响旧记录的标签
    c.late == true -> PointKind.LATE
    c.late == false -> PointKind.ON_TIME
    isLateCheck(c, t, settle) -> PointKind.LATE
    pointsOfCheck(c) < DEFAULT_POINTS - 1e-9 -> PointKind.LATE
    else -> PointKind.ON_TIME
}

/**
 * 打卡 + 扣分合成的积分明细，**按日期倒序**（新的在上），同一天按时刻倒序。
 * 超过 [limit] 条只留最近的；limit <= 0 表示不截断（测试与内部统计用）。
 */
fun pointEntries(
    checkIns: List<CheckIn>,
    misses: List<PointMiss>,
    tasks: List<Task>,
    settle: String,
    limit: Int = POINTS_LIST_LIMIT,
): List<PointEntry> {
    val byId = tasks.associateBy { it.id }
    val out = ArrayList<PointEntry>(checkIns.size + misses.size)
    for (c in checkIns) {
        val t = byId[c.taskId]
        out += PointEntry(
            date = c.date,
            at = c.at,
            title = t?.title ?: DELETED_TASK_TITLE,
            kind = checkKind(c, t, settle),
            points = pointsOfCheck(c),
            checkInId = c.id,
        )
    }
    for (m in misses) {
        val t = byId[m.taskId]
        out += PointEntry(
            date = m.date,
            at = m.at,
            title = t?.title ?: DELETED_TASK_TITLE,
            kind = PointKind.MISS,
            points = -m.points,
        )
    }
    out.sortWith(compareByDescending<PointEntry> { it.date }.thenByDescending { it.at })
    return if (limit > 0 && out.size > limit) ArrayList(out.subList(0, limit)) else out
}

/** 全部积分记录有多少条（明细截断时用来写「只显示最近 100 条」）。 */
fun pointEntryCount(checkIns: List<CheckIn>, misses: List<PointMiss>): Int =
    checkIns.size + misses.size

// ------------------------------------------------------------------ 每个任务

/** 一次性待办当前的状态。 */
enum class TodoState { DONE, PENDING, OVERDUE }

/**
 * 「我的每个任务」一行，也是数据面板「本地任务」一行。
 *
 * 每日任务看 [percent30] / [done30] / [checks] / 连续天数；
 * 一次性待办看 [todoState]（算完成率没有意义）。
 * [images] 是这条任务**所有天**的图片汇总：统计页和「本地任务」都照它把缩略图画出来，
 * 已结束（删除 / 改名留下的旧任务）的图也照样能看到。
 */
data class TaskLine(
    val task: Task,
    val checks: Int,
    val current: Int,
    val best: Int,
    val done30: Int,
    val expected30: Int,
    val todoState: TodoState = TodoState.PENDING,
    val overdueDays: Int = 0,
    /** 这条任务所有天的图片编号（按日期升序、去重、保序）。 */
    val images: List<String> = emptyList(),
) {
    /** 是不是已经结束（删除或改名后留下的旧任务）。 */
    val ended: Boolean get() = task.archived

    /** 近 30 天完成率；没有「该做」的日子（刚建、或今天不是它的日子）时返回 null，界面写「—」。 */
    val percent30: Int?
        get() = if (task.kind == TaskKind.TODO || expected30 <= 0) {
            null
        } else {
            Math.round(done30 * 100f / expected30)
        }
}

/**
 * 每个任务的统计，进行中的在前、已结束（归档）的垫底，各自按创建时间。
 *
 * 「近 30 天该做几天」的口径和漏做判定保持一致：建任务之前的日子不算、
 * 建任务当天已经过了截止也不算（否则会把「建出来就已经错过」的那天算成没做）。
 *
 * 结束的任务（删除 / 改名留下的旧任务，见 [Task.endedAt]）不再从统计里消失：
 * 窗口冻结在结束那天（[Task.endedAt] 的本地日期）而不是一直往后拖——否则任务结束越久，
 * 「该做」的天数越多、完成率被越拉越低，历史数据看着像被改坏了。
 */
fun taskLines(
    tasks: List<Task>,
    checkIns: List<CheckIn>,
    today: String,
    settle: String,
    days: Int = TASK_RATE_DAYS,
    cycleHistory: List<CycleConfig> = emptyList(),
    cycle: CycleConfig = CycleConfig(),
    now: Date = Date(),
): List<TaskLine> {
    if (days <= 0 || !REPORT_YMD.matches(today)) return emptyList()
    val doneById = checkIns.groupBy { it.taskId }
    // 周期快照表排一次，逐任务逐日复用（2026-12-22）
    val snaps = cycleSnapshots(cycleHistory, cycle)

    return tasks
        .sortedWith(compareBy<Task> { it.archived }.thenBy { it.createdAt })
        .map { t ->
            val mine = doneById[t.id].orEmpty()
            // 结束的任务把统计窗口停在结束那天；还在进行的就是今天
            val endedOn = t.endedAt?.let { localDateOf(it) }?.takeIf { REPORT_YMD.matches(it) }
            val end = if (endedOn != null && endedOn < today) endedOn else today
            val start = addDays(end, -(days - 1))
            val streak = if (t.kind == TaskKind.CYCLE) {
                cycleStreakFor(t, cycleHistory, cycle, checkIns, end, now)
            } else {
                streakFor(t.id, checkIns, end)
            }
            val dates = mine.mapTo(HashSet()) { it.date }
            val done30 = dates.count { it >= start && it <= end }
            val images = allTaskImageIds(t.dayImages)

            if (t.kind == TaskKind.TODO) {
                val due = t.dueDate
                val state = when {
                    mine.isNotEmpty() -> TodoState.DONE
                    // 已结束（删除 / 改名）又没做过的待办：不再按「逾期」催，界面上显示「已结束」
                    t.archived -> TodoState.PENDING
                    due != null && due < today -> TodoState.OVERDUE
                    else -> TodoState.PENDING
                }
                TaskLine(
                    task = t,
                    checks = mine.size,
                    current = streak.current,
                    best = streak.best,
                    done30 = done30,
                    expected30 = 0,
                    todoState = state,
                    overdueDays = if (state == TodoState.OVERDUE && due != null) daysBetween(due, today) else 0,
                    images = images,
                )
            } else if (t.kind == TaskKind.CYCLE) {
                val born = localDateOf(t.createdAt)
                // 建任务时这次的窗口已经过了的不算「该做」
                val bornMs = parseIso(t.createdAt)?.time ?: 0L
                var expected = 0
                var date = start
                while (date <= end) {
                    // 已结束的周期任务也照算历史完成率（不能因为是 archived 就清零）
                    val occ = cycleOccurrenceForTaskIn(snaps, t, date, includeArchived = true)
                    if (occ != null && date >= born && bornMs <= occ.windowEndMs) expected++
                    date = addDays(date, 1)
                }
                TaskLine(
                    task = t,
                    checks = mine.size,
                    current = streak.current,
                    best = streak.best,
                    done30 = done30,
                    expected30 = expected,
                    images = images,
                )
            } else {
                val born = localDateOf(t.createdAt)
                val deadline = deadlineOf(t, settle)
                var expected = 0
                var date = start
                while (date <= end) {
                    if (date >= born &&
                        isScheduledToday(t.weekdays, date) &&
                        !bornAfterDeadline(t, date, deadline)
                    ) {
                        expected++
                    }
                    date = addDays(date, 1)
                }
                TaskLine(
                    task = t,
                    checks = mine.size,
                    current = streak.current,
                    best = streak.best,
                    done30 = done30,
                    expected30 = expected,
                    images = images,
                )
            }
        }
}

// ------------------------------------------------------------------ 文字

private val WEEKDAY_SHORT = arrayOf("日", "一", "二", "三", "四", "五", "六")

/** 周一 → 周日 的顺序（weekdays 里 0 是周日，要排到最后）。 */
private val WEEKDAY_MON_FIRST = listOf(1, 2, 3, 4, 5, 6, 0)

/**
 * 日常（固定任务）「哪几天」的显示文字（口径）：
 *  - 一天都没选（默认）或七天全选 → 「每天」
 *  - 周一到周五 → 「周一至周五」
 *  - 其他 → 按周一→周日顺序、空格分隔、每个带「周」字，如「周一 周三 周五」「周六 周日」
 * 日历清单副标题、统计页 / 我的任务副标题共用这一份。
 */
fun weekdayLabel(weekdays: List<Int>): String {
    val days = weekdays.filter { it in 0..6 }.distinct()
    if (days.isEmpty() || days.size == 7) return "每天"
    if (days.size == 5 && days.all { it in 1..5 }) return "周一至周五"
    return WEEKDAY_MON_FIRST.filter { it in days }.joinToString(" ") { "周" + WEEKDAY_SHORT[it] }
}

/** 「每天」「周一至周五」「周一 周三 周五」「一次性 · 12/05 到期」。 */
fun scheduleLabel(t: Task): String {
    if (t.kind == TaskKind.TODO) {
        val due = t.dueDate
        return if (due.isNullOrBlank()) "一次性" else "一次性 · ${shortDate(due)} 到期"
    }
    if (t.kind == TaskKind.CYCLE) return "自定义打卡周期"
    return weekdayLabel(t.weekdays)
}

// ------------------------------------------------------------------ 当前任务

/** 「我的 → 数据 → 当前任务」的一行（纯展示；点开去编辑）。 */
data class CurrentTaskItem(
    val task: Task,
    /** 精简副标题：类型 + 排班 / 截止 / 逾期。 */
    val subtitle: String,
    /** 一次性待办过了到期日还没做。 */
    val overdue: Boolean = false,
)

/**
 * 还在「进行 / 计划中」的任务（2026-12-22，「我的 → 数据 → 当前任务」）：
 *  - 已结束（[Task.archived]）的不列；
 *  - 日常 / 自定义打卡周期任务照列（周期任务今天休息也还在执行）；
 *  - 一次性待办：已经打过卡的不列，过了到期日还没做的照列并标已逾期。
 * 排序：日常 → 周期 → 一次性，同类型按创建时间。
 */
fun currentTasks(
    tasks: List<Task>,
    checkIns: List<CheckIn>,
    today: String,
    settle: String,
    cycleHistory: List<CycleConfig> = emptyList(),
    cycle: CycleConfig = CycleConfig(),
): List<CurrentTaskItem> {
    val doneIds = checkIns.mapTo(HashSet()) { it.taskId }
    val order = mapOf(TaskKind.DAILY to 0, TaskKind.CYCLE to 1, TaskKind.TODO to 2)
    return tasks
        .filter { t ->
            if (t.archived) {
                false
            } else {
                when (t.kind) {
                    TaskKind.TODO -> t.id !in doneIds
                    else -> true
                }
            }
        }
        .sortedWith(compareBy<Task> { order[it.kind] ?: 9 }.thenBy { it.createdAt })
        .map { t ->
            when (t.kind) {
                TaskKind.DAILY -> CurrentTaskItem(
                    task = t,
                    subtitle = "${weekdayLabel(t.weekdays)} · 截止 ${deadlineOf(t, settle)}",
                )
                TaskKind.CYCLE -> CurrentTaskItem(
                    task = t,
                    subtitle = cycleScheduleText(t, cycleHistory, cycle, today),
                )
                TaskKind.TODO -> {
                    val due = t.dueDate
                    val overdue = !due.isNullOrBlank() && due < today
                    val base = if (due.isNullOrBlank()) "一次性" else "一次性 · ${shortDate(due)} 到期"
                    CurrentTaskItem(
                        task = t,
                        subtitle = if (overdue) "$base · 已逾期" else base,
                        overdue = overdue,
                    )
                }
            }
        }
}

/** 周期任务精简副标题：`7 天循环 · 今天是第 3 天 · 截止 23:00` / `7 天循环 · 今天休息日`。 */
private fun cycleScheduleText(
    t: Task,
    history: List<CycleConfig>,
    cycle: CycleConfig,
    today: String,
): String {
    val cfg = cycleSnapshotForTask(history, cycle, t.id, today) ?: return "自定义打卡周期"
    val day = cycleDayAt(cfg, today)
    val slot = cfg.slots.firstOrNull { it.taskId == t.id && it.day == day }
    if (slot == null || !slot.enabled) return "${cfg.days} 天循环 · 今天休息日"
    return "${cfg.days} 天循环 · 今天是第 $day 天 · 截止 ${slot.time}"
}
