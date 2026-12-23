package com.ruomu.well.domain

import com.ruomu.well.data.AppData
import com.ruomu.well.data.AppMessage
import com.ruomu.well.data.ChatMessage
import com.ruomu.well.data.OutgoingRequest
import com.ruomu.well.data.Partner
import com.ruomu.well.data.PartnerRequest
import com.ruomu.well.data.PollReply
import com.ruomu.well.data.Profile
import com.ruomu.well.data.SyncPayload
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * `/api/poll` 的合并规则。
 *
 * 这里钉住的**第一条**是整次改造最大的坑：poll 的回包没有伙伴视图，
 * 谁要是图省事把 PollReply 硬塞进 `mergeSync`，`partners = payload.partners` 会把
 * 用户的伙伴名单整份清空，5 秒内伙伴和聊天一起消失。所以 mergePoll 只碰四份列表。
 */
class PollMergeTest {

    // ---------------------------------------------------------------- 夹具

    private fun partner(id: String, name: String = "伙伴$id") = Partner(
        id = id,
        nickname = name,
        avatarColor = "#0ea5e9",
        streak = 3,
        points = 12.0,
    )

    private fun chat(
        id: String,
        partnerId: String = "p1",
        mine: Boolean = false,
        read: Boolean = false,
        text: String = "在吗",
        at: String = isoAt("2026-12-03", "20:00"),
    ) = ChatMessage(id = id, partnerId = partnerId, mine = mine, text = text, at = at, read = read)

    private fun notice(id: String, at: String = isoAt("2026-12-03", "20:00"), read: Boolean = false) =
        AppMessage(
            id = id,
            kind = "urge",
            fromId = "p1",
            fromName = "大壮",
            text = "给你打了个气",
            at = at,
            read = read,
        )

    private fun request(id: String) =
        PartnerRequest(id = id, fromId = "p9", fromName = "新人", avatarColor = "#111", at = isoAt("2026-12-03", "19:00"))

    private fun outgoing(id: String) =
        OutgoingRequest(id = id, toId = "p8", nickname = "对方", at = isoAt("2026-12-03", "19:00"))

    /** 本机：两个伙伴、一条已读聊天、一条通知、一条待处理申请，外加同步游标和身份。 */
    private fun local() = AppData(
        profile = Profile(id = "me", code = "AAAA2222"),
        token = "tok-local",
        serverSince = "2026-12-03T11:00:00.000Z",
        pollSince = "2026-12-03T11:00:05.000Z",
        partners = listOf(partner("p1"), partner("p2")),
        chats = listOf(chat("c1", read = true)),
        messages = listOf(notice("m1", read = true)),
        requests = listOf(request("r1")),
        outgoing = listOf(outgoing("o1")),
    )

    // ---------------------------------------------------------------- 不能碰的东西

    @Test
    fun 合并poll不动伙伴名单() {
        // 这是本次改造最容易犯的错：poll 回包里没有 partners，喂给 mergeSync 会把名单清空
        val local = local()
        val reply = PollReply(
            ok = true,
            serverTime = "2026-12-03T11:00:10.000Z",
            chats = listOf(chat("c2", at = isoAt("2026-12-03", "20:05"))),
        )
        val out = mergePoll(local, reply)
        assertEquals(2, out.partners.size)
        assertEquals(listOf("p1", "p2"), out.partners.map { it.id })
        // 伙伴自带的完成率 / 连续天数也不能被 poll 抹掉
        assertEquals(3, out.partners[0].streak)
        assertEquals(12.0, out.partners[0].points)
    }

    @Test
    fun 合并poll不动同步游标() {
        val local = local()
        val out = mergePoll(local, PollReply(ok = true, serverTime = "2026-12-04T00:00:00.000Z"))
        // serverSince（sync 的基线）一个字符都不能变
        assertEquals("2026-12-03T11:00:00.000Z", out.serverSince)
        // pollSince 是 poll 自己的，该前进
        assertEquals("2026-12-04T00:00:00.000Z", out.pollSince)
    }

