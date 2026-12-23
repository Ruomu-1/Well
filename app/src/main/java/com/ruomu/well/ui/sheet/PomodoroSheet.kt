package com.ruomu.well.ui.sheet

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.ruomu.well.data.Pomo
import com.ruomu.well.domain.POMO_BREAK
import com.ruomu.well.domain.POMO_BREAK_PRESETS
import com.ruomu.well.domain.POMO_FOCUS_PRESETS
import com.ruomu.well.domain.POMO_MAX_MINUTES
import com.ruomu.well.domain.POMO_MIN_MINUTES
import com.ruomu.well.domain.WellViewModel
import com.ruomu.well.domain.pomoClock
import com.ruomu.well.domain.pomoDoneToday
import com.ruomu.well.domain.pomoLabel
import com.ruomu.well.domain.pomoProgress
import com.ruomu.well.domain.pomoRemainingMs
import com.ruomu.well.domain.todayStr
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.BrandDark
import com.ruomu.well.ui.theme.BrandSoft
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.Muted
import com.ruomu.well.ui.theme.Ok
import com.ruomu.well.ui.theme.OkSoft
import com.ruomu.well.ui.theme.TextMain
import com.ruomu.well.ui.theme.Warn
import com.ruomu.well.ui.theme.FieldBg
import com.ruomu.well.ui.theme.FieldBgMid
import com.ruomu.well.ui.theme.GlassState
import com.ruomu.well.ui.theme.glassSurface
import com.ruomu.well.ui.theme.WarnSoft
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.delay

/**
 * 番茄钟面板。
 *
 * 只负责画和转发命令，规则全在 `domain/Pomodoro.kt`（开始 / 暂停 / 归零 / 跳过 / 到点切段），
 * 到点推进由前台服务和 ViewModel 的循环负责——所以**收起面板、锁屏、切页面，计时都继续走**。
 */
