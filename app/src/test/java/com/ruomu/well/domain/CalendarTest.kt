package com.ruomu.well.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import com.ruomu.well.data.CycleConfig
import com.ruomu.well.data.CycleSlot
import com.ruomu.well.data.Task
import com.ruomu.well.data.TaskKind
import java.util.Date
import java.util.TimeZone

/**
 * 日历网格、那天的清单、补卡候选、最长连续。
 * 全部是纯函数，不依赖真机时间，只需要固定时区。
 */
class CalendarTest {
    // 改了全局默认时区就要还回去，否则后面跑的类全在别人留下的时区里
    @get:Rule
    val tzRule = TimeZoneRule()


    @Before
    fun fixTimeZone() {
        TimeZone.setDefault(TimeZone.getTimeZone(TEST_TZ))
    }

    // ---------------------------------------------------------- 月网格

    @Test
    fun monthGrid_2026年12月从周二开始_固定42格() {
        val cells = monthGrid(2026, 12)
        assertEquals(42, cells.size)
        // 周一在第一列，12/1 是周二 → 第 0 格是补位空格
        assertTrue(cells[0].blank)
        assertEquals("2026-12-01", cells[1].date)
        assertEquals(1, cells[1].day)
        assertEquals("2026-12-31", cells[31].date)
        assertTrue(cells[32].blank)
        assertTrue(cells[41].blank)
    }

    @Test
    fun monthGrid_2026年11月1日是周日_排在第7格() {
        val cells = monthGrid(2026, 11)
        assertEquals("2026-11-01", cells[6].date)
        assertEquals(1, cells[6].day)
        assertEquals("2026-11-30", cells[35].date)
    }

    @Test
    fun monthGrid_闰年二月有29日() {
        val cells = monthGrid(2028, 2)
        assertTrue(cells.any { it.date == "2028-02-29" })
        assertFalse(cells.any { it.date == "2028-02-30" })
    }

    @Test
    fun shiftMonth_跨年双向() {
        assertEquals(2027 to 1, shiftMonth(2026, 12, 1))
        assertEquals(2025 to 12, shiftMonth(2026, 1, -1))
        assertEquals(2026 to 12, shiftMonth(2026, 11, 1))
    }

    @Test
    fun yearMonthOf_坏数据返回null() {
        assertEquals(2026 to 12, yearMonthOf("2026-12-03"))
        assertNull(yearMonthOf("不是日期"))
        assertNull(yearMonthOf(""))
    }

    // ---------------------------------------------------------- 格子标记

    @Test
    fun checkCountOn_补卡也算那天有记录() {
        val list = listOf(
            checkIn(taskId = "d1", date = "2026-12-02"),
            checkIn(taskId = "d2", date = "2026-12-02", makeup = true),
            checkIn(taskId = "d1", date = "2026-12-03"),
        )
        assertEquals(2, checkCountOn(list, "2026-12-02"))
        assertEquals(1, checkCountOn(list, "2026-12-03"))
        assertEquals(0, checkCountOn(list, "2026-12-04"))
    }

    @Test
    fun heatLevel_五档阈值() {
        assertEquals(0, heatLevel(0))
        assertEquals(1, heatLevel(1))
        assertEquals(2, heatLevel(2))
        assertEquals(3, heatLevel(3))
        assertEquals(3, heatLevel(4))
        assertEquals(4, heatLevel(5))
        assertEquals(4, heatLevel(99))
        assertEquals(0, heatLevel(-1))
    }

    @Test
    fun hasPendingTodoOn_到期未做才亮圆点() {
        val t = todoTask(id = "t1", dueDate = "2026-12-05")
        assertTrue(hasPendingTodoOn(listOf(t), emptyList(), "2026-12-05"))
        assertFalse(hasPendingTodoOn(listOf(t), listOf(checkIn(taskId = "t1", date = "2026-12-04")), "2026-12-05"))
        assertFalse(hasPendingTodoOn(listOf(t), emptyList(), "2026-12-04"))
        assertFalse(hasPendingTodoOn(listOf(todoTask(id = "t1", dueDate = "2026-12-05", archived = true)), emptyList(), "2026-12-05"))
    }

    // ---------------------------------------------------------- 那天该做什么

