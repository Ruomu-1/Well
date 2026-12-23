package com.ruomu.well.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.unit.dp
import com.ruomu.well.ui.theme.Card
import com.ruomu.well.ui.theme.GlassState
import com.ruomu.well.ui.theme.glassSurface

/**
 * 白底圆角卡片：统一阴影、圆角，避免每个屏幕各写一份。
 *
 * 之前统计页、伙伴页、我的页各有一份（圆角还是 16/15/16 三个值），
 * 改一次要改三处，加一个页面又多一份。
 *
 * 液态玻璃开着时换成玻璃卡（圆角不变、去掉阴影，靠着色器边缘折射 / 白边高光）；
 * 关着时和以前一样（白底 + 2dp 阴影）。
 */
@Composable
fun CardBox(content: @Composable () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    if (GlassState.on) {
        Column(
            Modifier
                .fillMaxWidth()
                .glassSurface(corner = 16.dp),
        ) { content() }
    } else {
        Column(
            Modifier
                .fillMaxWidth()
                .shadow(elevation = 2.dp, shape = shape)
                .clip(shape)
                .background(Card),
        ) { content() }
    }
}
