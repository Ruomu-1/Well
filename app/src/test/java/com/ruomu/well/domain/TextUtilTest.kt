package com.ruomu.well.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

/**
 * 按码点截断：聊天 200 字、昵称首字都会经过它。
 * 按 UTF-16 截会把 emoji 切成半个，界面上就是「�」。
 */
class TextUtilTest {

    @Test
    fun 普通文字按字数截() {
        assertEquals("abcd", "abcdef".takeCodePoints(4))
        assertEquals("abc", "abc".takeCodePoints(4))
    }

    @Test
    fun emoji算一个字而不是两个() {
        // 「🐱」是一个码点、两个 UTF-16 单元
        assertEquals(1, "🐱".codePointLen())
        assertEquals(2, "🐱🐶".codePointLen())
        // take(1) 会截出孤立高位代理；takeCodePoints 不会
        assertEquals("🐱", "🐱🐶".takeCodePoints(1))
        assertEquals("🐱🐶猫", "🐱🐶猫".takeCodePoints(3))
    }

    @Test
    fun 截断后不留下半个代理对() {
        // 旧写法 `assertEquals(taken, String(taken.toCharArray()))` 恒成立（左边就是右边），
        // 什么都没验证。改成真的逐个码元看有没有孤立代理。
        val cut = "一二三四五🐱".takeCodePoints(5)
        assertEquals("一二三四五", cut)
        assertFalse("切在 emoji 前，结果里不该有孤立代理", hasLoneSurrogate(cut))

        // 上限刚好包住 emoji：要留下完整的一个，不是半个
        val kept = "一二三四五🐱".takeCodePoints(6)
        assertEquals("一二三四五🐱", kept)
        assertFalse("包住 emoji 时不该有孤立代理", hasLoneSurrogate(kept))
        assertEquals(6, kept.codePointLen())
    }

    /** 高位后面必须紧跟低位，低位前面必须有高位。 */
    private fun hasLoneSurrogate(s: String): Boolean {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c.isHighSurrogate()) {
                if (i + 1 >= s.length || !s[i + 1].isLowSurrogate()) return true
                i += 2
                continue
            }
            if (c.isLowSurrogate()) return true
            i++
        }
        return false
    }

    @Test
    fun 首字取的是完整的一个字() {
        assertEquals("🐱", "🐱小明".firstCodePoint())
        assertEquals("张", "张三".firstCodePoint())
        assertEquals("", "".firstCodePoint())
    }

    @Test
    fun 上限为零或负数返回空串() {
        assertEquals("", "abc".takeCodePoints(0))
        assertEquals("", "abc".takeCodePoints(-3))
    }

    /**
     * 跨端上限表：客户端这几处输入各自的上限，切完都必须是「正好 N 个字、没有半个 emoji」。
     *
     * 服务端用的是同一套码点口径（`server.mjs` 的 `clip()`，selftest 里有对应断言）。
     * 以前只有聊天一处在测，标题 / 随手记漏在外面，所以、这类「改了聊天忘了别处」
     * 才会漏过去。
     */
    @Test
    fun 各处上限都按码点切_整条emoji也不留半个字() {
        val table = listOf(
            "任务标题" to 30,
            "聊天" to 200,
            "打气" to 300,
            "反馈" to 500,
            "随手记" to 2000,
        )
        for ((name, limit) in table) {
            // 全 emoji：最容易切在代理对中间
            val allEmoji = "🐱".repeat(limit + 50)
            val cutEmoji = allEmoji.takeCodePoints(limit)
            assertEquals("$name：码点数应等于上限", limit, cutEmoji.codePointLen())
            assertFalse("$name：全 emoji 截断后不该有孤立代理", hasLoneSurrogate(cutEmoji))

            // 中英混排 + 尾部 emoji：真实输入的样子
            val mixed = "打卡 " + "a".repeat(limit) + "🐱🐶"
            val cutMixed = mixed.takeCodePoints(limit)
            assertEquals("$name：混排也应正好 $limit 个字", limit, cutMixed.codePointLen())
            assertFalse("$name：混排截断后不该有孤立代理", hasLoneSurrogate(cutMixed))
        }
    }
}
