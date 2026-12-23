package com.ruomu.well.domain

import com.ruomu.well.data.CheckIn
import com.ruomu.well.data.CycleConfig
import com.ruomu.well.data.CycleSlot
import com.ruomu.well.data.Task
import com.ruomu.well.data.TaskKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Date
import java.util.TimeZone

/**
 * 自定义打卡周期：周期推算、提前 20h 显示、迟到 3h 窗口、超时结算、
 * 休息日与独立开关、连续天数、历史分段（改周期不追溯过去）、标签冻结。
 */
class CycleTest {
    @get:Rule
    val tzRule = TimeZoneRule()

    companion object {
        val noHistory: List<CycleConfig> = emptyList()
    }

    @Before
    fun fixTimeZone() {
        TimeZone.setDefault(TimeZone.getTimeZone(TEST_TZ))
    }

    private fun cycleTask(
        id: String = "c1",
        createdAt: String = isoAt("2026-12-01", "09:00"),
        archived: Boolean = false,
        endedAt: String? = null,
    ): Task = Task(
        id = id,
        title = "夜班巡检",
        kind = TaskKind.CYCLE,
        color = "#4f46e5",
        createdAt = createdAt,
        archived = archived,
        endedAt = endedAt,
    )

    /** 6 天循环，今天 12-21 = 第 1 天；c1 排在第 1 天 10:30。 */
    private fun cfg6(
        from: String = "2026-12-21",
        anchor: Int = 1,
        slots: List<CycleSlot> = listOf(CycleSlot(1, "c1", "10:30")),
    ): CycleConfig = CycleConfig(from = from, days = 6, anchor = anchor, slots = slots)

    // ---------- 周期推算 ----------

    @Test
    fun 周期第几天按锚点与天数差推算() {
        val c = CycleConfig(from = "2026-12-21", days = 6, anchor = 3)
        assertEquals(3, cycleDayAt(c, "2026-12-21"))
        assertEquals(4, cycleDayAt(c, "2026-12-22"))
        assertEquals(6, cycleDayAt(c, "2026-12-24"))
        assertEquals(1, cycleDayAt(c, "2026-12-25"))
        assertEquals(3, cycleDayAt(c, "2026-12-27"))
        // 生效日之前不算
        assertEquals(0, cycleDayAt(c, "2026-12-20"))
        // 未配置
        assertEquals(0, cycleDayAt(CycleConfig(), "2026-12-21"))
    }

    @Test
    fun 只列出开关开着且任务在做的安排_休息日为空() {
        val t = cycleTask()
        val c = cfg6(
            slots = listOf(
                CycleSlot(1, "c1", "10:30", enabled = true),
                CycleSlot(1, "c1", "11:00", enabled = true), // 同任务同天重复只留第一条
                CycleSlot(2, "c1", "10:30", enabled = false), // 独立开关关 = 休息
            ),
        )
        val d1 = cycleOccurrencesOn(c, listOf(t), "2026-12-21")
        assertEquals(1, d1.size)
        assertEquals("10:30", d1[0].time)
        assertEquals(1, d1[0].day)
        assertTrue(cycleOccurrencesOn(c, listOf(t), "2026-12-22").isEmpty()) // 休息日
        assertTrue(cycleOccurrencesOn(c, listOf(t), "2026-12-23").isEmpty()) // 没排班
        // 任务被归档 / 不是周期任务不算
        assertTrue(cycleOccurrencesOn(c, listOf(t.copy(archived = true)), "2026-12-21").isEmpty())
        assertTrue(cycleOccurrencesOn(c, listOf(dailyTask(id = "c1")), "2026-12-21").isEmpty())
        // 建任务之前的日子不算
        val late = cycleTask(createdAt = isoAt("2026-12-22", "09:00"))
        assertTrue(cycleOccurrencesOn(c, listOf(late), "2026-12-21").isEmpty())
    }

