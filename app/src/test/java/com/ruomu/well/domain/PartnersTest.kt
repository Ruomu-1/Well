package com.ruomu.well.domain

import com.ruomu.well.data.AppData
import com.ruomu.well.data.AppMessage
import com.ruomu.well.data.ChatMessage
import com.ruomu.well.data.OutgoingRequest
import com.ruomu.well.data.Partner
import com.ruomu.well.data.PartnerRequest
import com.ruomu.well.data.PartnerTask
import com.ruomu.well.data.SyncPayload
import java.util.TimeZone
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test

/**
 * 伙伴纯函数：未读、排序、状态、许可、合并、排行、文案。
 *
 * 这些规则网页版是写在界面里的，安卓这版抽成了函数——所以这里逐条钉住，
 * 免得以后改界面时顺手把「未读」或「谁排前面」改坏。
 */
class PartnersTest {
    // 改了全局默认时区就要还回去，否则后面跑的类全在别人留下的时区里
    @get:Rule
    val tzRule = TimeZoneRule()


    @Before
    fun fixTimeZone() {
        TimeZone.setDefault(TimeZone.getTimeZone(TEST_TZ))
    }

    // ---------------------------------------------------------------- 夹具

    private fun task(title: String, done: Boolean = false, late: Boolean = false) =
        PartnerTask(title = title, color = "#4f46e5", done = done, late = late)

    private fun partner(
        id: String = "p1",
        name: String = "大壮",
        tasks: List<PartnerTask> = emptyList(),
        streak: Int = 0,
        points: Double? = 0.0,
        hidden: Boolean = false,
        lastActive: String = "",
        pointsHidden: Boolean = false,
    ) = Partner(
        id = id,
        nickname = name,
        avatarColor = "#0ea5e9",
        streak = streak,
        points = points,
        tasks = tasks,
        tasksHidden = hidden,
        lastActive = lastActive,
        pointsHidden = pointsHidden,
    )

    private fun chat(
        id: String,
        partnerId: String = "p1",
        mine: Boolean = false,
        read: Boolean = false,
        at: String = isoAt("2026-12-03", "20:00"),
    ) = ChatMessage(id = id, partnerId = partnerId, mine = mine, text = "在吗", at = at, read = read)

    private fun notice(
        id: String,
        outgoing: Boolean = false,
        read: Boolean = false,
        kind: String = "urge",
        fromId: String = "p1",
        at: String = isoAt("2026-12-03", "20:00"),
    ) = AppMessage(
        id = id,
        kind = kind,
        fromId = fromId,
        fromName = if (outgoing) "你" else "大壮",
        text = "打气",
        at = at,
        read = read,
        outgoing = outgoing,
    )

    // ---------------------------------------------------------------- 未读

    @Test
    fun `未读三格分得清`() {
        val data = AppData(
            chats = listOf(
                chat("c1", read = false),
                chat("c2", read = true),
                chat("c3", mine = true, read = true),
            ),
            messages = listOf(
                notice("m1", read = false),
                notice("m2", read = true),
                notice("m3", outgoing = true, read = false),
            ),
            requests = listOf(
                PartnerRequest(id = "r1", fromId = "p2", fromName = "小李"),
                PartnerRequest(id = "r2", fromId = "p3", fromName = "小王"),
            ),
        )
        val u = unreadOf(data)
        assertEquals(1, u.messages)
        assertEquals(1, u.notices)
        assertEquals(2, u.requests)
        assertEquals(4, u.total)
        assertTrue(u.any)
    }

    @Test
    fun `自己发出的永远不算未读`() {
        val data = AppData(
            chats = listOf(chat("c1", mine = true, read = false)),
            messages = listOf(notice("m1", outgoing = true, read = false)),
        )
        assertEquals(0, unreadOf(data).total)
        assertFalse(unreadOf(data).any)
    }

    @Test
    fun `某个人的未读只数他发来的`() {
        val data = AppData(
            chats = listOf(
                chat("c1", partnerId = "p1", read = false),
                chat("c2", partnerId = "p1", read = true),
                chat("c3", partnerId = "p2", read = false),
                chat("c4", partnerId = "p1", mine = true),
            ),
        )
        assertEquals(1, unreadChatsWith(data, "p1"))
        assertEquals(1, unreadChatsWith(data, "p2"))
        assertEquals(setOf("c3"), chatIdsToRead(data, "p2"))
    }

