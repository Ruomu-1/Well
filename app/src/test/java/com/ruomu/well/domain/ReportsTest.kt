package com.ruomu.well.domain

import com.ruomu.well.data.CycleConfig
import com.ruomu.well.data.CycleSlot
import com.ruomu.well.data.Task
import com.ruomu.well.data.TaskKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.util.Date
import java.util.TimeZone

/**
 * 统计页三块的纯函数：趋势柱子、积分明细、每任务统计。
 * 全部注入固定的 today，不依赖真机时间，只固定时区。
 */
class ReportsTest {
    // 改了全局默认时区就要还回去，否则后面跑的类全在别人留下的时区里
    @get:Rule
    val tzRule = TimeZoneRule()


    @Before
    fun fixTimeZone() {
        TimeZone.setDefault(TimeZone.getTimeZone(TEST_TZ))
    }

    // ---------------------------------------------------------- 趋势

    @Test
    fun trendBars_三天_没打卡的日子也要占一格() {
        val bars = trendBars(
            checkIns = listOf(
                checkIn(date = "2026-12-02"),
                checkIn(date = "2026-12-02", at = isoAt("2026-12-02", "21:00")),
                checkIn(date = "2026-12-03"),
            ),
            today = "2026-12-03",
            days = 3,
        )
        assertEquals(3, bars.size)
        assertEquals(TrendBar("2026-12-01", 0), bars[0])
        assertEquals(TrendBar("2026-12-02", 2), bars[1])
        assertEquals(TrendBar("2026-12-03", 1), bars[2])
    }

    @Test
    fun trendBars_最后一根永远是今天() {
        val bars = trendBars(emptyList(), today = "2026-12-03", days = 7)
        assertEquals(7, bars.size)
        assertEquals("2026-11-27", bars.first().date)
        assertEquals("2026-12-03", bars.last().date)
    }

    @Test
    fun trendBars_三十天跨月也连续() {
        val bars = trendBars(emptyList(), today = "2026-12-03", days = TREND_DAYS_MONTH)
        assertEquals(30, bars.size)
        assertEquals("2026-11-04", bars.first().date)
        // 中间不能有断层：每一天与前一天相差 1
        bars.zipWithNext().forEach { (a, b) ->
            assertEquals(1, daysBetween(a.date, b.date))
        }
    }

    @Test
    fun trendBars_参数不合法返回空() {
        assertTrue(trendBars(emptyList(), "2026-12-03", 0).isEmpty())
        assertTrue(trendBars(emptyList(), "2026-12-03", -3).isEmpty())
        assertTrue(trendBars(emptyList(), "不是日期", 7).isEmpty())
    }

    @Test
    fun trendBars_别的月份的打卡不会混进来() {
        val bars = trendBars(
            checkIns = listOf(checkIn(date = "2026-11-20"), checkIn(date = "2026-12-03")),
            today = "2026-12-03",
            days = 3,
        )
        assertEquals(listOf(0, 0, 1), bars.map { it.count })
    }

    // ---------------------------------------------------------- 积分明细

    @Test
    fun checkKind_补卡优先于迟到() {
        val c = checkIn(makeup = true, points = 1.0)
        assertEquals(PointKind.MAKEUP, checkKind(c, dailyTask(deadline = "23:00"), SETTLE))
    }

    @Test
    fun checkKind_过了截止算迟到() {
        val c = checkIn(at = isoAt("2026-12-03", "23:30"))
        assertEquals(PointKind.LATE, checkKind(c, dailyTask(deadline = "22:00"), SETTLE))
    }

    @Test
    fun checkKind_任务已删但分只有一分_按迟到算() {
        // 删了任务就拿不到截止时间，只能靠快照分兜底，别显示成「按时完成 +1」
        val c = checkIn(points = 1.0)
        assertEquals(PointKind.LATE, checkKind(c, null, SETTLE))
    }

    @Test
    fun checkKind_准时完成() {
        val c = checkIn(at = isoAt("2026-12-03", "20:00"), points = 2.0)
        assertEquals(PointKind.ON_TIME, checkKind(c, dailyTask(deadline = "23:00"), SETTLE))
    }

    @Test
    fun pointEntries_按日期倒序_同一天按时刻倒序() {
        val out = pointEntries(
            checkIns = listOf(
                checkIn(date = "2026-12-01", at = isoAt("2026-12-01", "20:00")),
                checkIn(date = "2026-12-02", at = isoAt("2026-12-02", "08:00")),
                checkIn(date = "2026-12-02", at = isoAt("2026-12-02", "21:00")),
            ),
            misses = emptyList(),
            tasks = listOf(dailyTask(deadline = "23:00")),
            settle = SETTLE,
        )
        assertEquals(listOf("2026-12-02", "2026-12-02", "2026-12-01"), out.map { it.date })
        assertEquals("21:00", hmOf(out[0].at))
    }

