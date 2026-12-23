package com.ruomu.well.domain

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * 今日页三栏排序 + 「原位停顿」规则。
 *
 * 行为口径：点完打卡先留在原位 350ms（数据已经算完成），到点才沉到已完成区末尾。
 */
class TodayOrderTest {

    private data class Row(val id: String, val done: Boolean, val at: String = "")

    private fun order(rows: List<Row>, held: Set<String> = emptySet()): List<String> =
        orderTodayRows(
            rows = rows,
            heldIds = held,
            idOf = { it.id },
            isDone = { it.done },
            doneAt = { it.at },
        ).map { it.id }

    @Test
    fun 未完成在前_已完成按打卡时间沉底() {
        val rows = listOf(
            Row("A", false),
            Row("B", true, "2026-12-20T08:00:00"),
            Row("C", false),
            Row("D", true, "2026-12-20T07:00:00"),
        )
        assertEquals(listOf("A", "C", "D", "B"), order(rows))
    }

    @Test
    fun 刚打完还在停顿里_留在原位不重排() {
        // 点击后数据已变成已完成，但 id 仍在 heldIds 里
        val afterClick = listOf(
            Row("A", true, "2026-12-20T09:00:00"),
            Row("B", false),
            Row("C", false),
        )
        assertEquals(listOf("A", "B", "C"), order(afterClick, held = setOf("A")))
    }

    @Test
    fun 停顿结束_刚打完的沉到已完成区最末() {
        val rows = listOf(
            Row("A", true, "2026-12-20T09:00:00"),
            Row("B", true, "2026-12-20T08:00:00"),
            Row("C", false),
        )
        // heldIds 已移除 A：C 之后是已完成的 B、A（刚打完的排最末）
        assertEquals(listOf("C", "B", "A"), order(rows))
    }

    @Test
    fun 中间行在停顿期间仍在原位_停顿结束后上方未完成任务向上补位() {
        val rows = listOf(
            Row("A", false),
            Row("B", true, "2026-12-20T09:00:00"),
            Row("C", false),
            Row("D", true, "2026-12-20T07:00:00"),
        )
        // 停顿中：B 仍夹在 A 与 C 之间，D 保持沉底
        assertEquals(listOf("A", "B", "C", "D"), order(rows, held = setOf("B")))
        // 停顿结束：B 沉到已完成区末尾（在 D 之后），A、C 连在一起
        assertEquals(listOf("A", "C", "D", "B"), order(rows))
    }

    @Test
    fun 停顿期间撤销打卡_立即回到未完成队列的原位置() {
        val undone = listOf(
            Row("A", false),
            Row("B", false),
            Row("C", false),
        )
        assertEquals(listOf("A", "B", "C"), order(undone, held = emptySet()))
        assertEquals(listOf("A", "B", "C"), order(undone, held = setOf("B")))
    }

    @Test
    fun 同一时刻完成的保持原顺序() {
        val rows = listOf(
            Row("X", true, "2026-12-20T09:00:00"),
            Row("Y", true, "2026-12-20T09:00:00"),
        )
        assertEquals(listOf("X", "Y"), order(rows))
    }

    @Test
    fun 全是未完成或空列表保持原样() {
        val rows = listOf(Row("A", false), Row("B", false), Row("C", false))
        assertEquals(listOf("A", "B", "C"), order(rows))
        assertEquals(emptyList<String>(), order(emptyList()))
    }
}