    @Test
    fun tasksDueOn_每日任务在前_待办在后_建之前不出现() {
        val futureTask = dailyTask(id = "d1", createdAt = isoAt("2026-12-05", "09:00"))
        val mondayOnly = dailyTask(id = "d2", weekdays = listOf(1))
        val everyDay = dailyTask(id = "d3")
        val todo = todoTask(id = "t1", dueDate = "2026-12-02")
        val due = tasksDueOn(listOf(futureTask, mondayOnly, everyDay, todo), "2026-12-02")
        // 12/02 是周三：只有 everyDay 轮得到；futureTask 建在那天之后
        assertEquals(listOf("d3", "t1"), due.map { it.id })
    }

    @Test
    fun tasksDueOn_归档任务不出现() {
        val archived = dailyTask(id = "d1", archived = true)
        assertTrue(tasksDueOn(listOf(archived), "2026-12-03").isEmpty())
    }

    @Test
    fun planFirstOrder_一次性计划排在最上边_固定任务在下_同类保持原序() {
        val d1 = dailyTask(id = "d1", createdAt = isoAt("2026-12-01", "09:00"))
        val d2 = dailyTask(id = "d2", createdAt = isoAt("2026-12-02", "09:00"))
        val p1 = todoTask(id = "p1", dueDate = "2026-12-10", createdAt = isoAt("2026-12-03", "09:00"))
        val p2 = todoTask(id = "p2", dueDate = "2026-12-10", createdAt = isoAt("2026-12-04", "09:00"))
        val items = dayItems(listOf(d1, d2, p1, p2), emptyList(), "2026-12-10", "2026-12-03", SETTLE)
        // dayItems / tasksDueOn 原顺序不变：固定任务在前、一次性待办在后（各自按创建时间）
        assertEquals(listOf("d1", "d2", "p1", "p2"), items.map { it.task.id })
        // 未来日清单的展示顺序：一次性计划排最上边，固定任务在下，各自保持原先后
        assertEquals(listOf("p1", "p2", "d1", "d2"), planFirstOrder(items).map { it.task.id })
        // 空列表不炸
        assertTrue(planFirstOrder(emptyList()).isEmpty())
    }

    @Test
    fun dayItems_三态_过去没卡是超时_今天过截止也是超时_未来是还没做() {
        val task = dailyTask(id = "d1", deadline = "23:00")

        val past = dayItems(listOf(task), emptyList(), "2026-12-02", "2026-12-03", SETTLE, localAt("2026-12-03", "10:00"))
        assertEquals(DayStatus.OVERDUE, past.single().status)

        val todayEarly = dayItems(listOf(task), emptyList(), "2026-12-03", "2026-12-03", SETTLE, localAt("2026-12-03", "10:00"))
        assertEquals(DayStatus.PENDING, todayEarly.single().status)

        val todayLate = dayItems(listOf(task), emptyList(), "2026-12-03", "2026-12-03", SETTLE, localAt("2026-12-03", "23:01"))
        assertEquals(DayStatus.OVERDUE, todayLate.single().status)

        val future = dayItems(listOf(task), emptyList(), "2026-12-05", "2026-12-03", SETTLE, localAt("2026-12-03", "10:00"))
        assertEquals(DayStatus.PENDING, future.single().status)
    }

    @Test
    fun dayItems_今天新建且建时已过截止_不算已超时() {
        // deadline 09:00，当天 22:00 才建：bornAfterDeadline 成立，不该标红
        val task = dailyTask(id = "d1", deadline = "09:00", createdAt = isoAt("2026-12-03", "22:00"))
        val item = dayItems(
            listOf(task), emptyList(), "2026-12-03", "2026-12-03", SETTLE, localAt("2026-12-03", "23:30")
        ).single()
        assertEquals(DayStatus.PENDING, item.status)
    }

    @Test
    fun dayItems_昨天建的任务今天过截止_仍是已超时() {
        // 豁免只对「建的那一天」生效，不能顺延到第二天
        val task = dailyTask(id = "d1", deadline = "09:00", createdAt = isoAt("2026-12-02", "22:00"))
        val item = dayItems(
            listOf(task), emptyList(), "2026-12-03", "2026-12-03", SETTLE, localAt("2026-12-03", "23:30")
        ).single()
        assertEquals(DayStatus.OVERDUE, item.status)
    }