@Composable
fun PomodoroSheet(vm: WellViewModel, onDismiss: () -> Unit) {
    val p = vm.pomo
    // 面板开着时每秒重画一次（剩余时间、外圈进度）；关掉就停，不白耗电
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            now = System.currentTimeMillis()
            delay(500)
        }
    }

    val remain = pomoRemainingMs(p, now)
    val focus = p.mode != POMO_BREAK
    val today = todayStr()
    val done = pomoDoneToday(p, today)

    // 系统里把 Well 的通知关掉了的话，倒计时和「完成提醒」都不会出现——这在国内 ROM 上
    // 装完默认就是关的，必须明确告诉人一声，否则会以为计时坏了
    val context = LocalContext.current
    var notifOn by remember { mutableStateOf(NotificationManagerCompat.from(context).areNotificationsEnabled()) }
    // 从系统设置回来（ON_RESUME）就重新读一次：提示条上的按钮会把人送到系统设置，
    // 只按 p.running 刷新的话，回来还是显示「没开通知」，用户以为白设了
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        notifOn = NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    // 走完一段：面板上出现一条提示，4 秒后自己消失。
    // 「什么时候出提示」和「提示留多久」必须分开：写在一个 effect 里时，
    // 4 秒内切了模式（专注 → 休息）会把 effect 取消重启，重启后走 else 分支，提示永远不消失。
    var flash by remember { mutableStateOf<String?>(null) }
    var lastDone by remember { mutableIntStateOf(p.doneCount) }
    LaunchedEffect(p.doneCount) {
        if (p.doneCount > lastDone) {
            lastDone = p.doneCount
            flash = "一个番茄完成，去休息 ${p.breakMin} 分钟"
        } else {
            lastDone = p.doneCount
        }
    }
    LaunchedEffect(flash) {
        if (flash != null) {
            delay(4000)
            flash = null
        }
    }

    AppSheet(onDismiss = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Text("番茄钟", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = TextMain)

            Spacer(Modifier.height(16.dp))
            // ------------------------------------------------ 圆盘
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Box(Modifier.size(190.dp), contentAlignment = Alignment.Center) {
                    Canvas(Modifier.size(190.dp)) {
                        val stroke = 10.dp.toPx()
                        val inset = stroke / 2f
                        val arcSize = Size(size.width - stroke, size.height - stroke)
                        drawArc(
                            color = if (focus) BrandSoft else OkSoft,
                            startAngle = -90f,
                            sweepAngle = 360f,
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = stroke, cap = StrokeCap.Round),
                        )
                        drawArc(
                            color = if (focus) Brand else Ok,
                            startAngle = -90f,
                            sweepAngle = 360f * pomoProgress(p, now),
                            useCenter = false,
                            topLeft = Offset(inset, inset),
                            size = arcSize,
                            style = Stroke(width = stroke, cap = StrokeCap.Round),
                        )
                    }
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(
                            pomoClock(remain),
                            fontSize = 40.sp,
                            fontWeight = FontWeight.Bold,
                            color = TextMain,
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            pomoLabel(p),
                            fontSize = 13.sp,
                            color = when {
                                p.running && !focus -> Ok
                                p.running -> BrandDark
                                else -> Faint
                            },
                        )
                        Spacer(Modifier.height(2.dp))
                        Text("今天 $done 个番茄", fontSize = 11.sp, color = Faint)
                    }
                }
            }

            if (flash != null) {
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(OkSoft)
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    Text(flash!!, fontSize = 13.sp, color = Ok, textAlign = TextAlign.Center)
                }
            }

            if (!notifOn) {
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(WarnSoft)
                        .clickable {
                            // 各家的通知设置入口不一样：先试应用详情页（国内 ROM 都有），失败就算了
                            val i = Intent(
                                Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                Uri.parse("package:${context.packageName}"),
                            ).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(i) }
                        }
                        .padding(horizontal = 12.dp, vertical = 9.dp),
                ) {
                    Text(
                        "系统里 Well 的通知是关的：倒计时和「完成提醒」都看不到。点这里去打开 ›",
                        fontSize = 12.sp,
                        color = Warn,
                        lineHeight = 18.sp,
                    )
                }
            }

            // ------------------------------------------------ 时长预设
            Spacer(Modifier.height(16.dp))
            Text(
                if (focus) "专注多久" else "休息多久",
                fontSize = 12.sp,
                color = Faint,
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                val presets = if (focus) POMO_FOCUS_PRESETS else POMO_BREAK_PRESETS
                val current = if (focus) p.focusMin else p.breakMin
                presets.forEach { m ->
                    Box(
                        Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (m == current && !p.started) BrandSoft else FieldBg)
                            .clickable(enabled = !p.running) {
                                if (focus) vm.setPomoFocus(m) else vm.setPomoBreak(m)
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            "$m 分",
                            fontSize = 13.sp,
                            fontWeight = if (m == current) FontWeight.SemiBold else FontWeight.Normal,
                            color = when {
                                p.running -> Faint
                                m == current -> BrandDark
                                else -> TextMain
                            },
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))
            var custom by remember { mutableStateOf("") }
            Row(verticalAlignment = Alignment.CenterVertically) {
                OutlinedTextField(
                    value = custom,
                    onValueChange = { v -> custom = v.filter { it.isDigit() }.take(3) },
                    placeholder = { Text("自定义", fontSize = 13.sp, color = Faint) },
                    singleLine = true,
                    enabled = !p.running,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.weight(1f),
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .clip(RoundedCornerShape(10.dp))
                        .background(if (p.running || custom.isBlank()) FieldBgMid else BrandSoft)
                        .clickable(enabled = !p.running && custom.isNotBlank()) {
                            val m = custom.toIntOrNull() ?: return@clickable
                            val clamped = m.coerceIn(POMO_MIN_MINUTES, POMO_MAX_MINUTES)
                            custom = ""
                            if (focus) vm.setPomoFocus(clamped) else vm.setPomoBreak(clamped)
                        }
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                ) {
                    Text(
                        "设定",
                        fontSize = 13.sp,
                        color = if (p.running || custom.isBlank()) Faint else BrandDark,
                    )
                }
            }
            Text(
                "1–$POMO_MAX_MINUTES 分钟，填多了按 $POMO_MAX_MINUTES 算",
                fontSize = 11.sp,
                color = Faint,
                modifier = Modifier.padding(top = 4.dp),
            )

            // ------------------------------------------------ 主按钮
            Spacer(Modifier.height(18.dp))
            if (p.running) {
                BigButton("暂停", Brand) { vm.pausePomo() }
            } else {
                val label = when {
                    p.started -> "继续"
                    focus -> "开始专注"
                    else -> "开始休息"
                }
                BigButton(label, if (focus) Brand else Ok) { vm.startPomo() }
            }

            Spacer(Modifier.height(10.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                SmallButton("归零", Modifier.weight(1f)) { vm.resetPomo() }
                val skipLabel = if (focus) "跳过 · 去休息 ${p.breakMin} 分" else "跳过 · 开始专注"
                SmallButton(skipLabel, Modifier.weight(1.4f)) { vm.skipPomo() }
            }

            Spacer(Modifier.height(10.dp))
            Text(
                "走完一段会自动切到另一段并震一下，但不自动开始。计时的剩余时间存在手机里，关掉 App 也准。",
                fontSize = 11.sp,
                color = Faint,
                lineHeight = 17.sp,
            )
            Spacer(Modifier.height(18.dp))
        }
    }
}

