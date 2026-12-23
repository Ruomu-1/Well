package com.ruomu.well.domain

import com.ruomu.well.data.AppData
import com.ruomu.well.data.CycleConfig
import com.ruomu.well.data.CycleSlot
import com.ruomu.well.data.Profile
import com.ruomu.well.data.Task
import com.ruomu.well.data.TaskKind
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * 任务快结束前提醒（2026-12-22）：提前窗口、排班 / 打卡 / 归档 / 类型过滤、
 * 跨天触发、去重键与通知文案。
 */
class RemindersTest {
    @get:Rule
    val tzRule = TimeZoneRule()

    @Before
    fun fixTimeZone() {
        TimeZone.setDefault(TimeZone.getTimeZone(TEST_TZ))
    }

    private fun ms(date: String, hm: String): Long = localAt(date, hm).time

    private fun cycleTask(
        id: String = "c1",
        archived: Boolean = false,
        endedAt: String? = null,
    ): Task = Task(
        id = id,
        title = "夜班巡检",
        kind = TaskKind.CYCLE,
        color = "#4f46e5",
        createdAt = isoAt("2026-12-01", "09:00"),
        archived = archived,
        endedAt = endedAt,
    )

    private fun cfg(
        days: Int = 6,
        anchor: Int = 1,
        slots: List<CycleSlot> = listOf(CycleSlot(1, "c1", "10:30", enabled = true)),
    ): CycleConfig = CycleConfig(
        from = "2026-12-21",
        days = days,
        anchor = anchor,
        slots = slots,
        modeId = "t-c1",
    )

    // ---------- 哪些任务提醒 ----------

    @Test
    fun 每日任务按当天截止时间提前分钟提醒() {
        val t = dailyTask(id = "d1", deadline = "10:30")
        val now = ms("2026-12-23", "09:00")
        val ev = reminderEventsOn(
            tasks = listOf(t),
            checkIns = emptyList(),
            cycleHistory = emptyList(),
            cycle = CycleConfig(),
            settle = SETTLE,
            date = "2026-12-23",
            leadMinutes = 15,
            nowMs = now,
        )
        assertEquals(1, ev.size)
        assertEquals("d1", ev[0].taskId)
        assertEquals("10:30", ev[0].deadlineHm)
        assertEquals(ms("2026-12-23", "10:30"), ev[0].deadlineMs)
        assertEquals(ms("2026-12-23", "10:15"), ev[0].triggerMs)
        assertEquals("d1|2026-12-23", ev[0].key)
    }

    @Test
    fun 没设截止时间的每日任务跟随结算时间_自定义结算也生效() {
        val d = AppData(profile = Profile(useCustomSettle = true, settleTime = "21:00"))
        val ev = reminderEventsOn(
            tasks = listOf(dailyTask(id = "d1", deadline = null)),
            checkIns = emptyList(),
            cycleHistory = emptyList(),
            cycle = CycleConfig(),
            settle = effectiveSettleOf(d),
            date = "2026-12-23",
            leadMinutes = 30,
            nowMs = ms("2026-12-23", "09:00"),
        )
        assertEquals("21:00", ev.single().deadlineHm)
        assertEquals(ms("2026-12-23", "20:30"), ev.single().triggerMs)
    }

    @Test
    fun 已打卡_已结束_未排班_一次性待办_已过截止都不提醒() {
        val date = "2026-12-23"
        val todayWd = weekdayOf(date)
        val otherWd = (todayWd + 1) % 7
        val tasks = listOf(
            dailyTask(id = "checked", deadline = "10:30"),
            dailyTask(id = "archived", deadline = "10:30", archived = true, endedAt = isoAt("2026-12-20", "12:00")),
            dailyTask(id = "otherDay", deadline = "10:30", weekdays = listOf(otherWd)),
            todoTask(id = "todo", dueDate = date),
            dailyTask(id = "past", deadline = "09:30"),
            dailyTask(id = "ok", deadline = "11:00", weekdays = listOf(todayWd)),
        )
        val ck = listOf(checkIn(taskId = "checked", date = date))
        val ev = reminderEventsOn(
            tasks = tasks,
            checkIns = ck,
            cycleHistory = emptyList(),
            cycle = CycleConfig(),
            settle = SETTLE,
            date = date,
            leadMinutes = 15,
            nowMs = ms(date, "10:00"),
        )
        assertEquals(listOf("ok"), ev.map { it.taskId })
    }