    @Test
    fun pointEntries_扣分是负数并标没做() {
        val out = pointEntries(
            checkIns = emptyList(),
            misses = listOf(miss("m1", "d1", "2026-12-01")),
            tasks = listOf(dailyTask()),
            settle = SETTLE,
        )
        assertEquals(1, out.size)
        assertEquals(PointKind.MISS, out[0].kind)
        assertEquals(-2.0, out[0].points, 1e-9)
        assertEquals("\u22122", out[0].signed)
    }

    @Test
    fun pointEntries_打卡的符号带加号() {
        val out = pointEntries(
            checkIns = listOf(checkIn(points = 2.0)),
            misses = emptyList(),
            tasks = listOf(dailyTask()),
            settle = SETTLE,
        )
        assertEquals("+2", out[0].signed)
    }

    @Test
    fun pointEntries_任务删了标题写已删除但记录还在() {
        val out = pointEntries(
            checkIns = listOf(checkIn(taskId = "gone", date = "2026-12-01")),
            misses = emptyList(),
            tasks = emptyList(),
            settle = SETTLE,
        )
        assertEquals(DELETED_TASK_TITLE, out[0].title)
    }

    @Test
    fun pointEntries_超过上限只留最近的() {
        val many = (1..130).map { i ->
            val d = addDays("2026-12-31", -i)
            checkIn(taskId = "d1", date = d, at = isoAt(d, "20:00"))
        }
        val out = pointEntries(many, emptyList(), listOf(dailyTask()), SETTLE, limit = POINTS_LIST_LIMIT)
        assertEquals(POINTS_LIST_LIMIT, out.size)
        // 最近的在最上面：第一条不可能是最早的那天
        assertEquals(addDays("2026-12-31", -1), out.first().date)
        assertEquals(130, pointEntryCount(many, emptyList()))
    }

    @Test
    fun pointEntries_limit为0表示不截断() {
        val many = (1..120).map { i ->
            val d = addDays("2026-12-31", -i)
            checkIn(taskId = "d1", date = d, at = isoAt(d, "20:00"))
        }
        assertEquals(120, pointEntries(many, emptyList(), listOf(dailyTask()), SETTLE, limit = 0).size)
    }

    // ---------------------------------------------------------- 每个任务

    @Test
    fun taskLines_近三十天完成率只算建任务之后的日子() {
        val t = dailyTask(deadline = "23:00", createdAt = isoAt("2026-12-01", "09:00"))
        val lines = taskLines(
            tasks = listOf(t),
            checkIns = listOf(
                checkIn(date = "2026-12-02", at = isoAt("2026-12-02", "20:00")),
                checkIn(date = "2026-12-03", at = isoAt("2026-12-03", "20:00")),
            ),
            today = "2026-12-03",
            settle = SETTLE,
        )
        val line = lines.single()
        // 12/01、12/02、12/03 三天该做，做了两天
        assertEquals(3, line.expected30)
        assertEquals(2, line.done30)
        assertEquals(67, line.percent30)
        assertEquals(2, line.checks)
    }

    @Test
    fun taskLines_建任务当天已过截止不算该做() {
        val t = dailyTask(deadline = "08:00", createdAt = isoAt("2026-12-03", "09:00"))
        val line = taskLines(listOf(t), emptyList(), "2026-12-03", SETTLE).single()
        assertEquals(0, line.expected30)
        assertNull(line.percent30)
    }

    @Test
    fun taskLines_一次性待办三种状态() {
        val done = todoTask(id = "t1", dueDate = "2026-12-01")
        val overdue = todoTask(id = "t2", dueDate = "2026-12-01")
        val pending = todoTask(id = "t3", dueDate = "2026-12-09")
        val lines = taskLines(
            tasks = listOf(done, overdue, pending),
            checkIns = listOf(checkIn(taskId = "t1", date = "2026-12-01")),
            today = "2026-12-03",
            settle = SETTLE,
        ).associateBy { it.task.id }

        assertEquals(TodoState.DONE, lines.getValue("t1").todoState)
        assertEquals(TodoState.OVERDUE, lines.getValue("t2").todoState)
        assertEquals(2, lines.getValue("t2").overdueDays)
        assertEquals(TodoState.PENDING, lines.getValue("t3").todoState)
        assertNull(lines.getValue("t2").percent30)
    }

