package com.ruomu.well.ui.theme

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

/**
 * 中文字号按网页版的比例定：正文 15sp、标题 22sp、辅助 13sp。
 * 行高统一 1.5 倍左右，读起来不挤。
 */
private val BaseTypography = Typography(
    headlineSmall = TextStyle(fontSize = 22.sp, fontWeight = FontWeight.SemiBold, lineHeight = 30.sp),
    titleLarge = TextStyle(fontSize = 18.sp, fontWeight = FontWeight.SemiBold, lineHeight = 26.sp),
    titleMedium = TextStyle(fontSize = 16.sp, fontWeight = FontWeight.Medium, lineHeight = 24.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal, lineHeight = 23.sp),
    bodyMedium = TextStyle(fontSize = 15.sp, fontWeight = FontWeight.Normal, lineHeight = 23.sp),
    bodySmall = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Normal, lineHeight = 20.sp),
    labelMedium = TextStyle(fontSize = 13.sp, fontWeight = FontWeight.Medium, lineHeight = 18.sp),
    labelSmall = TextStyle(fontSize = 11.sp, fontWeight = FontWeight.Medium, lineHeight = 16.sp),
)

/**
 * 字体一律用基础排版，**不加任何阴影 / 发光 / 模糊**：前景文字必须锐利清晰
 * （玻璃更轻薄后，之前的 7px 白晕会把字衬得发虚，已去掉；
 * 可读性靠压深的次级字色 + 玻璃本身的淡冷白 tint 保证）。
 */
private fun wellTypography(glass: Boolean): Typography = BaseTypography

/**
 * 主题：颜色在每次组合时现读 [Palette] / [GlassState]，所以换主题、开关玻璃后整棵树一起换色。
 * 这里不缓存 colorScheme —— 缓存了就得手写失效逻辑，而它只是个 8 字段的小对象。
 *
 * 液态玻璃开着时仍是浅色方案（干净浅白底、深色字）；对话框是独立窗口采样不到
 * 背景，给一个不透明的近白底（#F7F8FB）避免和玻璃页脱节。
 */
@Composable
fun WellTheme(content: @Composable () -> Unit) {
    val glass = GlassState.on
    val scheme = lightColorScheme(
        primary = Brand,
        onPrimary = Color.White,
        primaryContainer = BrandSoft,
        onPrimaryContainer = BrandText,
        background = if (glass) Color(0xFFF4F6FA) else Bg,
        onBackground = TextMain,
        surface = if (glass) Color(0xFFFBFCFE) else Card,
        onSurface = TextMain,
        surfaceVariant = if (glass) Color(0xFFF1F3F7) else Line,
        onSurfaceVariant = Muted,
        surfaceContainerHigh = if (glass) Color(0xFFF7F8FB) else Card,
        surfaceContainerHighest = if (glass) Color(0xFFF7F8FB) else Card,
        outline = Line,
        outlineVariant = Line,
        error = Danger,
        onError = Color.White,
    )
    MaterialTheme(
        colorScheme = scheme,
        typography = wellTypography(glass),
        content = content,
    )
}