    @Test
    fun 一条任务排多天_每天各有自己的时间() {
        val t = cycleTask()
        val c = cfg6(
            slots = listOf(
                CycleSlot(1, "c1", "10:30"),
                CycleSlot(2, "c1", "01:30"),
                CycleSlot(3, "c1", "23:30"),
            ),
        )
        assertEquals(listOf("10:30", "01:30", "23:30"), listOf("2026-12-21", "2026-12-22", "2026-12-23")
            .flatMap { d -> cycleOccurrencesOn(c, listOf(t), d).map { it.time } })
    }

    // ---------- 显示窗口：提前 20 小时 ----------

    @Test
    fun 提前二十小时显示_截止后三小时内仍显示() {
        // 排 12-22 01:30：截止 12-22 01:30，提前 20h = 12-21 05:30 出现，窗口到 12-22 04:30
        val t = cycleTask()
        val c = cfg6(slots = listOf(CycleSlot(2, "c1", "01:30")))
        fun visibleAt(date: String, hm: String) =
            cycleVisibleAt(noHistory, c, listOf(t), localAt(date, hm)).map { it.date }

        val day = "2026-12-21"
        // 提前 20h 前一刻不显示
        assertTrue(cycleVisibleAt(noHistory, c, listOf(t), Date(localAt(day, "05:30").time - 1)).isEmpty())
        // 恰好 20h 起显示，日期仍是计划日 12-22
        assertEquals(listOf("2026-12-22"), visibleAt(day, "05:30"))
        assertEquals(listOf("2026-12-22"), visibleAt(day, "12:00"))
        // 过了自然日 12-22 凌晨但未到截止：仍显示
        assertEquals(listOf("2026-12-22"), visibleAt("2026-12-22", "01:00"))
        // 截止后 3 小时内（含边界）还在
        assertEquals(listOf("2026-12-22"), visibleAt("2026-12-22", "04:30"))
        // 超过 3 小时：从今日页移除
        assertTrue(cycleVisibleAt(noHistory, c, listOf(t), Date(localAt("2026-12-22", "04:30").time + 1000)).isEmpty())
    }

    @Test
    fun 休息日不显示() {
        val t = cycleTask()
        val c = cfg6(slots = listOf(CycleSlot(2, "c1", "01:30", enabled = false)))
        assertTrue(cycleVisibleAt(noHistory, c, listOf(t), localAt("2026-12-21", "12:00")).isEmpty())
    }

    // ---------- 迟到 / 得分 ----------

    @Test
    fun 迟到按截止时刻比较_不按自然日() {
        val t = cycleTask()
        val c = cfg6(slots = listOf(CycleSlot(1, "c1", "23:30"), CycleSlot(2, "c1", "01:30")))
        // 12-21 23:30 截止：次日 00:30 打卡虽已过自然日，但已过截止 1 小时 → 迟到 +1
        val occ = cycleOccurrenceOf(noHistory, c, listOf(t), "c1", "2026-12-21")!!
        val afterMidnight = localAt("2026-12-22", "00:30").time
        assertTrue(cycleLateAt(occ, afterMidnight))
        assertEquals(1.0, cyclePointsAt(occ, afterMidnight), 0.0)
        // 截止那一刻不算迟到
        assertFalse(cycleLateAt(occ, localAt("2026-12-21", "23:30").time))
        assertEquals(2.0, cyclePointsAt(occ, localAt("2026-12-21", "23:30").time), 0.0)
        // 过了 1 分钟算迟到
        val lateMs = localAt("2026-12-21", "23:31").time
        assertTrue(cycleLateAt(occ, lateMs))
        assertEquals(1.0, cyclePointsAt(occ, lateMs), 0.0)
        // 窗口最后一刻仍算迟到 +1
        val end = localAt("2026-12-22", "02:30").time
        assertTrue(cycleLateAt(occ, end))
        assertEquals(1.0, cyclePointsAt(occ, end), 0.0)
        // 反过来：12-22 01:30 截止，当天 01:20（自然日同一天、截止前）→ 不算迟到 +2
        val occ2 = cycleOccurrenceOf(noHistory, c, listOf(t), "c1", "2026-12-22")!!
        assertFalse(cycleLateAt(occ2, localAt("2026-12-22", "01:20").time))
        assertEquals(2.0, cyclePointsAt(occ2, localAt("2026-12-22", "01:20").time), 0.0)
        // 12-21 当天 23:50 对 12-22 01:30 那次来说还没到截止（提前打卡算计划日）+2
        assertFalse(cycleLateAt(occ2, localAt("2026-12-21", "23:50").time))
        assertEquals(2.0, cyclePointsAt(occ2, localAt("2026-12-21", "23:50").time), 0.0)
    }