    @Test
    fun taskLines_进行中的在前_归档垫底() {
        val a = dailyTask(id = "a", createdAt = isoAt("2026-12-02", "09:00"))
        val b = dailyTask(id = "b", createdAt = isoAt("2026-12-01", "09:00"), archived = true)
        val c = dailyTask(id = "c", createdAt = isoAt("2026-12-01", "09:00"))
        val ids = taskLines(listOf(a, b, c), emptyList(), "2026-12-03", SETTLE).map { it.task.id }
        assertEquals(listOf("c", "a", "b"), ids)
    }

    @Test
    fun taskLines_只在下班周出现_该做天数按星期算() {
        // 2026-12-01 是周二；周一三五的任务，近 30 天窗口从 11-04 开始
        val t = dailyTask(weekdays = listOf(1, 3, 5), createdAt = isoAt("2026-11-30", "09:00"))
        val line = taskLines(listOf(t), emptyList(), "2026-12-03", SETTLE).single()
        // 11/30(一)、12/2(三) → 2 天
        assertEquals(2, line.expected30)
    }

    @Test
    fun taskLines_参数不合法返回空() {
        assertTrue(taskLines(listOf(dailyTask()), emptyList(), "坏日期", SETTLE).isEmpty())
        assertTrue(taskLines(listOf(dailyTask()), emptyList(), "2026-12-03", SETTLE, days = 0).isEmpty())
    }

    // ------------------------------------------------- 已结束 / 删除 / 改名

    @Test
    fun taskLines_已结束任务窗口冻结在结束那天() {
        // 12/02 结束后，到 12/10 再看：窗口应停在 12/02，不把 12/03 之后算成「该做没做」
        val t = dailyTask(archived = true, endedAt = isoAt("2026-12-02", "18:00"))
        val line = taskLines(
            tasks = listOf(t),
            checkIns = listOf(
                checkIn(date = "2026-12-01", at = isoAt("2026-12-01", "20:00")),
                checkIn(date = "2026-12-02", at = isoAt("2026-12-02", "07:30")),
            ),
            today = "2026-12-10",
            settle = SETTLE,
        ).single()
        assertTrue(line.ended)
        assertEquals(2, line.expected30)
        assertEquals(2, line.done30)
        assertEquals(100, line.percent30)
    }

    @Test
    fun taskLines_没有结束时间的旧归档任务_窗口按今天算() {
        // 老数据只有 archived、没有 endedAt，不能当成「0 天」或崩掉，退回原来的按今天算
        val t = dailyTask(archived = true, endedAt = null)
        val line = taskLines(listOf(t), emptyList(), "2026-12-03", SETTLE).single()
        assertTrue(line.ended)
        assertEquals(3, line.expected30) // 12/01、12/02、12/03
    }

    @Test
    fun taskLines_已结束的任务_不显示逾期() {
        val t = todoTask(id = "t1", dueDate = "2026-12-01", archived = true, endedAt = isoAt("2026-12-02", "10:00"))
        val line = taskLines(listOf(t), emptyList(), "2026-12-10", SETTLE).single()
        assertTrue(line.ended)
        assertEquals(TodoState.PENDING, line.todoState)
        assertEquals(0, line.overdueDays)
        assertNull(line.percent30)
    }

    @Test
    fun taskLines_已结束的待办做过了仍算完成() {
        val t = todoTask(id = "t1", dueDate = "2026-12-01", archived = true, endedAt = isoAt("2026-12-02", "10:00"))
        val line = taskLines(
            tasks = listOf(t),
            checkIns = listOf(checkIn(taskId = "t1", date = "2026-12-01")),
            today = "2026-12-10",
            settle = SETTLE,
        ).single()
        assertTrue(line.ended)
        assertEquals(TodoState.DONE, line.todoState)
        assertEquals(1, line.checks)
        assertEquals(1, line.done30)
    }

    @Test
    fun taskLines_图片按所有天汇总_按日期升序且去重() {
        val t = dailyTask().copy(
            dayImages = mapOf(
                "2026-12-03" to listOf("imgA0003", "imgA0004"),
                "2026-12-01" to listOf("imgA0001", "imgA0002"),
                "2026-12-02" to listOf("imgA0002", "imgA0005"),
            ),
        )
        val line = taskLines(listOf(t), emptyList(), "2026-12-03", SETTLE).single()
        assertEquals(listOf("imgA0001", "imgA0002", "imgA0005", "imgA0003", "imgA0004"), line.images)
    }

