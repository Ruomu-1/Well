package com.ruomu.well.domain

import com.ruomu.well.data.CheckIn
import com.ruomu.well.data.CycleConfig
import com.ruomu.well.data.REMINDER_MAX_MINUTES
import com.ruomu.well.data.REMINDER_MIN_MINUTES
import com.ruomu.well.data.Task
import com.ruomu.well.data.TaskKind
import java.util.Date

/**
 * 「任务快结束前提醒」。
 *
 * 纯函数：给同样的任务 / 打卡 / 时间，永远算出同样的提醒时刻，方便 JVM 单测。
 * Android 侧的闹钟与通知在 `service/TaskReminder.kt`。
 *
 * 规则（用户 2026-12-22 定）：
 *  - 只提醒每日任务（当天排班 + 自己的截止时间）和自定义周期任务（当天这次排班的截止时刻）；
 *    一次性待办没有时刻，不提醒。
 *  - 已打卡、已结束、休息日、已过截止的都不提醒。
 *  - 提前多久是全局设置（分钟），默认 15；可选 5/10/15/30/60，也可自己填 1..720。
 *  - 每个任务每天只提醒一次（按 `taskId|date` 去重）；
 *    开启 / 改设置时如果已经进入提前窗口且还没到截止，立刻补发一次。
 */

/** 把提前分钟数夹到允许范围（1..720）。 */
fun clampReminderMinutes(minutes: Int): Int =
    minutes.coerceIn(REMINDER_MIN_MINUTES, REMINDER_MAX_MINUTES)

/** 提醒去重键：同一条任务同一天只提醒一次。 */
fun reminderKey(taskId: String, date: String): String = "$taskId|$date"

/** 从去重键里取出日期部分（格式不对返回空串）。 */
fun reminderKeyDate(key: String): String = key.substringAfterLast('|', "")

/** 一条该提醒的任务。[triggerMs] = 截止时刻提前 [leadMinutes] 分钟。 */
data class ReminderEvent(
    val taskId: String,
    val title: String,
    val date: String,
    val deadlineHm: String,
    val deadlineMs: Long,
    val triggerMs: Long,
) {
    val key: String get() = reminderKey(taskId, date)
}

/**
 * [date] 这天该提醒的任务（截止时刻还没过、按截止时刻升序）。
 *
 * - 每日任务：当天排班（[isScheduledToday]）、还没打卡；截止时间取 [deadlineOf]。
 * - 周期任务：当天这次排班（休息日 / 已结束 / 开关关着都不在结果里）、还没打卡。
 * - 一次性待办不提醒。
 */
fun reminderEventsOn(
    tasks: List<Task>,
    checkIns: List<CheckIn>,
    cycleHistory: List<CycleConfig>,
    cycle: CycleConfig,
    settle: String,
    date: String,
    leadMinutes: Int,
    nowMs: Long,
): List<ReminderEvent> {
    val leadMs = clampReminderMinutes(leadMinutes) * 60_000L
    val done = HashSet<String>()
    for (c in checkIns) {
        if (c.date == date) done.add(c.taskId)
    }
    val out = ArrayList<ReminderEvent>()
    for (t in tasks) {
        if (t.archived || t.kind != TaskKind.DAILY) continue
        if (!isScheduledToday(t.weekdays, date)) continue
        if (t.id in done) continue
        val hm = normalizeHm(deadlineOf(t, settle))
        val dl = localTimeMs(date, hm)
        if (dl <= 0L || dl <= nowMs) continue
        out += ReminderEvent(
            taskId = t.id,
            title = t.title,
            date = date,
            deadlineHm = hm,
            deadlineMs = dl,
            triggerMs = dl - leadMs,
        )
    }
    for (occ in cycleOccurrencesForDate(cycleHistory, cycle, tasks, date)) {
        if (occ.task.id in done) continue
        val dl = occ.deadlineMs
        if (dl <= 0L || dl <= nowMs) continue
        out += ReminderEvent(
            taskId = occ.task.id,
            title = occ.task.title,
            date = date,
            deadlineHm = occ.time,
            deadlineMs = dl,
            triggerMs = dl - leadMs,
        )
    }
    return out
        .distinctBy { it.key }
        .sortedWith(compareBy<ReminderEvent> { it.deadlineMs }.thenBy { it.taskId })
}

/**
 * 此刻该立刻发的提醒：已进入提前窗口（[ReminderEvent.triggerMs] <= now）、
 * 还没到截止、且去重集合里没有。按截止时刻升序。
 */
fun dueRemindersNow(
    tasks: List<Task>,
    checkIns: List<CheckIn>,
    cycleHistory: List<CycleConfig>,
    cycle: CycleConfig,
    settle: String,
    leadMinutes: Int,
    nowMs: Long,
    firedKeys: Set<String>,
): List<ReminderEvent> {
    val today = todayStr(Date(nowMs))
    val out = ArrayList<ReminderEvent>()
    // 提前最多 720 分钟（12 小时），此刻还没到截止的提醒最远只落在明天
    for (offset in 0..1) {
        val date = addDays(today, offset)
        for (e in reminderEventsOn(tasks, checkIns, cycleHistory, cycle, settle, date, leadMinutes, nowMs)) {
            if (e.key in firedKeys) continue
            if (e.triggerMs <= nowMs) out += e
        }
    }
    return out.sortedWith(compareBy<ReminderEvent> { it.deadlineMs }.thenBy { it.taskId })
}

/** 下一次该响的闹钟时刻（严格晚于 [nowMs]、且没发过）；没有返回 null。 */
fun nextReminderTrigger(
    tasks: List<Task>,
    checkIns: List<CheckIn>,
    cycleHistory: List<CycleConfig>,
    cycle: CycleConfig,
    settle: String,
    leadMinutes: Int,
    nowMs: Long,
    firedKeys: Set<String>,
): Long? {
    val today = todayStr(Date(nowMs))
    var best: Long? = null
    // 往后看三天足够覆盖「最大提前 12 小时」跨到明天 / 后天凌晨的触发点
    for (offset in 0..2) {
        val date = addDays(today, offset)
        for (e in reminderEventsOn(tasks, checkIns, cycleHistory, cycle, settle, date, leadMinutes, nowMs)) {
            if (e.key in firedKeys) continue
            if (e.triggerMs > nowMs && (best == null || e.triggerMs < best)) best = e.triggerMs
        }
    }
    return best
}

/** 通知里的「还剩多久」：向上取整到分钟，满 1 小时显示小时 + 分钟。 */
fun reminderRemainText(remainMs: Long): String {
    val mins = ((remainMs.coerceAtLeast(0L) + 59_999L) / 60_000L).toInt().coerceAtLeast(1)
    val h = mins / 60
    val m = mins % 60
    return when {
        h <= 0 -> "$mins 分钟"
        m == 0 -> "$h 小时"
        else -> "$h 小时 $m 分钟"
    }
}

/** 系统通知标题。 */
fun reminderNotifyTitle(): String = "任务快结束了"

/** 系统通知正文：任务名 + 截止 + 还剩多久。 */
fun reminderNotifyText(e: ReminderEvent, nowMs: Long): String =
    "「${e.title}」${e.deadlineHm} 截止，还有 ${reminderRemainText(e.deadlineMs - nowMs)}，还没打卡"
