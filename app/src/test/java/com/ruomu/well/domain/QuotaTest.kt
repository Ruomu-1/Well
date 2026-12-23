package com.ruomu.well.domain

import com.ruomu.well.data.AppData
import com.ruomu.well.data.FIELD_CHECK_INS
import com.ruomu.well.data.FIELD_POINTS
import com.ruomu.well.data.FIELD_TASKS
import com.ruomu.well.data.QuotaHit
import com.ruomu.well.data.decodeQuotaHits
import com.ruomu.well.data.encodeQuotaHits
import com.ruomu.well.data.quotaHitOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * 服务器配额超限（扩成「可能有好几类」）。
 *
 * 这一套原来只会「整次同步失败」，用户看到的是「同步失败」四个字，完全不知道是记录太多；
 * 现在服务端把实情放进回包的 `quotas`，客户端负责两件事：说清是哪几类、并且**暂停上传**这些类，
 * 等条数各自降下来再补传。这里测的都是纯函数（`org.json` 在 JVM 单测里是空壳，
 * 所以解析的判断抽成了 `quotaHitOf`；存盘那层抽成了 `encodeQuotaHits` / `decodeQuotaHits`）。
 */
class QuotaTest {

    @Test
    fun 回包带配额时_认得出是哪一类和上限() {
        val hit = quotaHitOf(FIELD_CHECK_INS, 50_000, 51_234)
        assertEquals(FIELD_CHECK_INS, hit?.field)
        assertEquals(50_000, hit?.limit)
        assertEquals(51_234, hit?.current)
    }

    @Test
    fun 回包没有配额时_当成没撞上限() {
        // 老服务器根本不带这个键：SyncParser 那边取不到 JSONObject，这里等价于「空字段 + 0」
        assertNull(quotaHitOf("", 0, 0))
        // 认不出的字段名不瞎猜：将来服务器加了第四类记录，这一版客户端不该去猜它是什么意思
        assertNull(quotaHitOf("notes", 100, 120))
        // 上限 <= 0 等于「没上限」：不能因此把某一类永远停掉（那是数据一直传不上去）
        assertNull(quotaHitOf(FIELD_TASKS, 0, 10))
    }

    @Test
    fun 提示文案说清是哪一类_多少条_怎么降下来() {
        val msg = quotaMessage(FIELD_CHECK_INS, 50_000, 51_234)
        assertTrue(msg, msg.contains("打卡记录已达上限（50000 条）"))
        assertTrue(msg, msg.contains("删掉一些任务"))
        // 必须说清「这一类暂时不上传」：否则用户以为删完就立刻同步了，看不到变化会反复点
        assertTrue(msg, msg.contains("暂时不再上传"))
        assertTrue(msg, msg.contains("51234"))

        assertTrue(quotaMessage(FIELD_TASKS, 5_000, 5_001).contains("任务已达上限（5000 条）"))
        assertTrue(quotaMessage(FIELD_POINTS, 50_000, 60_000).contains("扣分记录已达上限（50000 条）"))
        // 认不出的字段给空串，界面按「没有这条提示」处理，而不是显示半句话
        assertEquals("", quotaMessage("notes", 100, 120))
    }

    @Test
    fun 两类同时超限时_两句提示都在() {
        // 单值只能报一句，用户在「任务满了」和「打卡满了」之间反复横跳看不懂
        val msg = quotaMessage(
            listOf(hit(FIELD_TASKS, 5_000, 5_001), hit(FIELD_CHECK_INS, 50_000, 51_234)),
        )
        assertTrue(msg, msg.contains("任务已达上限（5000 条）"))
        assertTrue(msg, msg.contains("打卡记录已达上限（50000 条）"))
        assertEquals("", quotaMessage(emptyList()))
    }