    @Test
    fun `进聊天室要清的是未读且对方发的那几条`() {
        val data = AppData(
            chats = listOf(
                chat("c1", read = false),
                chat("c2", read = true),
                chat("c3", mine = true),
                chat("c4", partnerId = "p2", read = false),
            ),
        )
        assertEquals(setOf("c1"), chatIdsToRead(data, "p1"))
    }

    @Test
    fun `通知入口显示最近一条收到的 不算自己发的`() {
        val data = AppData(
            messages = listOf(
                notice("m1", at = isoAt("2026-12-01", "10:00")),
                notice("m2", outgoing = true, at = isoAt("2026-12-03", "10:00")),
                notice("m3", at = isoAt("2026-12-02", "10:00")),
            ),
        )
        assertEquals("m3", latestIncoming(data)?.id)
        assertNull(latestIncoming(AppData(messages = listOf(notice("m9", outgoing = true)))))
    }

    // ---------------------------------------------------------------- 聊天排序

    @Test
    fun `聊天按真实时刻排 不受时区字符串影响`() {
        // 服务器给 UTC，本机给 +08:00：直接比字符串会把 UTC 那条排错
        val data = AppData(
            chats = listOf(
                chat("late", at = "2026-12-03T13:00:00.000Z"), // 北京 21:00
                chat("early", at = isoAt("2026-12-03", "20:30")), // 北京 20:30
            ),
        )
        assertEquals(listOf("early", "late"), chatWith(data, "p1").map { it.id })
        assertEquals("late", lastChatWith(data, "p1")?.id)
    }

    @Test
    fun `没有聊天时取不到最后一条`() {
        assertNull(lastChatWith(AppData(), "p1"))
    }

    // ---------------------------------------------------------------- 状态

    @Test
    fun `没开放优先于没任务`() {
        val s = statusOf(partner(tasks = emptyList(), hidden = true))
        assertEquals("未开放", s.text)
        assertEquals(PartnerTone.HIDDEN, s.tone)
    }

    @Test
    fun `真没任务和没开放是两句话`() {
        val s = statusOf(partner(tasks = emptyList(), hidden = false))
        assertEquals("今天没有任务", s.text)
        assertEquals(PartnerTone.IDLE, s.tone)
    }

    @Test
    fun `今天没任务的伙伴不显示今天还没打卡`() {
        // 服务端对「今天一条打卡都没有」的人一律给「今天还没打卡」，不管他今天有没有任务；
        // 没任务的人谈不上打没打卡，界面上不该把这句显示出来
        val p = partner(tasks = emptyList(), lastActive = "今天还没打卡")
        assertEquals("", partnerActiveText(p))
        // 有任务、今天还没打卡 → 照常显示
        val q = partner(tasks = listOf(task("A")), lastActive = "今天还没打卡")
        assertEquals("今天还没打卡", partnerActiveText(q))
        // 有任务、已经打过卡 → 显示几点打的
        val r = partner(tasks = listOf(task("A", done = true)), lastActive = "14:15 打卡")
        assertEquals("14:15 打卡", partnerActiveText(r))
        // 没开放：什么都不显示
        assertEquals("", partnerActiveText(partner(hidden = true, lastActive = "")))
    }

    @Test
    fun `伙伴详情小字_没任务不提打卡_没开放只说没开放`() {
        val none = partner(tasks = emptyList(), lastActive = "今天还没打卡", streak = 0, points = 3.0)
        assertEquals("连续 0 天 · 积分 3", partnerSubtitle(none, pointsEnabled = true))
        assertEquals("连续 0 天", partnerSubtitle(none, pointsEnabled = false))
        val hiddenPoints = partner(
            tasks = emptyList(), lastActive = "今天还没打卡", pointsHidden = true, points = null,
        )
        assertEquals("连续 0 天 · 积分未共享", partnerSubtitle(hiddenPoints, pointsEnabled = true))
        val has = partner(tasks = listOf(task("A")), lastActive = "14:15 打卡", streak = 2, points = 8.5)
        assertEquals("连续 2 天 · 14:15 打卡 · 积分 8.5", partnerSubtitle(has, pointsEnabled = true))
        assertEquals("TA还没开放任务和积分", partnerSubtitle(partner(hidden = true), pointsEnabled = true))
    }

    @Test
    fun `全做完是绿色那档`() {
        val s = statusOf(partner(tasks = listOf(task("A", done = true), task("B", done = true))))
        assertEquals("今天全做完了", s.text)
        assertEquals(PartnerTone.DONE, s.tone)
    }