    @Test
    fun taskLines_改名后的旧任务和新任务各占一行_图片各归各的() {
        // 模拟 ViewModel：旧任务 archived=true + endedAt，新任务 archived=false、新 id
        val old = dailyTask(id = "old", archived = true, endedAt = isoAt("2026-12-02", "12:00"))
            .copy(dayImages = mapOf("2026-12-01" to listOf("imgOld01")))
        val newT = dailyTask(id = "new", createdAt = isoAt("2026-12-02", "12:00"))
            .copy(dayImages = mapOf("2026-12-02" to listOf("imgNew01")))
        val lines = taskLines(
            tasks = listOf(newT, old),
            checkIns = listOf(
                checkIn(taskId = "old", date = "2026-12-01"),
                checkIn(taskId = "new", date = "2026-12-02"),
            ),
            today = "2026-12-02",
            settle = SETTLE,
        ).associateBy { it.task.id }
        // 进行中的新任务在前，已结束的旧任务垫底
        assertEquals(listOf("new", "old"), lines.keys.toList())
        assertEquals(listOf("imgNew01"), lines.getValue("new").images)
        assertEquals(listOf("imgOld01"), lines.getValue("old").images)
        assertTrue(lines.getValue("old").ended)
        // 旧任务窗口冻结：只算 12/01、12/02 两天里它存在的日子
        assertEquals(2, lines.getValue("old").expected30)
    }

    @Test
    fun taskLines_已结束任务图片也随窗口保留_结束很久后仍能看到() {
        val t = dailyTask(archived = true, endedAt = isoAt("2026-12-01", "12:00"))
            .copy(dayImages = mapOf("2026-12-01" to listOf("imgA0001")))
        val line = taskLines(listOf(t), emptyList(), "2026-12-20", SETTLE).single()
        assertEquals(listOf("imgA0001"), line.images)
    }

    // ---------------------------------------------------------- 文字

    @Test
    fun scheduleLabel_四种形态() {
        assertEquals("每天", scheduleLabel(dailyTask()))
        assertEquals("周一至周五", scheduleLabel(dailyTask(weekdays = listOf(5, 4, 3, 2, 1))))
        assertEquals("周一 周三 周五", scheduleLabel(dailyTask(weekdays = listOf(5, 1, 3))))
        assertEquals("一次性 · 12/02 到期", scheduleLabel(todoTask(dueDate = "2026-12-02")))
    }

    @Test
    fun weekdayLabel_周几口径统一() {
        // 没选 / 七天全选都是「每天」
        assertEquals("每天", weekdayLabel(emptyList()))
        assertEquals("每天", weekdayLabel(listOf(0, 1, 2, 3, 4, 5, 6)))
        // 周一到周五用「至」
        assertEquals("周一至周五", weekdayLabel(listOf(1, 2, 3, 4, 5)))
        // 其他按周一→周日顺序、空格分隔、带「周」字（输入乱序也按这个顺序）
        assertEquals("周一 周三 周五", weekdayLabel(listOf(5, 3, 1)))
        assertEquals("周一 周日", weekdayLabel(listOf(0, 1)))
        assertEquals("周二 周四 周六", weekdayLabel(listOf(6, 4, 2)))
        // 周末排在周五后面，不因 0=周日 跑到最前
        assertEquals("周五 周六 周日", weekdayLabel(listOf(0, 6, 5)))
        // 重复项自动去重
        assertEquals("周一 周三", weekdayLabel(listOf(3, 1, 3)))
    }

    @Test
    fun pointKindLabel_补卡按实际分值说话() {
        // 补卡的分值可以由用户选，0 分那条不能再写「算一半」
        assertEquals("补卡 · 算一半", PointKind.MAKEUP.label(1.0))
        assertEquals("补卡 · 不算分", PointKind.MAKEUP.label(0.0))
        // 其他三种与分值无关
        assertEquals("按时完成", PointKind.ON_TIME.label(2.0))
        assertEquals("迟到完成 · 算一半", PointKind.LATE.label(1.0))
        assertEquals("没做 · 已扣分", PointKind.MISS.label(-2.0))
    }

    @Test
    fun pointEntries_打卡明细带记录编号_扣分没有() {
        val out = pointEntries(
            checkIns = listOf(checkIn(taskId = "d1", date = "2026-12-03", id = "c-1")),
            misses = listOf(miss("m1", "d1", "2026-12-02")),
            tasks = listOf(dailyTask()),
            settle = SETTLE,
            limit = 0,
        )
        assertEquals("c-1", out.first { it.kind != PointKind.MISS }.checkInId)
        assertEquals("", out.first { it.kind == PointKind.MISS }.checkInId)
    }