    @Test
    fun 周期任务按当天排班提醒_休息日和已打卡不提醒() {
        val date = "2026-12-21" // 第 1 天
        val now = ms(date, "10:00")
        val t = cycleTask()
        val ev = reminderEventsOn(
            tasks = listOf(t),
            checkIns = emptyList(),
            cycleHistory = emptyList(),
            cycle = cfg(),
            settle = SETTLE,
            date = date,
            leadMinutes = 10,
            nowMs = now,
        )
        assertEquals(1, ev.size)
        assertEquals("c1", ev[0].taskId)
        assertEquals("10:30", ev[0].deadlineHm)
        assertEquals(ms(date, "10:20"), ev[0].triggerMs)

        // 当天已打卡：不提醒
        assertTrue(
            reminderEventsOn(
                tasks = listOf(t),
                checkIns = listOf(checkIn(taskId = "c1", date = date)),
                cycleHistory = emptyList(),
                cycle = cfg(),
                settle = SETTLE,
                date = date,
                leadMinutes = 10,
                nowMs = now,
            ).isEmpty(),
        )
        // 休息日（开关关着）：不提醒
        assertTrue(
            reminderEventsOn(
                tasks = listOf(t),
                checkIns = emptyList(),
                cycleHistory = emptyList(),
                cycle = cfg(slots = listOf(CycleSlot(1, "c1", "10:30", enabled = false))),
                settle = SETTLE,
                date = date,
                leadMinutes = 10,
                nowMs = now,
            ).isEmpty(),
        )
        // 第 2 天没有这条任务的排班：不提醒
        assertTrue(
            reminderEventsOn(
                tasks = listOf(t),
                checkIns = emptyList(),
                cycleHistory = emptyList(),
                cycle = cfg(),
                settle = SETTLE,
                date = "2026-12-22",
                leadMinutes = 10,
                nowMs = ms("2026-12-22", "10:00"),
            ).isEmpty(),
        )
    }

    @Test
    fun 归档的周期任务不提醒() {
        val date = "2026-12-21"
        val ended = cycleTask(archived = true, endedAt = isoAt("2026-12-20", "12:00"))
        assertTrue(
            reminderEventsOn(
                tasks = listOf(ended),
                checkIns = emptyList(),
                cycleHistory = emptyList(),
                cycle = cfg(),
                settle = SETTLE,
                date = date,
                leadMinutes = 10,
                nowMs = ms(date, "10:00"),
            ).isEmpty(),
        )
    }

    // ---------- 立刻补发 / 下一次 / 去重 ----------

    @Test
    fun 进入提前窗口立刻补发_没到窗口和已发过都不发() {
        val t = dailyTask(id = "d1", deadline = "10:30")
        val date = "2026-12-23"
        fun due(now: String, fired: Set<String> = emptySet()) = dueRemindersNow(
            tasks = listOf(t),
            checkIns = emptyList(),
            cycleHistory = emptyList(),
            cycle = CycleConfig(),
            settle = SETTLE,
            leadMinutes = 15,
            nowMs = ms(date, now),
            firedKeys = fired,
        )
        assertTrue(due("10:14").isEmpty()) // 还没到提前窗口
        assertEquals(listOf("d1"), due("10:15").map { it.taskId }) // 刚到窗口
        assertEquals(listOf("d1"), due("10:29").map { it.taskId }) // 窗口内
        assertTrue(due("10:30").isEmpty()) // 已到截止
        assertTrue(due("10:20", setOf("d1|2026-12-23")).isEmpty()) // 当天已提醒过
    }