    @Test
    fun `有超时先说超时 再说还差几个`() {
        val late = statusOf(
            partner(tasks = listOf(task("A", done = true), task("B", late = true), task("C"))),
        )
        assertEquals("有 1 项已超时", late.text)
        assertEquals(PartnerTone.LATE, late.tone)
        val rest = statusOf(partner(tasks = listOf(task("A", done = true), task("B"), task("C"))))
        assertEquals("还差 2 个", rest.text)
        assertEquals(PartnerTone.TODO, rest.tone)
    }

    // ---------------------------------------------------------------- 排序 / 排行

    @Test
    fun `完成率四舍五入`() {
        assertEquals(33, rateOf(partner(tasks = listOf(task("A", true), task("B"), task("C")))))
        assertEquals(100, rateOf(partner(tasks = listOf(task("A", true)))))
        assertEquals(0, rateOf(partner(tasks = emptyList())))
        assertEquals(-1, rateOf(partner(hidden = true)))
    }

    @Test
    fun `伙伴列表完成率低的在前 没开放的垫底`() {
        val list = listOf(
            partner("a", "甲", listOf(task("1", true), task("2", true))), // 100
            partner("b", "乙", listOf(task("1", true), task("2"))), // 50
            partner("c", "丙", emptyList(), hidden = true), // -1
            partner("d", "丁", listOf(task("1"))), // 0
        )
        assertEquals(listOf("d", "b", "a", "c"), sortedPartners(list).map { it.id })
    }

    @Test
    fun `排行按完成率从高到低 同分比连续`() {
        val rows = todayRanking(
            meName = "我",
            meColor = "#736eec",
            mePercent = 50,
            meStreak = 3,
            mePoints = 12.0,
            partners = listOf(
                partner("a", "甲", listOf(task("1", true)), streak = 2), // 100
                partner("b", "乙", listOf(task("1", true), task("2")), streak = 9), // 50 · 连续 9
            ),
        )
        assertEquals(listOf("a", "b", "me"), rows.map { it.id })
        // 同名次看连续：乙连续 9 天压过我 3 天，所以我是第 3
        assertEquals(3, rows.indexOfFirst { it.me } + 1)
        assertEquals(3, rows.size)
    }

    @Test
    fun `没开放的排最后且不显示百分比`() {
        val rows = todayRanking(
            meName = "我",
            meColor = "#736eec",
            mePercent = 0,
            meStreak = 0,
            mePoints = 0.0,
            partners = listOf(partner("x", "小王", emptyList(), hidden = true)),
        )
        assertEquals(listOf("me", "x"), rows.map { it.id })
        assertTrue(rows.last().hidden)
        assertEquals(-1, rows.last().percent)
        assertEquals(0.0, rows.last().points, 0.0)
    }

    @Test
    fun `只共享任务时排行里那个人没有积分`() {
        // 对方把积分计算关了，服务器下发 pointsHidden。
        // 排行照样按完成率排，但「积分」那一栏不能编一个 0 出来。
        val p = partner("y", "小杨", listOf(task("1", true)), streak = 5).copy(pointsHidden = true)
        val rows = todayRanking(
            meName = "我",
            meColor = "#736eec",
            mePercent = 10,
            meStreak = 1,
            mePoints = 3.0,
            partners = listOf(p),
        )
        val row = rows.first { it.id == "y" }
        assertTrue(row.pointsHidden)
        assertEquals(100, row.percent)
        assertEquals(5, row.streak)
    }

    // ---------------------------------------------------------------- 合并
    private fun payload(
        partners: List<Partner> = emptyList(),
        messages: List<AppMessage> = emptyList(),
        chats: List<ChatMessage> = emptyList(),
        requests: List<PartnerRequest> = emptyList(),
        outgoing: List<OutgoingRequest> = emptyList(),
        token: String = "tok2",
        serverTime: String = "2026-12-03T12:00:00.000Z",
    ) = SyncPayload(token, serverTime, partners, messages, chats, requests, outgoing)

    @Test
    fun `合并后本机的已读不会被服务器改回未读`() {
        val data = AppData(
            chats = listOf(chat("c1", read = true)),
            messages = listOf(notice("m1", read = true)),
        )
        val merged = mergeSync(
            data,
            payload(
                partners = listOf(partner()),
                chats = listOf(chat("c1", read = false)),
                messages = listOf(notice("m1", read = false)),
            ),
        )
        assertTrue(merged.chats.single().read)
        assertTrue(merged.messages.single().read)
    }

