package com.ruomu.well.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 读盘三态的判定。
 *
 * 为什么只能测这个壳：真正的解析要 org.json，JVM 单测里它是「not mocked」的桩，
 * 所以这里注入一个假的解析器，验证「没存过 / 坏了 / 读到了」分得开。
 * 这正是那个 bug 的根因——原来三种情况合并成同一个 null。
 */
class StoreLoadTest {

    @Test
    fun 没有这个键就是空_不是坏了() {
        assertEquals(LoadOutcome.Empty, loadOutcome<String>(null) { it })
        assertEquals(LoadOutcome.Empty, loadOutcome<String>("") { it })
        assertEquals(LoadOutcome.Empty, loadOutcome<String>("   ") { it })
    }

    @Test
    fun 解析不出来要判成坏了_并且把原文带回来() {
        val broken = "{ 这是半截 json"
        val out = loadOutcome<String>(broken) { throw IllegalArgumentException("bad json") }
        assertTrue(out is LoadOutcome.Broken)
        assertEquals(broken, (out as LoadOutcome.Broken).raw)
    }

    @Test
    fun 解析器返回null也算坏了() {
        val out = loadOutcome<String>("{}") { null }
        assertTrue(out is LoadOutcome.Broken)
    }

    @Test
    fun 解析成功就是读到了() {
        val out = loadOutcome<String>("{\"a\":1}") { it }
        assertEquals(LoadOutcome.Ok("{\"a\":1}"), out)
    }

    @Test
    fun 解析器抛任何异常都不会让调用方崩() {
        // 例如 JSONException、NumberFormatException —— 都按「坏了」处理，不让 App 起不来
        val out = loadOutcome<Int>("123") { error("boom") }
        assertTrue(out is LoadOutcome.Broken)
    }

    // -------------------------------------------------- 「等对方同意」那一行的名字

    @Test
    fun 没有昵称时用占位名_缺键和空串() {
        // 服务器不在 outgoing 里下发昵称，绝大多数情况都走这一支
        assertEquals(UNKNOWN_PARTNER_NAME, outgoingNickname(null))
        assertEquals(UNKNOWN_PARTNER_NAME, outgoingNickname(""))
        assertEquals(UNKNOWN_PARTNER_NAME, outgoingNickname("   "))
    }

    @Test
    fun 字面量null也要当成没有() {
        // AOSP 的 org.json 遇到「键存在、值是 null」时 optString 返回字符串 "null"；
        // 老版本会把这种脏值写进本机 JSON，读回来就是四个字母，界面上不能显示成名字
        assertEquals(UNKNOWN_PARTNER_NAME, outgoingNickname("null"))
    }

    @Test
    fun 有真名就照原样显示() {
        // 万一以后服务器又开始下发（比如对方已经同意），不能把真名也吞掉
        assertEquals("小明", outgoingNickname("小明"))
    }

    // -------------------------------------------------- poll 专用游标

    @Test
    fun pollSince缺键时是空串() {
        // 老存量数据没有这个键：读成空串 = 第一轮 poll 从头带（只多几条聊天，无害）
        assertEquals("", AppData().pollSince)
    }

    @Test
    fun pollSince经过各种copy都不会丢() {
        // 真正的 toJson / fromJson 往返要 org.json（JVM 单测里是桩，见这个文件顶部），
        // 所以这里守的是另一半：所有经由 copy() 重建 AppData 的路径
        // （mergePoll / mergeSync / 切账号 / 清空数据）都不许把它弄丢。
        // 报文那一半由 `WireTest.poll 请求体只带通行证和 poll 自己的游标` 覆盖。
        val d = AppData(pollSince = "2026-12-03T02:00:05.000Z")
        assertEquals("2026-12-03T02:00:05.000Z", d.copy(token = "x").pollSince)
        assertEquals("2026-12-03T02:00:05.000Z", d.copy(chats = emptyList()).pollSince)
        assertEquals("2026-12-03T02:00:05.000Z", d.copy(serverSince = "2026-12-03T01:00:00.000Z").pollSince)
    }

    // -------------------------------------------------- 删除打卡墓碑

    @Test
    fun 删除墓碑经过copy不会丢_默认是空() {
        assertTrue(AppData().deletedCheckIns.isEmpty())
        val d = AppData(deletedCheckIns = listOf("c1"))
        assertEquals(listOf("c1"), d.copy(token = "x").deletedCheckIns)
        assertEquals(listOf("c1"), d.copy(checkIns = emptyList()).deletedCheckIns)
    }
}
