package com.ruomu.well.domain

import com.ruomu.well.data.CheckIn
import com.ruomu.well.data.CycleConfig
import com.ruomu.well.data.Task
import com.ruomu.well.data.TaskKind
import java.util.Calendar
import java.util.Date
import java.util.Locale

/**
 * 日历与补卡的纯函数。
 *
 * 和 Points.kt 一样：不碰存储、不碰 Android API，时间点全部可注入，
 * 这样「翻到哪个月」「那天漏了什么」「最近两周能补什么」都能直接喂 JVM 单测。
 *
 * 月历固定 42 格（6 行）、周一在第一列：网页版就是这个排法，
 * 固定 6 行的好处是翻月时卡片高度不跳，代价是月末可能多一行空白。
 */

/** 一列七天；固定 6 行 = 42 格。 */
const val CALENDAR_COLUMNS = 7
const val CALENDAR_ROWS = 6
const val CALENDAR_CELLS = CALENDAR_COLUMNS * CALENDAR_ROWS

/** 补卡清单回看的天数（不含今天）。 */
const val MAKEUP_DAYS = 14

private val YMD_REGEX = Regex("""\d{4}-\d{2}-\d{2}""")

/** 月历里的一格：date 为 null 表示这个月 1 号之前的补位空格。 */
data class DayCell(val date: String?, val day: Int) {
    val blank: Boolean get() = date == null
}

/**
 * 某天一项任务的打卡状态（口径）。
 *
 * 对外只讲三种：
 *  - [PENDING] 还没做：还没到日子 / 今天还没过截止，且没有卡；
 *  - [DONE] 已完成：按时打卡（不晚于截止；补的卡和迟到卡不算）；
 *  - [OVERDUE] 超时：过了截止 / 过去的该做日没按时完成——**「已补卡」也归在这一类**
 *    （[DayItem.check] 是否为补卡看 `check.makeup`，界面写「超时 · 已补卡」）。
 *
 * 任务本身「还在做 / 已结束」是另一维（`task.archived`，界面挂「已结束」），
 * 不要和当天打卡状态混在一起。
 */
enum class DayStatus {
    /** 还没做（今天没过截止 / 还没到的日子，且没有打卡）。 */
    PENDING,

    /** 已完成（按时打完卡）。 */
    DONE,

    /** 超时（过了截止或过去的该做日没按时完成，含已补卡、迟到卡）。 */
    OVERDUE,
}

/** 日详情里的一行。 */
data class DayItem(
    val task: Task,
    val check: CheckIn?,
    val status: DayStatus,
    /** 一次性待办在别的日子打的勾：那个日子；其余为 null。 */
    val checkedOn: String? = null,
    /** 周期任务在这一天的循环第几天 / 截止时间（其它类型为 null；日明细副标题用）。 */
    val cycleDay: Int? = null,
    val cycleTime: String? = null,
)

/** 完成数 / 总数。 */
data class DayStats(val total: Int, val done: Int) {
    val missed: Int get() = (total - done).coerceAtLeast(0)
    val percent: Int get() = if (total <= 0) 0 else Math.round(done * 100f / total)
}

/** 一条可补的记录。 */
data class MakeupItem(val task: Task, val date: String)

// ------------------------------------------------------------------ 月网格

/** yyyy-MM-dd。不用 SimpleDateFormat，避免解析器状态和 Locale 差异。 */
private fun ymd(year: Int, month: Int, day: Int): String =
    String.format(Locale.US, "%04d-%02d-%02d", year, month, day)

/** 日期的年月；坏数据返回 null。 */
fun yearMonthOf(date: String): Pair<Int, Int>? {
    val d = parseDate(date) ?: return null
    val c = Calendar.getInstance().apply { time = d }
    return c.get(Calendar.YEAR) to (c.get(Calendar.MONTH) + 1)
}

/**
 * 生成一个月的 42 个格子，周一起始。
 * 2026 年 12 月 1 日是周二，所以第 0 格是空格、第 1 格是 1 号。
 */
