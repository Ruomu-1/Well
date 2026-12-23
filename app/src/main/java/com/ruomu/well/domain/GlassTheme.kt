package com.ruomu.well.domain

import kotlin.math.roundToInt

/**
 * 液态玻璃：纯函数部分——系统支持分档、浅色背景预设、强度映射、模糊档位。
 *
 * 界面上真正画玻璃的是 `ui/theme/Glass.kt`（AGSL 着色器 + 预生成糊版）；这里只放
 * 「不碰 Android、可以直接单测」的规则，便于把强度 / 背景的行为钉死。
 *
 * 走「轻薄冷白玻璃」：主色调是低饱和冷白，文字深色；玻璃面用实时背景模糊
 * （预生成的多档糊版按强度连续插值）+ 淡冷白 tint + 极细白色高光描边 + 浅投影。
 * 强度 0% = 不模糊、不叠冷白雾（tint 为 0），只留细亮边和微弱高光；100% = 最高 30dp 适度柔化 + 淡冷白 tint（0.33），
 * 背景依旧可辨、始终通透，不做成厚白磨砂。
 */

/**
 * 系统支持档位：
 * - FULL：Android 13（API 33）及以上，除了糊版还要用 AGSL RuntimeShader 做边缘折射、色散与高光；
 * - BASIC：Android 13+ 但 AGSL RuntimeShader 建不出来时的兜底（同一张糊版 + 冷白 tint + 亮边 + 回弹）。
 *   低于 Android 13 一律视为不支持（[glassBlockedByOs]）：点开关只弹提示、不再开启。
 */
enum class GlassSupport { FULL, BASIC }

fun glassSupportOf(sdkInt: Int): GlassSupport =
    if (sdkInt >= 33) GlassSupport.FULL else GlassSupport.BASIC

/**
 * 低于 Android 13（API 33）的系统不支持液态玻璃。
 * 系统层面没有 AGSL RuntimeShader；不使用「简易效果」在低版本上硬开：
 * 点开关时只弹提示并保持关闭。纯函数，单测直接跑。
 */
fun glassBlockedByOs(sdkInt: Int): Boolean = sdkInt < 33

/** 表现强度默认 60%（0..100）。 */
const val GLASS_STRENGTH_DEFAULT = 60
const val GLASS_STRENGTH_MIN = 0
const val GLASS_STRENGTH_MAX = 100

/** 背景默认「跟随主题色」。 */
const val GLASS_BG_DEFAULT = "theme"
const val GLASS_BG_CUSTOM_ID = "custom"
/** 自定义图片背景（从相册选，只存在本机 files/glass_bg.jpg，不进同步 / 账号数据）。 */
const val GLASS_BG_IMAGE_ID = "image"

/** 自定义背景的默认两色（主色, 辅色）——干净浅白系（暖杏 + 浅蓝）。 */
const val GLASS_BG_CUSTOM_DEFAULT = "#FFE2CC,#CFE2FF"

/** 背景预设：id 与界面显示名。顺序固定（界面按这个顺序画色块）。 */
data class GlassBgPreset(val id: String, val label: String)

val GLASS_BG_PRESETS = listOf(
    GlassBgPreset("theme", "跟随主题"),
    GlassBgPreset("mist", "晨雾"),
    GlassBgPreset("aurora", "极光"),
    GlassBgPreset("sunset", "落日"),
    GlassBgPreset("mint", "薄荷"),
    GlassBgPreset("lavender", "薰衣草"),
    GlassBgPreset("custom", "自定义"),
    GlassBgPreset("image", "图片"),
)

/** 自定义背景可选的颜色：12 个低饱和浅色（主调保持明亮干净；太暗的会被 [normalizeGlassCustom] 退回默认）。 */
val GLASS_BG_SWATCHES = listOf(
    "#FFE4D6", "#FFD9E2", "#FBCFE8", "#EBD9FF", "#DDD6FE", "#C7D2FE",
    "#BFDBFE", "#BAE6FD", "#A5F3FC", "#C7F0DE", "#D9F99D", "#FDE68A",
)