    @Test
    fun `新消息补进来 老消息不丢`() {
        val data = AppData(messages = listOf(notice("m1", read = true)))
        val merged = mergeSync(
            data,
            payload(
                partners = listOf(partner()),
                messages = listOf(notice("m2", at = isoAt("2026-12-03", "21:00"))),
            ),
        )
        assertEquals(listOf("m2", "m1"), merged.messages.map { it.id })
    }

    @Test
    fun `解除伙伴后本机聊天也收起来`() {
        val data = AppData(chats = listOf(chat("c1", partnerId = "p1"), chat("c2", partnerId = "p2")))
        val merged = mergeSync(data, payload(partners = listOf(partner("p2", "小李"))))
        assertEquals(listOf("c2"), merged.chats.map { it.id })
        // 任务和打卡不受影响
        assertEquals(data.tasks, merged.tasks)
    }

    @Test
    fun `申请与通行证整份以服务器为准`() {
        val data = AppData(
            token = "old",
            serverSince = "2026-12-03T11:00:00.000Z",
            requests = listOf(PartnerRequest("r1", "p9", "旧申请")),
            outgoing = listOf(OutgoingRequest("o1", "p8", "旧发出")),
        )
        val merged = mergeSync(
            data,
            payload(
                requests = emptyList(),
                outgoing = listOf(OutgoingRequest("o2", "p7", "新发出")),
            ),
        )
        assertEquals("tok2", merged.token)
        assertEquals("2026-12-03T12:00:00.000Z", merged.serverSince)
        assertTrue(merged.requests.isEmpty())
        assertEquals(listOf("o2"), merged.outgoing.map { it.id })
    }

    @Test
    fun `同一个 id 只留一条`() {
        val data = AppData(messages = listOf(notice("m1", read = true)))
        val merged = mergeSync(
            data,
            payload(partners = listOf(partner()), messages = listOf(notice("m1", read = false))),
        )
        assertEquals(1, merged.messages.count { it.id == "m1" })
    }

    @Test
    fun `通知最多留 200 条 聊天最多留 300 条`() {
        // 每条的时刻不一样，这样「留的是最新的」才可验证：
        // 全用同一个 at 的话，实现即使错误地留下最旧的 200 条，断言 size 照样绿
        fun atOf(i: Int): String =
            String.format(java.util.Locale.US, "2026-12-03T%02d:%02d:00.000Z", i / 60, i % 60)

        val manyNotices = (1..260).map { notice("m$it", at = atOf(it)) }
        val manyChats = (1..340).map { chat("c$it", at = atOf(it)) }
        val merged = mergeSync(
            AppData(),
            payload(partners = listOf(partner()), messages = manyNotices, chats = manyChats),
        )
        assertEquals(KEEP_MESSAGES, merged.messages.size)
        assertEquals(KEEP_CHATS, merged.chats.size)
        // 超上限时丢的必须是最旧的：最新的还在、最旧的不见了
        // （不断言具体顺序位置：messages 是新的在前、chats 是旧的在前，两种都不一样）
        assertTrue("最新的通知应该留下", merged.messages.any { it.id == "m260" })
        assertTrue("最新的聊天应该留下", merged.chats.any { it.id == "c340" })
        assertTrue("最旧的通知应该被丢掉", merged.messages.none { it.id == "m1" })
        assertTrue("最旧的聊天应该被丢掉", merged.chats.none { it.id == "c1" })
    }

    @Test
    fun `合并不会动本机的任务和打卡`() {
        val data = AppData(
            tasks = listOf(dailyTask()),
            checkIns = listOf(checkIn()),
        )
        val merged = mergeSync(data, payload(partners = listOf(partner())))
        assertEquals(data.tasks, merged.tasks)
        assertEquals(data.checkIns, merged.checkIns)
    }

    // ---------------------------------------------------------------- 文案 / 冷却

    @Test
    fun `鼓励 30 句 夸奖 30 句 全是正向话术`() {
        assertEquals(30, URGE_LINES.size)
        assertEquals(30, PRAISE_LINES.size)
        // 各自不重复，且不出现负面催促词
        assertEquals(30, URGE_LINES.distinct().size)
        assertEquals(30, PRAISE_LINES.distinct().size)
        val negative = listOf("还没", "别装", "快点", "拖")
        for (line in URGE_LINES + PRAISE_LINES) {
            for (word in negative) assertFalse("文案不该出现「$word」：$line", line.contains(word))
        }
    }

