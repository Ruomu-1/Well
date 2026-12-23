package com.ruomu.well.domain

import com.ruomu.well.data.Note

/**
 * 随手记的纯函数：排序、按天分组（条数不再设上限）。
 *
 * 界面上「按时间倒序、最新的在最上面」和「展开后按天分组（今天 / 昨天 / 12 月 1 日）」
 * 两条规则都在这里，界面只负责画。
 */

/** 历史规则：addNote 不再裁剪，随手记条数不设上限。这个常量与 trimNotes 保留给旧数据与单测，不再有新调用点。 */
const val NOTE_KEEP = 300

/** 最新的在最前。时间解析不出来的一律排到最后（不让坏数据插到「今天」上面）。 */
fun notesSorted(notes: List<Note>): List<Note> =
    notes.sortedByDescending { parseIso(it.at)?.time ?: Long.MIN_VALUE }

/** 一个分组：哪一天 + 那天下面几条（已经按时间倒序）。 */
data class NoteGroup(val date: String, val label: String, val notes: List<Note>)

/** 「今天」「昨天」「12 月 1 日」；同一年才省略年份。 */
fun noteDayLabel(date: String, today: String): String = when {
    date == today -> "今天"
    date == addDays(today, -1) -> "昨天"
    date.isBlank() -> "更早"
    date.length >= 7 && date.take(4) == today.take(4) ->
        "${date.substring(5, 7).trimStart('0').ifBlank { "0" }} 月 " +
            "${date.substring(8).trimStart('0').ifBlank { "0" }} 日"
    else -> date
}

/** 按天分组，组和组里的条目都是新的在前。 */
fun noteGroups(notes: List<Note>, today: String): List<NoteGroup> =
    notesSorted(notes)
        .groupBy { localDateOf(it.at) }
        .map { (date, items) -> NoteGroup(date, noteDayLabel(date, today), items) }
        .sortedByDescending { g ->
            if (g.date.isBlank()) Long.MIN_VALUE else (parseDate(g.date)?.time ?: Long.MIN_VALUE)
        }

/** 历史规则：按条数裁剪（丢最旧的）。addNote 不再调用，只留给旧数据与单测。 */
fun trimNotes(notes: List<Note>, keep: Int = NOTE_KEEP): List<Note> =
    notesSorted(notes).take(keep)
