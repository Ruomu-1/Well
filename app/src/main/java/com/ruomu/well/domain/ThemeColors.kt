package com.ruomu.well.domain

import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * 主题色：只换「品牌色那一族」——主色、深一档（文字用）、浅底（胶囊底）、
 * 以及概览卡渐变用的两个过渡色。
 *
 * 其余颜色（正文黑、卡片白、成功绿、危险红）一律固定：换主题只换强调色，
 * 打卡的绿和过期的红必须保持含义，不能跟着主题变。
 *
 * 全部是纯函数，喂进 "#rrggbb" 拿回一组 "#rrggbb"，可以直接单测。
 */
data class ThemePalette(
    val brand: String,
    val dark: String,
    val soft: String,
    val mid: String,
    val light: String,
    /**
     * 把品牌色**当文字用**时的颜色：在白卡上至少 4.5:1。
     * 直接用 [brand] 写字的话，琥珀只有 2.15:1、青绿 2.54:1，12sp 的字基本看不清。
     */
    val text: String = brand,
    /**
     * 压在 [brand] 底色上的字色：白字够读就用白，不够就用近黑。
     * 头像是「品牌色圆底 + 一个字」，琥珀底配白字只有 2.15:1，糊成一片。
     */
    val onBrand: String = "#FFFFFF",
)

/** 默认品牌紫，与 App 图标同一套色。 */
const val DEFAULT_THEME = "#736EEC"

/**
 * 8 个预设。第一个是默认紫；其余按色相均匀铺开，保证每个都能配出可读的浅底。
 * 顺序固定：界面按这个顺序画色块，改了顺序截图和老用户的选择都会变。
 */
val THEME_PRESETS = listOf(
    "#736EEC", // 品牌紫
    "#4F46E5", // 靛蓝
    "#0EA5E9", // 天蓝
    "#10B981", // 青绿
    "#16A34A", // 草绿
    "#F59E0B", // 琥珀
    "#EF4444", // 珊瑚红
    "#EC4899", // 玫红
)

/** 规范成大写 "#RRGGBB"；不是 6 位十六进制就返回 null。 */
fun normalizeHex(raw: String): String? {
    val clean = raw.trim().removePrefix("#")
    if (clean.length != 6) return null
    val v = clean.toLongOrNull(16) ?: return null
    if (v < 0 || v > 0xFFFFFF) return null
    return String.format(Locale.US, "#%06X", v)
}

/** 解析成 RGB 三个 0..255。 */
fun rgbOf(hex: String): Triple<Int, Int, Int>? {
    val clean = normalizeHex(hex) ?: return null
    val v = clean.removePrefix("#").toLong(16)
    return Triple(((v shr 16) and 0xFF).toInt(), ((v shr 8) and 0xFF).toInt(), (v and 0xFF).toInt())
}

/** RGB → "#RRGGBB"（越界自动夹住，不抛异常）。 */
fun hexOf(r: Int, g: Int, b: Int): String = String.format(
    Locale.US,
    "#%02X%02X%02X",
    r.coerceIn(0, 255),
    g.coerceIn(0, 255),
    b.coerceIn(0, 255),
)

/**
 * "#rrggbb" → (色相 0..360, 饱和度 0..1, 明度 0..1)。
 * 解析失败返回 null（调用方退回默认主题，不让界面崩）。
 */
fun hexToHsl(hex: String): Triple<Float, Float, Float>? {
    val (r0, g0, b0) = rgbOf(hex) ?: return null
    val r = r0 / 255f
    val g = g0 / 255f
    val b = b0 / 255f
    val max = maxOf(r, g, b)
    val min = minOf(r, g, b)
    val l = (max + min) / 2f
    if (max == min) return Triple(0f, 0f, l)
    val d = max - min
    val s = if (l > 0.5f) d / (2f - max - min) else d / (max + min)
    val h = when (max) {
        r -> 60f * (((g - b) / d) % 6f)
        g -> 60f * (((b - r) / d) + 2f)
        else -> 60f * (((r - g) / d) + 4f)
    }
    return Triple(if (h < 0f) h + 360f else h, s, l)
}

