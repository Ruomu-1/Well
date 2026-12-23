package com.ruomu.well.ui.common

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.foundation.layout.Box
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/**
 * 重排时的「平滑移位」外壳。
 *
 * 今日页三栏的玻璃卡是**一整块**（每行各画一块玻璃接缝会叠出半透明暗带，的），
 * 行不再是独立的 Lazy 项，没有 `animateItem()` 可用——顺序一变，Column 会把每一行瞬间
 * 摆到新位置，原来那种「滑到底部」的排序感就没了。
 *
 * 这里用 FLIP 补回来：
 *  1. 每次布局落位后，看自己在父 Column 里的 y 是否变了；
 *  2. 变了就先把补偿位移 [dy] 同步设成「旧位置 − 新位置」（视觉上还停在旧位置，不闪一帧）；
 *  3. 再用弹簧把补偿位移滑回 0，也就是从旧位置平滑移到新位置。
 *
 * 同一帧里所有位置变了的行都各自这样滑，于是被沉底那行的上方空位会被其余未完成行
 * 连续、同步地向上补上。
 *
 * 用法：把参与重排的每个子项包进 `key(行id) { ReorderItem { ... } }`，父容器保持普通
 * Column / 自定义布局即可，不需要额外测量。首次落位（没有旧 y）不动画。
 */
@Composable
fun ReorderItem(
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val dy = remember { Animatable(0f) }
    var lastY by remember { mutableStateOf<Float?>(null) }
    var moving by remember { mutableStateOf(false) }
    var generation by remember { mutableIntStateOf(0) }
    var job by remember { mutableStateOf<Job?>(null) }
    val scope = rememberCoroutineScope()

    Box(
        modifier
            // 正在移动的行画在上面，滑过别的行时不被盖住
            .zIndex(if (moving) 1f else 0f)
            .onGloballyPositioned { coords ->
                val y = coords.positionInParent().y
                val prev = lastY
                lastY = y
                if (prev != null && prev != y) {
                    val delta = prev - y
                    job?.cancel()
                    generation += 1
                    val myGen = generation
                    // UNDISPATCHED：先把补偿位移同步设上，再去挂起等动画帧，避免新位置闪一帧
                    job = scope.launch(start = CoroutineStart.UNDISPATCHED) {
                        dy.snapTo(dy.value + delta)
                        moving = true
                        try {
                            dy.animateTo(
                                targetValue = 0f,
                                animationSpec = spring(dampingRatio = 0.86f, stiffness = 320f, visibilityThreshold = 0.5f),
                            )
                        } finally {
                            // 连续重排时旧协程被取消，别把新一次动画的 moving 清掉
                            if (generation == myGen) moving = false
                        }
                    }
                }
            }
            .graphicsLayer { translationY = dy.value },
    ) {
        content()
    }
}
