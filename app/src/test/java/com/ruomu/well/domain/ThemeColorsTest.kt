package com.ruomu.well.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 主题色的换算。滑条和预设都靠这几个纯函数，
 * 算错了不会崩，只会让用户选的颜色和屏幕上差一截，所以逐项钉住。
 */
class ThemeColorsTest {

    @Test
    fun 规范成大写六位_带不带井号都认() {
        assertEquals("#736EEC", normalizeHex("736eec"))
        assertEquals("#736EEC", normalizeHex("#736EEC"))
        assertEquals("#0F172A", normalizeHex("  #0f172a "))
    }

    @Test
    fun 不是六位十六进制就当没填() {
        assertNull(normalizeHex(""))
        assertNull(normalizeHex("#12345"))
        assertNull(normalizeHex("紫色"))
        assertNull(normalizeHex("#GGGGGG"))
    }

    @Test
    fun 品牌紫换算成色相饱和度明度() {
        val (h, s, l) = hexToHsl("#736EEC")!!
        assertEquals(242f, h, 1.5f)
        assertEquals(0.77f, s, 0.03f)
        assertEquals(0.68f, l, 0.02f)
    }

    @Test
    fun 灰色没有色相_饱和度是零() {
        val (h, s, _) = hexToHsl("#808080")!!
        assertEquals(0f, h, 0.01f)
        assertEquals(0f, s, 0.01f)
    }

    /** 两个颜色每个通道最多差 [tol]（8 位取整会带来 ±1 的误差）。 */
    private fun assertColorNear(expected: String, actual: String, tol: Int = 2) {
        val a = rgbOf(expected)!!
        val b = rgbOf(actual)!!
        assertTrue("$expected vs $actual", kotlin.math.abs(a.first - b.first) <= tol)
        assertTrue("$expected vs $actual", kotlin.math.abs(a.second - b.second) <= tol)
        assertTrue("$expected vs $actual", kotlin.math.abs(a.third - b.third) <= tol)
    }

    @Test
    fun 换过去再换回来颜色基本不变() {
        listOf("#736EEC", "#0EA5E9", "#16A34A", "#F59E0B", "#EF4444", "#0F172A").forEach { hex ->
            val (h, s, l) = hexToHsl(hex)!!
            assertColorNear(hex, hslToHex(h, s, l))
        }
    }

    @Test
    fun 默认主题的五个颜色一个字都不许变() {
        // 这组是 App 现在的外观；主题功能不该顺手把默认观感改掉
        val p = paletteOf("")
        assertEquals("#736EEC", p.brand)
        assertEquals("#5B56E0", p.dark)
        assertEquals("#EEF0FF", p.soft)
        assertEquals("#8B87F2", p.mid)
        assertEquals("#A5A2F6", p.light)
    }

    @Test
    fun 坏颜色退回默认主题而不是抛异常() {
        assertEquals(paletteOf("").brand, paletteOf("不是颜色").brand)
        assertEquals(paletteOf("").brand, paletteOf("#12").brand)
    }

    @Test
    fun 每个预设都能推出一整套_且深色更深浅底更浅() {
        THEME_PRESETS.forEach { hex ->
            val p = paletteOf(hex)
            val brandL = hexToHsl(p.brand)!!.third
            val darkL = hexToHsl(p.dark)!!.third
            val softL = hexToHsl(p.soft)!!.third
            assertTrue("$hex 的深色没有更深", darkL < brandL)
            assertTrue("$hex 的浅底不够浅", softL > 0.9f)
            assertTrue("$hex 的中间色没有更亮", hexToHsl(p.mid)!!.third >= brandL - 0.001f)
        }
    }

    @Test
    fun 预设是八个互不相同的颜色_第一个是默认紫() {
        assertEquals(8, THEME_PRESETS.size)
        assertEquals(DEFAULT_THEME, THEME_PRESETS.first())
        assertEquals(THEME_PRESETS.size, THEME_PRESETS.map { it.uppercase() }.distinct().size)
    }

    @Test
    fun 滑条初值能把颜色还原成三个整数() {
        val (h, s, l) = hslOf("#736EEC")
        assertEquals(242, h)
        assertEquals(77, s)
        assertEquals(68, l)
        // 用这三个整数拼回去，应该还是同一个颜色（滑条只留整数，允许 2 的误差）
        assertColorNear("#736EEC", hslToHex(h.toFloat(), s / 100f, l / 100f))
    }

    @Test
    fun 深浅两档都夹在合法范围里_不会推出白色或全黑() {
        // 亮黄色：明度 +14% 会超过 1，必须夹住
        val p = paletteOf("#FDE047")
        val (_, _, light) = hexToHsl(p.light)!!
        assertTrue(light <= 0.95f)
        // 近黑：明度 -9% 会掉到 0 以下，必须夹住
        val q = paletteOf("#050505")
        val (_, _, dark) = hexToHsl(q.dark)!!
        assertTrue(dark >= 0.17f)
    }

    @Test
    fun 换一个预设_深浅两个颜色和默认的不一样() {
        val blue = paletteOf("#0EA5E9")
        assertNotEquals(paletteOf("").soft, blue.soft)
        assertNotEquals(paletteOf("").dark, blue.dark)
    }

    // ---- 对比度：品牌色直接当文字色时，亮的几个预设根本看不清 ----

    @Test
    fun 琥珀当文字色时的原始对比度确实不达标() {
        // 报告里算的就是这个数：2.15。写进测试，免得以后有人把 readableOnWhite 去掉
        val c = contrastOnWhite("#F59E0B")
        assertTrue("实际 $c", c < 4.5)
        assertTrue("实际 $c", c > 2.0)
    }

    @Test
    fun 每个预设的文字色都在白底上达到四点五() {
        for (hex in THEME_PRESETS) {
            val p = paletteOf(hex)
            val c = contrastOnWhite(p.text)
            assertTrue("$hex -> ${p.text} 对比度 $c", c >= 4.5)
        }
    }

    @Test
    fun 默认紫的文字色比原色深但仍在同一色相上() {
        val p = paletteOf(DEFAULT_THEME)
        assertTrue(contrastOnWhite(p.text) >= 4.5)
        // 不是随手换成黑色：色相保持不变
        assertEquals(hexToHsl(p.brand)!!.first, hexToHsl(p.text)!!.first, 1.0f)
    }

    @Test
    fun 亮底用深字_深底用白字() {
        assertEquals("#FFFFFF", onColorFor("#4F46E5")) // 靛蓝够深
        assertEquals("#FFFFFF", onColorFor("#736EEC")) // 默认紫 4.06，大字够
        assertNotEquals("#FFFFFF", onColorFor("#F59E0B")) // 琥珀配白字只有 2.15
        assertNotEquals("#FFFFFF", onColorFor("#10B981")) // 青绿 2.54
    }

    @Test
    fun 已经够深的颜色不会被改动() {
        assertEquals("#4F46E5", readableOnWhite("#4F46E5"))
    }
}