/** 自定义色允许的最低明度（0..1）；低于它就当成深色，退回默认浅色。 */
const val GLASS_CUSTOM_MIN_LUM = 0.62f

/**
 * 背景模糊半径（dp）随强度**线性**变化：0% 不糊（0dp），100% 最高 [GLASS_BLUR_MAX_DP]。
 * 最高只到 30dp（「轻微柔化、保留背景线条与色彩细节」的轻薄玻璃，不再是 60dp 厚磨砂）；
 * 60% 默认落在 18dp。
 */
const val GLASS_BLUR_MAX_DP = 30f

/**
 * 预先生成的糊版档位（dp），9 档：0（不糊，直接清晰底图）→ 30dp。
 * 拖动强度滑条时按连续半径在相邻两档之间线性插值（见 [GlassParams.blurLo] / [blurHi] / [blurMix]），
 * 模糊半径随数值平滑变化、不跳档；档位只在换背景 / 换图 / 换主题时后台重算。
 */
val GLASS_BLUR_STEPS_DP = listOf(0f, 3f, 6f, 10f, 14f, 18f, 22f, 26f, 30f)

/** 强度（0..100）→ 模糊半径（dp，连续值）。越界自动夹住。 */
fun glassBlurDpOf(strengthPercent: Int): Float =
    strengthPercent.coerceIn(GLASS_STRENGTH_MIN, GLASS_STRENGTH_MAX) / 100f * GLASS_BLUR_MAX_DP

/**
 * 背景渐变参数：对角三色（左上 → 中间 → 右下）+ 两个柔光团。全是低饱和浅色。
 * 颜色一律大写 "#RRGGBB"；柔光强度 0..1。
 */
data class GlassBgColors(
    val c1: String,
    val c2: String,
    val c3: String,
    val glow1: String,
    val glow1Alpha: Float,
    val glow2: String,
    val glow2Alpha: Float,
)

/**
 * 强度映射出的绘制参数（dp / 比例）。
 * 强度越高：柔化略增、冷白 tint 略浓、边缘折射与色散略深、高光越亮、按压回弹越大（全部线性/单调），
 * 但封顶都较轻薄（最高 30dp 柔化、tint 最高 0.33），保持通透、背景可辨。
 */
data class GlassParams(
    val strength: Float,
    /** 边缘折射最大拉入深度（dp） */
    val bendDp: Float,
    /** 边缘折射带宽度（dp），带外（中间）不动 */
    val bezelDp: Float,
    /** 色散比例（R / B 采样偏移的差） */
    val dispersion: Float,
    /** 当前模糊半径（dp，连续值，最高 30dp） */
    val blurDp: Float,
    /** 当前半径落在哪两档糊版之间（[GLASS_BLUR_STEPS_DP] 下标） */
    val blurLo: Int,
    val blurHi: Int,
    /** 0 = 全用低档糊版，1 = 全用高档糊版；拖动滑条时连续变化 */
    val blurMix: Float,
    /** 淡冷白 tint 不透明度（0..1）：0% 不叠（0），100% 也只有 0.33 */
    val fogAlpha: Float,
    /** 白色高光边强度 */
    val rimAlpha: Float,
    /** 按下时的缩放幅度（压扁 + 回弹） */
    val pressScale: Float,
) {
    companion object {
        val DEFAULT: GlassParams = glassParamsOf(GLASS_STRENGTH_DEFAULT)
    }
}

/**
 * 强度百分比（0..100）→ 绘制参数。越界自动夹住。
 *
 * 用整数百分比做输入：偏好里只存一个 0..100 的整数，不存浮点，读回来不会出现 0.30000001 这种值。
 */
