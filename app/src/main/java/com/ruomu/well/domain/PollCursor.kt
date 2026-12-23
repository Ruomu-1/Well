package com.ruomu.well.domain

/**
 * `pollSince` 最多允许落后这么久。
 *
 * 为什么需要一条「兜底前进」：正常路径下 poll 只在**真拿到新内容**时才推进游标
 * （见 [shouldAdvancePollSince] 的说明），所以闲着的时候游标会一直停在原地。
 * 停着本身无害（服务端多扫一遍已经返回过的内容），但如果用户隔一个月才打开 App，
 * 那一次 poll 就会把这段时间里**全部**消息一次拉回来——有 `KEEP_CHATS` / `KEEP_MESSAGES`
 * 截断不至于爆，但没必要。所以每隔这么久强制前进一次。
 *
 * 5 分钟这个量级是权衡结果：一次全量重扫比「每 5 秒重组 + 写盘」便宜得多，
 * 5 分钟一次落盘的开销可以忽略；而真出问题时（比如某条消息的 `at` 偏早）最多也只落后 5 分钟。
 */
const val POLL_SINCE_MAX_LAG_MS = 300_000L

/**
 * 这一轮 poll 要不要把 `pollSince` 往前推（并因此写盘）？
 *
 * 抽成纯函数是为了能单测：这个判断决定「每 5 秒一次的全量重组 + 写盘到底还发生不发生」，
 * 是这次省资源改造的关键开关，不能只埋在协程里靠真机观察。
 *
 * 三条规则：
 * - **[hasNews]** = true：有新聊天 / 通知 / 申请 / 新通行证 → **必须**前进并写盘，
 *   否则界面看不到新消息；
 * - **[sinceLastAdvanceMs]** 是**负值** = 这次运行还没前进过（内存时间戳归零，重启后的第一轮）→
 *   前进一次，把基线接上；
 * - 否则只有落后超过 [POLL_SINCE_MAX_LAG_MS] 才前进——这是兜底，不是常态。
 *   常态是 `false`：**完全不碰 `data`、不写盘、不重组**，下一轮用同一个（更早的）`since` 去拉。
 *
 * @param hasNews 除 `pollSince` 之外还有没有真变化
 * @param sinceLastAdvanceMs 距上次前进过了多久；负值 = 还没前进过
 */
fun shouldAdvancePollSince(hasNews: Boolean, sinceLastAdvanceMs: Long): Boolean {
    if (hasNews) return true
    // 还没前进过（重启后 lastPollAdvanceAtMs = 0，调用方传 -1）：接上基线
    if (sinceLastAdvanceMs < 0L) return true
    return sinceLastAdvanceMs >= POLL_SINCE_MAX_LAG_MS
}

/**
 * 连续几轮 poll 失败才认「服务器拉不动了」。
 *
 * 取 3 和 [POLL_BACKOFF_AFTER] 对齐：3 秒节奏下就是**约 9–15 秒**才肯翻红
 * （连不通时一轮要等满连接超时，约 15–25 秒）。
 * 为什么不是 1～2 轮：手机切 Wi-Fi/流量、锁屏刚亮、路由器瞬断都会让单轮请求失败一次，
 * 一失败就红会让那行字在正常网络里一直闪（比原来的常绿还糟）。
 */
const val POLL_OFFLINE_AFTER = 3

/**
 * 单次轻拉（`pollNow`：打开应用 / 切换页面 / 进聊天页）与 3 秒循环两轮之间至少隔这么久。
 *
 * 为什么需要它：切到消息页时「完整同步 + 循环首拉」、打开应用时「首推 + 首拉」会在同一瞬间
 * 凑成两次请求；用一个 1.5 秒的窗口去掉背靠背的那一次，又不会让「切页立即更新」变成要等 3 秒。
 */
const val POLL_MIN_GAP_MS = 1_500L

/**
 * 这一轮之后，消息页该不该把那行字判成「未连接服务器」？
 *
 * 抽成纯函数是为了能单测：它只该在「真连不上」时翻红，四类输入各有明确答案——
 *
 * | 情形 | 参数 | 返回 |
 * |---|---|---|
 * | 这一轮拿到了回包 | `got = true` | `false`（立刻回落，不等计数归零） |
 * | 老服务端根本没有 `/api/poll` | `unsupported = true` | `false`（**不是掉线**） |
 * | 刚失败一两轮（弱网抖动） | `fails < 3` | `false` |
 * | 连续失败到阈值 | `fails >= 3` | `true` |
 *
 * 注意 `unsupported` 的优先级高于计数：老服务端上 `fails` 会一直涨，
 * 靠计数判断会让它永远红灯（那台服务器其实好好的，只是没有轻通道）。
 *
 * @param fails 连续失败的轮数（调用方在成功时归零）
 * @param got 这一轮是否拿到回包
 * @param unsupported 这台服务器是否不认识 `/api/poll`
 */
fun nextPollOffline(fails: Int, got: Boolean, unsupported: Boolean): Boolean {
    if (got) return false
    if (unsupported) return false
    return fails >= POLL_OFFLINE_AFTER
}