    // ---------- 超时结算 ----------

    @Test
    fun 过了窗口没打卡结算超时扣两分记在计划日() {
        val t = cycleTask()
        val c = cfg6() // 12-21 10:30，窗口到 13:30
        // 窗口刚结束
        val now = Date(localAt("2026-12-21", "13:31").time)
        val ms = cycleNewMisses(noHistory, c, listOf(t), emptyList(), emptyList(), now, "2026-12-01")
        assertEquals(1, ms.size)
        assertEquals("c1", ms[0].taskId)
        assertEquals("2026-12-21", ms[0].date)
        assertEquals(2.0, ms[0].points, 0.0)
        // 窗口内不扣
        val early = Date(localAt("2026-12-21", "13:30").time)
        assertTrue(cycleNewMisses(noHistory, c, listOf(t), emptyList(), emptyList(), early, "2026-12-01").isEmpty())
    }

    @Test
    fun 超时不重复扣_已打卡不扣_建出来就过窗口不追扣() {
        val t = cycleTask()
        val c = cfg6()
        val now = Date(localAt("2026-12-21", "20:00").time)
        // 已有打卡
        val ck = listOf(checkIn(taskId = "c1", date = "2026-12-21", at = isoAt("2026-12-21", "12:00")))
        assertTrue(cycleNewMisses(noHistory, c, listOf(t), ck, emptyList(), now, "2026-12-01").isEmpty())
        // 已有扣分
        val existing = listOf(miss("m1", "c1", "2026-12-21"))
        assertTrue(cycleNewMisses(noHistory, c, listOf(t), emptyList(), existing, now, "2026-12-01").isEmpty())
        // 任务建出来时窗口已经过了（12-21 14:00 建）→ 当天不扣
        val bornLate = cycleTask(createdAt = isoAt("2026-12-21", "14:00"))
        assertTrue(cycleNewMisses(noHistory, c, listOf(bornLate), emptyList(), emptyList(), now, "2026-12-01").isEmpty())
    }

    // ---------- 连续天数 ----------

    @Test
    fun 连续天数跳过休息日_只数开关开着的计划日() {
        val t = cycleTask()
        // 6 天循环：第 1 天 10:30 做、第 2 天休息、第 3~6 天没排班
        val c = CycleConfig(
            from = "2026-12-01", days = 6, anchor = 1,
            slots = listOf(
                CycleSlot(1, "c1", "10:30", enabled = true),
                CycleSlot(2, "c1", "10:30", enabled = false),
            ),
        )
        // 计划日 12-01 / 12-07 / 12-13 都打了卡
        val ck = listOf(
            checkIn(taskId = "c1", date = "2026-12-01", at = isoAt("2026-12-01", "10:00")),
            checkIn(taskId = "c1", date = "2026-12-07", at = isoAt("2026-12-07", "10:00")),
            checkIn(taskId = "c1", date = "2026-12-13", at = isoAt("2026-12-13", "10:00")),
        )
        val now = Date(localAt("2026-12-13", "12:00").time)
        val s = cycleStreakFor(t, noHistory, c, ck, today = "2026-12-13", now = now)
        assertEquals(3, s.current) // 中间的休息/没排班日不算断
        assertEquals(3, s.best)
    }

