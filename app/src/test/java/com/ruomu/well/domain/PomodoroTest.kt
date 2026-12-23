package com.ruomu.well.domain

import com.ruomu.well.data.Pomo
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 番茄钟状态机。核心只有一条：**用结束时间戳算，不每秒减一**，
 * 所以「锁屏十分钟回来，剩余少十分钟」「到点了再打开，算完成了」都必须成立。
 */
class PomodoroTest {

    private val min = 60_000L

    @Test
    fun 新装的默认是二十五分钟专注_五分钟休息() {
        val p = Pomo()
        assertEquals(25, p.focusMin)
        assertEquals(5, p.breakMin)
        assertEquals(POMO_FOCUS, p.mode)
        assertFalse(p.started)
        assertEquals(25 * min, pomoDurationMs(p))
        assertEquals(25 * min, pomoRemainingMs(p, 0L))
    }

    @Test
    fun 开始之后结束时间戳等于现在加整段() {
        val p = pomoStart(Pomo(), 1_000L)
        assertTrue(p.running)
        assertEquals(1_000L + 25 * min, p.endsAt)
        // 走了 10 分钟，还剩 15 分钟
        assertEquals(15 * min, pomoRemainingMs(p, 1_000L + 10 * min))
    }

    @Test
    fun 暂停后剩余停住_继续时从剩余接着走() {
        val started = pomoStart(Pomo(), 0L)
        val paused = pomoPause(started, 10 * min)
        assertFalse(paused.running)
        assertTrue(paused.started)
        assertEquals(15 * min, pomoRemainingMs(paused, 99 * min))
        val resumed = pomoStart(paused, 100 * min)
        assertEquals(100 * min + 15 * min, resumed.endsAt)
    }

    @Test
    fun 已经暂停时再点暂停不会把剩余改成零() {
        val paused = pomoPause(pomoStart(Pomo(), 0L), 5 * min)
        assertEquals(paused, pomoPause(paused, 60 * min))
    }

    @Test
    fun 归零回到这一段开头() {
        val p = pomoPause(pomoStart(Pomo(), 0L), 7 * min)
        val reset = pomoReset(p)
        assertFalse(reset.running)
        assertFalse(reset.started)
        assertEquals(25 * min, pomoRemainingMs(reset, 0L))
    }

    @Test
    fun 跳过切到另一段但不自动开始() {
        val skipped = pomoSkip(pomoStart(Pomo(), 0L))
        assertEquals(POMO_BREAK, skipped.mode)
        assertFalse(skipped.running)
        assertFalse(skipped.started)
        assertEquals(5 * min, pomoRemainingMs(skipped, 0L))
        // 再跳一次回到专注
        assertEquals(POMO_FOCUS, pomoSkip(skipped).mode)
    }

    @Test
    fun 改时长会被夹到一到一百八十分钟() {
        assertEquals(POMO_MIN_MINUTES, pomoSetFocus(Pomo(), 0).focusMin)
        assertEquals(POMO_MAX_MINUTES, pomoSetFocus(Pomo(), 999).focusMin)
        assertEquals(45, pomoSetFocus(Pomo(), 45).focusMin)
        assertEquals(15, pomoSetBreak(Pomo(), 15).breakMin)
    }

    @Test
    fun 计时中改时长不生效() {
        val running = pomoStart(Pomo(), 0L)
        assertEquals(running, pomoSetFocus(running, 60))
        assertEquals(running, pomoSetBreak(running, 30))
    }

    @Test
    fun 没到点不会完成() {
        val p = pomoStart(Pomo(), 0L)
        val (next, finished) = pomoAdvance(p, 10 * min, "2026-12-03")
        assertFalse(finished)
        assertEquals(p, next)
    }

    @Test
    fun 到点自动切到休息_停表_今天加一个() {
        val p = pomoStart(Pomo(), 0L)
        val (next, finished) = pomoAdvance(p, 25 * min, "2026-12-03")
        assertTrue(finished)
        assertFalse(next.running)
        assertFalse(next.started)
        assertEquals(POMO_BREAK, next.mode)
        assertEquals(1, pomoDoneToday(next, "2026-12-03"))
        // 切过去是「还没开始」的状态：显示整段 5 分钟
        assertEquals(5 * min, pomoRemainingMs(next, 25 * min))
    }

