package com.ruomu.well.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 液态玻璃（轻薄冷白版）纯逻辑：系统分档、强度映射（线性柔化 + 淡冷白 tint）、双档插值、
 * 浅色背景预设与自定义。
 * 这些是「改了就会让界面表现或偏好解析走样」的地方，用测试钉住。
 */
class GlassThemeTest {

    @Test
    fun 支持档位_安卓13起完整_以下简易() {
        assertEquals(GlassSupport.FULL, glassSupportOf(33))
        assertEquals(GlassSupport.FULL, glassSupportOf(36))
        assertEquals(GlassSupport.BASIC, glassSupportOf(32))
        assertEquals(GlassSupport.BASIC, glassSupportOf(31))
        assertEquals(GlassSupport.BASIC, glassSupportOf(29))
        assertEquals(GlassSupport.BASIC, glassSupportOf(24))
    }

    @Test
    fun 低于安卓13不支持液态玻璃_点开关只提示不开启() {
        assertTrue(glassBlockedByOs(29))
        assertTrue(glassBlockedByOs(32))
        assertFalse(glassBlockedByOs(33))
        assertFalse(glassBlockedByOs(36))
    }

    @Test
    fun 强度越界会被夹到0和100_默认60() {
        assertEquals(60, GLASS_STRENGTH_DEFAULT)
        assertEquals(glassParamsOf(0), glassParamsOf(-30))
        assertEquals(glassParamsOf(100), glassParamsOf(999))
        assertEquals(0f, glassParamsOf(-1).strength, 0.0001f)
        assertEquals(1f, glassParamsOf(101).strength, 0.0001f)
        assertEquals(0.6f, glassParamsOf(60).strength, 0.0001f)
    }

    @Test
    fun 强度越高_柔化略增_冷白略浓_高光越强_回弹越大() {
        val low = glassParamsOf(0)
        val mid = glassParamsOf(60)
        val high = glassParamsOf(100)
        assertTrue(low.bendDp < mid.bendDp && mid.bendDp < high.bendDp)
        assertTrue(low.bezelDp < mid.bezelDp && mid.bezelDp < high.bezelDp)
        assertTrue(low.dispersion < mid.dispersion && mid.dispersion < high.dispersion)
        assertTrue(low.blurDp < mid.blurDp && mid.blurDp < high.blurDp)
        assertTrue(low.rimAlpha < mid.rimAlpha && mid.rimAlpha < high.rimAlpha)
        assertTrue(low.pressScale < mid.pressScale && mid.pressScale < high.pressScale)
        // 0% 完全不叠冷白雾，60% 淡冷白，100% 也只是轻薄柔化 + 淡冷白（0.33），不是厚磨砂
        assertTrue(low.fogAlpha < mid.fogAlpha && mid.fogAlpha < high.fogAlpha)
        assertEquals(0f, low.fogAlpha, 0.001f)
        assertEquals(0.33f, high.fogAlpha, 0.001f)
        assertEquals(0.198f, mid.fogAlpha, 0.001f)
        assertEquals(0.35f, low.rimAlpha, 0.001f)
        assertEquals(1.0f, high.rimAlpha, 0.001f)
        assertEquals(0f, low.blurDp, 0.001f)
        assertEquals(30f, high.blurDp, 0.001f)
        assertEquals(18f, mid.blurDp, 0.001f)
    }

    @Test
    fun 模糊半径_随强度线性变化_两端不糊与最糊() {
        assertEquals(0f, glassBlurDpOf(0), 0.001f)
        assertEquals(7.5f, glassBlurDpOf(25), 0.001f)
        assertEquals(15f, glassBlurDpOf(50), 0.001f)
        assertEquals(18f, glassBlurDpOf(60), 0.001f)
        assertEquals(30f, glassBlurDpOf(100), 0.001f)
        // 越界夹住
        assertEquals(0f, glassBlurDpOf(-20), 0.001f)
        assertEquals(30f, glassBlurDpOf(180), 0.001f)
        // 相邻 1% 的半径差恒定（线性）
        for (p in 0 until 100) {
            assertEquals(0.3f, glassBlurDpOf(p + 1) - glassBlurDpOf(p), 0.001f)
        }
    }