fun glassParamsOf(strengthPercent: Int): GlassParams {
    val p = strengthPercent.coerceIn(GLASS_STRENGTH_MIN, GLASS_STRENGTH_MAX)
    val s = p / 100f
    val r = GLASS_BLUR_MAX_DP * s
    var lo = 0
    for (i in GLASS_BLUR_STEPS_DP.indices) {
        if (GLASS_BLUR_STEPS_DP[i] <= r) lo = i
    }
    val hi = (lo + 1).coerceAtMost(GLASS_BLUR_STEPS_DP.lastIndex)
    val mix = if (hi > lo) {
        ((r - GLASS_BLUR_STEPS_DP[lo]) / (GLASS_BLUR_STEPS_DP[hi] - GLASS_BLUR_STEPS_DP[lo]))
            .coerceIn(0f, 1f)
    } else {
        0f
    }
    return GlassParams(
        strength = s,
        bendDp = 18f * s,
        bezelDp = 12f + 14f * s,
        dispersion = 0.20f * s,
        blurDp = r,
        blurLo = lo,
        blurHi = hi,
        blurMix = mix,
        fogAlpha = 0.33f * s,
        rimAlpha = 0.35f + 0.65f * s,
        pressScale = 0.06f * s,
    )
}

/** 颜色的简单明度（0..1，按人眼感知加权）；不是合法颜色返回 -1。 */
fun glassLum(hex: String): Float {
    val (r, g, b) = rgbOf(hex) ?: return -1f
    return (0.299f * r + 0.587f * g + 0.114f * b) / 255f
}

/** 规范成 "主色,辅色" 两段浅色 "#RRGGBB"；格式不对或太暗（主调变暗）的一段用默认值补上。 */
fun normalizeGlassCustom(raw: String): String {
    val def = GLASS_BG_CUSTOM_DEFAULT.split(',')
    val parts = raw.split(',').map { seg ->
        normalizeHex(seg)?.takeIf { glassLum(it) >= GLASS_CUSTOM_MIN_LUM }
    }
    val c1 = parts.getOrNull(0) ?: def[0]
    val c2 = parts.getOrNull(1) ?: def[1]
    return "$c1,$c2"
}

/** 取自定义背景的第 [index] 色（0 主色 / 1 辅色）。 */
fun glassCustomAt(raw: String, index: Int): String =
    normalizeGlassCustom(raw).split(',')[index.coerceIn(0, 1)]

/** 换掉自定义背景的一色，返回新的 "主色,辅色"。太暗或不合法的颜色不接收。 */
fun glassCustomWith(raw: String, index: Int, hex: String): String {
    val nc = normalizeHex(hex)?.takeIf { glassLum(it) >= GLASS_CUSTOM_MIN_LUM }
        ?: return normalizeGlassCustom(raw)
    val parts = normalizeGlassCustom(raw).split(',').toMutableList()
    parts[index.coerceIn(0, 1)] = nc
    return "${parts[0]},${parts[1]}"
}

/** 背景 id 是否认识；不认识退回「跟随主题色」。 */
fun normalizeGlassBgId(raw: String): String =
    if (GLASS_BG_PRESETS.any { it.id == raw }) raw else GLASS_BG_DEFAULT

private fun rgb(hex: String): Triple<Int, Int, Int> =
    rgbOf(hex) ?: Triple(115, 110, 236)

/** 两个 "#RRGGBB" 按比例混合（t=0 → a，t=1 → b）。解析失败按默认紫处理、不抛异常。 */
fun glassMixHex(a: String, b: String, t: Float): String {
    val (ar, ag, ab) = rgb(a)
    val (br, bg, bb) = rgb(b)
    val k = t.coerceIn(0f, 1f)
    return hexOf(
        (ar + (br - ar) * k).roundToInt(),
        (ag + (bg - ag) * k).roundToInt(),
        (ab + (bb - ab) * k).roundToInt(),
    )
}

/** 往白色方向提亮（amount=0 不变，1 全白）。 */
fun glassLighten(hex: String, amount: Float): String =
    glassMixHex(hex, "#FFFFFF", amount)

