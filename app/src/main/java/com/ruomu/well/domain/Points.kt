package com.ruomu.well.domain

import com.ruomu.well.data.AppData
import com.ruomu.well.data.CheckIn
import com.ruomu.well.data.CycleConfig
import com.ruomu.well.data.DEFAULT_POINTS
import com.ruomu.well.data.DEFAULT_SETTLE
import com.ruomu.well.data.PointMiss
import com.ruomu.well.data.Task
import com.ruomu.well.data.TaskKind
import java.util.Date
import java.util.Locale
import java.util.UUID

/**
 * 积分规则。整块都是纯函数：给同样的输入永远给同样的输出，不碰存储、不碰时间源。
 * UI 只允许通过这里的函数拿分数，任何地方都不许出现写死的 2 分。
 *
 * 规则摘要：
 *  - 每条任务值 2 分；晚打卡（或补卡）1 分；漏做扣 2 分。
 *  - 总分可以负，不清零、不封顶。
 */

/** 连续打卡：current = 当前连续天数，best = 历史最长。 */
data class Streak(val current: Int, val best: Int)

/** 今日净得分 / 累计净得分。 */
data class PointSummary(val today: Double, val total: Double)

/** 全角减号，跟网页版观感一致（U+2212，不是 ASCII 的 '-'）。 */
const val MINUS_SIGN = "\u2212"

/**
 * 这条任务的截止时分。
 * 每日任务自己设了截止就用它，否则跟结算时间（一次性待办也用结算时间）。
 */
fun deadlineOf(t: Task, settle: String): String {
    if (t.kind == TaskKind.DAILY && !t.deadline.isNullOrBlank()) return t.deadline
    return settle.ifBlank { DEFAULT_SETTLE }
}

/** 实际生效的结算时间（和 WellViewModel.effectiveSettle 同口径；后台提醒也用它）。 */
fun effectiveSettleOf(d: AppData): String {
    val p = d.profile
    if (p != null && p.useCustomSettle && p.settleTime.isNotBlank()) return p.settleTime
    return d.group.settleTime.ifBlank {
        p?.settleTime?.ifBlank { DEFAULT_SETTLE } ?: DEFAULT_SETTLE
    }
}

/**
 * 这次打卡算不算「晚」。
 * 1) 补卡一定是晚的（本来就只给 1 分）。
 * 2) 找不到任务（任务已删）就不判晚，别拿看不见的规则扣人分。
 * 3) 一次性待办按到期日判：晚于到期日=晚；同一天再看时分。
 * 4) 每日任务：打卡归属日与打卡时刻的本地日期不一致（补到别的日子）=晚；否则比时分。
 */
fun isLateCheck(c: CheckIn, t: Task?, settle: String): Boolean {
    // 生成打卡时已经冻结的标签优先：之后改截止时间 / 改周期 / 改规则都不重算旧记录
    if (c.makeup) return true
    if (c.late != null) return c.late
    if (t == null) return false
    val atDate = localDateOf(c.at)
    if (t.kind == TaskKind.TODO) {
        val due = t.dueDate ?: return false
        if (atDate != due) return atDate > due
        return isHmAfter(hmOf(c.at), deadlineOf(t, settle))
    }
    if (atDate != c.date) return true
    return isHmAfter(hmOf(c.at), deadlineOf(t, settle))
}

/** 打卡能得多少分：晚 1 分，准时 2 分。 */
fun pointsForCheck(t: Task?, late: Boolean): Double = if (late) 1.0 else DEFAULT_POINTS

/** 一条打卡的实际分数：优先用快照，历史数据没快照就按老规则推（补卡 1 分，其余 2 分）。 */
fun pointsOfCheck(c: CheckIn): Double = c.points ?: (if (c.makeup) 1.0 else DEFAULT_POINTS)

/**
 * 建任务当天、且建的时候已经过了截止：那天不算漏。
 * 新任务刚建出来就被扣分说不通；补卡清单同样要把这一天排除，否则能白拿 1 分。
 */
fun bornAfterDeadline(t: Task, date: String, dl: String): Boolean =
    localDateOf(t.createdAt) == date && isHmAfter(hmOf(t.createdAt), dl)

/**
 * 找出「该扣还没扣」的漏做记录。
 *
 * 关键设计：
 *  - 一次只算新增：已有 misses 里出现过的 taskId@date 不再重复扣。
 *  - 撤销打卡不会删 misses（扣过就是扣过），所以这里以 misses 为唯一真相来源去重。
 *  - 一次性待办过期只扣一次（按 dueDate 一条），不会按天累加。
 *  - 建任务当天如果已经过了截止时间，那天不算漏（刚建出来就被扣分说不通）。
 *  - since 之前的日期一律不算，避免新用户一装就被追算历史。
 */