    @Test
    fun 模糊档位_九档递增_相邻两档连续插值() {
        assertEquals(9, GLASS_BLUR_STEPS_DP.size)
        assertEquals(0f, GLASS_BLUR_STEPS_DP.first(), 0.0001f)
        assertEquals(GLASS_BLUR_MAX_DP, GLASS_BLUR_STEPS_DP.last(), 0.0001f)
        for (i in 1 until GLASS_BLUR_STEPS_DP.size) {
            assertTrue(GLASS_BLUR_STEPS_DP[i] > GLASS_BLUR_STEPS_DP[i - 1])
        }
        // 0%：贴第 0 档（清晰底图），不混下一档
        val z = glassParamsOf(0)
        assertEquals(0, z.blurLo)
        assertEquals(1, z.blurHi)
        assertEquals(0f, z.blurMix, 0.0001f)
        // 60%：正好 18dp，落在档位上不混
        val mid = glassParamsOf(60)
        assertEquals(18f, GLASS_BLUR_STEPS_DP[mid.blurLo], 0.001f)
        assertEquals(0f, mid.blurMix, 0.0001f)
        // 50%：15dp 落在 14 与 18 之间，混 1/4
        val half = glassParamsOf(50)
        assertEquals(14f, GLASS_BLUR_STEPS_DP[half.blurLo], 0.001f)
        assertEquals(18f, GLASS_BLUR_STEPS_DP[half.blurHi], 0.001f)
        assertEquals(0.25f, half.blurMix, 0.0001f)
        // 100%：贴最后一档
        val top = glassParamsOf(100)
        assertEquals(GLASS_BLUR_STEPS_DP.lastIndex, top.blurLo)
        assertEquals(GLASS_BLUR_STEPS_DP.lastIndex, top.blurHi)
        assertEquals(0f, top.blurMix, 0.0001f)
        // 全程：lo <= hi，mix 在 0..1，且任意两个相邻强度间半径连续（不跳档）
        for (p in 0..100) {
            val g = glassParamsOf(p)
            assertTrue(g.blurLo <= g.blurHi)
            assertTrue(g.blurMix in 0f..1f)
            assertEquals(g.blurDp, glassBlurDpOf(p), 0.0001f)
            // 还原：插值出的半径与档位混合比一致
            val r = GLASS_BLUR_STEPS_DP[g.blurLo] +
                (GLASS_BLUR_STEPS_DP[g.blurHi] - GLASS_BLUR_STEPS_DP[g.blurLo]) * g.blurMix
            assertEquals(g.blurDp, r, 0.001f)
        }
    }

    @Test
    fun 背景预设_跟随主题排第一_其余按固定顺序() {
        assertEquals(
            listOf("theme", "mist", "aurora", "sunset", "mint", "lavender", "custom", "image"),
            GLASS_BG_PRESETS.map { it.id },
        )
        assertEquals("theme", GLASS_BG_DEFAULT)
        assertEquals("theme", normalizeGlassBgId(""))
        assertEquals("theme", normalizeGlassBgId("不存在"))
        assertEquals("custom", normalizeGlassBgId("custom"))
        assertEquals("image", normalizeGlassBgId("image"))
    }

    @Test
    fun 背景图_cover居中裁切_铺满屏幕且不变形() {
        // 竖图铺竖屏：高度刚好铺满，宽度居中裁切
        val tall = glassCover(1000f, 2000f, 1080f, 2400f)
        assertEquals(1.2f, tall[2], 0.0001f)
        assertEquals(0f, tall[1], 0.0001f)
        assertTrue(tall[0] <= 0f)
        // 横向长图铺竖屏：按屏幕高度放大，左右各裁掉一半
        val wide = glassCover(3000f, 1000f, 1080f, 2400f)
        assertEquals(2.4f, wide[2], 0.0001f)
        assertEquals(-3060f, wide[0], 0.001f)
        assertEquals(0f, wide[1], 0.001f)
        // 铺满校验：放大后的图一定不小于屏幕
        assertTrue(1000f * tall[2] >= 1080f && 2000f * tall[2] >= 2400f)
        assertTrue(3000f * wide[2] >= 1080f && 1000f * wide[2] >= 2400f)
        // 非法尺寸：退回原样不偏移，不抛异常
        val bad = glassCover(0f, 100f, 1080f, 2400f)
        assertEquals(0f, bad[0], 0.0001f)
        assertEquals(0f, bad[1], 0.0001f)
        assertEquals(1f, bad[2], 0.0001f)
    }

    @Test
    fun 背景参数_每个预设都是合法六位浅色_且互不相同() {
        val seen = mutableSetOf<String>()
        for (p in GLASS_BG_PRESETS) {
            val bg = glassBgOf("#736EEC", p.id, GLASS_BG_CUSTOM_DEFAULT)
            for (hex in listOf(bg.c1, bg.c2, bg.c3, bg.glow1, bg.glow2)) {
                assertEquals("预设 ${p.id} 的颜色 $hex 不合法", hex, normalizeHex(hex))
            }
            // 浅白主调：底三色必须够浅（深字才压得住、不发灰发脏），柔光团不设限
            for (hex in listOf(bg.c1, bg.c2, bg.c3)) {
                assertTrue("预设 ${p.id} 的底色 $hex 太暗", glassLum(hex) >= 0.78f)
            }
            assertTrue(bg.glow1Alpha in 0f..1f && bg.glow2Alpha in 0f..1f)
            val key = "${bg.c1}${bg.c2}${bg.c3}${bg.glow1}${bg.glow2}"
            assertTrue("预设 ${p.id} 与别的预设颜色重复", seen.add(key))
        }
    }