    @Test
    fun 迟到卡算有卡_补卡不算_超时断连() {
        val t = cycleTask()
        // 每天都是第 1 天（2 天循环，只排第 1 天 10:30，第 2 天休息）
        val c = CycleConfig(from = "2026-12-01", days = 2, anchor = 1,
            slots = listOf(CycleSlot(1, "c1", "10:30", enabled = true)))
        // 12-01 正常、12-03 迟到（标签冻结 late=true）、12-05 补卡不算有卡
        val lateCk = CheckIn(
            id = "c1@2026-12-03", taskId = "c1", date = "2026-12-03",
            at = isoAt("2026-12-03", "12:00"), makeup = false, late = true,
        )
        val makeupCk = checkIn(taskId = "c1", date = "2026-12-05", at = isoAt("2026-12-05", "15:00"), makeup = true)
        val ck = listOf(
            checkIn(taskId = "c1", date = "2026-12-01", at = isoAt("2026-12-01", "10:00")),
            lateCk,
            makeupCk,
        )
        // 12-05 15:00：12-05 窗口已过（13:30）且补卡不算 → 断；best = 2（12-01、12-03）
        val now = Date(localAt("2026-12-05", "15:00").time)
        val s = cycleStreakFor(t, noHistory, c, ck, today = "2026-12-05", now = now)
        assertEquals(0, s.current)
        assertEquals(2, s.best)

        // 12-05 12:00 窗口还没结束，没卡不算断，从 12-03 往前数
        val mid = cycleStreakFor(t, noHistory, c, ck, today = "2026-12-05", now = Date(localAt("2026-12-05", "12:00").time))
        assertEquals(2, mid.current)
    }

    @Test
    fun 当前这次没到截止不算断_今天正常打卡计入() {
        val t = cycleTask()
        val c = CycleConfig(from = "2026-12-01", days = 2, anchor = 1,
            slots = listOf(CycleSlot(1, "c1", "23:30", enabled = true)))
        val ck = listOf(
            checkIn(taskId = "c1", date = "2026-12-01", at = isoAt("2026-12-01", "10:00")),
            checkIn(taskId = "c1", date = "2026-12-03", at = isoAt("2026-12-03", "10:00")),
        )
        // 12-05 早上：12-05 23:30 还没到，跳过，已有 2 次
        val morning = cycleStreakFor(t, noHistory, c, ck, today = "2026-12-05", now = Date(localAt("2026-12-05", "08:00").time))
        assertEquals(2, morning.current)
        // 12-05 打卡后 → 3
        val done = ck + checkIn(taskId = "c1", date = "2026-12-05", at = isoAt("2026-12-05", "23:00"))
        val evening = cycleStreakFor(t, noHistory, c, done, today = "2026-12-05", now = Date(localAt("2026-12-05", "23:10").time))
        assertEquals(3, evening.current)
    }

    // ---------- 历史分段：改周期不追溯过去 ----------

    @Test
    fun 改周期从保存日起生效_过去按当时那份推算() {
        // 旧：12-21 起 2 天循环、第 1 天 10:30
        val old = CycleConfig(from = "2026-12-21", days = 2, anchor = 1,
            slots = listOf(CycleSlot(1, "c1", "10:30")))
        // 新：12-23 起 4 天循环、今天=第 1 天、第 1 天 09:00
        val cur = CycleConfig(from = "2026-12-23", days = 4, anchor = 1,
            slots = listOf(CycleSlot(1, "c1", "09:00")))
        val history = listOf(old)

        assertEquals(old, cycleConfigAt(history, cur, "2026-12-22"))
        assertEquals(cur, cycleConfigAt(history, cur, "2026-12-23"))
        assertEquals("2026-12-21", cycleOccurrenceOf(history, cur, listOf(cycleTask()), "c1", "2026-12-21")?.date)
        assertEquals("10:30", cycleOccurrenceOf(history, cur, listOf(cycleTask()), "c1", "2026-12-21")?.time)
        assertNull(cycleOccurrenceOf(history, cur, listOf(cycleTask()), "c1", "2026-12-22")) // 旧周期第 2 天休息
        assertEquals("09:00", cycleOccurrenceOf(history, cur, listOf(cycleTask()), "c1", "2026-12-23")?.time)
        assertNull(cycleOccurrenceOf(history, cur, listOf(cycleTask()), "c1", "2026-12-24")) // 新周期第 2 天没排班

        // 超时结算也分段：旧段只算 12-21，新段只算 12-23
        val now = Date(localAt("2026-12-24", "12:00").time)
        val ms = cycleNewMisses(history, cur, listOf(cycleTask()), emptyList(), emptyList(), now, "2026-12-01")
        assertEquals(listOf("2026-12-21", "2026-12-23"), ms.map { it.date }.sorted())
    }

