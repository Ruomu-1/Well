package com.ruomu.well.ui.theme

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import com.ruomu.well.domain.DEFAULT_THEME
import com.ruomu.well.domain.ThemePalette
import com.ruomu.well.domain.paletteOf

/**
 * 品牌色是**可变的**：用户在「我的 → 主题色」里换一个，全局跟着变。
 *
 * 做法是用 Compose 的 snapshot state 存这 5 个颜色，对外的 `Brand` / `BrandDark` /
 * `BrandSoft` 还是同名 val（只是带 getter），所以十几个界面文件里几百处引用一行都不用改——
 * 组合时读到的是 state，换色时自动重组。
 *
 * 液态玻璃开着时是「干净浅白玻璃界面」：主调低饱和白、文字仍是深色；
 * 只有浅底块 / 分隔线这些改成半透明，好让玻璃底透出来，整体依然清亮不脏灰。
 */
object Palette {
    var brand by mutableStateOf(Color(0xFF736EEC))
        private set
    var brandDark by mutableStateOf(Color(0xFF5B56E0))
        private set
    var brandSoft by mutableStateOf(Color(0xFFEEF0FF))
        private set
    var brandMid by mutableStateOf(Color(0xFF8B87F2))
        private set
    var brandLight by mutableStateOf(Color(0xFFA5A2F6))
        private set
    /** 品牌色当文字用的版本（白底上 ≥4.5:1）；底栏选中态、小号强调字用它 */
    var brandText by mutableStateOf(Color(0xFF5B56E0))
        private set
    /** 压在品牌色底上的字（白或近黑） */
    var onBrand by mutableStateOf(Color(0xFFFFFFFF))
        private set

    /** 当前主色（"#RRGGBB"），界面选色时用来打勾。 */
    var hex by mutableStateOf(DEFAULT_THEME)
        private set

    /** 应用一整套颜色。传空串或坏值都会退回默认紫。 */
    fun apply(p: ThemePalette) {
        brand = colorOf(p.brand)
        brandDark = colorOf(p.dark)
        brandSoft = colorOf(p.soft)
        brandMid = colorOf(p.mid)
        brandLight = colorOf(p.light)
        brandText = colorOf(p.text)
        onBrand = colorOf(p.onBrand)
        hex = p.brand
    }

    fun applyHex(raw: String) = apply(paletteOf(raw))

    private fun colorOf(hex: String): Color {
        val v = hex.removePrefix("#").toLongOrNull(16) ?: 0x736EEC
        return Color(0xFF000000L or v)
    }
}

// 和 App 图标同一套色：品牌紫 #736EEC（跟着主题走）
val Brand: Color get() = Palette.brand
val BrandDark: Color get() = Palette.brandDark
/** 品牌浅底：浅白玻璃下改成「品牌色 14% 透明」，压在玻璃底上是干净的淡紫片 */
val BrandSoft: Color get() = if (GlassState.on) Palette.brand.copy(alpha = 0.14f) else Palette.brandSoft
val BrandMid: Color get() = Palette.brandMid
val BrandLight: Color get() = Palette.brandLight
/** 品牌色当文字：浅白玻璃下仍能直接用品牌深一档 */
val BrandText: Color get() = Palette.brandText
val OnBrand: Color get() = Palette.onBrand

/** 页面底色：只在玻璃关着时用（玻璃开着由 GlassRoot 画整屏背景） */
val Bg = Color(0xFFF5F6F8)
/** 纯白：卡片底（玻璃关着）与「品牌色 / 深色底上的白字」，不随玻璃变 */
val Card = Color(0xFFFFFFFF)

// 文字与线条：两种模式都是深色字（冷白玻璃 + 压深的次级字色保证可读；字体不加任何阴影/发光，保持锐利）
val TextMain: Color get() = Color(0xFF111827)
// 玻璃开着时次级字再压深一档：轻薄玻璃透出花哨背景图时仍锐利可读
val Muted: Color get() = if (GlassState.on) Color(0xFF434A57) else Color(0xFF5F6775)
val Faint: Color get() = if (GlassState.on) Color(0xFF545C6A) else Color(0xFF8A93A2)
val Line: Color get() = if (GlassState.on) Color(0x14111827) else Color(0xFFEEF0F4)

// 状态色：正常明度即可，浅底块在玻璃下改成半透明淡彩
val Ok: Color get() = Color(0xFF16A34A)
val OkSoft: Color get() = if (GlassState.on) Color(0x2416A34A) else Color(0xFFE8F7EE)
val Danger: Color get() = Color(0xFFDC2626)
val DangerSoft: Color get() = if (GlassState.on) Color(0x24DC2626) else Color(0xFFFDECEC)
val Warn: Color get() = Color(0xFFD97706)
val WarnSoft: Color get() = if (GlassState.on) Color(0x24D97706) else Color(0xFFFFF6E5)

// 输入框 / 列表内浅灰块 / 禁用灰：玻璃关着是原来的浅灰，开着是极淡的墨色半透明（透出玻璃底）
val FieldBg: Color get() = if (GlassState.on) Color(0x0F111827) else Color(0xFFF5F6F8)
val FieldBgSoft: Color get() = if (GlassState.on) Color(0x0A111827) else Color(0xFFFAFAFC)
val FieldBgMid: Color get() = if (GlassState.on) Color(0x12111827) else Color(0xFFF2F3F7)
val FieldBgDim: Color get() = if (GlassState.on) Color(0x1F111827) else Color(0xFFD8DBE3)
/** 卡片里的小圆 / 小输入框之类的「比卡片再抬一点」的底：浅色是白，玻璃下是极淡墨色 */
val InsetBg: Color get() = if (GlassState.on) Color(0x0D111827) else Card
/** 列表 / 排行里「我自己」那一行的高亮底 */
val RowMe: Color get() = if (GlassState.on) Palette.brand.copy(alpha = 0.10f) else Color(0xFFF7F7FF)