/** HSL → "#RRGGBB"。色相超出 0..360 会自动绕回来。 */
fun hslToHex(h0: Float, s0: Float, l0: Float): String {
    val h = ((h0 % 360f) + 360f) % 360f
    val s = s0.coerceIn(0f, 1f)
    val l = l0.coerceIn(0f, 1f)
    val c = (1f - abs(2f * l - 1f)) * s
    val x = c * (1f - abs((h / 60f) % 2f - 1f))
    val m = l - c / 2f
    val (r, g, b) = when {
        h < 60f -> Triple(c, x, 0f)
        h < 120f -> Triple(x, c, 0f)
        h < 180f -> Triple(0f, c, x)
        h < 240f -> Triple(0f, x, c)
        h < 300f -> Triple(x, 0f, c)
        else -> Triple(c, 0f, x)
    }
    return hexOf(((r + m) * 255f).roundToInt(), ((g + m) * 255f).roundToInt(), ((b + m) * 255f).roundToInt())
}

/**
 * 一个主色 → 整套 5 个。
 *
 * 默认紫单独写死：它是 App 现在的外观，靠公式算出来的浅底会偏灰，
 * 换主题功能不该顺手把默认观感改掉，所以这一组保持原样。
 *
 * 其余颜色按 HSL 推：
 * - dark 明度 −9%（浅底上的小字才够深，原来紫就是 68% → 59%）；
 * - soft 饱和度压到 60% 以内再乘 0.55、明度 95.5%（浅色底，不刺眼）；
 * - mid / light 各 +7% / +14% 明度，给概览卡渐变用。
 */
fun paletteOf(raw: String): ThemePalette {
    val hex = normalizeHex(raw) ?: DEFAULT_THEME
    if (hex == DEFAULT_THEME) {
        return ThemePalette(
            brand = "#736EEC",
            dark = "#5B56E0",
            soft = "#EEF0FF",
            mid = "#8B87F2",
            light = "#A5A2F6",
            // 默认紫本身 4.06:1，差一点点；文字用更深的 #5B56E0（5.4:1）
            text = "#5B56E0",
            onBrand = "#FFFFFF",
        )
    }
    val (h, s, l) = hexToHsl(hex) ?: return paletteOf(DEFAULT_THEME)
    return ThemePalette(
        brand = hex,
        dark = hslToHex(h, s, (l - 0.09f).coerceAtLeast(0.18f)),
        soft = hslToHex(h, (s * 0.55f).coerceAtMost(0.6f), 0.955f),
        mid = hslToHex(h, s * 0.95f, (l + 0.07f).coerceAtMost(0.90f)),
        light = hslToHex(h, s * 0.85f, (l + 0.14f).coerceAtMost(0.94f)),
        text = readableOnWhite(hex),
        onBrand = onColorFor(hex),
    )
}

/** 相对亮度（WCAG 定义），用来算对比度。解析失败按 0 处理。 */
fun luminanceOf(hex: String): Double {
    val (r, g, b) = rgbOf(hex) ?: return 0.0
    fun ch(v: Int): Double {
        val s = v / 255.0
        return if (s <= 0.03928) s / 12.92 else Math.pow((s + 0.055) / 1.055, 2.4)
    }
    return 0.2126 * ch(r) + 0.7152 * ch(g) + 0.0722 * ch(b)
}

/** 这个颜色和纯白底的对比度（1 到 21）。 */
fun contrastOnWhite(hex: String): Double = (1.0 + 0.05) / (luminanceOf(hex) + 0.05)

/**
 * 把颜色压到「在白底上能当小字用」：保持色相和饱和度，只降明度，直到对比度 ≥ 4.5。
 * 已经够就原样返回（靛蓝 #4F46E5 是 6.29，不动它）。
 */
fun readableOnWhite(hex: String, target: Double = 4.5): String {
    if (contrastOnWhite(hex) >= target) return hex
    val (h, s, l0) = hexToHsl(hex) ?: return hex
    var l = l0
    while (l > 0.12f) {
        l -= 0.02f
        val c = hslToHex(h, s, l)
        if (contrastOnWhite(c) >= target) return c
    }
    return hslToHex(h, s, 0.12f)
}

/**
 * 品牌色底上的字色。阈值取 3.0 而不是 4.5：
 * 头像里那是 16sp 以上的粗体字，按 WCAG 属于「大号文字」，标准就是 3:1。
 */
fun onColorFor(hex: String): String = if (contrastOnWhite(hex) >= 3.0) "#FFFFFF" else "#1F2430"

/** 自定义取色的初值：把一个颜色还原成滑条上的三个值（0..360 / 0..100 / 0..100 取整）。 */
fun hslOf(hex: String): Triple<Int, Int, Int> {
    val (h, s, l) = hexToHsl(hex) ?: hexToHsl(DEFAULT_THEME)!!
    return Triple(h.roundToInt().coerceIn(0, 360), (s * 100f).roundToInt().coerceIn(0, 100), (l * 100f).roundToInt().coerceIn(0, 100))
}
