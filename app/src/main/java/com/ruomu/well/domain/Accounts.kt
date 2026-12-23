package com.ruomu.well.domain

import com.ruomu.well.data.AppData
import com.ruomu.well.data.Json

/**
 * 这台手机上用过的一个账号。
 *
 * 只存「列表上要显示的东西」，完整数据另存一份（`acct_<id>`）。
 * 分开的理由：启动页要列出账号让你点，不能为了画一行字把几十条任务全解析一遍。
 */
data class AccountSlot(
    val id: String,
    val code: String = "",
    val nickname: String = "我",
    val avatarColor: String = "",
    val avatarEmoji: String = "",
    /** 头像照片编号；空 = 没传照片。列表上要显示，所以镜像在索引里。 */
    val avatarImage: String = "",
    /** 最近一次使用（毫秒时间戳）。切账号时刷新，用来排序。 */
    val lastUsedAt: Long = 0L,
    /**
     * 这个账号被别的手机顶下线了，本机这张通行证已经作废。
     *
     * 标了它的账号**不能一点就进**：进去也同步不上，只会又弹一次「在另一台手机上登录了」。
     * 登录页上把它显示成「要重新登录」，点了走密码登录换一张新通行证。
     */
    val needLogin: Boolean = false,
)

/**
 * 账号列表排序：最近用过的在最上面。
 * 时间相同（比如刚迁移完老数据）就按昵称排——顺序必须稳定，
 * 否则列表每次刷新都跳一下，点起来会点错。
 */
fun accountsSorted(list: List<AccountSlot>): List<AccountSlot> =
    list.sortedWith(
        compareByDescending<AccountSlot> { it.lastUsedAt }
            .thenBy { it.nickname }
            .thenBy { it.id },
    )

/** 有就替换（昵称/头像可能改了），没有就追加。 */
fun upsertAccount(list: List<AccountSlot>, slot: AccountSlot): List<AccountSlot> {
    val idx = list.indexOfFirst { it.id == slot.id }
    if (idx < 0) return list + slot
    return list.toMutableList().also { it[idx] = slot }
}

/**
 * 把这个账号标成「要重新登录」（被别的手机顶下线了）。
 *
 * 抽成纯函数是为了能测：原来这步只在 Store.markNeedLogin 里做，
 * 而它要 SharedPreferences，JVM 单测里根本跑不起来，于是这段逻辑一直零覆盖。
 * 列表里没这个 id 就原样返回。
 */
fun markNeedLoginIn(list: List<AccountSlot>, id: String): List<AccountSlot> {
    if (id.isBlank()) return list
    val idx = list.indexOfFirst { it.id == id }
    if (idx < 0) return list
    return list.toMutableList().also { it[idx] = it[idx].copy(needLogin = true) }
}

/** 从这台手机移除一个账号（只删本地那份，服务器上不动）。 */
fun dropAccount(list: List<AccountSlot>, id: String): List<AccountSlot> =
    list.filterNot { it.id == id }

/**
 * 账号索引写成 JSON 文本。纯函数：单测可以逐字断言，
 * 不碰 org.json（它在 JVM 单测里是空壳）。
 */
fun accountsToJson(list: List<AccountSlot>): String = Json.arr(
    list.map { s ->
        Json.obj(
            "id" to Json.str(s.id),
            "code" to Json.str(s.code),
            "nickname" to Json.str(s.nickname),
            "avatarColor" to Json.str(s.avatarColor),
            "avatarEmoji" to Json.str(s.avatarEmoji),
            "avatarImage" to Json.str(s.avatarImage),
            "lastUsedAt" to Json.num(s.lastUsedAt.toDouble()),
            "needLogin" to Json.bool(s.needLogin),
        )
    },
)

/**
 * 从 AppData 里取「这个账号该在列表上长什么样」。
 * 昵称空着按「我」显示——和界面其它地方一致。
 */
fun slotOf(
    id: String,
    code: String,
    nickname: String,
    avatarColor: String,
    avatarEmoji: String,
    lastUsedAt: Long,
    needLogin: Boolean = false,
    avatarImage: String = "",
): AccountSlot = AccountSlot(
    id = id,
    code = code,
    nickname = nickname.ifBlank { "我" },
    avatarColor = avatarColor,
    avatarEmoji = avatarEmoji,
    avatarImage = avatarImage,
    lastUsedAt = lastUsedAt,
    needLogin = needLogin,
)

// ------------------------------------------------------------ 注销的范围

/**
 * 注销这个账号时，到底要动哪些地方。
 *
 * **不能只看「有没有通行证」**：通行证会被清空而服务器上的数据还在。
 * 至少有一条确定会走到的路径——同步时服务器回 `authFailed`（在另一台手机登录过），
 * `WellViewModel` 会把 token 清成空串保存下来。这时候只看 token 就会「跳过服务器、
 * 只删本机」，用户看到「注销成功」，服务器上那份任务、打卡、聊天、反馈原样留着。
 * 那比原来那句「连不上服务器」更糟：原来至少是明确失败。
 */
enum class DeleteScope {
    /** 纯单机账号：从没跟服务器跑完过一轮，本机这份就是全部。 */
    LocalOnly,

    /** 手里有通行证：先让服务器删，成功了再删本机。 */
    ServerThenLocal,

    /** 以前同步过、但现在没有通行证：**必须先重新登录**，否则服务器上那份删不掉。 */
    NeedLoginFirst,
}

/**
 * 判断依据：下面这几个字段**只有跟服务器完整跑完一轮同步才会变成非空**
 * （`WellViewModel.pushOnce` 的成功分支才写它们）。
 *
 * 所以它们任何一个有值，就说明这个身份在服务器上留过东西——哪怕 token 已经没了。
 * 反过来，四个全空且没有 token，才是真的「一个字节都没出去过」。
 */
fun deleteScopeOf(data: AppData): DeleteScope = when {
    data.token.isNotBlank() -> DeleteScope.ServerThenLocal
    data.sentPw.isNotBlank() ||
        data.ackedTasks.isNotBlank() ||
        data.ackedCheckIns.isNotBlank() ||
        data.ackedPoints.isNotBlank() -> DeleteScope.NeedLoginFirst
    else -> DeleteScope.LocalOnly
}
