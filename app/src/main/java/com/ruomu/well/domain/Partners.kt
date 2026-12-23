package com.ruomu.well.domain

import com.ruomu.well.data.AppData
import com.ruomu.well.data.AppMessage
import com.ruomu.well.data.ChatMessage
import com.ruomu.well.data.Partner
import com.ruomu.well.data.PollReply
import com.ruomu.well.data.SyncPayload

/**
 * 伙伴那一套的纯函数：未读、排序、状态文案、许可、同步合并、今日排行、鼓励文案。
 *
 * 全都不碰 Android、不碰 org.json，所以能直接写单测。
 * 界面只负责把这些结果画出来——「谁排前面」「算不算未读」这类判断不允许写在 Composable 里。
 */

// ------------------------------------------------------------------ 未读

/**
 * 底栏「消息」红点 = 三格之和（8.8）。
 * - [messages] 伙伴发来、还没读的聊天；
 * - [notices] 打气 / 夸奖 / 申请结果，还没读的；
 * - [requests] 还没处理的加伙伴申请。
 *
 * 自己发出去的永远不算未读。
 */
data class Unread(val messages: Int, val notices: Int, val requests: Int) {
    val total: Int get() = messages + notices + requests
    val any: Boolean get() = total > 0
}

fun unreadOf(data: AppData): Unread = Unread(
    messages = data.chats.count { !it.mine && !it.read },
    notices = data.messages.count { !it.outgoing && !it.read },
    requests = data.requests.size,
)

/** 某个人发来的、还没读的聊天条数（头像角标用）。 */
fun unreadChatsWith(data: AppData, partnerId: String): Int =
    data.chats.count { it.partnerId == partnerId && !it.mine && !it.read }

/**
 * 进入聊天室要清掉的就是这一批 id。
 * 返回 id 而不是整份数据，方便调用方原地改一批，不必重建列表。
 */
fun chatIdsToRead(data: AppData, partnerId: String): Set<String> =
    data.chats.filter { it.partnerId == partnerId && !it.mine && !it.read }.mapTo(HashSet()) { it.id }

/** 通知面板里「最近收到的一条」。没有收到的（只有自己发的）就返回 null。 */
fun latestIncoming(data: AppData): AppMessage? =
    data.messages.filter { !it.outgoing }.maxByOrNull { timeOf(it.at) }

// ------------------------------------------------------------------ 聊天

fun chatWith(data: AppData, partnerId: String): List<ChatMessage> =
    data.chats.filter { it.partnerId == partnerId }.sortedBy { timeOf(it.at) }

fun lastChatWith(data: AppData, partnerId: String): ChatMessage? =
    chatWith(data, partnerId).lastOrNull()

// ------------------------------------------------------------------ 伙伴状态

/** 状态文案的颜色档，界面按它取色（不做业务判断）。 */
enum class PartnerTone { IDLE, DONE, LATE, TODO, HIDDEN }

data class PartnerStatus(val text: String, val tone: PartnerTone)

/**
 * 伙伴卡上那句状态。判断顺序不能反：
 * 「没开放」优先于「没任务」——对方关掉许可时服务器不下发任务，
 * 如果先判空就会显示成「今天没有任务」，那是两件完全不同的事。
 */
fun statusOf(p: Partner): PartnerStatus = when {
    p.tasksHidden -> PartnerStatus("未开放", PartnerTone.HIDDEN)
    p.tasks.isEmpty() -> PartnerStatus("今天没有任务", PartnerTone.IDLE)
    p.doneCount >= p.totalCount -> PartnerStatus("今天全做完了", PartnerTone.DONE)
    p.lateCount > 0 -> PartnerStatus("有 ${p.lateCount} 项已超时", PartnerTone.LATE)
    else -> PartnerStatus("还差 ${p.totalCount - p.doneCount} 个", PartnerTone.TODO)
}

/**
 * 伙伴卡右侧那句最近动态：「几点 打卡」或「今天还没打卡」。
 * 今天没有任务（或对方没开放）时返回空串——没任务就无所谓打没打卡，
 * 不能一边写「今天没有任务」一边写「今天还没打卡」。
 * 服务端只要「今天一条打卡都没有」就给「今天还没打卡」，并不看当天有没有任务，
 * 所以这里必须按任务数判断，不能照着文案兜底。
 */
fun partnerActiveText(p: Partner): String = when {
    p.tasksHidden -> ""
    p.totalCount <= 0 -> ""
    else -> p.lastActive.ifBlank { "今天还没打卡" }
}

/**
 * 伙伴详情（头像面板 / 资料面板）顶部那行小字：
 * 「连续 X 天 · 最近动态 · 积分 …」。没开放只说「TA还没开放任务和积分」；
 * 今天没任务时不写「今天还没打卡」；自己关了积分功能时不说别人的分。
 */