    @Test
    fun 同一个番茄只记一次_反复调用不会加两次() {
        val p = pomoStart(Pomo(), 0L)
        val (next, _) = pomoAdvance(p, 25 * min, "2026-12-03")
        val (again, finishedAgain) = pomoAdvance(next, 26 * min, "2026-12-03")
        assertFalse(finishedAgain)
        assertEquals(next, again)
        assertEquals(1, pomoDoneToday(again, "2026-12-03"))
    }

    @Test
    fun 休息走完不加番茄数_切回专注() {
        val p = pomoStart(Pomo().copy(mode = POMO_BREAK), 0L)
        val (next, finished) = pomoAdvance(p, 5 * min, "2026-12-03")
        assertTrue(finished)
        assertEquals(POMO_FOCUS, next.mode)
        assertEquals(0, pomoDoneToday(next, "2026-12-03"))
    }

    @Test
    fun 跨天从零算起_昨天的不带过来() {
        val p = Pomo(doneDate = "2026-12-02", doneCount = 3)
        assertEquals(0, pomoDoneToday(p, "2026-12-03"))
        val running = pomoStart(p, 0L)
        val (next, _) = pomoAdvance(running, 25 * min, "2026-12-03")
        assertEquals(1, pomoDoneToday(next, "2026-12-03"))
    }

    @Test
    fun 同一天连做两个就是两个() {
        val first = pomoAdvance(pomoStart(Pomo(), 0L), 25 * min, "2026-12-03").first
        // 第一个走完会切到休息；跳过它，直接开始第二个专注
        val second = pomoAdvance(pomoStart(pomoSkip(first), 30 * min), 55 * min, "2026-12-03").first
        assertEquals(2, pomoDoneToday(second, "2026-12-03"))
    }

    @Test
    fun 剩余时间显示成分秒_超过一小时带小时() {
        assertEquals("25:00", pomoClock(25 * min))
        assertEquals("00:59", pomoClock(59_000L))
        assertEquals("1:01:01", pomoClock(61 * min + 1000L))
        // 负数（理论上不会出现）按 0 显示，不出现 "-00:01"
        assertEquals("00:00", pomoClock(-5000L))
    }

    @Test
    fun 标题右边只在开始过之后出现_按分钟向上取整() {
        assertNull(pomoHeaderText(Pomo(), 0L))
        val p = pomoStart(Pomo(), 0L)
        assertEquals("25′", pomoHeaderText(p, 0L))
        // 只剩 6 分 30 秒：显示 7′，让人知道还有一会儿
        assertEquals("7′", pomoHeaderText(p, 18 * min + 30_000L))
        // 走到 0 也不会显示 0′
        assertEquals("1′", pomoHeaderText(p, 25 * min))
    }

    @Test
    fun 状态那一行四档() {
        assertEquals("还没开始", pomoLabel(Pomo()))
        assertEquals("专注中", pomoLabel(pomoStart(Pomo(), 0L)))
        assertEquals("暂停中", pomoLabel(pomoPause(pomoStart(Pomo(), 0L), 1000L)))
        assertEquals("休息中", pomoLabel(pomoStart(Pomo().copy(mode = POMO_BREAK), 0L)))
    }

    @Test
    fun 圆圈进度从零走到满() {
        val p = pomoStart(Pomo(), 0L)
        assertEquals(0f, pomoProgress(p, 0L), 0.001f)
        assertEquals(0.5f, pomoProgress(p, 12 * min + 30_000L), 0.01f)
        assertEquals(1f, pomoProgress(p, 25 * min), 0.001f)
    }

    @Test
    fun 走完之后的提示语带休息时长() {
        val next = pomoAdvance(pomoStart(Pomo(), 0L), 25 * min, "2026-12-03").first
        assertEquals("一个番茄完成，去休息 5 分钟", pomoFinishedText(true, next))
        assertEquals("休息结束，回来继续", pomoFinishedText(false, next))
    }
}
