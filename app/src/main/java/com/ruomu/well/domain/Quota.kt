package com.ruomu.well.domain

import com.ruomu.well.data.AppData
import com.ruomu.well.data.FIELD_CHECK_INS
import com.ruomu.well.data.FIELD_POINTS
import com.ruomu.well.data.FIELD_TASKS
import com.ruomu.well.data.QuotaHit

/**
 * 服务器配额上限这一套「人话」和「暂停上传」的状态机（扩成多类）。
 *
 * 背景：的服务端在某一类记录超过上限时直接 `throw`，整个 `/api/sync` 失败 ——
 * 「打卡记录满了」把聊天、伙伴、通知、申请一起停掉，用户看到的是「同步失败」，
 * 完全不知道是记录太多。现在服务端跳过超限的那几类、把事实放进回包的 `quotas`，
 * 客户端拿它做两件事：
 *
 * 1. **告诉用户到底哪一类满了、上限多少**（不是笼统的「记录太多了」）；
 * 2. **暂停上传这些类**（`AppData.quotaPaused`），等条数各自降下来再补传——
 *    否则 5 万条打卡会每 5 秒重传一次，请求体几 MB，同步被它自己拖垮。
 *
 * **为什么要能装好几类**：任务和打卡可能同时超限。只记一类的话，客户端按第 1 条暂停打卡、
 * 下一轮任务照常上行 → 服务器又报任务 → 客户端改停任务、打卡又上行……两类交替，
 * 每 5 秒重传几 MB，提示还在两类之间横跳（QA 实测出来的）。
 *
 * 纯函数：不碰 Android、不碰 org.json，单测里直接跑（`QuotaTest`）。
 */

/** 服务器那套字段名 → 界面上给人看的名字。认不出的字段返回空串（将来加新类时不瞎猜）。 */
fun quotaFieldName(field: String): String = when (field) {
    FIELD_TASKS -> "任务"
    FIELD_CHECK_INS -> "打卡记录"
    FIELD_POINTS -> "扣分记录"
    else -> ""
}

/**
 * 给用户看的那句话（单类）。
 *
 * [limit] 是服务器报的上限、[current] 是这次请求里报上去的条数。
 * 认不出的字段返回空串 —— 界面上按「没这条提示」处理，而不是显示半句话。
 */
fun quotaMessage(field: String, limit: Int, current: Int): String {
    val name = quotaFieldName(field)
    if (name.isEmpty()) return ""
    // 删什么东西能真正减下来：打卡是任务的子记录，删任务会连带清掉它的打卡，
    // 所以「打卡满了」的出路同样是删任务（这也是用户在界面上唯一能做的）
    val hint = if (field == FIELD_TASKS) "先删掉一些任务再同步" else "先删掉一些任务（连带清掉旧记录）再同步"
    // `${name}` 必须带花括号：后面紧跟中文时，Kotlin 会把「name已达上限」整个当标识符
    return "${name}已达上限（$limit 条），$hint。\n" +
        "这一类暂时不再上传（这次报了 $current 条），条数降下来之后会自动补传一次。"
}

/**
 * 给用户看的那几句话（多类同时超限时逐条说清，不合并成一句含糊的「记录太多了」）。
 * 空列表 = 空串，界面按「没有这条提示」处理。
 */
fun quotaMessage(hits: List<QuotaHit>): String = hits
    .mapNotNull { quotaMessage(it.field, it.limit, it.current).takeIf { m -> m.isNotBlank() } }
    .joinToString("\n\n")

/**
 * 一次同步之后的配额暂停状态。
 *
 * [paused] 是**下一轮开始不上行**的那些类（各自带服务器报的上限和当时条数）。
 * [pendingUpload] 是「服务器那边还没收下」的那些类：**这一轮被抑制的**和**下一轮仍要抑制的**都算。
 * 它决定客户端要不要把 `ackedX`（「服务器已收下」的指纹）清成空串 ——
 * 清成空串，解除暂停后指纹自然对不上，就会整套重传一次；不清就成了「记录永远传不上去」。
 */
data class QuotaPause(
    val paused: List<QuotaHit>,
    val pendingUpload: Set<String>,
)

/**
 * 上一次的暂停状态 + 这一轮回包里的 `quotas` + 本机条数 → 这一次的暂停状态。
 *
 * 规则（每条在 `QuotaTest` 里都能逐条看到）：
 * 1. 这轮服务器报了哪几类超限 → 它们进入暂停，条数和上限都用服务器这次报的；
 * 2. 上轮暂停、这轮被抑制、服务器没报（抑制了当然不会报）→ 各自看还该不该继续停：
 *    **本机条数比上次报的少、并且已经降到该类上限以内**才解除，否则继续停；
 * 3. 其余（本来就没暂停）不进暂停。
 *
 * 为什么第 2 条要两个条件：只看「变少了」的话，用户每删一条都会触发一次几 MB 的重传，
 * 而那一次必然还是超限、必然再失败——纯白传。
 */
fun nextQuotaPause(
    before: List<QuotaHit>,
    hits: List<QuotaHit>,
    countOf: (String) -> Int,
): QuotaPause {
    val reported = hits.associateBy { it.field }
    val paused = ArrayList<QuotaHit>(reported.size + before.size)
    // 这一轮服务器报的以它为准：条数和上限都是最新的
    reported.values.forEach { paused += it }
    for (old in before) {
        if (old.field in reported) continue
        val local = countOf(old.field)
        // 解除条件是「local < current 且 local <= limit」，这里取它的反面
        val stillOver = local >= old.current || local > old.limit
        if (stillOver) paused += old
    }
    // 「服务器还没收下」= 这一轮被抑制的（before）+ 下一轮仍抑制的（paused）。
    // 两边都要算：解除暂停那一轮 paused 里已经没有它了，但这一轮它确实没传上去。
    val pending = LinkedHashSet<String>()
    before.forEach { pending += it.field }
    paused.forEach { pending += it.field }
    return QuotaPause(paused = paused, pendingUpload = pending)
}

/**
 * 本机某一类记录有多少条。[field] 用服务器那套字段名，认不出返回 0。
 *
 * 用来判断「用户是不是真的删掉了一些」：只有比上次报给服务器的条数少，
 * 才可能通过上限，才值得再传一次。
 */
internal fun countOfField(data: AppData, field: String): Int = when (field) {
    FIELD_TASKS -> data.tasks.size
    FIELD_CHECK_INS -> data.checkIns.size
    FIELD_POINTS -> data.misses.size
    else -> 0
}