    @Test
    fun 跟随主题_换主题色背景跟着变_且都是浅色() {
        val purple = glassBgOf("#736EEC", "theme", GLASS_BG_CUSTOM_DEFAULT)
        val green = glassBgOf("#10B981", "theme", GLASS_BG_CUSTOM_DEFAULT)
        assertNotEquals(purple.c1, green.c1)
        assertNotEquals(purple.c2, green.c2)
        assertNotEquals(purple.glow1, green.glow1)
        // 同一个主题色算两次结果稳定
        assertEquals(purple, glassBgOf("#736EEC", "theme", GLASS_BG_CUSTOM_DEFAULT))
        // 8 个预设主题色算出来的底色都够浅
        for (hex in THEME_PRESETS) {
            val bg = glassBgOf(hex, "theme", GLASS_BG_CUSTOM_DEFAULT)
            for (c in listOf(bg.c1, bg.c2, bg.c3)) {
                assertTrue("主题 $hex 的底色 $c 太暗", glassLum(c) >= 0.78f)
            }
        }
    }

    @Test
    fun 预设背景_不随主题色变化() {
        val a = glassBgOf("#736EEC", "sunset", GLASS_BG_CUSTOM_DEFAULT)
        val b = glassBgOf("#10B981", "sunset", GLASS_BG_CUSTOM_DEFAULT)
        assertEquals(a, b)
    }

    @Test
    fun 自定义背景_用所选两色_第三色由两色混出() {
        val bg = glassBgOf("#736EEC", "custom", "#FFE2CC,#CFE2FF")
        assertEquals("#FFE2CC", bg.c1)
        assertEquals("#CFE2FF", bg.c2)
        assertEquals(glassLighten(glassMixHex("#FFE2CC", "#CFE2FF", 0.5f), 0.45f), bg.c3)
        assertEquals(glassLighten("#FFE2CC", 0.25f), bg.glow1)
        assertEquals(glassLighten("#CFE2FF", 0.25f), bg.glow2)
    }

    @Test
    fun 自定义背景_解析坏值退回默认_深色退回默认_单色更新不影响另一色() {
        val def = GLASS_BG_CUSTOM_DEFAULT
        assertEquals("#FFE2CC,#CFE2FF", def)
        assertEquals(def, normalizeGlassCustom(""))
        assertEquals(def, normalizeGlassCustom("不是颜色,也不是"))
        // 深色 / 太暗：主调会变暗 → 一律退回浅色默认
        assertEquals(def, normalizeGlassCustom("#1E293B,#0E7490"))
        assertEquals(def, normalizeGlassCustom("#1E293B,#CFE2FF"))
        assertEquals("#CFE2FF,#CFE2FF", normalizeGlassCustom("#CFE2FF,#4C1D95"))
        // 12 个浅色色板都收
        for (s in GLASS_BG_SWATCHES) {
            assertEquals("$s,$s", normalizeGlassCustom("$s,$s"))
            assertTrue("色板 $s 太暗", glassLum(s) >= GLASS_CUSTOM_MIN_LUM)
        }
        assertEquals("#FFE4D6,#BFDBFE", normalizeGlassCustom("#ffe4d6, #bfdbfe"))
        // 只有一段合法：另一段用默认
        assertEquals("#FFE2CC," + def.split(',')[1], normalizeGlassCustom("#FFE2CC"))
        assertEquals("#FFE2CC", glassCustomAt("#FFE2CC,#CFE2FF", 0))
        assertEquals("#CFE2FF", glassCustomAt("#FFE2CC,#CFE2FF", 1))
        val next = glassCustomWith("#FFE2CC,#CFE2FF", 1, "#FBCFE8")
        assertEquals("#FFE2CC,#FBCFE8", next)
        // 给个坏颜色或太暗的颜色：哪一色都不动
        assertEquals("#FFE2CC,#CFE2FF", glassCustomWith("#FFE2CC,#CFE2FF", 0, "#XYZ"))
        assertEquals("#FFE2CC,#CFE2FF", glassCustomWith("#FFE2CC,#CFE2FF", 0, "#1E293B"))
    }

    @Test
    fun 换色片_把自定义色更新成合法大写() {
        val start = "#FFE2CC,#CFE2FF"
        assertEquals("#BFDBFE,#CFE2FF", glassCustomWith(start, 0, "#bfdbfe"))
        assertEquals("#FFE2CC,#FBCFE8", glassCustomWith(start, 1, "fbcfe8"))
    }

    @Test
    fun 混色_两端与中间值_压暗与提亮() {
        assertEquals("#000000", glassMixHex("#000000", "#FFFFFF", 0f))
        assertEquals("#FFFFFF", glassMixHex("#000000", "#FFFFFF", 1f))
        assertEquals("#808080", glassMixHex("#000000", "#FFFFFF", 0.5f))
        assertEquals("#FFFFFF", glassLighten("#000000", 1f))
        assertEquals("#000000", glassLighten("#000000", 0f))
        assertEquals("#000000", glassDarken("#FFFFFF", 1f))
        assertEquals("#808080", glassDarken("#FFFFFF", 0.5f))
    }
}