    @Test
    fun 周期任务没排班时连续为0_普通任务不走周期规则() {
        val t = cycleTask()
        val c = cfg6(slots = listOf(CycleSlot(1, "c1", "10:30")))
        val s = cycleStreakFor(t, noHistory, c, emptyList(), today = "2026-12-21", now = Date(localAt("2026-12-21", "08:00").time))
        assertEquals(0, s.current)
        assertEquals(0, s.best)
        // 非周期任务进周期连续直接 0
        val d = dailyTask(id = "d1").copy(kind = TaskKind.CYCLE)
        assertNotNull(cycleOccurrenceForTask(noHistory, c, d.copy(id = "c1"), "2026-12-21"))
        assertNull(cycleOccurrenceForTask(noHistory, c, dailyTask(id = "c1"), "2026-12-21"))
    }

    // ---------- 规范 / 边界 ----------

    @Test
    fun 时间规范化与解析() {
        assertEquals("09:05", normalizeHm("9:05"))
        assertEquals("23:59", normalizeHm("23:59"))
        assertEquals("00:00", normalizeHm("bad"))
        assertEquals(localAt("2026-12-21", "10:30").time, localTimeMs("2026-12-21", "10:30"))
        assertEquals(0L, localTimeMs("bad", "10:30"))
    }

    // ---------- 每条任务独立的周期设置（2026-12-22：不再共用循环模式） ----------

    @Test
    fun 两条任务各自独立的周期设置并存_互不影响() {
        val a = cycleTask(id = "c1")
        val b = cycleTask(id = "c2")
        val list = listOf(a, b)
        // c1 自己的设置：12-01 起 6 天循环、今天=第 1 天，第 1 天 10:30
        val cfgA = CycleConfig(
            from = "2026-12-01", days = 6, anchor = 1,
            slots = listOf(CycleSlot(1, "c1", "10:30")), modeId = "t-c1",
        )
        // c2 自己的设置：12-01 起 4 天循环、今天=第 2 天，第 2 天 08:00
        val cfgB = CycleConfig(
            from = "2026-12-01", days = 4, anchor = 2,
            slots = listOf(CycleSlot(2, "c2", "08:00")), modeId = "t-c2",
        )
        // 12-01：c1 第 1 天（做），c2 第 2 天（做）
        assertEquals("c1", cycleOccurrenceForTask(listOf(cfgA), cfgB, a, "2026-12-01")?.task?.id)
        assertNull(cycleOccurrenceForTask(listOf(cfgA), cfgB, a, "2026-12-02"))
        assertEquals("c2", cycleOccurrenceForTask(listOf(cfgA), cfgB, b, "2026-12-01")?.task?.id)
        assertNull(cycleOccurrenceForTask(listOf(cfgA), cfgB, b, "2026-12-02"))
        // 12-03：c1 第 3 天、c2 第 4 天（都没排班）
        assertTrue(cycleOccurrencesForDate(listOf(cfgA), cfgB, list, "2026-12-03").isEmpty())
        // 12-05：c1 第 5 天（无）、c2 第 2 天（做）
        assertEquals(listOf("c2"), cycleOccurrencesForDate(listOf(cfgA), cfgB, list, "2026-12-05").map { it.task.id })
    }

