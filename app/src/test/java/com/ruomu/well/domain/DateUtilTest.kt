package com.ruomu.well.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.TimeZone

/**
 * 日期纯函数测试。对应任务判据 1~6。
 * 时区固定 Asia/Shanghai（UTC+8），不依赖构建机配置。
 */
class DateUtilTest {
    // 改了全局默认时区就要还回去，否则后面跑的类全在别人留下的时区里
    @get:Rule
    val tzRule = TimeZoneRule()


    @Before
    fun fixTimeZone() {
        TimeZone.setDefault(TimeZone.getTimeZone(TEST_TZ))
    }

    // ---------------------------------------------------------- 判据 1

    @Test
    fun localDateOf_按本地时区归日而不是UTC截前10位() {
        // 2026-12-02T16:30Z == 本地 2026-12-03 00:30
        assertEquals("2026-12-03", localDateOf("2026-12-02T16:30:00.000Z"))
        // 反证：直接截字符串只能拿到 12-02，说明本用例真的能区分两种实现
        assertNotEquals("2026-12-02", localDateOf("2026-12-02T16:30:00.000Z"))
        // 本地 07:59 仍算当天（这是「早上 8 点前被算成前一天」的历史 bug 点）
        assertEquals("2026-12-03", localDateOf("2026-12-02T23:59:00.000Z"))
        // 带偏移的写法（isoNow 就是这种）
        assertEquals("2026-12-03", localDateOf("2026-12-03T00:00:00.000+08:00"))
        // 坏数据不崩，返回空串
        assertEquals("", localDateOf(null))
        assertEquals("", localDateOf(""))
    }

    // ---------------------------------------------------------- 判据 2

    @Test
    fun addDays_跨月跨年正负都对() {
        assertEquals("2026-02-01", addDays("2026-01-31", 1))
        assertEquals("2026-02-28", addDays("2026-03-01", -1))
        assertEquals("2027-01-01", addDays("2026-12-31", 1))
        assertEquals("2025-12-31", addDays("2026-01-01", -1))
        // 闰年 2 月
        assertEquals("2028-02-29", addDays("2028-02-28", 1))
        assertEquals("2028-02-28", addDays("2028-02-29", -1))
        // 原地与多天
        assertEquals("2026-12-03", addDays("2026-12-03", 0))
        assertEquals("2026-12-10", addDays("2026-12-03", 7))
    }

    // ---------------------------------------------------------- 判据 3

    @Test
    fun daysBetween_正向反向与零() {
        assertEquals(2, daysBetween("2026-12-01", "2026-12-03"))
        assertEquals(-2, daysBetween("2026-12-03", "2026-12-01"))
        assertEquals(0, daysBetween("2026-12-03", "2026-12-03"))
        assertEquals(31, daysBetween("2026-12-01", "2027-01-01"))
    }

    // ---------------------------------------------------------- 判据 4

    @Test
    fun isScheduledToday_空列表表示每天() {
        // 先自证基准日期的星期，避免用例本身建立在错误的日历假设上
        assertEquals(4, weekdayOf("2026-12-03")) // 周四
        assertEquals(0, weekdayOf("2026-12-06")) // 周日
        assertTrue(isScheduledToday(emptyList(), "2026-12-03"))
        assertTrue(isScheduledToday(emptyList(), "2026-12-06"))
    }

    @Test
    fun isScheduledToday_只勾周日时周日出现周一不出现() {
        assertEquals(0, weekdayOf("2026-12-06")) // 周日
        assertEquals(1, weekdayOf("2026-12-07")) // 周一
        assertTrue(isScheduledToday(listOf(0), "2026-12-06"))
        assertFalse(isScheduledToday(listOf(0), "2026-12-07"))
        // 多选：周一 + 周三
        assertFalse(isScheduledToday(listOf(1, 3), "2026-12-06"))
        assertTrue(isScheduledToday(listOf(1, 3), "2026-12-07"))
        assertTrue(isScheduledToday(listOf(1, 3), "2026-12-09"))
    }

    // ---------------------------------------------------------- 判据 5

    @Test
    fun isPastDeadline_严格大于才算过点() {
        assertFalse(isPastDeadline("23:00", localAt("2026-12-03", "22:59")))
        assertFalse(isPastDeadline("23:00", localAt("2026-12-03", "23:00"))) // 整点不算过
        assertTrue(isPastDeadline("23:00", localAt("2026-12-03", "23:01")))
        assertTrue(isPastDeadline("23:00", localAt("2026-12-03", "23:59")))
        // 同时分比较：凌晨 00:05 相对 23:00 属于「还没到」
        assertFalse(isPastDeadline("23:00", localAt("2026-12-03", "00:05")))
    }

    @Test
    fun hmToMinutes_容忍没补零的写法() {
        assertEquals(545, hmToMinutes("9:05"))
        assertEquals(545, hmToMinutes("09:05"))
        assertEquals(1380, hmToMinutes("23:00"))
        assertTrue(isHmAfter("9:06", "9:05"))
        assertFalse(isHmAfter("9:05", "9:05"))
        // 字符串比较会把 "9:05" 判成大于 "10:00"，按分钟比才不会
        assertFalse(isHmAfter("9:05", "10:00"))
        assertTrue(isHmAfter("10:00", "9:05"))
    }

    // ---------------------------------------------------------- 判据 6

    @Test
    fun prettyDate_形如12月3日周四() {
        assertEquals("12月3日 周四", prettyDate("2026-12-03"))
        assertEquals("12月6日 周日", prettyDate("2026-12-06"))
        assertEquals("1月1日 周四", prettyDate("2026-01-01"))
        // 月/日不补零
        assertEquals("12月9日 周三", prettyDate("2026-12-09"))
    }
}
