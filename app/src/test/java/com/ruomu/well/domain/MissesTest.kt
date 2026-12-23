package com.ruomu.well.domain

import com.ruomu.well.data.CheckIn
import com.ruomu.well.data.DEFAULT_POINTS
import com.ruomu.well.data.PointMiss
import com.ruomu.well.data.Task
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Date
import java.util.TimeZone

/**
 * 漏做扣分 newMisses。对应任务判据 10~17。
 * 每条用例都显式指定 now / since，不依赖真实时钟。
 */
class MissesTest {
    // 改了全局默认时区就要还回去，否则后面跑的类全在别人留下的时区里
    @get:Rule
    val tzRule = TimeZoneRule()


    @Before
    fun fixTimeZone() {
        TimeZone.setDefault(TimeZone.getTimeZone(TEST_TZ))
    }

    private fun run(
        tasks: List<Task>,
        now: Date,
        since: String,
        checkIns: List<CheckIn> = emptyList(),
        misses: List<PointMiss> = emptyList(),
        settle: String = SETTLE,
    ) = newMisses(
        tasks = tasks,
        checkIns = checkIns,
        misses = misses,
        now = now,
        settle = settle,
        since = since,
    )

    // ---------------------------------------------------------- 判据 10

    @Test
    fun 每日任务_22点结算不扣今天只扣前一天一条() {
        val out = run(
            tasks = listOf(dailyTask(createdAt = isoAt("2026-12-01", "09:00"))),
            now = localAt("2026-12-03", "22:00"),
            since = "2026-12-02",
        )
        // 今天还没过 23:00 → 不扣今天；昨天没打卡 → 扣昨天，且同一天只一条
        assertEquals(1, out.size)
        assertEquals("2026-12-02", out[0].date)
        assertEquals("d1", out[0].taskId)
        assertEquals(DEFAULT_POINTS, out[0].points, 0.0)
    }

    @Test
    fun 每日任务_22点结算且昨天已打卡一条都不扣() {
        val out = run(
            tasks = listOf(dailyTask(createdAt = isoAt("2026-12-01", "09:00"))),
            now = localAt("2026-12-03", "22:00"),
            since = "2026-12-02",
            checkIns = listOf(checkIn(taskId = "d1", date = "2026-12-02")),
        )
        assertTrue(out.isEmpty())
    }

    // ---------------------------------------------------------- 判据 11

    @Test
    fun 每日任务_23点30结算今天也扣() {
        val out = run(
            tasks = listOf(dailyTask(createdAt = isoAt("2026-12-03", "09:00"))),
            now = localAt("2026-12-03", "23:30"),
            since = "2026-12-03",
        )
        assertEquals(1, out.size)
        assertEquals("2026-12-03", out[0].date)
    }

    // ---------------------------------------------------------- 判据 12

    @Test
    fun 建任务当天截止已过_当天不扣() {
        // 23:10 建的任务，截止 23:00，23:30 结算 → 刚建出来就被扣分说不通
        val out = run(
            tasks = listOf(dailyTask(createdAt = isoAt("2026-12-03", "23:10"))),
            now = localAt("2026-12-03", "23:30"),
            since = "2026-12-03",
        )
        assertTrue(out.isEmpty())
    }

    @Test
    fun 建任务当天截止未到_过点后照常扣() {
        // 对照组：09:00 建的任务，同样的截止与结算时刻应当被扣
        val out = run(
            tasks = listOf(dailyTask(createdAt = isoAt("2026-12-03", "09:00"))),
            now = localAt("2026-12-03", "23:30"),
            since = "2026-12-03",
        )
        assertEquals(1, out.size)
        assertEquals("2026-12-03", out[0].date)
    }

    @Test
    fun newMisses_建任务当天已过截止_不扣() {
        val task = dailyTask(id = "d1", deadline = "09:00", createdAt = isoAt("2026-12-03", "22:00"))
        val out = newMisses(
            listOf(task), emptyList(), emptyList(), localAt("2026-12-03", "23:30"), SETTLE, "2026-12-03"
        )
        assertTrue(out.isEmpty())
    }

    @Test
    fun newMisses_昨天建的任务今天过截止_照扣() {
        val task = dailyTask(id = "d1", deadline = "09:00", createdAt = isoAt("2026-12-02", "22:00"))
        val out = newMisses(
            listOf(task), emptyList(), emptyList(), localAt("2026-12-03", "23:30"), SETTLE, "2026-12-03"
        )
        assertEquals(1, out.size)
        assertEquals("2026-12-03", out.single().date)
    }

    // ---------------------------------------------------------- 判据 13

    @Test
    fun 只勾周一的每周任务_只在周一扣() {
        // 2026-11-30 是周一，12-01~12-03 是周二~周四
        val out = run(
            tasks = listOf(
                dailyTask(weekdays = listOf(1), createdAt = isoAt("2026-11-30", "09:00")),
            ),
            now = localAt("2026-12-03", "23:30"),
            since = "2026-11-30",
        )
        assertEquals(1, out.size)
        assertEquals("2026-11-30", out[0].date)
        assertEquals(1, weekdayOf(out[0].date))
    }

    // ---------------------------------------------------------- 判据 14