    @Test
    fun `按种子稳定挑同一句 负数也不越界`() {
        assertEquals(URGE_LINES[0], pickLine(allDone = false, seed = 0))
        assertEquals(URGE_LINES[1], pickLine(allDone = false, seed = 1))
        assertEquals(URGE_LINES[7], pickLine(allDone = false, seed = 7))
        assertEquals(URGE_LINES[8], pickLine(allDone = false, seed = 8))
        assertEquals(URGE_LINES[29], pickLine(allDone = false, seed = -1))
        assertEquals(URGE_LINES[0], pickLine(allDone = false, seed = 30))
        assertEquals(PRAISE_LINES[6], pickLine(allDone = true, seed = 6))
        assertEquals(PRAISE_LINES[29], pickLine(allDone = true, seed = 29))
        assertEquals(PRAISE_LINES[0], pickLine(allDone = true, seed = 30))
    }

    @Test
    fun `冷却 30 秒 过了就能发`() {
        val at = isoAt("2026-12-03", "20:00")
        val data = AppData(messages = listOf(notice("m1", outgoing = true, at = at)))
        val sent = parseIso(at)!!.time
        assertTrue(urgeCooldownLeft(data, "p1", sent + 1_000) > 0)
        assertEquals(0L, urgeCooldownLeft(data, "p1", sent + URGE_COOLDOWN_MS))
        assertEquals(0L, urgeCooldownLeft(AppData(), "p1", sent))
    }

    @Test
    fun `冷却只看自己发给这个人的 不看别人发来的和申请结果`() {
        val at = isoAt("2026-12-03", "20:00")
        val data = AppData(
            messages = listOf(
                notice("in", outgoing = false, at = at),
                notice("res", outgoing = true, fromId = "p1", kind = "result", at = at),
            ),
        )
        assertEquals(0L, lastUrgeAt(data, "p1"))
    }

    @Test
    fun `结果卡取最近一句 合并后的列表是新的在前`() {
        val older = notice("u1", outgoing = true, kind = "urge", at = isoAt("2026-12-03", "20:00"))
        val newer = notice("u2", outgoing = true, kind = "praise", at = isoAt("2026-12-03", "21:10"))
        // 同步合并后顺序是「新的在前」（mergeSync 里 sortedByDescending），
        // 所以取最近一条必须比时刻，不能 lastOrNull。真机上就踩过：夸完显示的是上一句打气。
        val data = AppData(messages = listOf(newer, older))
        assertEquals("u2", lastOutgoingWith(data, "p1")?.id)
        assertEquals(parseIso(newer.at)!!.time, lastUrgeAt(data, "p1"))
    }

    @Test
    fun `对方一项没漏才算全做完 没开放不算`() {
        assertTrue(partnerAllDone(partner(tasks = listOf(task("A", true)))))
        assertFalse(partnerAllDone(partner(tasks = listOf(task("A", true), task("B")))))
        assertFalse(partnerAllDone(partner(tasks = emptyList())))
        assertFalse(partnerAllDone(partner(tasks = listOf(task("A", true)), hidden = true)))
    }

    @Test
    fun `聊天时间今天只写时分 更早带月日`() {
        assertEquals("20:30", chatTimeText(isoAt("2026-12-03", "20:30"), today = "2026-12-03"))
        assertEquals("12/02 08:30", chatTimeText(isoAt("2026-12-02", "08:30"), today = "2026-12-03"))
        assertEquals("", chatTimeText("不是时间"))
    }

    @Test
    fun `许可判定 单独设置优先于系统默认`() {
        val share = com.ruomu.well.data.PartnerShare(
            global = false,
            partners = mapOf("p1" to true, "p2" to false),
        )
        assertTrue(share.forPartner("p1"))
        assertFalse(share.forPartner("p2"))
        assertFalse(share.forPartner("p3"))
        assertTrue(share.copy(global = true).forPartner("p3"))
        assertFalse(share.copy(global = true).forPartner("p2"))
        assertTrue(share.isCustom("p1"))
        assertFalse(share.isCustom("p3"))
    }

    @Test
    fun `通知入口的空串情况`() {
        assertNull(latestIncoming(AppData()))
        assertNotNull(latestIncoming(AppData(messages = listOf(notice("m1")))))
    }
}