fun newMisses(
    tasks: List<Task>,
    checkIns: List<CheckIn>,
    misses: List<PointMiss>,
    now: Date,
    settle: String,
    since: String,
    cycleHistory: List<CycleConfig> = emptyList(),
    cycle: CycleConfig = CycleConfig(),
): List<PointMiss> {
    val today = todayStr(now)
    val has = misses.mapTo(HashSet()) { "${it.taskId}@${it.date}" }
    val checked = checkIns.mapTo(HashSet()) { "${it.taskId}@${it.date}" }
    val todoDone = checkIns.mapTo(HashSet()) { it.taskId }

    // since 必须是 yyyy-MM-dd，被改坏就退回今天，别去算一个不存在的起点
    var from = if (DATE_REGEX.matches(since)) since else today
    if (daysBetween(from, today) > 3660) from = addDays(today, -3660) // 最多回看 10 年
    if (from > today) return emptyList()

    val out = ArrayList<PointMiss>()
    val stamp = isoNow(now)

    for (t in tasks) {
        if (t.archived) continue
        // 自定义打卡周期任务按「计划日 + 当天时间」自己结算（见 [cycleNewMisses]）
        if (t.kind == TaskKind.CYCLE) continue
        val dl = deadlineOf(t, settle)

        if (t.kind == TaskKind.TODO) {
            val due = t.dueDate
            if (due.isNullOrBlank() || due < from) continue
            val past = due < today || (due == today && isPastDeadline(dl, now))
            if (!past) continue
            if (t.id in todoDone) continue
            if (has.contains("${t.id}@$due")) continue
            if (bornAfterDeadline(t, due, dl)) continue
            out += PointMiss(
                id = UUID.randomUUID().toString(),
                taskId = t.id,
                date = due,
                points = DEFAULT_POINTS,
                at = stamp,
            )
            continue
        }

        // 每日任务：从 max(since, 建任务那天) 逐天走到今天
        val born = localDateOf(t.createdAt)
        if (born > today) continue
        var date = if (born > from) born else from
        while (date <= today) {
            if (isScheduledToday(t.weekdays, date)) {
                val past = date < today || isPastDeadline(dl, now)
                val key = "${t.id}@$date"
                if (past && !checked.contains(key) && !has.contains(key) && !bornAfterDeadline(t, date, dl)) {
                    out += PointMiss(
                        id = UUID.randomUUID().toString(),
                        taskId = t.id,
                        date = date,
                        points = DEFAULT_POINTS,
                        at = stamp,
                    )
                }
            }
            date = addDays(date, 1)
        }
    }
    // 自定义打卡周期：截止 + 3 小时没打 = 超时 −2（记在计划日）
    out += cycleNewMisses(
        history = cycleHistory,
        current = cycle,
        tasks = tasks,
        checkIns = checkIns,
        misses = misses,
        now = now,
        since = since,
    )
    return out
}

/**
 * 计分。
 * 今日净分 = 今天归属的打卡分 − 今天归属的扣分；
 * 累计净分 = 全部打卡分 − 全部扣分（可以为负，不清零不封顶）。
 */
fun sumPoints(
    checkIns: List<CheckIn>,
    misses: List<PointMiss>,
    today: String = todayStr(),
): PointSummary {
    val todayEarned = checkIns.filter { it.date == today }.sumOf { pointsOfCheck(it) }
    val todayLost = misses.filter { it.date == today }.sumOf { it.points }
    val totalEarned = checkIns.sumOf { pointsOfCheck(it) }
    val totalLost = misses.sumOf { it.points }
    return PointSummary(today = todayEarned - todayLost, total = totalEarned - totalLost)
}

/**
 * 分数格式化：整数不带小数点（12），半分带一位（12.5），负数用全角减号（−2）。
 */
fun fmtPoints(n: Double): String {
    val rounded = Math.round(n * 10.0) / 10.0
    val abs = Math.abs(rounded)
    val body = if (Math.abs(abs - Math.round(abs)) < 1e-9) {
        Math.round(abs).toString()
    } else {
        String.format(Locale.US, "%.1f", abs)
    }
    return if (rounded < -1e-9) "$MINUS_SIGN$body" else body
}

/** 带符号显示：正数 +2，负数 −2，零 0。 */
fun signedPoints(n: Double): String = when {
    n > 1e-9 -> "+${fmtPoints(n)}"
    n < -1e-9 -> fmtPoints(n) // fmtPoints 自己带全角减号
    else -> "0"
}

/**
 * 连续打卡天数。
 * current：从今天往前数；今天还没打卡就从昨天开始数（今天没做完不算断）。
 * best：历史最长连续段，且至少等于 current（防止历史数据被删后出现 best < current 的怪值）。
 */
fun streakFor(
    taskId: String,
    checkIns: List<CheckIn>,
    today: String = todayStr(),
): Streak {
    val dates = checkIns.filter { it.taskId == taskId }.map { it.date }.toSortedSet()
    if (dates.isEmpty()) return Streak(0, 0)

    var cursor = if (dates.contains(today)) today else addDays(today, -1)
    var current = 0
    while (dates.contains(cursor)) {
        current++
        cursor = addDays(cursor, -1)
    }

    var best = 0
    var run = 0
    var prev: String? = null
    for (d in dates) {
        run = if (prev != null && daysBetween(prev, d) == 1) run + 1 else 1
        if (run > best) best = run
        prev = d
    }
    return Streak(current = current, best = maxOf(best, current))
}

private val DATE_REGEX = Regex("""\d{4}-\d{2}-\d{2}""")