fun partnerSubtitle(p: Partner, pointsEnabled: Boolean): String {
    if (p.tasksHidden) return "TA还没开放任务和积分"
    val parts = ArrayList<String>(3)
    parts += "连续 ${p.streak} 天"
    val active = partnerActiveText(p)
    if (active.isNotBlank()) parts += active
    if (pointsEnabled) {
        parts += if (p.pointsHidden) "积分未共享" else "积分 ${fmtPoints(p.points ?: 0.0)}"
    }
    return parts.joinToString(" · ")
}

/** 完成率；没开放记 -1，专门用来排到最后（0% 是「真没做」，不是「看不了」）。 */
fun rateOf(p: Partner): Int = when {
    p.tasksHidden -> -1
    p.totalCount <= 0 -> 0
    else -> Math.round(p.doneCount * 100f / p.totalCount)
}

/**
 * 伙伴列表排序：完成率**从低到高**，最落后的排最前面，想催谁一眼就看到。
 * 没开放的没有可比性，一律垫底——所以先按「有没有隐藏」分组，再比完成率，
 * 不能拿 -1 直接比（那样隐藏的会跑到最前面）。
 */
fun sortedPartners(partners: List<Partner>): List<Partner> =
    partners.sortedWith(compareBy({ it.tasksHidden }, { rateOf(it) }, { it.streak }, { it.nickname }))

// ------------------------------------------------------------------ 今日排行

data class RankRow(
    val id: String,
    val name: String,
    val color: String,
    /** 0–100；没开放记 -1。 */
    val percent: Int,
    val streak: Int,
    val points: Double,
    val hidden: Boolean = false,
    /** 只看得到任务、看不到积分（对方把积分功能关了）。 */
    val pointsHidden: Boolean = false,
    val me: Boolean = false,
    /** 头像照片编号；空 = 没传照片。 */
    val avatarImage: String = "",
)

/**
 * 「今天的排行」：完成率高的在前，一样就比连续天数（5.4）。
 * 自己那一行也参与排序，所以「第 N / 总人数」直接从这张表里数。
 */
fun todayRanking(
    meName: String,
    meColor: String,
    mePercent: Int,
    meStreak: Int,
    mePoints: Double,
    partners: List<Partner>,
    meAvatarImage: String = "",
): List<RankRow> {
    val rows = ArrayList<RankRow>(partners.size + 1)
    for (p in partners) {
        rows += RankRow(
            id = p.id,
            name = p.nickname,
            color = p.avatarColor,
            percent = rateOf(p),
            streak = p.streak,
            points = p.points ?: 0.0,
            hidden = p.tasksHidden,
            pointsHidden = p.pointsHidden,
            avatarImage = p.avatarImage,
        )
    }
    rows += RankRow(
        id = "me",
        name = meName,
        color = meColor,
        percent = mePercent,
        streak = meStreak,
        points = mePoints,
        me = true,
        avatarImage = meAvatarImage,
    )
    return rows.sortedWith(compareByDescending<RankRow> { it.percent }.thenByDescending { it.streak })
}

// ------------------------------------------------------------------ 同步合并

/** 本机最多留多少条聊天 / 通知。服务器也有上限，这里只是别让 JSON 无限长。 */
const val KEEP_CHATS = 300
const val KEEP_MESSAGES = 200

/**
 * 把一次同步的结果并进本机。
 *
 * 规则：
 * - **伙伴名单、申请、我发出的申请，整份以服务器为准**——对方关许可、拒绝申请这些事，
 *   只能由服务器说了算，本机不能自己猜；
 * - **通知和聊天按 id 取并集，同 id 以本机为准**：本机那份带着「已读」标记，
 *   服务器每次都把收到的标成未读，直接覆盖会让红点复活；
 * - 解除伙伴后，服务器不再带这个人，本机的聊天也跟着收起来（不删任务和打卡）；
 * - serverSince 只用新值，否则下一轮会把老消息再取一遍。
 */