@Composable
private fun BigButton(text: String, bg: Color, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(13.dp))
            .background(bg)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = Color.White)
    }
}

@Composable
private fun SmallButton(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .height(44.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(FieldBgMid)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 13.sp, color = TextMain)
    }
}

/**
 * 标题右边那个小入口：没计时时是闹钟图标，计时中显示剩余分钟（`7′`）。
 */
@Composable
fun PomoHeaderChip(p: Pomo, now: Long, onClick: () -> Unit) {
    val text = com.ruomu.well.domain.pomoHeaderText(p, now)
    val running = p.running
    val glass = GlassState.on
    // 40dp 起：和随手记的图标一样大，两个入口在标题右边并排时不至于一个高一个矮。
    // 液态玻璃开着时这个圆钮也换成玻璃圆片（淡冷白 + 亮边 + 浅投影），图标用品牌色。
    Box(
        Modifier
            .height(40.dp)
            .widthIn(min = 40.dp)
            .then(
                if (glass) {
                    Modifier.glassSurface(corner = 20.dp, shadowElevation = 3.dp)
                } else {
                    Modifier.clip(RoundedCornerShape(50)).background(BrandSoft)
                },
            )
            .clickable(onClick = onClick)
            .padding(horizontal = 11.dp),
        contentAlignment = Alignment.Center,
    ) {
        if (text != null) {
            Text(
                text,
                fontSize = 13.sp,
                fontWeight = FontWeight.SemiBold,
                color = if (glass) Brand else BrandDark,
            )
        } else {
            // 用矢量画，不用 ⏱ 这个 emoji：emoji 在 40dp 圆里只占十几 dp，
            // 和旁边 20dp 的铅笔一比就显得小一号。
            ClockGlyph(if (glass) Brand else BrandDark)
        }
    }
}

/** 20dp 的圆环 + 指针，颜色跟主题走。 */
@Composable
private fun ClockGlyph(color: Color) {
    Canvas(Modifier.size(20.dp)) {
        val stroke = 1.7.dp.toPx()
        val r = size.minDimension / 2f - stroke / 2f
        drawCircle(color = color, radius = r, style = Stroke(width = stroke))
        val cx = size.width / 2f
        val cy = size.height / 2f
        drawLine(
            color = color,
            start = Offset(cx, cy),
            end = Offset(cx, cy - r * 0.55f),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
        drawLine(
            color = color,
            start = Offset(cx, cy),
            end = Offset(cx + r * 0.45f, cy),
            strokeWidth = stroke,
            cap = StrokeCap.Round,
        )
    }
}
