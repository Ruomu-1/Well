package com.ruomu.well.ui.sheet

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.slideInVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.ruomu.well.ui.theme.Card
import com.ruomu.well.ui.theme.GlassState
import com.ruomu.well.ui.theme.glassSurface

private val SheetGray = Color(0xFFD8DBE3)

/**
 * 主 Scaffold 的内容区底部已经让出去的高度（= 底部导航栏），由 [com.ruomu.well.ui.WellApp] 提供。
 *
 * 面板画在 Scaffold 的内容区里：它已经整体贴在导航栏上面。键盘弹出时若再按完整键盘高度
 * `imePadding()`，等于多抬了一个导航栏的高度，面板和键盘之间露出一条 80dp 的遮罩灰带
 * 默认 0.dp 给不在 Scaffold 里的面板（登录页 / 聊天室）用。
 */
val LocalSheetBottomInset = compositionLocalOf { 0.dp }

/**
 * 面板的键盘让位：只要「键盘高度 − 内容区已让出的底部高度」，多出来的不补。
 *
 * 键盘盖住的是整块屏幕底部（含导航栏），而面板已经坐在导航栏上方，所以实际还需要抬起的
 * 只有 ime − 已让出底部。不能用 `Modifier.imePadding()`（它永远按完整 ime 高度加）。
 */
@Composable
internal fun Modifier.sheetImePadding(): Modifier {
    val base = LocalSheetBottomInset.current
    val density = LocalDensity.current
    val ime = WindowInsets.ime.getBottom(density)
    val lift = (ime - with(density) { base.roundToPx() }).coerceAtLeast(0)
    return padding(bottom = with(density) { lift.toDp() })
}

/**
 * 应用内自绘的底部面板外壳（遮罩 + 从底部滑入的白卡 + 顶部拖动条）。
 *
 * **不用 ModalBottomSheet**：它是独立的系统对话框窗口，Android 10 上键盘弹出会把它
 * 收起并让触摸坐标错位（TaskSheet 的注释里有完整记录）。这里所有面板都画在主窗口里。
 *
 * 用法：内容自己决定标题、列表、底部按钮；本函数只提供背景、圆角、最大高度和返回键。
 */
@Composable
fun AppSheet(
    onDismiss: () -> Unit,
    maxHeightFraction: Float = 0.85f,
    /**
     * 面板能不能被关掉（点遮罩 / 返回键）。
     * 做「删了就不该回来」的操作时传 false：面板一关，里面的 rememberCoroutineScope 就被取消，
     * 请求可能停在「服务器做完了、本机还没处理」的缝里。
     */
    dismissEnabled: Boolean = true,
    content: @Composable ColumnScope.() -> Unit,
) {
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * maxHeightFraction

    // 返回键先收起面板，不要直接退到桌面
    BackHandler(enabled = dismissEnabled) { onDismiss() }

    Box(Modifier.fillMaxSize()) {
        Box(
            Modifier
                .fillMaxSize()
                // 液态玻璃开着时遮罩浅一点：让背后的渐变还看得见
                .background(Color.Black.copy(alpha = if (GlassState.on) 0.20f else 0.32f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { if (dismissEnabled) onDismiss() },
                ),
        )

        // 只有进场：这个面板关掉时整棵子树会被移出组合，AnimatedVisibility 的 exit 永远来不及播。
        // 以前也写了 exit 参数（还写着 visible = true），实际从没生效过，属于注释骗人。
        AnimatedVisibility(
            visible = true,
            enter = slideInVertically(
                initialOffsetY = { it },
                animationSpec = tween(durationMillis = 220),
            ),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            if (GlassState.on) {
                // 液态玻璃面板：整块是玻璃（圆角 24、去掉 16dp 的大阴影），
                // sheetImePadding 与高度上限的位置和下面原来的 Surface 完全一样。
                Box(
                    Modifier
                        .fillMaxWidth()
                        .sheetImePadding()
                        .heightIn(max = maxHeight)
                        .glassSurface(
                            corner = 24.dp,
                            fogAlpha = (GlassState.params.fogAlpha + 0.10f).coerceAtMost(0.92f),
                        ),
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .width(36.dp)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(Color.White.copy(alpha = 0.85f)),
                            )
                        }
                        content()
                    }
                }
            } else {
                Surface(
                    modifier = Modifier
                        .fillMaxWidth()
                        // sheetImePadding **必须在 heightIn 外面**：
                        // 写在里面时，高度先被夹到 maxHeight，键盘的空当只能从这块高度里"抠"，
                        // 于是面板本身没上移、只是底部多出一块空白，内容被压到上半截——
                        // 保存按钮正好落在键盘后面，点下去打的是键盘，界面既不响应也不报错
                        // 放到外面才是「整块面板被键盘顶起来」。
                        // 改用 sheetImePadding：减去 Scaffold 底栏已让出的高度，
                        // 不再在键盘与面板之间多抬出 80dp 的灰带。
                        .sheetImePadding()
                        .heightIn(max = maxHeight),
                    shape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp),
                    color = Card,
                    shadowElevation = 16.dp,
                ) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 8.dp),
                    ) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(vertical = 10.dp),
                            contentAlignment = Alignment.Center,
                        ) {
                            Box(
                                Modifier
                                    .width(36.dp)
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp))
                                    .background(SheetGray),
                            )
                        }
                        content()
                    }
                }
            }
        }
    }
}