fun mergeSync(data: AppData, payload: SyncPayload): AppData {
    val partnerIds = payload.partners.mapTo(HashSet()) { it.id }
    val chats = unionById(data.chats, payload.chats) { it.id }
        .filter { it.id.isNotBlank() && it.partnerId in partnerIds }
        .sortedBy { timeOf(it.at) }
        .takeLast(KEEP_CHATS)
    val messages = unionById(data.messages, payload.messages) { it.id }
        .filter { it.id.isNotBlank() }
        .sortedByDescending { timeOf(it.at) }
        .take(KEEP_MESSAGES)
    return data.copy(
        token = payload.token.ifBlank { data.token },
        serverSince = payload.serverTime.ifBlank { data.serverSince },
        partners = payload.partners,
        messages = messages,
        chats = chats,
        requests = payload.requests,
        outgoing = payload.outgoing,
        // 服务器那份的份量：连时间一起换成本次回包的。
        // 老服务器回包没有这一项（null）→ 置空，「数据」明细会说明看不到条数，不沿用旧快照冒充。
        serverCopy = payload.serverCopy?.copy(at = payload.serverTime),
    )
}

/**
 * 把一次 `/api/poll` 的结果并进本机。
 *
 * **⚠️ 这条路径绝不能调用 [mergeSync]。** mergeSync 里有一句 `partners = payload.partners`
 * 是**整份替换**，而 poll 的回包里根本没有伙伴视图（没有 partners 字段）。
 * 如果为了省事把 PollReply 硬塞进 SyncPayload（partners 缺省是空列表）再调 mergeSync，
 * 结果就是：每 5 秒把用户的伙伴名单整份清空一次，连带 `chats` 那一步的
 * 「只留现在还是伙伴的聊天」把历史聊天也一起滤掉——伙伴和聊天在 5 秒内凭空消失。
 * 这是本次改造最大的坑，所以类型也分开（[PollReply] 不是 [SyncPayload]）。
 *
 * 规则：
 * - [chats] / [messages]：按 id 取并集，**同 id 以本机为准**（本机那份带着「已读」标记，
 *   服务器每次都把收到的标成未读，直接覆盖会让红点复活），再按 [KEEP_CHATS] /
 *   [KEEP_MESSAGES] 截断——和 [mergeSync] 的规则一模一样；
 * - [requests] / [outgoing]：**整份以服务器为准**（对方同意 / 拒绝只能由服务器说了算）；
 * - `partners` / `serverSince` / `tasks` / `checkIns` / `misses` / 各种设置：**一个字都不动**；
 * - `token`：只在回包带了非空值时更新；
 * - `pollSince`：只在 `reply.serverTime` 非空时更新。空 = 服务器没说，绝不能拿空串盖掉旧值，
 *   否则下一轮会把所有旧聊天重新拉一遍。
 *
 * 注意这里**不做** `partnerId in partnerIds` 那步过滤：poll 不带伙伴名单，拿不到 partnerIds；
 * 而且服务器那边（`collectFanout`）已经按「现在还是伙伴」过滤过了。
 */
fun mergePoll(data: AppData, reply: PollReply): AppData {
    val chats = unionById(data.chats, reply.chats) { it.id }
        .filter { it.id.isNotBlank() }
        .sortedBy { timeOf(it.at) }
        .takeLast(KEEP_CHATS)
    val messages = unionById(data.messages, reply.messages) { it.id }
        .filter { it.id.isNotBlank() }
        .sortedByDescending { timeOf(it.at) }
        .take(KEEP_MESSAGES)
    return data.copy(
        token = reply.token.ifBlank { data.token },
        pollSince = reply.serverTime.ifBlank { data.pollSince },
        messages = messages,
        chats = chats,
        requests = reply.requests,
        outgoing = reply.outgoing,
    )
}

/** 时间字符串统一换成毫秒再比：服务器给的是 UTC，本机给的是带偏移的，直接比字符串会错。 */
fun timeOf(iso: String): Long = parseIso(iso)?.time ?: 0L

// ------------------------------------------------------------------ 鼓励 / 夸奖

/**
 * 30 句鼓励（前 8 句取自网页版原文，后 22 句为扩充句）。
 * 全是正向表达，不催不骂。
 */
val URGE_LINES = listOf(
    "今天也一起把该做的做完，我在这边看着进度",
    "做完一件就算赢，剩下的慢慢来",
    "我这边已经开始了，你也动起来",
    "现在开始还来得及，挑最重要的那件先做",
    "你之前连着坚持了那么多天，今天别断在这儿",
    "要不要一起收个尾，做完了都早点休息",
    "今天有点累就先做一件，也算数",
    "等你的好消息，做完记得打勾",
    "我也在慢慢做，咱们隔空搭个伴",
    "先从最简单的那件开始，开了头就顺了",
    "今天不用做到满分，做到就算赢",
    "想起你上次坚持下来的样子，今天也可以",
    "忙完这阵记得回来打个勾，我等你",
    "挑一件最想做的先搞定，剩下的自然跟上",
    "别急，按自己的节奏来，我陪你",
    "我先把手里这件做完，你也一起？",
    "做完了记得来告诉我，我给你鼓掌",
    "今天也给自己一个交代，做完轻松一晚",
    "哪怕只完成一半，也比停在原地强",
    "你负责做，我负责给你记一功",
    "把手机放下十分钟，先把最要紧的做了",
    "状态不好也没关系，动一下就算启动",
    "今晚睡前把该做的收个尾，明天更轻快",
    "你的进度我一直看着呢，加油",
    "咱们都别掉队，今天一起打个卡",
    "先完成，再完美，今天先把第一件做了",
    "想偷懒的时候，想想做完之后的轻松",
    "今天也稳稳地走一步，积少成多",
    "做完这一件，就奖励自己歇一会儿",
    "一起把今天过踏实，晚点来对个进度",
)

