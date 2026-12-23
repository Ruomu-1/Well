package com.ruomu.well.domain

/**
 * 两次 `/api/sync` 之间**至少**隔这么久。
 *
 * 原来同步循环是 `withTimeoutOrNull(5_000) { syncSignal.receive() }`：超时就推，
 * 等于「不管有没有改动，每 5 秒无条件推一次」——本机改没改都要把指纹和整份数据发一遍，
 * 这是本轮改造要去掉的死循环。现在改成「有信号才推」，但**两次之间仍要隔这么久**：
 * 用户连点打勾时信号会连着来，不节流就会一串请求打过去。
 *
 * 和服务端 `RATE_LIMIT`（600 次 / 60 秒 / IP）比，5 秒一次只有 12 次/分钟，余量很大。
 */
const val SYNC_MIN_GAP_MS = 5_000L

/**
 * 下一次 sync 还要等多少毫秒；0 = 现在就能推。
 *
 * 纯函数，只算时间差，不碰 Android / 不碰网络，所以能直接写单测（[SyncThrottleTest]）。
 *
 * 三条规则：
 * - **没有上一次**（首次同步 / 刚进前台 / 时间戳是负数或 0）：不用等，返回 0；
 * - 距上次**不足** [minGapMs]：补足差额（刚推过 → 5000）；
 * - 已经超过窗口（比如过了 6 秒）：返回 0，立刻能推。
 *
 * 时间戳用 `android.os.SystemClock.elapsedRealtime()` 取，不用 `System.currentTimeMillis()`：
 * 后者跟着用户改系统时间走，把时钟往前拨一下就能让节流彻底失灵（或者卡住几小时）。
 * `elapsedRealtime` 从开机算起、只增不减，正是这个场景要的口径。
 */
fun syncDelayMs(lastAtMs: Long, nowMs: Long, minGapMs: Long = SYNC_MIN_GAP_MS): Long {
    // 负数时间戳按「没有上一次」处理：-1 之类的哨兵值不该被算成一个很久以前的时刻
    if (lastAtMs <= 0L) return 0L
    val gap = minGapMs - (nowMs - lastAtMs)
    return if (gap > 0L) gap else 0L
}
