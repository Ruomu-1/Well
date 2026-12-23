package com.ruomu.well.domain

import com.ruomu.well.data.Pomo
import kotlin.math.ceil

/**
 * 番茄钟纯函数：一个两段式计时器（专注 / 休息），只计时，不绑任务、不算积分。
 *
 * 核心约定：**用结束时间戳算剩余，不每秒减一**。锁屏、切页面、进程被杀再回来，
 * 剩余时间都是准的；到点在后台由前台服务补记，回到 App 也能看出「已经完成了」。
 *
 * 状态机只有四个动作：开始 / 暂停 / 归零 / 跳过，加上「走完自动切段」。
 * 切段不自动开始（和网页版一致），免得休息结束又自己进专注把人按在椅子上。
 */

const val POMO_FOCUS = "focus"
const val POMO_BREAK = "break"

const val POMO_MIN_MINUTES = 1
const val POMO_MAX_MINUTES = 180

/** 专注段预设（分钟）。 */
val POMO_FOCUS_PRESETS = listOf(15, 25, 45, 60)

/** 休息段预设（分钟）。 */
val POMO_BREAK_PRESETS = listOf(5, 10, 15)

/** 当前这一段的总时长（毫秒）。 */
fun pomoDurationMs(p: Pomo): Long =
    (if (p.mode == POMO_BREAK) p.breakMin else p.focusMin).coerceIn(POMO_MIN_MINUTES, POMO_MAX_MINUTES) * 60_000L

/** 剩余毫秒：正在走看结束时间戳，暂停看停住的剩余，没开始就是整段。 */
fun pomoRemainingMs(p: Pomo, now: Long): Long {
    val total = pomoDurationMs(p)
    return when {
        p.running -> (p.endsAt - now).coerceIn(0L, total)
        p.started -> p.remainMs.coerceIn(0L, total)
        else -> total
    }
}

/** 走完的比例 0..1，给圆环用。 */
fun pomoProgress(p: Pomo, now: Long): Float {
    val total = pomoDurationMs(p).toFloat()
    if (total <= 0f) return 0f
    return (1f - pomoRemainingMs(p, now) / total).coerceIn(0f, 1f)
}

/** 剩余时间 → "24:59"；超过一小时写 "1:02:03"。 */
fun pomoClock(ms: Long): String {
    val total = (ms / 1000L).coerceAtLeast(0L)
    val h = total / 3600L
    val m = (total % 3600L) / 60L
    val s = total % 60L
    return if (h > 0) {
        String.format(java.util.Locale.US, "%d:%02d:%02d", h, m, s)
    } else {
        String.format(java.util.Locale.US, "%02d:%02d", m, s)
    }
}

/** 状态那一行：还没开始 / 专注中 / 休息中 / 暂停中。 */
fun pomoLabel(p: Pomo): String = when {
    p.running && p.mode == POMO_BREAK -> "休息中"
    p.running -> "专注中"
    p.started -> "暂停中"
    else -> "还没开始"
}

/** 今天完成几个番茄。跨天自动从 0 算起（不清数据，只是不显示成昨天那几个）。 */
fun pomoDoneToday(p: Pomo, today: String): Int = if (p.doneDate == today) p.doneCount else 0

/**
 * 标题右边那个小标记：开始过才显示，取剩余分钟数向上取整（`24′`）。
 * 正在走和暂停都显示——两种情况下「还剩多少」都值得看。
 */
fun pomoHeaderText(p: Pomo, now: Long): String? {
    if (!p.started) return null
    val minutes = ceil(pomoRemainingMs(p, now) / 60_000.0).toInt().coerceAtLeast(1)
    return "$minutes′"
}

/** 开始 / 继续：没开始过就从整段开始，暂停中就接着剩余走。 */
fun pomoStart(p: Pomo, now: Long): Pomo {
    val remain = if (p.started) pomoRemainingMs(p, now) else pomoDurationMs(p)
    return p.copy(started = true, running = true, endsAt = now + remain, remainMs = remain)
}

/** 暂停：把剩余时间停住。已经停了就原样返回。 */
fun pomoPause(p: Pomo, now: Long): Pomo {
    if (!p.running) return p
    return p.copy(running = false, started = true, endsAt = 0L, remainMs = pomoRemainingMs(p, now))
}

/** 归零：回到当前段开头，停表。 */
fun pomoReset(p: Pomo): Pomo =
    p.copy(started = false, running = false, endsAt = 0L, remainMs = 0L)

/** 跳过：切到另一段，不自动开始。 */
fun pomoSkip(p: Pomo): Pomo = pomoReset(
    p.copy(mode = if (p.mode == POMO_FOCUS) POMO_BREAK else POMO_FOCUS),
)

/** 改专注时长（1..180）。计时中不允许改，返回原状态。 */
fun pomoSetFocus(p: Pomo, minutes: Int): Pomo {
    if (p.running) return p
    val m = minutes.coerceIn(POMO_MIN_MINUTES, POMO_MAX_MINUTES)
    // 正在专注段且没开始时，改时长应该立刻反映到显示上，所以把「已开始」也清掉
    return p.copy(focusMin = m, started = if (p.mode == POMO_FOCUS) false else p.started, remainMs = 0L)
}

/** 改休息时长。规则同 [pomoSetFocus]。 */
fun pomoSetBreak(p: Pomo, minutes: Int): Pomo {
    if (p.running) return p
    val m = minutes.coerceIn(POMO_MIN_MINUTES, POMO_MAX_MINUTES)
    return p.copy(breakMin = m, started = if (p.mode == POMO_BREAK) false else p.started, remainMs = 0L)
}

/**
 * 走完一段：切到另一段、停表、专注段给今天 +1。
 * 返回 (新状态, 是不是刚走完)；没到点返回 (原状态, false)，可以反复调用。
 *
 * 幂等：走完之后 running=false，第二次调用直接返回，不会重复计数。
 */
fun pomoAdvance(p: Pomo, now: Long, today: String): Pair<Pomo, Boolean> {
    if (!p.running || p.endsAt <= 0L || now < p.endsAt) return p to false
    val wasFocus = p.mode == POMO_FOCUS
    val done = pomoDoneToday(p, today) + if (wasFocus) 1 else 0
    val next = p.copy(
        mode = if (wasFocus) POMO_BREAK else POMO_FOCUS,
        started = false,
        running = false,
        endsAt = 0L,
        remainMs = 0L,
        doneDate = today,
        doneCount = done,
    )
    return next to true
}

/** 走完之后的提示语（面板上 4 秒消失那条）。 */
fun pomoFinishedText(wasFocus: Boolean, p: Pomo): String =
    if (wasFocus) "一个番茄完成，去休息 ${p.breakMin} 分钟" else "休息结束，回来继续"
