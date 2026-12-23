package com.ruomu.well.domain

import com.ruomu.well.data.CheckIn
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.TimeZone

/**
 * 连续打卡天数。对应任务判据 21。
 */
class StreakTest {
    // 改了全局默认时区就要还回去，否则后面跑的类全在别人留下的时区里
    @get:Rule
    val tzRule = TimeZoneRule()


    @Before
    fun fixTimeZone() {
        TimeZone.setDefault(TimeZone.getTimeZone(TEST_TZ))
    }

    private fun checks(vararg dates: String, taskId: String = "d1"): List<CheckIn> =
        dates.map { checkIn(taskId = taskId, date = it, at = isoAt(it, "20:00")) }

    @Test
    fun 连续三天含今天_current为3() {
        val s = streakFor("d1", checks("2026-12-01", "2026-12-02", "2026-12-03"), today = "2026-12-03")
        assertEquals(3, s.current)
        assertEquals(3, s.best)
    }

    @Test
    fun 今天还没打卡但昨天起连续三天_current为3() {
        val s = streakFor("d1", checks("2026-12-01", "2026-12-02", "2026-12-03"), today = "2026-12-04")
        assertEquals(3, s.current)
        assertEquals(3, s.best)
    }

    @Test
    fun 中间断档_current与best各自正确() {
        // 12-01~03 连三天，12-04 断了，12-05 重新开始
        val s = streakFor(
            "d1",
            checks("2026-12-01", "2026-12-02", "2026-12-03", "2026-12-05"),
            today = "2026-12-05",
        )
        assertEquals(1, s.current)
        assertEquals(3, s.best)
    }

    @Test
    fun 今天断档则从昨天开始数() {
        // 今天 12-06 没打卡，昨天 12-05 有 → current 从昨天开始数 = 1
        val s = streakFor(
            "d1",
            checks("2026-12-01", "2026-12-02", "2026-12-03", "2026-12-05"),
            today = "2026-12-06",
        )
        assertEquals(1, s.current)
        assertEquals(3, s.best)
    }

    @Test
    fun 没有打卡记录时都是0() {
        val s = streakFor("d1", emptyList(), today = "2026-12-03")
        assertEquals(0, s.current)
        assertEquals(0, s.best)
    }

    @Test
    fun 只统计指定任务() {
        val mix = checks("2026-12-01", "2026-12-02", "2026-12-03") +
            checks("2026-12-01", "2026-12-03", taskId = "d2")
        val s1 = streakFor("d1", mix, today = "2026-12-03")
        assertEquals(3, s1.current)
        assertEquals(3, s1.best)
        val s2 = streakFor("d2", mix, today = "2026-12-03")
        assertEquals(1, s2.current) // 12-02 缺 → 从 12-03 起只有 1 天
        assertEquals(1, s2.best)
    }
}