/** 往黑色方向压暗（amount=0 不变，1 全黑）。 */
fun glassDarken(hex: String, amount: Float): String =
    glassMixHex(hex, "#000000", amount)

/**
 * 按「当前主题色 + 所选背景」算出一套低饱和浅色渐变参数。
 *
 * - theme：跟随主题色，把品牌色 / 中间色 / 浅色往白里提，换主题背景跟着变；
 * - 其它预设：固定浅色表（互不相同）；
 * - custom：用用户选的两色（浅色），第三色取两色中和再提亮；
 * - image：自定义图片（着色器 / 糊版直接采样图片）；这里的渐变只当图片读不出来 / 还没选图时的兜底。
 */
fun glassBgOf(themeHex: String, bgId: String, customColors: String): GlassBgColors {
    val id = normalizeGlassBgId(bgId)
    return when (id) {
        "mist" -> GlassBgColors("#DCEBFF", "#EAF2FF", "#FFE3EC", "#A9CCFF", 0.60f, "#FFC2D8", 0.55f)
        "aurora" -> GlassBgColors("#D6F6EA", "#DFECFF", "#EDE2FF", "#9FEFD8", 0.60f, "#CDBBFF", 0.55f)
        "sunset" -> GlassBgColors("#FFE2C7", "#FFD8E4", "#E3D8FF", "#FFC28F", 0.60f, "#FFB3CC", 0.52f)
        "mint" -> GlassBgColors("#D8F7E7", "#DEF0FF", "#F3FAD0", "#A9EDC8", 0.60f, "#FFF0B0", 0.50f)
        "lavender" -> GlassBgColors("#EBDDFF", "#FADDF2", "#DEE8FF", "#D5BDFF", 0.60f, "#FFD0E8", 0.52f)
        "image" -> GlassBgColors("#E6EEFF", "#F1E8FF", "#FFF2E3", "#C4D8FF", 0.60f, "#FFD6E4", 0.52f)
        "custom" -> {
            val c1 = glassCustomAt(customColors, 0)
            val c2 = glassCustomAt(customColors, 1)
            GlassBgColors(
                c1 = c1,
                c2 = c2,
                c3 = glassLighten(glassMixHex(c1, c2, 0.5f), 0.45f),
                glow1 = glassLighten(c1, 0.25f),
                glow1Alpha = 0.55f,
                glow2 = glassLighten(c2, 0.25f),
                glow2Alpha = 0.50f,
            )
        }
        else -> {
            val p = paletteOf(themeHex)
            GlassBgColors(
                c1 = glassLighten(p.brand, 0.72f),
                c2 = glassLighten(p.mid, 0.80f),
                c3 = glassLighten(p.light, 0.88f),
                glow1 = glassLighten(p.brand, 0.45f),
                glow1Alpha = 0.55f,
                glow2 = glassLighten(p.light, 0.52f),
                glow2Alpha = 0.50f,
            )
        }
    }
}

/**
 * 背景图「铺满屏幕居中裁切」（cover）的摆放：返回 [左偏移px, 上偏移px, 缩放倍数]。
 *
 * 缩放倍数 = max(屏宽 / 图宽, 屏高 / 图高) ≥ 1 保证铺满；偏移是居中后多出来部分的一半（≤ 0）。
 * 图片尺寸或屏幕尺寸不合法时退回原样缩放 1 倍、不偏移，不抛异常。
 */
fun glassCover(imgW: Float, imgH: Float, screenW: Float, screenH: Float): FloatArray {
    if (imgW <= 0f || imgH <= 0f || screenW <= 0f || screenH <= 0f) {
        return floatArrayOf(0f, 0f, 1f)
    }
    val s = maxOf(screenW / imgW, screenH / imgH)
    return floatArrayOf((screenW - imgW * s) / 2f, (screenH - imgH * s) / 2f, s)
}
