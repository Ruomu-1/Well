package com.ruomu.well.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 同步节流的时间计算。
 *
 * 这一段是从那个「每 5 秒无条件推一次」的死循环里拆出来的：原来判断散在协程里、
 * 只能靠真机观察；拆成纯函数之后，「刚推过 / 已经过了窗口 / 首次」这三种情形能逐条钉住。
 */
class SyncThrottleTest {

    @Test
    fun 刚推过要等满一个窗口() {
        // 上一次请求刚结束（同一毫秒）：整整 5000ms 之后才允许下一次
        assertEquals(SYNC_MIN_GAP_MS, syncDelayMs(1_000L, 1_000L))
        // 过了一点点：补剩下的
        assertEquals(4_000L, syncDelayMs(1_000L, 2_000L))
        assertEquals(1L, syncDelayMs(1_000L, 5_999L))
    }

    @Test
    fun 已经过了窗口就立刻能推() {
        assertEquals(0L, syncDelayMs(1_000L, 6_000L))
        // 过了 6 秒：返回 0，不是负数
        assertEquals(0L, syncDelayMs(1_000L, 7_000L))
        // 差得非常多（锁屏几小时）：也还是 0
        assertEquals(0L, syncDelayMs(1_000L, 86_400_000L))
    }

    @Test
    fun 首次或负数时间戳不用等() {
        assertEquals(0L, syncDelayMs(0L, 123_456L))
        assertEquals(0L, syncDelayMs(-1L, 123_456L))
        assertEquals(0L, syncDelayMs(-5_000L, 0L))
    }

    @Test
    fun 窗口可以按参数覆盖() {
        // 退避之类别的场景也能复用这个函数：已经过了 1000ms，窗口 10000 → 还差 9000
        assertEquals(9_000L, syncDelayMs(1_000L, 2_000L, 10_000L))
        assertEquals(0L, syncDelayMs(1_000L, 2_000L, 500L))
    }

    @Test
    fun 窗口是五秒() {
        // 服务端口径：两次 sync 之间至少 5 秒（见 server.mjs 的 RATE_LIMIT 说明）
        assertEquals(5_000L, SYNC_MIN_GAP_MS)
        assertTrue(syncDelayMs(0L, 1L) == 0L)
    }

    // ---------------------------------------------------------------- poll 游标要不要前进

    @Test
    fun 有新内容时必须前进游标() {
        // 不管落后多久，只要真有新聊天 / 通知 / 申请 / 新通行证，就必须前进并落盘
        assertTrue(shouldAdvancePollSince(hasNews = true, sinceLastAdvanceMs = 0L))
        assertTrue(shouldAdvancePollSince(hasNews = true, sinceLastAdvanceMs = 1L))
        assertTrue(shouldAdvancePollSince(hasNews = true, sinceLastAdvanceMs = -1L))
    }

    @Test
    fun 没新内容就不前进_这是省资源的关键() {
        // 常态：刚前进过（0ms）→ 不动。完全不碰 data，所以不重组、不写盘
        assertFalse(shouldAdvancePollSince(hasNews = false, sinceLastAdvanceMs = 0L))
        assertFalse(shouldAdvancePollSince(hasNews = false, sinceLastAdvanceMs = 4_999L))
        assertFalse(shouldAdvancePollSince(hasNews = false, sinceLastAdvanceMs = POLL_SINCE_MAX_LAG_MS - 1))
    }

    @Test
    fun 游标落后超过兜底窗口就补一次前进() {
        // 兜底：不这样的话用户隔一个月打开，第一次 poll 会把这段时间的消息全拉回来
        assertTrue(shouldAdvancePollSince(hasNews = false, sinceLastAdvanceMs = POLL_SINCE_MAX_LAG_MS))
        assertTrue(shouldAdvancePollSince(hasNews = false, sinceLastAdvanceMs = 86_400_000L))
        assertEquals(300_000L, POLL_SINCE_MAX_LAG_MS)
    }

    @Test
    fun 重启后第一轮把基线接上() {
        // 内存时间戳归零时调用方传 -1（不是 0，0 表示「刚前进过」）
        assertTrue(shouldAdvancePollSince(hasNews = false, sinceLastAdvanceMs = -1L))
    }

    // ---------------------------------------------------------------- poll 掉线判定

    @Test
    fun 拿到回包就立刻不再是掉线() {
        // 成功一轮马上回落，不用等计数归零：恢复要快（这是「绿灯会骗人」的反面）
        assertFalse(nextPollOffline(fails = 0, got = true, unsupported = false))
        assertFalse(nextPollOffline(fails = 9, got = true, unsupported = false))
        // 老服务端也可能「成功」过一轮（不，它永远失败），这里只钉优先级：got 最优先
        assertFalse(nextPollOffline(fails = 9, got = true, unsupported = true))
    }

    @Test
    fun 弱网抖动一两轮不许翻红() {
        // 切 Wi-Fi / 锁屏刚亮 都会失败一次；一失败就红会比原来的常绿更晃眼
        assertFalse(nextPollOffline(fails = 1, got = false, unsupported = false))
        assertFalse(nextPollOffline(fails = 2, got = false, unsupported = false))
    }

    @Test
    fun 连续三轮才认掉线() {
        assertEquals(3, POLL_OFFLINE_AFTER)
        assertTrue(nextPollOffline(fails = 3, got = false, unsupported = false))
        assertTrue(nextPollOffline(fails = 20, got = false, unsupported = false))
    }

    @Test
    fun 老服务端没有poll接口不算掉线() {
        // 老服务端回 404「没有这个接口」，fails 会一直涨——
        // 不挡这一条，那台好好的服务器会永远红灯
        assertFalse(nextPollOffline(fails = 3, got = false, unsupported = true))
        assertFalse(nextPollOffline(fails = 99, got = false, unsupported = true))
    }

    // ---------------------------------------------------------------- 切页轻拉去重窗口

    @Test
    fun 切页轻拉与循环首拉至少隔一点五秒() {
        // 切到消息页「完整同步 + 循环首拉」、打开应用「首推 + 首拉」不能背靠背连发两次
        assertEquals(1_500L, POLL_MIN_GAP_MS)
        // 刚拉过 → 补剩下那一点；已过窗口 → 立刻放行
        assertEquals(1_200L, syncDelayMs(1_000L, 1_300L, POLL_MIN_GAP_MS))
        assertEquals(0L, syncDelayMs(1_000L, 2_500L, POLL_MIN_GAP_MS))
        // 还没拉过（0）→ 不用等
        assertEquals(0L, syncDelayMs(0L, 9_999L, POLL_MIN_GAP_MS))
    }
}