    @Test
    fun currentTasks_列出进行中与计划中_排除已结束和已完成待办_周期休息日照列() {
        val daily = dailyTask(
            id = "d1", weekdays = listOf(1, 2, 3, 4, 5), deadline = "07:30",
            createdAt = isoAt("2026-12-01", "08:00"),
        ).copy(title = "晨跑")
        val dailyEnded = dailyTask(id = "d2", archived = true).copy(title = "已删日常")
        val cycleRest = Task(
            id = "c1", title = "夜班巡检", kind = TaskKind.CYCLE, color = "#4f46e5",
            createdAt = isoAt("2026-12-01", "08:10"),
        )
        val cycleWork = Task(
            id = "c2", title = "早晚打卡", kind = TaskKind.CYCLE, color = "#0ea5e9",
            createdAt = isoAt("2026-12-01", "08:20"),
        )
        val cfgC1 = CycleConfig(
            from = "2026-12-01", days = 2, anchor = 1,
            slots = listOf(
                CycleSlot(1, "c1", "21:05"),
                CycleSlot(2, "c1", "23:00", enabled = false),
            ),
            modeId = "t-c1",
        )
        val cfgC2 = CycleConfig(
            from = "2026-12-01", days = 3, anchor = 1,
            slots = listOf(CycleSlot(2, "c2", "08:00")),
            modeId = "t-c2",
        )
        val todoFuture = todoTask(id = "p1", dueDate = "2026-12-05").copy(
            title = "写周报", createdAt = isoAt("2026-12-01", "08:30"),
        )
        val todoOverdue = todoTask(id = "p2", dueDate = "2026-12-01").copy(
            title = "交报销", createdAt = isoAt("2026-12-01", "08:40"),
        )
        val todoDone = todoTask(id = "p3", dueDate = "2026-12-03").copy(
            title = "已完成的计划", createdAt = isoAt("2026-12-01", "08:50"),
        )
        val todoEnded = todoTask(id = "p4", dueDate = "2026-12-03", archived = true).copy(
            title = "已删计划", createdAt = isoAt("2026-12-01", "08:55"),
        )
        val items = currentTasks(
            tasks = listOf(dailyEnded, todoDone, todoOverdue, todoFuture, daily, cycleWork, cycleRest, todoEnded),
            checkIns = listOf(checkIn(taskId = "p3", date = "2026-12-02")),
            today = "2026-12-02",
            settle = SETTLE,
            cycleHistory = listOf(cfgC1, cfgC2),
            cycle = CycleConfig(),
        )
        assertEquals(listOf("d1", "c1", "c2", "p1", "p2"), items.map { it.task.id })
        assertEquals("周一至周五 · 截止 07:30", items[0].subtitle)
        // 周期任务今天休息也照列
        assertEquals("2 天循环 · 今天休息日", items[1].subtitle)
        assertEquals("3 天循环 · 今天是第 2 天 · 截止 08:00", items[2].subtitle)
        assertEquals("一次性 · 12/05 到期", items[3].subtitle)
        assertFalse(items[3].overdue)
        assertEquals("一次性 · 12/01 到期 · 已逾期", items[4].subtitle)
        assertTrue(items[4].overdue)
    }

    @Test
    fun taskLines_归档周期任务完成率按历史窗口算() {
        // 归档的周期任务不能因为是 archived 就把「该做天数 / 最长连续」清零
        val t = Task(
            id = "c1", title = "夜班巡检", kind = TaskKind.CYCLE, color = "#4f46e5",
            createdAt = isoAt("2026-12-01", "09:00"),
            archived = true,
            endedAt = isoAt("2026-12-05", "12:00"),
        )
        val cfg = CycleConfig(
            from = "2026-12-01", days = 2, anchor = 1,
            slots = listOf(CycleSlot(1, "c1", "10:30")),
            modeId = "t-c1",
        )
        val ck = listOf(
            checkIn(taskId = "c1", date = "2026-12-01", at = isoAt("2026-12-01", "10:00")),
            checkIn(taskId = "c1", date = "2026-12-03", at = isoAt("2026-12-03", "10:00")),
        )
        val line = taskLines(
            tasks = listOf(t),
            checkIns = ck,
            today = "2026-12-10",
            settle = SETTLE,
            cycleHistory = emptyList(),
            cycle = cfg,
            now = Date(localAt("2026-12-10", "12:00").time),
        ).single()
        // 窗口冻结在结束日 12-05：12-01、12-03、12-05 三天该做（都是循环第 1 天）
        assertEquals(3, line.expected30)
        assertEquals(2, line.done30)
        assertEquals(2, line.best)
        assertEquals(0, line.current)
        assertEquals(67, line.percent30)
    }
}