    @Test
    fun dayItems_按时卡才算已完成_迟到卡归超时() {
        val task = dailyTask(id = "d1", deadline = "23:00")
        val onTime = checkIn(taskId = "d1", date = "2026-12-02", at = isoAt("2026-12-02", "10:00"))
        val late = checkIn(taskId = "d1", date = "2026-12-02", at = isoAt("2026-12-02", "23:30"))
        assertEquals(
            DayStatus.DONE,
            dayItems(listOf(task), listOf(onTime), "2026-12-02", "2026-12-03", SETTLE, localAt("2026-12-03", "10:00")).single().status,
        )
        assertEquals(
            DayStatus.OVERDUE,
            dayItems(listOf(task), listOf(late), "2026-12-02", "2026-12-03", SETTLE, localAt("2026-12-03", "10:00")).single().status,
        )
    }

    @Test
    fun dayItems_补的卡归超时_当天完成统计仍算完成() {
        // 「超时」里包含已补卡：状态是 OVERDUE，靠 check.makeup 区分「超时 · 已补卡」
        val task = dailyTask(id = "d1")
        val made = checkIn(taskId = "d1", date = "2026-12-02", makeup = true)
        val items = dayItems(listOf(task), listOf(made), "2026-12-02", "2026-12-03", SETTLE, localAt("2026-12-03", "10:00"))
        assertEquals(1, items.size)
        assertEquals(DayStatus.OVERDUE, items.single().status)
        assertEquals(true, items.single().check?.makeup)
        assertEquals(made, items.single().check)
        assertEquals(1, dayStats(items).done)
    }

    @Test
    fun dayItems_待办在别的日子打的勾也算完成_并记得那天() {
        val t = todoTask(id = "t1", dueDate = "2026-12-02")
        val c = checkIn(taskId = "t1", date = "2026-12-01", at = isoAt("2026-12-01", "09:00"))
        val item = dayItems(listOf(t), listOf(c), "2026-12-02", "2026-12-03", SETTLE).single()
        assertEquals(DayStatus.DONE, item.status)
        assertEquals("2026-12-01", item.checkedOn)
    }

    @Test
    fun dayItems_已结束任务不再进入日历日明细() {
        // 删除 / 改名留下的已结束任务，日历日明细里也一并撤下（当日记录不显示）
        val old = dailyTask(
            id = "old",
            archived = true,
            endedAt = isoAt("2026-12-03", "12:00"),
            createdAt = isoAt("2026-12-01", "09:00"),
        )
        val checkIns = listOf(
            checkIn(taskId = "old", date = "2026-12-01", at = isoAt("2026-12-01", "20:00")),
            checkIn(taskId = "old", date = "2026-12-02", at = isoAt("2026-12-02", "20:00")),
        )
        for (d in listOf("2026-12-01", "2026-12-02", "2026-12-03", "2026-12-04")) {
            assertTrue(
                dayItems(listOf(old), checkIns, d, "2026-12-05", SETTLE, localAt("2026-12-05", "10:00")).isEmpty(),
            )
        }
    }

    @Test
    fun dayItems_改名后只保留进行中的新任务_不再多出旧任务行() {
        val old = dailyTask(
            id = "old",
            archived = true,
            endedAt = isoAt("2026-12-03", "12:00"),
            createdAt = isoAt("2026-12-01", "09:00"),
        )
        val new = dailyTask(id = "new", createdAt = isoAt("2026-12-03", "13:00"))
        val checkIns = listOf(checkIn(taskId = "new", date = "2026-12-03", at = isoAt("2026-12-03", "20:00")))
        val items = dayItems(listOf(old, new), checkIns, "2026-12-03", "2026-12-03", SETTLE, localAt("2026-12-03", "21:00"))
        assertEquals(listOf("new"), items.map { it.task.id })
        assertEquals(DayStatus.DONE, items.single().status)
    }

    @Test
    fun dayItems_没有结束时间的旧归档也不再补行() {
        val old = dailyTask(id = "old", archived = true, endedAt = null, createdAt = isoAt("2026-12-01", "09:00"))
        val checkIns = listOf(checkIn(taskId = "old", date = "2026-12-02", at = isoAt("2026-12-02", "20:00")))
        assertTrue(dayItems(listOf(old), checkIns, "2026-12-02", "2026-12-05", SETTLE, localAt("2026-12-05", "10:00")).isEmpty())
        assertTrue(dayItems(listOf(old), checkIns, "2026-12-01", "2026-12-05", SETTLE, localAt("2026-12-05", "10:00")).isEmpty())
    }