    @Test
    fun 撞上限之后暂停_条数降下来才解除() {
        val h = hit(FIELD_CHECK_INS, 50_000, 51_234)

        // 1) 第一次撞上限：记下这一类，并把「服务器没收到」标出来（acked 要清空，否则永远不再上传）
        var s = nextQuotaPause(emptyList(), listOf(h)) { 51_234 }
        assertEquals(listOf(FIELD_CHECK_INS), s.paused.map { it.field })
        assertEquals(51_234, s.paused[0].current)
        assertEquals(50_000, s.paused[0].limit)
        assertEquals(setOf(FIELD_CHECK_INS), s.pendingUpload)

        // 2) 暂停中、用户还没动手：保持暂停
        s = nextQuotaPause(s.paused, emptyList()) { 51_234 }
        assertEquals(listOf(FIELD_CHECK_INS), s.paused.map { it.field })

        // 3) 删了一条（51_233 < 51_234）但**还在上限之上**：仍然暂停。
        //    只看「变少了」会让每删一条都重传一次几 MB，而那次必然还是超限 —— 最白费的形态。
        s = nextQuotaPause(s.paused, emptyList()) { 51_233 }
        assertEquals(listOf(FIELD_CHECK_INS), s.paused.map { it.field })

        // 4) 降到上限以内：解除，并且 pendingUpload 仍然指着这一类 ——
        //    这样 acked 才会清空，下一轮才会真的把整套传一次
        s = nextQuotaPause(s.paused, emptyList()) { 50_000 }
        assertEquals(emptyList<String>(), s.paused.map { it.field })
        assertTrue(s.pendingUpload.contains(FIELD_CHECK_INS))

        // 5) 解除之后的下一轮（没撞上限、也没在暂停）：彻底干净
        s = nextQuotaPause(emptyList(), emptyList()) { 50_000 }
        assertEquals(emptyList<String>(), s.paused.map { it.field })
        assertEquals(emptySet<String>(), s.pendingUpload)

        // 6) 换了一类又撞上（比如任务）：只停新的那一类
        s = nextQuotaPause(emptyList(), listOf(hit(FIELD_TASKS, 5_000, 5_001))) { 5_001 }
        assertEquals(listOf(FIELD_TASKS), s.paused.map { it.field })
        assertEquals(5_000, s.paused[0].limit)
    }

    @Test
    fun 两类同时超限时_都停_各自降下来各自解除() {
        // 判据：两类同时超限时，不能出现「停一类、放一类」的交替
        val both = listOf(hit(FIELD_TASKS, 5_000, 5_001), hit(FIELD_CHECK_INS, 50_000, 51_234))
        var s = nextQuotaPause(emptyList(), both) { 0 }
        assertEquals(setOf(FIELD_TASKS, FIELD_CHECK_INS), s.paused.map { it.field }.toSet())
        assertEquals(setOf(FIELD_TASKS, FIELD_CHECK_INS), s.pendingUpload)

        // 下一轮：两类都被抑制，服务器当然一条都不报；本机还没动手 → 两继续停
        s = nextQuotaPause(s.paused, emptyList()) { f -> if (f == FIELD_TASKS) 5_001 else 51_234 }
        assertEquals(setOf(FIELD_TASKS, FIELD_CHECK_INS), s.paused.map { it.field }.toSet())

        // 只把任务删到上限以内：任务解除、打卡继续停（互不影响），
        // 而且任务这一轮仍要算「服务器没收到」→ acked 要清空，下一轮才整套补传
        s = nextQuotaPause(s.paused, emptyList()) { f -> if (f == FIELD_TASKS) 5_000 else 51_234 }
        assertEquals(listOf(FIELD_CHECK_INS), s.paused.map { it.field })
        assertTrue(s.pendingUpload.contains(FIELD_TASKS))
        assertTrue(s.pendingUpload.contains(FIELD_CHECK_INS))
    }

    @Test
    fun 暂停状态能存成一个字符串再读回来() {
        // 存在 AppData.quotaPaused 里（不是 JSON）：启动读盘就要用，得能在单测里跑
        val hits = listOf(QuotaHit(FIELD_TASKS, 5_000, 5_001), QuotaHit(FIELD_CHECK_INS, 50_000, 51_234))
        val raw = encodeQuotaHits(hits)
        assertEquals("tasks:5000:5001,checkIns:50000:51234", raw)
        assertEquals(hits, decodeQuotaHits(raw))
        // 空串 = 没暂停
        assertEquals(emptyList<QuotaHit>(), decodeQuotaHits(""))
        // 脏数据不能把同步卡死：认不出的段落直接丢掉，按「没暂停」处理
        assertEquals(emptyList<QuotaHit>(), decodeQuotaHits("bogus"))
        assertEquals(0, decodeQuotaHits("tasks:5000").size)
        assertEquals(listOf(QuotaHit(FIELD_CHECK_INS, 50_000, 1)), decodeQuotaHits("xxx:1:2,checkIns:50000:1"))
    }

    @Test
    fun 本机条数按服务器那套字段名数() {
        val d = AppData(
            tasks = listOf(dailyTask(id = "d1"), dailyTask(id = "d2")),
            checkIns = listOf(checkIn(taskId = "d1", date = "2026-12-03")),
            misses = listOf(miss("m1", "d1", "2026-12-02"), miss("m2", "d1", "2026-12-01")),
        )
        assertEquals(2, countOfField(d, FIELD_TASKS))
        assertEquals(1, countOfField(d, FIELD_CHECK_INS))
        assertEquals(2, countOfField(d, FIELD_POINTS))
        // 空数据 + 不认识的字段：0（暂停判断里「0 < current」会让它立刻解除暂停，
        // 那是正确的：本地一条都没有，没有什么可传的）
        assertEquals(0, countOfField(AppData(), FIELD_TASKS))
        assertEquals(0, countOfField(d, "notes"))
    }

    private fun hit(field: String, limit: Int, current: Int): QuotaHit =
        requireNotNull(quotaHitOf(field, limit, current))
}
