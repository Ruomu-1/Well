package com.ruomu.well.domain

import com.ruomu.well.data.AppData
import com.ruomu.well.data.Profile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 本机多账号索引的纯函数测试。
 *
 * 这里只管「列表怎么排、加/删/改名怎么算、存成什么 JSON」；
 * 真正的读写盘在 WellStore（依赖 SharedPreferences，JVM 单测里跑不了）。
 */
class AccountsTest {

    private fun slot(
        id: String,
        name: String = "我",
        at: Long = 0L,
        emoji: String = "",
        color: String = "",
        code: String = "",
        needLogin: Boolean = false,
    ) = AccountSlot(
        id = id,
        code = code,
        nickname = name,
        avatarColor = color,
        avatarEmoji = emoji,
        lastUsedAt = at,
        needLogin = needLogin,
    )

    @Test
    fun 最近用过的排最前() {
        val list = listOf(slot("a", at = 100), slot("b", at = 300), slot("c", at = 200))
        assertEquals(listOf("b", "c", "a"), accountsSorted(list).map { it.id })
    }

    @Test
    fun 时间一样时顺序稳定_不随列表原顺序跳() {
        val one = listOf(slot("b", "小王", 0), slot("a", "阿明", 0))
        val other = listOf(slot("a", "阿明", 0), slot("b", "小王", 0))
        val sortedOne = accountsSorted(one).map { it.id }
        // 两种输入顺序必须得到同一个顺序，否则列表每次刷新都会跳，容易点错
        assertEquals(sortedOne, accountsSorted(other).map { it.id })
        assertEquals(setOf("a", "b"), sortedOne.toSet())
    }

    @Test
    fun 新账号追加到末尾() {
        val list = listOf(slot("a", at = 1))
        val next = upsertAccount(list, slot("b", "小李", at = 2))
        assertEquals(2, next.size)
        assertEquals(listOf("a", "b"), next.map { it.id })
    }

    @Test
    fun 同编号是替换不是追加() {
        val list = listOf(slot("a", "旧名", at = 1), slot("b", at = 1))
        val next = upsertAccount(list, slot("a", "新名", at = 9))
        assertEquals(2, next.size)
        assertEquals("新名", next.first { it.id == "a" }.nickname)
        assertEquals(9L, next.first { it.id == "a" }.lastUsedAt)
    }

    @Test
    fun 删掉一个不影响其他() {
        val list = listOf(slot("a"), slot("b"), slot("c"))
        assertEquals(listOf("a", "c"), dropAccount(list, "b").map { it.id })
    }

    @Test
    fun 删不存在的编号是原样返回() {
        val list = listOf(slot("a"))
        assertEquals(listOf("a"), dropAccount(list, "zzz").map { it.id })
    }

    @Test
    fun 昵称空着按我显示() {
        assertEquals("我", slotOf("a", "", "", "", "", 0).nickname)
    }

    @Test
    fun 索引存成合法JSON_字段齐全() {
        val json = accountsToJson(listOf(slot("a", "小王", at = 123, emoji = "🎯", color = "#DC2626", code = "AB12CD34")))
        assertTrue(json.startsWith("["))
        assertTrue(json.endsWith("]"))
        assertTrue(json.contains("\"id\":\"a\""))
        assertTrue(json.contains("\"nickname\":\"小王\""))
        assertTrue(json.contains("\"code\":\"AB12CD34\""))
        assertTrue(json.contains("\"avatarEmoji\":\"🎯\""))
        assertTrue(json.contains("\"avatarColor\":\"#DC2626\""))
        assertTrue(json.contains("\"lastUsedAt\":123"))
    }

    @Test
    fun 昵称里的引号会被转义_不会把JSON弄坏() {
        val json = accountsToJson(listOf(slot("a", "他说\"你好\"")))
        assertTrue(json.contains("他说\\\"你好\\\""))
    }

    @Test
    fun 空列表存成空数组() {
        assertEquals("[]", accountsToJson(emptyList()))
    }

    @Test
    fun 要重新登录的账号在JSON里带标记() {
        val json = accountsToJson(listOf(slot("a", needLogin = true), slot("b")))
        assertTrue(json.contains("\"needLogin\":true"))
        assertTrue(json.contains("\"needLogin\":false"))
    }

    @Test
    fun 要重新登录不影响排序() {
        // 被顶下线的账号不该因为「要重新登录」就跳到最上面或最下面，
        // 排序只看用过的先后——否则列表会来回跳，登录时容易点错。
        val list = listOf(slot("a", at = 100, needLogin = true), slot("b", at = 300))
        assertEquals(listOf("b", "a"), accountsSorted(list).map { it.id })
    }

    @Test
    fun 标记重新登录只动这个账号的标记位() {
        // 原来这里只调了一次 data class 的 copy()（测的是编译器生成的代码）。
        // 改成测真正的逻辑：选中哪个、改了什么、别的账号有没有被牵动。
        val a = slot("a", name = "小王", code = "AB12CD34", at = 100)
        val b = slot("b", name = "小李", code = "EF34GH56", at = 200)
        val next = markNeedLoginIn(listOf(a, b), "a")

        assertEquals(2, next.size)
        assertTrue(next[0].needLogin)
        assertFalse(next[1].needLogin)
        // 除了 needLogin，一个字都不许变
        assertEquals(a.copy(needLogin = true), next[0])
        assertEquals(b, next[1])
    }

    @Test
    fun 标记一个不存在的账号时原列表不动() {
        val list = listOf(slot("a", at = 100))
        assertEquals(list, markNeedLoginIn(list, "nope"))
        assertEquals(list, markNeedLoginIn(list, ""))
    }

    // ---------------------------------------------------------------- 注销范围

    /** 一台"刚装好、什么都没同步过"的手机。 */
    private fun fresh() = AppData(profile = Profile(id = "u1", code = "K7M2QP4X"))

    @Test
    fun 有通行证时先让服务器删() {
        assertEquals(DeleteScope.ServerThenLocal, deleteScopeOf(fresh().copy(token = "tok-1")))
    }

    @Test
    fun 纯单机账号才允许跳过服务器() {
        // 四个「已同步」标记全空 + 没有通行证 = 一个字节都没出去过
        assertEquals(DeleteScope.LocalOnly, deleteScopeOf(fresh()))
    }

    @Test
    fun 通行证被清掉但以前同步过时必须先重新登录() {
        // 这条是本轮补的：同步时服务器回 authFailed（别的手机登录过）会把 token 清成空串，
        // 而服务器上那份任务、打卡、聊天还在。只看 token 就会"注销成功但数据还在"。
        // 四个标记里任何一个非空都要拦下来，逐个验一遍，别漏。
        val noToken = fresh()
        assertEquals(
            DeleteScope.NeedLoginFirst,
            deleteScopeOf(noToken.copy(sentPw = "v2.100000.a.b")),
        )
        assertEquals(
            DeleteScope.NeedLoginFirst,
            deleteScopeOf(noToken.copy(ackedTasks = "0123456789abcdef")),
        )
        assertEquals(
            DeleteScope.NeedLoginFirst,
            deleteScopeOf(noToken.copy(ackedCheckIns = "0123456789abcdef")),
        )
        assertEquals(
            DeleteScope.NeedLoginFirst,
            deleteScopeOf(noToken.copy(ackedPoints = "0123456789abcdef")),
        )
    }
}
