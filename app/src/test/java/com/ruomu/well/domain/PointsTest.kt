package com.ruomu.well.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.TimeZone

/**
 * 打卡是否算晚 / 分值 / 汇总 / 格式化。对应任务判据 7~9 与 18~20。
 */
class PointsTest {
    // 改了全局默认时区就要还回去，否则后面跑的类全在别人留下的时区里
    @get:Rule
    val tzRule = TimeZoneRule()


    @Before
    fun fixTimeZone() {
        TimeZone.setDefault(TimeZone.getTimeZone(TEST_TZ))
    }

    // ---------------------------------------------------------- 判据 7

    @Test
    fun isLateCheck_每日任务22点打卡截止23点不算晚() {
        val c = checkIn(taskId = "d1", date = "2026-12-03", at = isoAt("2026-12-03", "22:00"))
        assertFalse(isLateCheck(c, dailyTask(), SETTLE))
    }

    @Test
    fun isLateCheck_每日任务23点01算晚() {
        val c = checkIn(taskId = "d1", date = "2026-12-03", at = isoAt("2026-12-03", "23:01"))
        assertTrue(isLateCheck(c, dailyTask(), SETTLE))
    }

    @Test
    fun isLateCheck_任务自带截止时间优先于结算时间() {
        // 任务设了 22:00，那 22:30 就算晚
        val c = checkIn(taskId = "d1", date = "2026-12-03", at = isoAt("2026-12-03", "22:30"))
        assertTrue(isLateCheck(c, dailyTask(deadline = "22:00"), SETTLE))
        assertFalse(isLateCheck(c, dailyTask(deadline = "23:00"), SETTLE))
    }

    @Test
    fun isLateCheck_补卡恒为晚() {
        // 早上 9 点补当天，时分一点也不晚，但补卡标记必须判晚
        val c = checkIn(
            taskId = "d1",
            date = "2026-12-03",
            at = isoAt("2026-12-03", "09:00"),
            makeup = true,
        )
        assertTrue(isLateCheck(c, dailyTask(), SETTLE))
    }

    @Test
    fun isLateCheck_打卡归属日与本地日期不一致算晚() {
        // 12-03 凌晨 01:00 补 12-02 的卡
        val c = checkIn(taskId = "d1", date = "2026-12-02", at = isoAt("2026-12-03", "01:00"))
        assertTrue(isLateCheck(c, dailyTask(), SETTLE))
    }

    @Test
    fun isLateCheck_任务为null时不判晚() {
        val c = checkIn(taskId = "gone", date = "2026-12-03", at = isoAt("2026-12-03", "23:59"))
        assertFalse(isLateCheck(c, null, SETTLE))
    }

    // ---------------------------------------------------------- 判据 8

    @Test
    fun isLateCheck_待办晚于到期日算晚() {
        val c = checkIn(taskId = "t1", date = "2026-12-04", at = isoAt("2026-12-04", "12:00"))
        assertTrue(isLateCheck(c, todoTask(dueDate = "2026-12-03"), SETTLE))
    }

    @Test
    fun isLateCheck_待办到期日当天看时分() {
        val t = todoTask(dueDate = "2026-12-03")
        val early = checkIn(taskId = "t1", date = "2026-12-03", at = isoAt("2026-12-03", "22:00"))
        val late = checkIn(taskId = "t1", date = "2026-12-03", at = isoAt("2026-12-03", "23:30"))
        assertFalse(isLateCheck(early, t, SETTLE))
        assertTrue(isLateCheck(late, t, SETTLE))
    }

    @Test
    fun isLateCheck_待办无到期日不算晚() {
        val c = checkIn(taskId = "t1", date = "2026-12-20", at = isoAt("2026-12-20", "12:00"))
        assertFalse(isLateCheck(c, todoTask(dueDate = null), SETTLE))
    }

    @Test
    fun isLateCheck_待办提前完成不算晚() {
        val c = checkIn(taskId = "t1", date = "2026-12-02", at = isoAt("2026-12-02", "12:00"))
        assertFalse(isLateCheck(c, todoTask(dueDate = "2026-12-03"), SETTLE))
    }

    // ---------------------------------------------------------- 判据 9