fun monthGrid(year: Int, month: Int): List<DayCell> {
    require(month in 1..12) { "month 必须在 1..12，收到 $month" }
    val first = Calendar.getInstance().apply {
        clear()
        set(year, month - 1, 1)
    }
    val daysInMonth = first.getActualMaximum(Calendar.DAY_OF_MONTH)
    // Calendar.DAY_OF_WEEK 是 1=周日..7=周六，转成 0=周一..6=周日
    val firstColumn = (first.get(Calendar.DAY_OF_WEEK) - Calendar.SUNDAY + 6) % 7
    return (0 until CALENDAR_CELLS).map { index ->
        val day = index - firstColumn + 1
        if (day in 1..daysInMonth) DayCell(ymd(year, month, day), day) else DayCell(null, 0)
    }
}

/** 翻月，跨年自动进位。 */
fun shiftMonth(year: Int, month: Int, delta: Int): Pair<Int, Int> {
    val c = Calendar.getInstance().apply {
        clear()
        set(year, month - 1, 1)
        add(Calendar.MONTH, delta)
    }
    return c.get(Calendar.YEAR) to (c.get(Calendar.MONTH) + 1)
}

// ------------------------------------------------------------------ 那天的内容

/** 那天打了几条卡（补的卡也算）。日历的色阶按这个数分档。 */
fun checkCountOn(checkIns: List<CheckIn>, date: String): Int =
    checkIns.count { it.date == date }

/**
 * 打卡条数 → 色阶档位（0 无 / 1 一条 / 2 两条 / 3 三到四条 / 4 五条以上）。
 *
 * 单独抽成纯函数是为了让「3 条以上字变白」这类阈值有确定性单测，
 * 不用靠截图肉眼判断颜色深浅。
 */
fun heatLevel(count: Int): Int = when {
    count <= 0 -> 0
    count == 1 -> 1
    count == 2 -> 2
    count in 3..4 -> 3
    else -> 4
}

/** 那天有没有「到期的待办还没做」——日历格右下角的小圆点。 */
fun hasPendingTodoOn(tasks: List<Task>, checkIns: List<CheckIn>, date: String): Boolean {
    val done = checkIns.mapTo(HashSet()) { it.taskId }
    return tasks.any {
        !it.archived && it.kind == TaskKind.TODO && it.dueDate == date && it.id !in done
    }
}

/**
 * 那天该做什么：每日任务（那天之前就建好、且轮得到）+ 当天到期的待办。
 * 每日任务在前、待办在后，各自按创建时间排，跟网页版的列表顺序一致。
 *
 * 只列**进行中**的任务；已结束（删除 / 改名留下的旧任务）不再进入日历日明细
 * （任务删掉后，它的当日记录也一并从日历里撤下；要彻底清掉全部记录去「我的 → 数据 → 本地任务」）。
 */
fun tasksDueOn(
    tasks: List<Task>,
    date: String,
    cycleHistory: List<CycleConfig> = emptyList(),
    cycle: CycleConfig = CycleConfig(),
): List<Task> {
    val daily = tasks
        .filter {
            !it.archived &&
                it.kind == TaskKind.DAILY &&
                localDateOf(it.createdAt) <= date &&
                isScheduledToday(it.weekdays, date)
        }
        .sortedBy { it.createdAt }
    // 自定义打卡周期任务：按当天生效的周期设置，开关开着且排到这一天的
    val cyclic = cycleOccurrencesForDate(cycleHistory, cycle, tasks, date)
        .map { it.task }
        .distinctBy { it.id }
        .sortedBy { it.createdAt }
    val todos = tasks
        .filter { !it.archived && it.kind == TaskKind.TODO && it.dueDate == date }
        .sortedBy { it.createdAt }
    return daily + cyclic + todos
}

/**
 * 「那天清单」未来日的展示顺序：一次性计划排在最上边，固定任务（每天要做的）排在下面。
 *
 * 只改展示顺序，不动 [tasksDueOn] 与过去 / 今天的清单（那两天仍按原顺序，只读）。
 * 同一类里保持传入的先后（各自按创建时间），[sortedBy] 是稳定排序。
 */
fun planFirstOrder(items: List<DayItem>): List<DayItem> =
    items.sortedBy { if (it.task.kind == TaskKind.TODO) 0 else 1 }

/**
 * 那天的每一行 + 状态。
 *
 * 一次性待办的口径：只要有过打卡就算完成（哪一天打的都算），
 * 并把打卡日放在 [DayItem.checkedOn] 里，界面上写「11/29 打的卡」。
 */