    @Test
    fun 改一条任务的周期只影响它自己_过去按旧快照_另一条任务不变() {
        val c1 = cycleTask(id = "c1")
        val c2 = cycleTask(id = "c2")
        // c1 旧：12-01 起 2 天循环、第 1 天 10:30
        val c1Old = CycleConfig(
            from = "2026-12-01", days = 2, anchor = 1,
            slots = listOf(CycleSlot(1, "c1", "10:30")), modeId = "t-c1",
        )
        // c1 新：12-03 起 3 天循环、今天=第 2 天，每天 09:00
        val c1New = CycleConfig(
            from = "2026-12-03", days = 3, anchor = 2,
            slots = listOf(
                CycleSlot(1, "c1", "09:00"),
                CycleSlot(2, "c1", "09:00"),
                CycleSlot(3, "c1", "09:00"),
            ),
            modeId = "t-c1",
        )
        // c2 自己的设置不受影响：12-01 起 2 天循环，第 1 天 23:00、第 2 天 22:00
        val c2Cfg = CycleConfig(
            from = "2026-12-01", days = 2, anchor = 1,
            slots = listOf(
                CycleSlot(1, "c2", "23:00"),
                CycleSlot(2, "c2", "22:00"),
            ),
            modeId = "t-c2",
        )
        val history = listOf(c1Old, c2Cfg)
        val tasks = listOf(c1, c2)
        // c1 过去（12-02，改之前）：旧周期第 2 天 → 休息
        assertNull(cycleOccurrenceForTask(history, c1New, c1, "2026-12-02"))
        // c1 12-01 仍按旧快照：10:30、第 1 天
        val c1D1 = cycleOccurrenceForTask(history, c1New, c1, "2026-12-01")
        assertEquals("10:30", c1D1?.time)
        assertEquals(1, c1D1?.day)
        // c1 12-03 起按新设置：第 2 天 09:00；12-04 第 3 天；12-05 第 1 天
        val c1D3 = cycleOccurrenceForTask(history, c1New, c1, "2026-12-03")
        assertEquals("09:00", c1D3?.time)
        assertEquals(2, c1D3?.day)
        assertEquals("09:00", cycleOccurrenceForTask(history, c1New, c1, "2026-12-04")?.time)
        assertEquals(1, cycleOccurrenceForTask(history, c1New, c1, "2026-12-05")?.day)
        // c2 完全不受 c1 改动影响：12-03 是它的第 1 天 23:00，12-04 是第 2 天 22:00
        val c2D3 = cycleOccurrenceForTask(history, c1New, c2, "2026-12-03")
        assertEquals("23:00", c2D3?.time)
        assertEquals(1, c2D3?.day)
        assertEquals("22:00", cycleOccurrenceForTask(history, c1New, c2, "2026-12-04")?.time)
        // 超时结算按各自分段：c1 12-01 旧段扣一条、12-03 新段扣一条
        val now = Date(localAt("2026-12-04", "12:00").time)
        val ms = cycleNewMisses(history, c1New, tasks, emptyList(), emptyList(), now, "2026-12-01")
        assertEquals(
            listOf("2026-12-01", "2026-12-03"),
            ms.filter { it.taskId == "c1" }.map { it.date }.sorted(),
        )
        // c2 每天都有排班：12-01、12-02、12-03 各扣一条
        assertEquals(
            listOf("2026-12-01", "2026-12-02", "2026-12-03"),
            ms.filter { it.taskId == "c2" }.map { it.date }.sorted(),
        )
    }