    @Test
    fun deadlineOf_每日任务自带截止优先_待办一律用结算时间() {
        // 每日任务设了截止就用它，否则跟结算时间
        assertEquals("22:00", deadlineOf(dailyTask(deadline = "22:00"), "21:00"))
        assertEquals("21:00", deadlineOf(dailyTask(deadline = null), "21:00"))
        // 结算时间为空要兜底 23:00，不能变成空字符串去比分钟
        assertEquals("23:00", deadlineOf(dailyTask(deadline = null), ""))
        // 一次性待办即使误填了 deadline 也只看结算时间
        assertEquals("21:00", deadlineOf(todoTask().copy(deadline = "09:00"), "21:00"))
    }

    @Test
    fun pointsForCheck_按时2分迟到1分() {
        assertEquals(2.0, pointsForCheck(dailyTask(), false), 0.0)
        assertEquals(1.0, pointsForCheck(dailyTask(), true), 0.0)
        // 任务已删也要给分（用户已经做了）
        assertEquals(2.0, pointsForCheck(null, false), 0.0)
        assertEquals(1.0, pointsForCheck(null, true), 0.0)
    }

    @Test
    fun pointsOfCheck_有快照用快照无快照按补卡推() {
        assertEquals(1.5, pointsOfCheck(checkIn(points = 1.5)), 0.0)
        assertEquals(2.0, pointsOfCheck(checkIn(points = null, makeup = false)), 0.0)
        assertEquals(1.0, pointsOfCheck(checkIn(points = null, makeup = true)), 0.0)
        // 快照优先于 makeup 推断
        assertEquals(2.0, pointsOfCheck(checkIn(points = 2.0, makeup = true)), 0.0)
    }

    // ---------------------------------------------------------- 判据 18

    @Test
    fun sumPoints_今日与累计分别正确() {
        val today = "2026-12-03"
        val checkIns = listOf(
            checkIn(taskId = "d1", date = "2026-12-03", at = isoAt("2026-12-03", "20:00"), points = 2.0),
            checkIn(taskId = "d2", date = "2026-12-03", at = isoAt("2026-12-03", "21:00"), points = 1.0),
            checkIn(taskId = "d1", date = "2026-12-02", at = isoAt("2026-12-02", "20:00"), points = 2.0),
        )
        val misses = listOf(
            miss("m1", "d3", "2026-12-03", 2.0),
            miss("m2", "d1", "2026-11-30", 2.0),
            miss("m3", "d2", "2026-11-29", 2.0),
        )
        val s = sumPoints(checkIns, misses, today)
        // 今日：2 + 1 - 2 = 1
        assertEquals(1.0, s.today, 1e-9)
        // 累计：2 + 1 + 2 - 2 - 2 - 2 = -1
        assertEquals(-1.0, s.total, 1e-9)
    }

    @Test
    fun sumPoints_累计可以为负不清零() {
        val today = "2026-12-03"
        val s = sumPoints(
            checkIns = emptyList(),
            misses = listOf(miss("m1", "d1", today, 2.0), miss("m2", "d2", today, 2.0)),
            today = today,
        )
        assertEquals(-4.0, s.today, 1e-9)
        assertEquals(-4.0, s.total, 1e-9)
        assertTrue(s.total < 0)
    }

    @Test
    fun sumPoints_空数据为0() {
        val s = sumPoints(emptyList(), emptyList(), "2026-12-03")
        assertEquals(0.0, s.today, 0.0)
        assertEquals(0.0, s.total, 0.0)
    }

    // ---------------------------------------------------------- 判据 19

    @Test
    fun fmtPoints_整数不带小数负数用全角减号() {
        assertEquals("12", fmtPoints(12.0))
        assertEquals("12.5", fmtPoints(12.5))
        assertEquals("0", fmtPoints(0.0))
        assertEquals("−2", fmtPoints(-2.0))
        assertEquals("−12.5", fmtPoints(-12.5))
        // 负号必须是全角 U+2212，不是 ASCII 的 '-'
        assertEquals("\u2212", MINUS_SIGN)
        assertEquals("\u2212", fmtPoints(-2.0).substring(0, 1))
        assertNotEquals("-2", fmtPoints(-2.0))
    }

    // ---------------------------------------------------------- 判据 20

    @Test
    fun signedPoints_带符号显示() {
        assertEquals("+2", signedPoints(2.0))
        assertEquals("−3", signedPoints(-3.0))
        assertEquals("0", signedPoints(0.0))
        assertEquals("+12.5", signedPoints(12.5))
        assertEquals("\u2212", signedPoints(-3.0).substring(0, 1))
        assertNotEquals("-3", signedPoints(-3.0))
    }
}
