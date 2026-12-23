package com.ruomu.well.ui.theme

import androidx.compose.ui.graphics.Color

/**
 * 任务颜色在数据层存的是 "#rrggbb" 字符串（方便同步到服务器），
 * 画之前在这里转成 Compose 的 Color。解析失败就退回品牌紫，绝不让界面崩。
 */
fun hexToColor(hex: String): Color {
    val clean = hex.trim().removePrefix("#")
    val value = clean.toLongOrNull(16) ?: return Brand
    return when (clean.length) {
        6 -> Color(0xFF000000L or value)
        8 -> Color(value)
        else -> Brand
    }
}
