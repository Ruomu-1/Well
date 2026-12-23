package com.ruomu.well.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruomu.well.domain.POINTS_LIST_LIMIT
import com.ruomu.well.domain.PointEntry
import com.ruomu.well.domain.shortDate
import com.ruomu.well.ui.theme.Danger
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.Line
import com.ruomu.well.ui.theme.Muted
import com.ruomu.well.ui.theme.Ok
import com.ruomu.well.ui.theme.TextMain

/**
 * 积分明细列表。统计页（5.6）和「我的 → 数据 → 积分」用的是同一份，
 * 所以连行距、字号都只写在这里一份，避免两处长得不一样。
 *
 * 每行两段：上面 `12/02  早起打卡        −2`，下面一行小字写这条为什么得/扣分。
 */
@Composable
fun PointsList(
    entries: List<PointEntry>,
    totalCount: Int,
    modifier: Modifier = Modifier,
    emptyText: String = "还没有积分记录",
    maxShown: Int = POINTS_LIST_LIMIT,
) {
    Column(modifier.fillMaxWidth()) {
        if (entries.isEmpty()) {
            Text(
                text = emptyText,
                fontSize = 13.sp,
                color = Muted,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 22.dp),
            )
            return@Column
        }
        // 组件自己截断：只按 totalCount 决定页脚、却把整份 entries 全画出来的话，
        // 会出现「上面 300 行、下面写只显示 100 条」
        entries.take(maxShown).forEachIndexed { index, entry ->
            if (index > 0) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp)
                        .height(1.dp)
                        .background(Line),
                )
            }
            PointsRow(entry)
        }
        if (totalCount > maxShown) {
            Text(
                text = "只显示最近 $maxShown 条",
                fontSize = 11.sp,
                color = Faint,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

@Composable
private fun PointsRow(entry: PointEntry) {
    val positive = entry.points > 0
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = shortDate(entry.date),
            fontSize = 12.sp,
            color = Faint,
            modifier = Modifier.width(42.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                text = entry.title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = TextMain,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(text = entry.kind.label(entry.points), fontSize = 11.sp, color = Faint, maxLines = 1)
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = entry.signed,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (positive) Ok else Danger,
        )
    }
}