fun dayItems(
    tasks: List<Task>,
    checkIns: List<CheckIn>,
    date: String,
    today: String,
    settle: String,
    now: Date = Date(),
    cycleHistory: List<CycleConfig> = emptyList(),
    cycle: CycleConfig = CycleConfig(),
): List<DayItem> = tasksDueOn(tasks, date, cycleHistory, cycle).map { t ->
    val own = checkIns.lastOrNull { it.taskId == t.id && it.date == date }
    if (t.kind == TaskKind.CYCLE) {
        val occ = cycleOccurrenceForTask(cycleHistory, cycle, t, date)
        val status = when {
            own != null -> statusOfCheck(own, t, settle)
            // 窗口还没结束（提前显示中 / 迟到窗口内）算还没做；过了截止 + 3 小时才算超时
            occ != null && now.time <= occ.windowEndMs -> DayStatus.PENDING
            else -> if (date > today) DayStatus.PENDING else DayStatus.OVERDUE
        }
        DayItem(
            task = t,
            check = own,
            status = status,
            cycleDay = occ?.day,
            cycleTime = occ?.time,
        )
    } else if (t.kind == TaskKind.TODO) {
        val any = checkIns.filter { it.taskId == t.id }.maxByOrNull { it.at }
        val c = own ?: any
        DayItem(
            task = t,
            check = c,
            status = if (c != null) statusOfCheck(c, t, settle) else statusWhenNoCheck(t, date, today, settle, now),
            checkedOn = any?.date?.takeIf { it != date },
        )
    } else {
        DayItem(
            task = t,
            check = own,
            status = if (own != null) statusOfCheck(own, t, settle) else statusWhenNoCheck(t, date, today, settle, now),
        )
    }
}

/**
 * 有卡时的状态：按时打完 = 已完成；迟到 / 补的卡归「超时」（补卡是超时里的「已补卡」）。
 * 判定直接复用积分明细的 [checkKind]，历史快照分值也算在内。
 */
private fun statusOfCheck(c: CheckIn, t: Task, settle: String): DayStatus =
    if (checkKind(c, t, settle) == PointKind.ON_TIME) DayStatus.DONE else DayStatus.OVERDUE

private fun statusWhenNoCheck(
    t: Task,
    date: String,
    today: String,
    settle: String,
    now: Date,
): DayStatus = when {
    date > today -> DayStatus.PENDING
    // 已结束（删除 / 改名留下）的历史行还没打卡：那天的事已经不可能再补上「按时」，按超时记
    t.archived -> DayStatus.OVERDUE
    date < today -> DayStatus.OVERDUE
    // 今天：过了截止还没做 = 超时；没过截止 = 还没做。
    // 今天新建、建时已过截止的不算超时（刚建出来就标红说不通）。
    isPastDeadline(deadlineOf(t, settle), now) && !bornAfterDeadline(t, date, deadlineOf(t, settle)) -> DayStatus.OVERDUE
    else -> DayStatus.PENDING
}

/** 完成数 = 有打卡记录的（迟到 / 补卡也算完成过）；「漏了」= 当天列出来但没打卡的。 */
fun dayStats(items: List<DayItem>): DayStats =
    DayStats(total = items.size, done = items.count { it.check != null })

/**
 * 今日完成率，和今日页用的是同一把尺子：
 * 今天轮到的每日任务 + 「今天到期 / 逾期没做 / 今天刚做完」的待办。
 */
fun todayProgress(
    tasks: List<Task>,
    checkIns: List<CheckIn>,
    today: String,
    cycleHistory: List<CycleConfig> = emptyList(),
    cycle: CycleConfig = CycleConfig(),
    now: Date = Date(),
): DayStats {
    val checkedToday = checkIns.filter { it.date == today }.mapTo(HashSet()) { it.taskId }
    val doneAny = checkIns.mapTo(HashSet()) { it.taskId }

    val daily = tasks.filter {
        !it.archived &&
            it.kind == TaskKind.DAILY &&
            localDateOf(it.createdAt) <= today &&
            isScheduledToday(it.weekdays, today)
    }
    val todos = tasks.filter {
        if (it.archived || it.kind != TaskKind.TODO) return@filter false
        val due = it.dueDate ?: today
        it.id in checkedToday || it.id in doneAny || due <= today
    }
    // 自定义打卡周期：按今日页同一把尺子——此刻在显示窗口里的计划打卡
    val visible = cycleVisibleAt(cycleHistory, cycle, tasks, now)
    val cycleDone = visible.count { occ ->
        checkIns.any { it.taskId == occ.task.id && it.date == occ.date }
    }
    return DayStats(
        total = daily.size + todos.size + visible.size,
        done = daily.count { it.id in checkedToday } + todos.count { it.id in doneAny } + cycleDone,
    )
}