    @Test
    fun dayItems_已结束的待办到期日也不再显示() {
        val t = todoTask(
            id = "t1",
            dueDate = "2026-12-02",
            archived = true,
            endedAt = isoAt("2026-12-02", "12:00"),
            createdAt = isoAt("2026-12-01", "09:00"),
        )
        val c = checkIn(taskId = "t1", date = "2026-12-02", at = isoAt("2026-12-02", "10:00"))
        assertTrue(dayItems(listOf(t), listOf(c), "2026-12-02", "2026-12-05", SETTLE, localAt("2026-12-05", "10:00")).isEmpty())
        assertTrue(dayItems(listOf(t), listOf(c), "2026-12-03", "2026-12-05", SETTLE, localAt("2026-12-05", "10:00")).isEmpty())
    }

    @Test
    fun dayItems_周期任务日明细带循环第几天与截止时间_已结束的不出现() {
        val cycle = Task(
            id = "c1",
            title = "夜班巡检",
            kind = TaskKind.CYCLE,
            color = "#4f46e5",
            createdAt = isoAt("2026-12-01", "09:00"),
        )
        val cfg = CycleConfig(
            from = "2026-12-01", days = 4, anchor = 1,
            slots = listOf(CycleSlot(day = 3, taskId = "c1", time = "21:05", enabled = true)),
            modeId = "m1",
        )
        val item = dayItems(
            listOf(cycle), emptyList(), "2026-12-03", "2026-12-03", SETTLE,
            localAt("2026-12-03", "10:00"), cycleHistory = emptyList(), cycle = cfg,
        ).single()
        assertEquals(3, item.cycleDay)
        assertEquals("21:05", item.cycleTime)
        assertEquals(DayStatus.PENDING, item.status)

        val ended = cycle.copy(archived = true, endedAt = isoAt("2026-12-02", "12:00"))
        assertTrue(
            dayItems(
                listOf(ended), emptyList(), "2026-12-03", "2026-12-03", SETTLE,
                localAt("2026-12-03", "10:00"), cycleHistory = emptyList(), cycle = cfg,
            ).isEmpty(),
        )
    }

    @Test
    fun dayStats_漏几项与百分比() {
        val s = DayStats(total = 4, done = 2)
        assertEquals(2, s.missed)
        assertEquals(50, s.percent)
        assertEquals(0, DayStats(0, 0).percent)
    }

    @Test
    fun todayProgress_逾期待办算今天该做() {
        val tasks = listOf(
            dailyTask(id = "d1"),
            dailyTask(id = "d2", weekdays = listOf(4)), // 12/03 是周四
            todoTask(id = "t1", dueDate = "2026-12-10"), // 还没到期，不算
            todoTask(id = "t2", dueDate = "2026-12-01"), // 逾期，欠着
        )
        val empty = todayProgress(tasks, emptyList(), "2026-12-03")
        assertEquals(3, empty.total)
        assertEquals(0, empty.done)

        val withCheck = todayProgress(tasks, listOf(checkIn(taskId = "d1", date = "2026-12-03")), "2026-12-03")
        assertEquals(3, withCheck.total)
        assertEquals(1, withCheck.done)
        assertEquals(33, withCheck.percent)
    }

    // ---------------------------------------------------------- 补卡候选

    @Test
    fun makeupCandidates_最近14天_不含今天() {
        val task = dailyTask(id = "d1", createdAt = isoAt("2026-11-01", "09:00"))
        val items = makeupCandidates(listOf(task), emptyList(), "2026-12-03", "2026-11-01", SETTLE)
        assertEquals(14, items.size)
        assertEquals("2026-12-02", items.first().date)
        assertEquals("2026-11-19", items.last().date)
        assertTrue(items.none { it.date == "2026-12-03" })
    }

    @Test
    fun makeupCandidates_同一天同一任务已有记录的不出现() {
        val task = dailyTask(id = "d1", createdAt = isoAt("2026-11-01", "09:00"))
        val items = makeupCandidates(
            listOf(task),
            listOf(checkIn(taskId = "d1", date = "2026-12-01")),
            "2026-12-03",
            "2026-11-01",
            SETTLE,
        )
        assertEquals(13, items.size)
        assertTrue(items.none { it.date == "2026-12-01" })
    }

    @Test
    fun makeupCandidates_建任务之前的日子不算漏() {
        val task = dailyTask(id = "d1", createdAt = isoAt("2026-11-25", "09:00"))
        val items = makeupCandidates(listOf(task), emptyList(), "2026-12-03", "2026-11-01", SETTLE)
        // 11/25 ~ 12/02 共 8 天
        assertEquals(8, items.size)
        assertEquals("2026-11-25", items.last().date)
    }