    @Test
    fun 合并poll不动任务打卡和扣分() {
        val local = local().copy(
            tasks = listOf(dailyTask()),
            checkIns = listOf(checkIn()),
            misses = listOf(miss("x1", "d1", "2026-12-02")),
        )
        val out = mergePoll(local, PollReply(ok = true, serverTime = "2026-12-03T11:00:10.000Z"))
        assertEquals(1, out.tasks.size)
        assertEquals(1, out.checkIns.size)
        assertEquals(1, out.misses.size)
    }

    @Test
    fun 回包没给serverTime时不清空旧游标() {
        // 空串 = 服务器没说，拿它覆盖等于下一轮把全部旧聊天重拉一遍
        val out = mergePoll(local(), PollReply(ok = true, serverTime = ""))
        assertEquals("2026-12-03T11:00:05.000Z", out.pollSince)
    }

    @Test
    fun 回包没给token时保留本机通行证() {
        val out = mergePoll(local(), PollReply(ok = true, serverTime = "2026-12-03T11:00:10.000Z"))
        assertEquals("tok-local", out.token)
        val fresh = mergePoll(local(), PollReply(ok = true, token = "tok-new", serverTime = ""))
        assertEquals("tok-new", fresh.token)
    }

    // ---------------------------------------------------------------- 四份列表

    @Test
    fun 同id的聊天不重复且保留本机已读状态() {
        val local = local()
        // 服务器会把「收到的」一律标成未读：直接覆盖会让红点复活
        val reply = PollReply(
            ok = true,
            serverTime = "2026-12-03T11:00:10.000Z",
            chats = listOf(chat("c1", read = false), chat("c2", read = false)),
        )
        val out = mergePoll(local, reply)
        assertEquals(2, out.chats.size)
        assertEquals(1, out.chats.count { it.id == "c1" })
        assertTrue("同 id 应以本机那份为准（read 还是 true）", out.chats.first { it.id == "c1" }.read)
        assertTrue(out.chats.any { it.id == "c2" })
    }

    @Test
    fun 同id的通知不重复且保留本机已读状态() {
        val reply = PollReply(ok = true, messages = listOf(notice("m1", read = false), notice("m2")))
        val out = mergePoll(local(), reply)
        assertEquals(2, out.messages.size)
        assertTrue(out.messages.first { it.id == "m1" }.read)
    }

    @Test
    fun 聊天按KEEP_CHATS截断且留最新的() {
        val old = (0 until KEEP_CHATS).map { i ->
            // 时刻递增：i=0 最早，i=299 最新
            chat("old$i", at = isoAt("2026-12-03", "10:00"))
        }.mapIndexed { i, c -> c.copy(at = chatAt(i)) }
        val local = local().copy(chats = old)
        val fresh = (0 until 5).map { i -> chat("new$i", at = chatAt(KEEP_CHATS + i)) }
        val out = mergePoll(local, PollReply(ok = true, chats = fresh))
        assertEquals(KEEP_CHATS, out.chats.size)
        // takeLast：最老的 5 条被挤掉，最新的 5 条都在
        assertTrue(out.chats.none { it.id == "old0" })
        assertTrue(out.chats.any { it.id == "new4" })
        assertEquals("new4", out.chats.last().id)
    }

    @Test
    fun 通知按KEEP_MESSAGES截断() {
        val old = (0 until KEEP_MESSAGES).map { i ->
            notice("old$i", at = chatAt(i))
        }
        val local = local().copy(messages = old)
        val fresh = (0 until 3).map { i -> notice("new$i", at = chatAt(KEEP_MESSAGES + i)) }
        val out = mergePoll(local, PollReply(ok = true, messages = fresh))
        assertEquals(KEEP_MESSAGES, out.messages.size)
        assertTrue(out.messages.any { it.id == "new2" })
        assertTrue(out.messages.none { it.id == "old0" })
    }