    @Test
    fun 一次性待办逾期只扣一次() {
        val task = todoTask(dueDate = "2026-12-02")
        val now = localAt("2026-12-03", "10:00")

        val first = run(tasks = listOf(task), now = now, since = "2026-12-02")
        assertEquals(1, first.size)
        assertEquals("2026-12-02", first[0].date)

        // 把这条放进已有 misses 再跑一次，不能重复扣
        val second = run(tasks = listOf(task), now = now, since = "2026-12-02", misses = first)
        assertTrue(second.isEmpty())
    }

    @Test
    fun 一次性待办未到期不扣() {
        val out = run(
            tasks = listOf(todoTask(dueDate = "2026-12-05")),
            now = localAt("2026-12-03", "23:30"),
            since = "2026-12-01",
        )
        assertTrue(out.isEmpty())
    }

    @Test
    fun 一次性待办到期日当天未过截止不扣_过了才扣() {
        val task = todoTask(dueDate = "2026-12-03")
        val before = run(tasks = listOf(task), now = localAt("2026-12-03", "22:00"), since = "2026-12-01")
        val after = run(tasks = listOf(task), now = localAt("2026-12-03", "23:30"), since = "2026-12-01")
        assertTrue(before.isEmpty())
        assertEquals(1, after.size)
        assertEquals("2026-12-03", after[0].date)
    }

    // ---------------------------------------------------------- 判据 15

    @Test
    fun 已打卡的日子不扣_待办有任意记录就不扣() {
        val daily = dailyTask(createdAt = isoAt("2026-12-01", "09:00"))
        val todo = todoTask(dueDate = "2026-12-02")
        val out = run(
            tasks = listOf(daily, todo),
            now = localAt("2026-12-03", "10:00"),
            since = "2026-12-01",
            checkIns = listOf(
                checkIn(taskId = "d1", date = "2026-12-01", at = isoAt("2026-12-01", "20:00")),
                checkIn(taskId = "d1", date = "2026-12-02", at = isoAt("2026-12-02", "20:00")),
                // 待办随便哪天有记录就算做过（补卡也算）
                checkIn(taskId = "t1", date = "2026-12-01", at = isoAt("2026-12-02", "09:00"), makeup = true),
            ),
        )
        // d1：12-01、12-02 都已打卡，12-03 未过截止 → 不扣
        // t1：已逾期但已有记录 → 不扣
        assertTrue(out.isEmpty())
    }

    // ---------------------------------------------------------- 判据 16

    @Test
    fun since为未来日期_返回空() {
        val out = run(
            tasks = listOf(dailyTask(createdAt = isoAt("2026-12-01", "09:00"))),
            now = localAt("2026-12-03", "23:30"),
            since = "2026-12-10",
        )
        assertTrue(out.isEmpty())
    }

    @Test
    fun since为坏字符串_退回今天() {
        val out = run(
            tasks = listOf(dailyTask(createdAt = isoAt("2026-11-01", "09:00"))),
            now = localAt("2026-12-03", "23:30"),
            since = "abc",
        )
        // 起点退回今天：只扣今天，不会去追 11 月的历史
        assertEquals(1, out.size)
        assertEquals("2026-12-03", out[0].date)
    }

    @Test
    fun since为空串_按今天() {
        val out = run(
            tasks = listOf(dailyTask(createdAt = isoAt("2026-11-01", "09:00"))),
            now = localAt("2026-12-03", "23:30"),
            since = "",
        )
        assertEquals(1, out.size)
        assertEquals("2026-12-03", out[0].date)
    }

    @Test
    fun since为空白串_按今天() {
        val out = run(
            tasks = listOf(dailyTask(createdAt = isoAt("2026-11-01", "09:00"))),
            now = localAt("2026-12-03", "23:30"),
            since = "   ",
        )
        assertEquals(1, out.size)
        assertEquals("2026-12-03", out[0].date)
    }

    @Test
    fun 不追算建任务之前的日子() {
        // since 远早于建任务日 → 起点被 clamp 到建任务那天
        val out = run(
            tasks = listOf(dailyTask(createdAt = isoAt("2026-12-02", "09:00"))),
            now = localAt("2026-12-03", "23:30"),
            since = "2026-11-01",
        )
        assertEquals(listOf("2026-12-02", "2026-12-03"), out.map { it.date }.sorted())
    }

    // ---------------------------------------------------------- 判据 17

    @Test
    fun 归档任务不扣分() {
        val out = run(
            tasks = listOf(
                dailyTask(createdAt = isoAt("2026-12-01", "09:00"), archived = true),
                todoTask(dueDate = "2026-12-02", archived = true),
            ),
            now = localAt("2026-12-03", "23:30"),
            since = "2026-11-01",
        )
        assertTrue(out.isEmpty())
    }

    @Test
    fun 归档与未归档混在一起时只扣未归档的() {
        val out = run(
            tasks = listOf(
                dailyTask(id = "d-archived", createdAt = isoAt("2026-12-03", "09:00"), archived = true),
                dailyTask(id = "d-live", createdAt = isoAt("2026-12-03", "09:00")),
            ),
            now = localAt("2026-12-03", "23:30"),
            since = "2026-12-03",
        )
        assertEquals(1, out.size)
        assertEquals("d-live", out[0].taskId)
    }
}
