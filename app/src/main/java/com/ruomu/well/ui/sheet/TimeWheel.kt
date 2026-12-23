package com.ruomu.well.ui.sheet

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruomu.well.data.CYCLE_MAX_DAYS
import com.ruomu.well.data.CYCLE_MIN_DAYS
import com.ruomu.well.domain.hmToMinutes
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.BrandSoft
import com.ruomu.well.ui.theme.Muted
import com.ruomu.well.ui.theme.TextMain
import java.util.Locale

/** 每格滚轮高度。三格可见：上下各一格淡色、中间一格选中。 */
private val WHEEL_ITEM_DP = 44.dp

/** 循环滚动的虚拟圈数：够大，手感上就是无限循环（到头会回到 0/59）。 */
internal const val WHEEL_LOOP = 1000

/**
 * 滚轮起始下标：落在「虚拟列表中间、且下标 % period == 0」的位置。
 * 这样向上向下都能滚很久，同时能轻松回到同一个值。
 */
internal fun wheelBaseIndex(period: Int): Int {
    val half = period * WHEEL_LOOP / 2
    return half - half % period
}

/** 某个值在虚拟列表里的起始下标。 */
internal fun wheelIndexFor(value: Int, period: Int): Int =
    wheelBaseIndex(period) + ((value % period) + period) % period

/** 虚拟下标对应的真实值（循环取模，负数也兜住）。 */
internal fun wheelValueAt(index: Int, period: Int): Int =
    ((index % period) + period) % period

/**
 * 截止时间滚轮选择弹窗（替代 Material3 的表盘 TimePicker）。
 *
 * 用户要的是「循环滚动」：小时 0–23、分钟 0–59 各一列，上下滑，滑过头从 23 回到 00、
 * 从 00 回到 23。做法是每列一个很长的虚拟列表（[WHEEL_LOOP] 圈），值按取模显示，
 * 靠 [rememberSnapFlingBehavior] 吸附到整格；正中间那一格就是选中值。
 */
@Composable
fun TimeWheelDialog(
    initial: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    val mins = hmToMinutes(initial)
    val initHour = ((mins / 60) % 24 + 24) % 24
    val initMinute = ((mins % 60) % 60 + 60) % 60
    var hour by remember { mutableIntStateOf(initHour) }
    var minute by remember { mutableIntStateOf(initMinute) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("截止时间") },
        text = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                WheelColumn(initial = initHour, period = 24) { hour = it }
                Text(
                    ":",
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    color = TextMain,
                    modifier = Modifier.padding(horizontal = 6.dp),
                )
                WheelColumn(initial = initMinute, period = 60) { minute = it }
            }
        },
        confirmButton = {
            TextButton(onClick = {
                // 必须指定 Locale：阿拉伯语等地区 String.format 会输出本地数字（٠٩:٣٠），
                // 解析侧只认 ASCII 数字
                onConfirm(String.format(Locale.US, "%02d:%02d", hour, minute))
            }) { Text("确定", color = Brand) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = Muted) }
        },
    )
}

/**
 * 「循环天数 / 今天 = 第几天」滚轮弹窗（只在选的时候弹出来，平时页面上只显示数值）。
 *
 * 两列并排：左列「一个循环几天」（2–31 循环），右列「今天 = 第几天」（1..天数 循环）。
 * 天数改小时，第几天跟着夹到新的天数以内；确定才生效、取消不保存。
 */
@Composable
fun CycleWheelDialog(
    days: Int,
    todayDay: Int,
    onDismiss: () -> Unit,
    onConfirm: (days: Int, todayDay: Int) -> Unit,
) {
    val span = CYCLE_MAX_DAYS - CYCLE_MIN_DAYS + 1
    var d by remember { mutableIntStateOf(days.coerceIn(CYCLE_MIN_DAYS, CYCLE_MAX_DAYS)) }
    var a by remember { mutableIntStateOf(todayDay.coerceIn(1, d)) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("循环天数与今天第几天") },
        text = {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("一个循环几天", fontSize = 12.sp, color = Muted)
                    WheelColumn(
                        initial = d - CYCLE_MIN_DAYS,
                        period = span,
                        width = 92.dp,
                        selectedSize = 20.sp,
                        normalSize = 16.sp,
                        format = { "${it + CYCLE_MIN_DAYS} 天" },
                    ) { idx ->
                        val nd = (idx + CYCLE_MIN_DAYS).coerceIn(CYCLE_MIN_DAYS, CYCLE_MAX_DAYS)
                        if (nd != d) {
                            d = nd
                            if (a > nd) a = nd
                        }
                    }
                }
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("今天是第几天", fontSize = 12.sp, color = Muted)
                    key(d) {
                        WheelColumn(
                            initial = a.coerceIn(1, d) - 1,
                            period = d,
                            width = 96.dp,
                            selectedSize = 20.sp,
                            normalSize = 16.sp,
                            format = { "第 ${it + 1} 天" },
                        ) { idx -> a = (idx + 1).coerceIn(1, d) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = { onConfirm(d, a.coerceIn(1, d)) }) { Text("确定", color = Brand) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消", color = Muted) }
        },
    )
}

/**
 * 一列循环滚轮。
 *
 * 中间一行是当前值：列表没有 contentPadding，第一项贴着视口顶格，所以中间选中行
 * 总是 `firstVisibleItemIndex + 1`（再多滑过半格时进位到下一项）。
 */
@Composable
private fun WheelColumn(
    initial: Int,
    period: Int,
    width: Dp = 76.dp,
    selectedSize: TextUnit = 24.sp,
    normalSize: TextUnit = 18.sp,
    format: (Int) -> String = { String.format(Locale.US, "%02d", it) },
    onSelected: (Int) -> Unit,
) {
    // 让选中值落在中间行：起始 firstVisible 往前退一格
    val state = rememberLazyListState(
        initialFirstVisibleItemIndex = wheelIndexFor(initial, period) - 1,
    )
    val itemPx = with(LocalDensity.current) { WHEEL_ITEM_DP.roundToPx() }
    val selected by remember(state, itemPx, period) {
        derivedStateOf {
            val center = state.firstVisibleItemIndex + 1 +
                if (state.firstVisibleItemScrollOffset > itemPx / 2) 1 else 0
            wheelValueAt(center, period)
        }
    }
    LaunchedEffect(selected) { onSelected(selected) }

    Box(
        Modifier
            .width(width)
            .height(WHEEL_ITEM_DP * 3),
        contentAlignment = Alignment.Center,
    ) {
        // 中间选中条底色（画在列表下面，列表项文字盖在上面）
        Box(
            Modifier
                .fillMaxWidth()
                .height(WHEEL_ITEM_DP)
                .clip(RoundedCornerShape(12.dp))
                .background(BrandSoft),
        )
        // 上下边缘的淡出提示：只做视觉，不挡点击
        LazyColumn(
            state = state,
            modifier = Modifier.fillMaxSize(),
            flingBehavior = rememberSnapFlingBehavior(lazyListState = state),
            contentPadding = PaddingValues(vertical = 0.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            items(count = period * WHEEL_LOOP) { index ->
                val value = wheelValueAt(index, period)
                val isSelected = value == selected
                Box(
                    Modifier
                        .fillMaxWidth()
                        .height(WHEEL_ITEM_DP),
                    contentAlignment = Alignment.Center,
                ) {
                    Text(
                        text = format(value),
                        fontSize = if (isSelected) selectedSize else normalSize,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Normal,
                        color = if (isSelected) Brand else Muted,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}