    @Test
    fun 申请和我发出的申请整份以服务器为准() {
        val reply = PollReply(
            ok = true,
            requests = listOf(request("r2")),
            outgoing = emptyList(),
        )
        val out = mergePoll(local(), reply)
        // 服务器不再报 r1（对方已经处理过）：本机那份要消失，不能自己留着
        assertEquals(listOf("r2"), out.requests.map { it.id })
        assertTrue(out.outgoing.isEmpty())
    }

    /**
     * 造一个递增的时刻（同一天内不会重复）。
     * 用独立算法而不是被测的 parseIso：免得「时间解析写错」把这条断言也带歪。
     */
    private fun chatAt(i: Int): String {
        val hour = 10 + i / 60
        val minute = i % 60
        return "2026-12-03T${hour.toString().padStart(2, '0')}:${minute.toString().padStart(2, '0')}:00.000+08:00"
    }

    /**
     * `mergePoll` 本身的纯净性：回包只带 serverTime 时，**除了 pollSince 之外逐字段不变**。
     *
     * 为什么要单独钉这一条：`WellViewModel.pollOnce` 现在靠「除 pollSince 外有没有变化」来决定
     * 要不要写盘（没有变化就完全不碰 data，避免每 5 秒重组 + 落盘）。如果 mergePoll 偷偷动了别的字段
     * （哪怕只是把列表重新排了一下），那个判断就永远为真、省资源的改动等于没做。
     *
     * 注意 reply 里要**原样带回** requests / outgoing：这两个是「当前完整的待处理列表」，
     * 不是增量（见 `collectFanout`），所以服务器「照旧」时也会把它们再发一遍。
     * 如果这里传空列表，那表示「一条待处理的都没有了」，mergePoll 把它们清掉是对的。
     */
    @Test
    fun 回包只带serverTime时除pollSince外逐字段不变() {
        val local = local().copy(
            tasks = listOf(dailyTask()),
            checkIns = listOf(checkIn()),
            misses = listOf(miss("x1", "d1", "2026-12-02")),
        )
        val reply = PollReply(
            ok = true,
            serverTime = "2026-12-03T11:00:10.000Z",
            requests = local.requests,
            outgoing = local.outgoing,
        )
        val out = mergePoll(local, reply)
        // 逐字段比：有一项不等就说明 pollOnce 那条「没变化就不写盘」的判据被破坏
        assertEquals(local.chats, out.chats)
        assertEquals(local.messages, out.messages)
        assertEquals(local.requests, out.requests)
        assertEquals(local.outgoing, out.outgoing)
        assertEquals(local.token, out.token)
        assertEquals(local.partners, out.partners)
        assertEquals(local.serverSince, out.serverSince)
        assertEquals(local.tasks, out.tasks)
        assertEquals(local.checkIns, out.checkIns)
        assertEquals(local.misses, out.misses)
        assertEquals(local.profile, out.profile)
        // 唯一该变的就是游标
        assertEquals("2026-12-03T11:00:10.000Z", out.pollSince)
    }

    @Test
    fun mergePoll和mergeSync是两条不同的路() {
        val local = local()
        // 反向钉一下「为什么不能用 mergeSync 处理 poll 的回包」：
        // poll 不带 partners，喂进去就是一个空的 SyncPayload —— 而 mergeSync 是整份替换，
        // 结果伙伴名单直接没了（连带按 partnerIds 过滤的聊天也会被清掉）。
        // 这条断言就是把那个坑固定下来，以后谁想合并两个函数，先看看它会不会红。
        val viaSync = mergeSync(local, SyncPayload())
        assertEquals(0, viaSync.partners.size)
        assertEquals(0, viaSync.chats.size)
        // 而 mergePoll 走的是另一条路：伙伴和聊天都还在
        val viaPoll = mergePoll(local, PollReply(ok = true))
        assertEquals(local.partners, viaPoll.partners)
        assertEquals(local.chats, viaPoll.chats)
    }
}
