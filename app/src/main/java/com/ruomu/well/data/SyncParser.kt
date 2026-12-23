package com.ruomu.well.data

import org.json.JSONObject

/**
 * 把 `/api/sync` 的回复翻成 [SyncPayload]。
 *
 * 只做「字段搬家」，不做任何判断：缺字段一律给默认值（服务器版本比 App 老时不至于崩），
 * 真正的规则（哪些算未读、谁排在前面、怎么合并）全在 `domain/Partners.kt` 的纯函数里。
 *
 * 用的是 org.json——它在 JVM 单测里是空壳，所以这个文件不写单测，
 * 靠真机验证。字段名以服务器 `server.mjs` 的 `partnerView` / `sync` 为准。
 */
object SyncParser {

    fun parse(o: JSONObject): SyncPayload = SyncPayload(
        token = o.optString("token", ""),
        serverTime = o.optString("serverTime", ""),
        partners = o.optJSONArray("partners").mapObjects { WellStore.partnerFromJson(it) },
        messages = o.optJSONArray("messages").mapObjects { WellStore.messageFromJson(it) },
        chats = o.optJSONArray("chats").mapObjects { WellStore.chatFromJson(it) },
        requests = o.optJSONArray("requests").mapObjects { WellStore.requestFromJson(it) },
        outgoing = o.optJSONArray("outgoing").mapObjects { WellStore.outgoingFromJson(it) },
        hasPw = o.optBoolean("hasPw", true),
        // 缺字段 = 服务器没说（老版本），三态里的 null，不能当 false
        hasPhone = if (o.has("hasPhone")) o.optBoolean("hasPhone") else null,
        phoneHash = o.optString("phoneHash", ""),
        // 缺字段 = 老服务器（0）：客户端据此判断「不敢省略身份码」
        apiVersion = o.optInt("apiVersion", 0),
        // 只在有记录超上限时才带。
        // 优先读 `quotas`（全量，能表达两类同时超限）；没有就退回单条 `quota`
        // （只认单个字段的回包 / 更早的服务端）。
        quotas = o.optJSONArray("quotas").mapObjects { q ->
            quotaHitOf(q.optString("field", ""), q.optInt("limit", 0), q.optInt("current", 0))
        }.filterNotNull().ifEmpty {
            listOfNotNull(
                o.optJSONObject("quota")?.let { q ->
                    quotaHitOf(q.optString("field", ""), q.optInt("limit", 0), q.optInt("current", 0))
                },
            )
        },
        // 服务器那份的份量：老服务器没有这个对象 → null（「看不到」，不是「全是 0」）
        serverCopy = o.optJSONObject("serverCopy")?.let { c ->
            ServerCopy(
                tasks = c.optInt("tasks", 0),
                checkIns = c.optInt("checkIns", 0),
                pointsToday = c.optDouble("pointsToday", 0.0),
                pointsTotal = c.optDouble("pointsTotal", 0.0),
                partners = c.optInt("partners", 0),
            )
        },
    )

    /**
     * 把 `/api/poll` 的回复翻成 [PollReply]。
     *
     * 只搬 token / serverTime 和那四份列表。**没有 partners**，而且这里也不给它补一个空列表：
     * 空列表的意思是「这个人一个伙伴都没有」，真拿去合并就会把本机的伙伴和聊天清空
     * （`domain/Partners.kt` 的 `mergePoll` 有完整说明）。
     * 字段名以服务器 `collectFanout` 的产出为准。
     */
    fun parsePoll(o: JSONObject): PollReply = PollReply(
        ok = true,
        token = o.optString("token", ""),
        serverTime = o.optString("serverTime", ""),
        chats = o.optJSONArray("chats").mapObjects { WellStore.chatFromJson(it) },
        messages = o.optJSONArray("messages").mapObjects { WellStore.messageFromJson(it) },
        requests = o.optJSONArray("requests").mapObjects { WellStore.requestFromJson(it) },
        outgoing = o.optJSONArray("outgoing").mapObjects { WellStore.outgoingFromJson(it) },
    )
}