    @Test
    fun 同一任务的每天时间与开关各自独立() {
        val c1 = cycleTask(id = "c1")
        val own = CycleConfig(
            from = "2026-12-21", days = 3, anchor = 1,
            slots = listOf(
                CycleSlot(1, "c1", "10:30"),
                CycleSlot(2, "c1", "01:30", enabled = false),
                CycleSlot(3, "c1", "08:00"),
            ),
            modeId = "t-c1",
        )
        // 12-21 第 1 天：10:30 做
        assertEquals(listOf("10:30"), cycleOccurrencesForDate(emptyList(), own, listOf(c1), "2026-12-21").map { it.time })
        // 12-22 第 2 天：开关关（休息日），不显示
        assertTrue(cycleOccurrencesForDate(emptyList(), own, listOf(c1), "2026-12-22").isEmpty())
        // 12-23 第 3 天：08:00 做
        assertEquals(listOf("08:00"), cycleOccurrencesForDate(emptyList(), own, listOf(c1), "2026-12-23").map { it.time })
        // 连续天数：12-21 打卡 → 1（12-22 休息跳过，12-23 还在窗口内不算断）
        val ck = listOf(checkIn(taskId = "c1", date = "2026-12-21", at = isoAt("2026-12-21", "10:00")))
        val st = cycleStreakFor(c1, emptyList(), own, ck, today = "2026-12-23", now = Date(localAt("2026-12-23", "09:00").time))
        assertEquals(1, st.current)
        assertEquals(1, st.best)
    }

    // ---------- 归档任务统计 / 历史快照重发（2026-12-22 代码检查修复） ----------

    @Test
    fun 归档周期任务连续天数仍按历史算() {
        // 归档前连续打卡 3 次；归档后统计 / 最长连续仍应保留
        val ended = cycleTask(archived = true, endedAt = isoAt("2026-12-07", "12:00"))
        val c = CycleConfig(
            from = "2026-12-01", days = 2, anchor = 1,
            slots = listOf(CycleSlot(1, "c1", "10:30", enabled = true)),
        )
        val ck = listOf(
            checkIn(taskId = "c1", date = "2026-12-01", at = isoAt("2026-12-01", "10:00")),
            checkIn(taskId = "c1", date = "2026-12-03", at = isoAt("2026-12-03", "10:00")),
            checkIn(taskId = "c1", date = "2026-12-05", at = isoAt("2026-12-05", "10:00")),
        )
        val now = Date(localAt("2026-12-10", "12:00").time)
        val s = cycleStreakFor(ended, noHistory, c, ck, today = "2026-12-10", now = now)
        assertEquals(3, s.best)
        assertEquals(0, s.current)
        // 默认（今日页 / 补卡）不认归档任务；显式 includeArchived 才认
        assertNull(cycleOccurrenceForTask(noHistory, c, ended, "2026-12-01"))
        assertNotNull(cycleOccurrenceForTask(noHistory, c, ended, "2026-12-01", includeArchived = true))
    }

    @Test
    fun 重发周期快照锚点跟随今天_同模式其他任务不错位() {
        // 旧共享模式：12-01 起 5 天循环、锚点 1；12-03 是第 3 天
        val old = CycleConfig(
            from = "2026-12-01", days = 5, anchor = 1,
            slots = listOf(
                CycleSlot(1, "c1", "10:00"),
                CycleSlot(2, "c2", "08:00"),
                CycleSlot(3, "c2", "09:00"),
            ),
        )
        assertEquals(3, cycleDayAt(old, "2026-12-03"))
        // 从 12-03 起摘掉 c1 重发：锚点必须是 3（今天仍是第 3 天，明天第 4 天），不能还留 1
        val reissued = cycleReissueFrom(old, "2026-12-03", old.slots.filterNot { it.taskId == "c1" })
        assertEquals("2026-12-03", reissued.from)
        assertEquals(3, reissued.anchor)
        assertEquals(3, cycleDayAt(reissued, "2026-12-03"))
        assertEquals(4, cycleDayAt(reissued, "2026-12-04"))
        val c2 = cycleTask(id = "c2")
        assertEquals("09:00", cycleOccurrenceForTask(emptyList(), reissued, c2, "2026-12-03")?.time)
        assertNull(cycleOccurrenceForTask(emptyList(), reissued, c2, "2026-12-04"))
    }
}
