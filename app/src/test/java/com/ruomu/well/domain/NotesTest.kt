package com.ruomu.well.domain

import com.ruomu.well.data.Note
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 随手记的排序与分组。
 * 「最新的在最上面」「展开后按天分组」两条规则写错了，用户会以为记录丢了。
 */
class NotesTest {

    private fun note(id: String, text: String, date: String, hm: String = "10:00") =
        Note(id = id, text = text, at = isoAt(date, hm))

    @Test
    fun 最新的排最前() {
        val list = listOf(
            note("a", "前天", "2026-12-01"),
            note("c", "今天早上", "2026-12-03", "08:00"),
            note("b", "昨天", "2026-12-02"),
            note("d", "今天下午", "2026-12-03", "15:00"),
        )
        assertEquals(listOf("d", "c", "b", "a"), notesSorted(list).map { it.id })
    }

    @Test
    fun 时间解析不出来的排最后_不插到今天上面() {
        val list = listOf(
            Note(id = "bad", text = "坏时间", at = "不是时间"),
            note("good", "今天", "2026-12-03"),
        )
        assertEquals(listOf("good", "bad"), notesSorted(list).map { it.id })
    }

    @Test
    fun 分组标签_今天昨天和日期() {
        assertEquals("今天", noteDayLabel("2026-12-03", "2026-12-03"))
        assertEquals("昨天", noteDayLabel("2026-12-02", "2026-12-03"))
        assertEquals("12 月 1 日", noteDayLabel("2026-12-01", "2026-12-03"))
        assertEquals("11 月 9 日", noteDayLabel("2026-11-09", "2026-12-03"))
    }

    @Test
    fun 跨年的记录写完整年份_不然看不出是哪年() {
        assertEquals("2025-12-28", noteDayLabel("2025-12-28", "2026-01-02"))
    }

    @Test
    fun 按天分组_组和组里都是新的在前() {
        val list = listOf(
            note("a", "一", "2026-12-01"),
            note("b", "二", "2026-12-03", "09:00"),
            note("c", "三", "2026-12-03", "18:00"),
            note("d", "四", "2026-12-02"),
        )
        val groups = noteGroups(list, "2026-12-03")
        assertEquals(listOf("今天", "昨天", "12 月 1 日"), groups.map { it.label })
        assertEquals(listOf("c", "b"), groups.first().notes.map { it.id })
    }

    @Test
    fun 空列表没有分组() {
        assertTrue(noteGroups(emptyList(), "2026-12-03").isEmpty())
    }

    @Test
    fun 超过上限丢最旧的那几条() {
        val list = (1..5).map { note("n$it", "第 $it 条", "2026-12-0$it") }
        val kept = trimNotes(list, keep = 3)
        assertEquals(3, kept.size)
        assertEquals(listOf("n5", "n4", "n3"), kept.map { it.id })
    }

    @Test
    fun 上限之内的不删任何一条_只是按时间排好() {
        val list = (1..3).map { note("n$it", "第 $it 条", "2026-12-0$it") }
        val kept = trimNotes(list, keep = 300)
        assertEquals(3, kept.size)
        assertEquals(listOf("n3", "n2", "n1"), kept.map { it.id })
    }

    @Test
    fun 没有时间的记录归到更早一组() {
        val list = listOf(Note(id = "x", text = "旧数据", at = ""))
        assertEquals("更早", noteGroups(list, "2026-12-03").first().label)
    }
}