// ------------------------------------------------------------------ 补卡

/**
 * 最近两周能补的卡。
 *
 * 规则（对齐网页版 6.8）：
 *  - 只看每日任务，过去 14 天、**不含今天**（今天在今日页直接打勾）；
 *  - 建任务之前的日子不算漏，建任务当天已经过了截止也不算漏；
 *  - pointsSince 之前的日子不算（那段时间本来就不判漏做，补了等于白送分）；
 *  - 同一天同一任务已经有记录的不出现。
 *
 * 返回按日期倒序（最近的在前），同一天按任务创建时间。
 */
fun makeupCandidates(
    tasks: List<Task>,
    checkIns: List<CheckIn>,
    today: String,
    since: String,
    settle: String,
    days: Int = MAKEUP_DAYS,
    now: Date = Date(),
    cycleHistory: List<CycleConfig> = emptyList(),
    cycle: CycleConfig = CycleConfig(),
): List<MakeupItem> {
    if (days <= 0 || !YMD_REGEX.matches(today)) return emptyList()
    val from = addDays(today, -days)
    val last = addDays(today, -1)
    if (last < from) return emptyList()
    val sinceOk = if (YMD_REGEX.matches(since)) since else from
    val checked = checkIns.mapTo(HashSet()) { "${it.taskId}@${it.date}" }

    val out = ArrayList<MakeupItem>()
    for (t in tasks) {
        if (t.archived || t.kind != TaskKind.DAILY) continue
        val born = localDateOf(t.createdAt)
        var start = maxOf(from, sinceOk, born)
        if (start < from) start = from
        if (start > last) continue
        val deadline = deadlineOf(t, settle)
        var date = start
        while (date <= last) {
            if (isScheduledToday(t.weekdays, date) &&
                !checked.contains("${t.id}@$date") &&
                !bornAfterDeadline(t, date, deadline)
            ) {
                out += MakeupItem(t, date)
            }
            date = addDays(date, 1)
        }
    }
    // 自定义打卡周期任务：窗口已结束（截止 + 3h）还没卡的计划日可以补；
    // 今天这次也算（过了窗口就只在这里补）。补卡不算连续。
    val nowMs = now.time
    var cDate = maxOf(from, sinceOk)
    if (daysBetween(cDate, today) > 3660) cDate = addDays(today, -3660)
    while (cDate <= today) {
        for (occ in cycleOccurrencesForDate(cycleHistory, cycle, tasks, cDate)) {
            val key = "${occ.task.id}@$cDate"
            if (nowMs <= occ.windowEndMs || checked.contains(key)) continue
            val bornMs = parseIso(occ.task.createdAt)?.time ?: 0L
            if (bornMs > occ.windowEndMs) continue
            out += MakeupItem(occ.task, cDate)
        }
        cDate = addDays(cDate, 1)
    }
    return out.sortedWith(
        compareByDescending<MakeupItem> { it.date }.thenBy { it.task.createdAt },
    )
}

// ------------------------------------------------------------------ 连续天数

/**
 * 所有每日任务里历史最长的一次连续（统计页的「最长连续」）。
 *
 * 「最长连续」是历史成绩，已结束（删除 / 改名留下）的任务也照样算进去——
 * 它们只是不再出现，打卡历史并没有作废。当前连续（排行用）仍只看进行中的任务，见 `WellViewModel.myStreak`。
 */
fun bestStreakAcross(
    tasks: List<Task>,
    checkIns: List<CheckIn>,
    today: String,
    cycleHistory: List<CycleConfig> = emptyList(),
    cycle: CycleConfig = CycleConfig(),
    now: Date = Date(),
): Int = tasks
    .filter { it.kind == TaskKind.DAILY || it.kind == TaskKind.CYCLE }
    .maxOfOrNull {
        if (it.kind == TaskKind.CYCLE) cycleStreakFor(it, cycleHistory, cycle, checkIns, today, now).best
        else streakFor(it.id, checkIns, today).best
    } ?: 0