    @Test
    fun 跨天提前提醒_明天凌晨截止今晚就进入窗口() {
        // 明天 00:20 截止，提前 60 分钟 → 今天 23:20 触发
        val t = dailyTask(id = "d1", deadline = "00:20")
        val ev = dueRemindersNow(
            tasks = listOf(t),
            checkIns = emptyList(),
            cycleHistory = emptyList(),
            cycle = CycleConfig(),
            settle = SETTLE,
            leadMinutes = 60,
            nowMs = ms("2026-12-23", "23:30"),
            firedKeys = emptySet(),
        )
        assertEquals(1, ev.size)
        assertEquals("2026-12-24", ev[0].date)
        assertEquals("d1|2026-12-24", ev[0].key)
        assertEquals(ms("2026-12-23", "23:20"), ev[0].triggerMs)
    }

    @Test
    fun 下一次触发取最近一条_跳过已提醒的() {
        val date = "2026-12-23"
        val tasks = listOf(
            dailyTask(id = "early", deadline = "09:00"),
            dailyTask(id = "late", deadline = "10:30"),
        )
        fun next(now: String, fired: Set<String> = emptySet()) = nextReminderTrigger(
            tasks = tasks,
            checkIns = emptyList(),
            cycleHistory = emptyList(),
            cycle = CycleConfig(),
            settle = SETTLE,
            leadMinutes = 15,
            nowMs = ms(date, now),
            firedKeys = fired,
        )
        assertEquals(ms(date, "08:45"), next("08:00"))
        assertEquals(ms(date, "10:15"), next("08:50"))
        assertEquals(ms(date, "10:15"), next("08:50", setOf("early|2026-12-23")))
        // 今天的都发过了，下一次滚到明天最早那条
        assertEquals(ms("2026-12-24", "08:45"), next("10:20", setOf("early|2026-12-23", "late|2026-12-23")))
    }

    @Test
    fun 下一次触发会看到明天的任务() {
        // 今天 22:00，明天 08:00 截止的每日任务提前 60 分钟 → 明天 07:00
        val t = dailyTask(id = "d1", deadline = "08:00")
        val n = nextReminderTrigger(
            tasks = listOf(t),
            checkIns = emptyList(),
            cycleHistory = emptyList(),
            cycle = CycleConfig(),
            settle = SETTLE,
            leadMinutes = 60,
            nowMs = ms("2026-12-23", "22:00"),
            firedKeys = emptySet(),
        )
        assertEquals(ms("2026-12-24", "07:00"), n)
    }

    // ---------- 分钟范围与文案 ----------

    @Test
    fun 分钟数夹在1到720之间() {
        assertEquals(1, clampReminderMinutes(0))
        assertEquals(1, clampReminderMinutes(-5))
        assertEquals(720, clampReminderMinutes(721))
        assertEquals(90, clampReminderMinutes(90))
    }

    @Test
    fun 通知文案带任务名_截止时刻和剩余时间() {
        assertEquals("15 分钟", reminderRemainText(15 * 60_000L))
        assertEquals("1 分钟", reminderRemainText(0L))
        assertEquals("1 分钟", reminderRemainText(30_000L))
        assertEquals("1 小时", reminderRemainText(60 * 60_000L))
        assertEquals("1 小时 30 分钟", reminderRemainText(90 * 60_000L))
        val e = reminderEventsOn(
            tasks = listOf(dailyTask(id = "d1", deadline = "10:30").copy(title = "晨跑")),
            checkIns = emptyList(),
            cycleHistory = emptyList(),
            cycle = CycleConfig(),
            settle = SETTLE,
            date = "2026-12-23",
            leadMinutes = 15,
            nowMs = ms("2026-12-23", "09:00"),
        ).single()
        assertEquals("任务快结束了", reminderNotifyTitle())
        assertEquals("「晨跑」10:30 截止，还有 1 小时 30 分钟，还没打卡", reminderNotifyText(e, ms("2026-12-23", "09:00")))
    }
}