    @Test
    fun makeupCandidates_pointsSince之前不补() {
        val task = dailyTask(id = "d1", createdAt = isoAt("2026-11-01", "09:00"))
        val items = makeupCandidates(listOf(task), emptyList(), "2026-12-03", "2026-11-28", SETTLE)
        assertEquals(5, items.size) // 11/28 ~ 12/02
        assertEquals("2026-11-28", items.last().date)
    }

    @Test
    fun makeupCandidates_只补轮到的那几天() {
        val task = dailyTask(id = "d1", weekdays = listOf(1, 3, 5), createdAt = isoAt("2026-11-01", "09:00"))
        val items = makeupCandidates(listOf(task), emptyList(), "2026-12-03", "2026-11-01", SETTLE)
        // 11/19~12/02 之间的周一三五：11/20(五) 11/23(一) 11/25(三) 11/27(五) 11/30(一) 12/02(三)
        assertEquals(6, items.size)
        assertEquals(
            listOf("2026-12-02", "2026-11-30", "2026-11-27", "2026-11-25", "2026-11-23", "2026-11-20"),
            items.map { it.date },
        )
    }

    @Test
    fun makeupCandidates_归档任务与一次性待办不参与() {
        val archived = dailyTask(id = "d1", archived = true)
        val todo = todoTask(id = "t1", dueDate = "2026-12-01")
        assertTrue(makeupCandidates(listOf(archived, todo), emptyList(), "2026-12-03", "2026-11-01", SETTLE).isEmpty())
    }

    @Test
    fun makeupCandidates_建任务当天已过截止不算漏() {
        val task = dailyTask(id = "d1", deadline = "23:00", createdAt = isoAt("2026-12-02", "23:30"))
        assertTrue(makeupCandidates(listOf(task), emptyList(), "2026-12-03", "2026-11-01", SETTLE).isEmpty())
    }

    @Test
    fun makeupCandidates_坏日期不炸_直接空() {
        val task = dailyTask(id = "d1")
        assertTrue(makeupCandidates(listOf(task), emptyList(), "2026/12/03", "2026-11-01", SETTLE).isEmpty())
        assertTrue(makeupCandidates(listOf(task), emptyList(), "2026-12-03", "2026-11-01", SETTLE, days = 0).isEmpty())
    }

    // ---------------------------------------------------------- 连续天数

    @Test
    fun bestStreakAcross_取所有任务里最长的一段() {
        val d1 = dailyTask(id = "d1")
        val d2 = dailyTask(id = "d2", createdAt = isoAt("2026-11-01", "09:00"))
        val checkIns = listOf(
            checkIn(taskId = "d1", date = "2026-12-01"),
            checkIn(taskId = "d1", date = "2026-12-02"),
            checkIn(taskId = "d1", date = "2026-12-03"),
            checkIn(taskId = "d2", date = "2026-12-02"),
        )
        assertEquals(3, bestStreakAcross(listOf(d1, d2), checkIns, "2026-12-03"))
        assertEquals(0, bestStreakAcross(emptyList(), checkIns, "2026-12-03"))
    }

    @Test
    fun bestStreakAcross_已结束任务的历史也算最长连续() {
        // 删掉/改名后的任务 archived=true，但它的连续打卡纪录不应消失
        val ended = dailyTask(id = "old", archived = true, endedAt = isoAt("2026-12-05", "12:00"))
        val active = dailyTask(id = "new", createdAt = isoAt("2026-12-04", "09:00"))
        val checkIns = listOf(
            checkIn(taskId = "old", date = "2026-12-01"),
            checkIn(taskId = "old", date = "2026-12-02"),
            checkIn(taskId = "old", date = "2026-12-03"),
            checkIn(taskId = "old", date = "2026-12-04"),
            checkIn(taskId = "new", date = "2026-12-05"),
        )
        assertEquals(4, bestStreakAcross(listOf(ended, active), checkIns, "2026-12-05"))
    }

    @Test
    fun bestStreakAcross_归档的周期任务也算最长连续() {
        val ended = Task(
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
        assertEquals(
            2,
            bestStreakAcross(
                listOf(ended), ck, "2026-12-10",
                cycleHistory = emptyList(), cycle = cfg,
                now = Date(localAt("2026-12-10", "12:00").time),
            ),
        )
    }
}