/** 30 句夸奖（前 6 句取自网页版，后 24 句为扩充句），对方今天一项没漏时用。 */
val PRAISE_LINES = listOf(
    "今天全做完了，厉害",
    "看到你打满了，稳",
    "这份自律我学到了",
    "今天你第一，明天我追上来",
    "全清，牛",
    "又是满勤的一天，佩服",
    "今天一个没落下，太稳了",
    "全部打勾，看着就舒服",
    "你今天的状态真好",
    "这样的执行力，我服",
    "今日满分，明天继续",
    "全部搞定，可以安心歇着了",
    "你今天的坚持很有分量",
    "一天不落，真了不起",
    "看到你全完成，我也来劲了",
    "今天这份认真，值得表扬",
    "全部收工，干得漂亮",
    "稳稳当当的一天，赞",
    "你这股劲头，我追不上啦",
    "今天也把计划走完了，厉害",
    "全做完的样子真帅",
    "这份坚持，时间会记得",
    "今天的你，值得一个赞",
    "一项没剩，清爽收工",
    "你今天的努力我都看在眼里",
    "全勤打卡，继续保持",
    "今天又是可靠的一天",
    "完美收官，明天见",
    "你的自律真让人佩服",
    "一切都打勾了，今晚好梦",
)

/**
 * 随机挑一句。[seed] 由调用方给（真机用当前毫秒），单测里传固定值就能断言。
 * 对方全做完了夸，否则鼓励——和按钮文字同一套判断。
 */
fun pickLine(allDone: Boolean, seed: Int): String {
    val lines = if (allDone) PRAISE_LINES else URGE_LINES
    val i = ((seed % lines.size) + lines.size) % lines.size
    return lines[i]
}

/** 鼓励的冷却：30 秒，服务端也用这个数拦一次。 */
const val URGE_COOLDOWN_MS = 30_000L

/**
 * 我发给这个人最近的一句（鼓励 / 夸奖）。
 * 注意：同步合并后 messages 是**新的在前**，所以不能 lastOrNull 取末尾，要按时刻取最大。
 */
fun lastOutgoingWith(data: AppData, partnerId: String): AppMessage? =
    data.messages
        .filter { it.outgoing && it.fromId == partnerId && it.kind != "result" }
        .maxByOrNull { timeOf(it.at) }

/** 我上一次给这个人发鼓励 / 夸奖的时刻（毫秒）；没发过是 0。 */
fun lastUrgeAt(data: AppData, partnerId: String): Long =
    lastOutgoingWith(data, partnerId)?.let { timeOf(it.at) } ?: 0L

/** 距离下一次能发还要等多少毫秒；0 表示现在就能发。 */
fun urgeCooldownLeft(data: AppData, partnerId: String, now: Long): Long {
    val last = lastUrgeAt(data, partnerId)
    if (last <= 0L) return 0L
    return (last + URGE_COOLDOWN_MS - now).coerceAtLeast(0L)
}

/** 伙伴今天是不是一项没漏——决定按钮写「发句鼓励」还是「夸他一句」。 */
fun partnerAllDone(p: Partner): Boolean =
    !p.tasksHidden && p.tasks.isNotEmpty() && p.doneCount >= p.totalCount

// ------------------------------------------------------------------ 小字

/** 聊天室 / 通知里的时间：今天的只写时分，更早的带上月日。 */
fun chatTimeText(iso: String, today: String = todayStr()): String {
    val d = parseIso(iso) ?: return ""
    val date = localDateOf(iso)
    val hm = hmOf(iso)
    return if (date == today) hm else "${shortDate(date)} $hm"
}

/**
 * 伙伴动作（申请 / 同意 / 解除 / 鼓励）的结果。
 * [message] 是直接能显示给人看的一句话；[ok] = false 时它就是失败原因。
 */
data class ActResult(
    val ok: Boolean = true,
    val message: String = "",
    /** 申请时对方刚好也申请过我 → 服务器直接互认，不用再等同意。 */
    val accepted: Boolean = false,
)
