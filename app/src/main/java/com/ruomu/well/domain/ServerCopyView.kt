package com.ruomu.well.domain

import com.ruomu.well.data.ServerCopy

/**
 * 「我的 → 数据」明细顶部「本机 / 服务器」对照块的状态文案。
 *
 * 抽成纯函数是为了单测能逐种状态钉住：这个块存在的意义就是**不再说假话**，
 * 所以「没连服务器」「还没身份」「老服务器没回条数」「连不上、只有上次的」「本机有改动还没传」
 * 必须各是一句不同的话，不能一律显示成「已同步」。
 */
enum class ServerCopyTone { OK, INFO, WARN }

/** 一行状态字 + 颜色档位（UI 按档位取 Ok / Muted / Danger）。 */
data class ServerCopyStatus(val text: String, val tone: ServerCopyTone)

/**
 * @param hasServer 填了服务器地址没有
 * @param hasIdentity 有登录身份没有（没有身份时服务器上根本没有这个人的副本）
 * @param syncState 当前同步状态（OFF / SYNCING / OK / ERROR）
 * @param snapshot 上次同步成功时服务器回的那份份量；null = 还没成功同步过，或老服务器没回
 * @param same 当前这一类「本机数字」和「服务器数字」是否一致
 * @param timeLabel [serverCopyTimeLabel] 算出的「上次同步时间」（空串 = 不知道）
 */
fun serverCopyStatus(
    hasServer: Boolean,
    hasIdentity: Boolean,
    syncState: SyncState,
    snapshot: ServerCopy?,
    same: Boolean,
    timeLabel: String,
): ServerCopyStatus {
    if (!hasServer) return ServerCopyStatus("未配置服务器", ServerCopyTone.INFO)
    if (!hasIdentity) return ServerCopyStatus("还没登录身份", ServerCopyTone.INFO)
    if (snapshot == null) {
        return when (syncState) {
            SyncState.ERROR -> ServerCopyStatus("连不上服务器", ServerCopyTone.WARN)
            SyncState.SYNCING -> ServerCopyStatus("正在同步…", ServerCopyTone.INFO)
            // 同步成功了却仍没有快照：对面是老服务器（回包没有 serverCopy）——不能拿本机数字冒充
            SyncState.OK -> ServerCopyStatus("服务器版本较老，看不到条数", ServerCopyTone.INFO)
            SyncState.OFF -> ServerCopyStatus("还没同步过", ServerCopyTone.INFO)
        }
    }
    if (syncState == SyncState.ERROR) {
        return ServerCopyStatus(
            if (timeLabel.isBlank()) "连不上服务器" else "连不上服务器 · 上次 $timeLabel",
            ServerCopyTone.WARN,
        )
    }
    if (syncState == SyncState.SYNCING) return ServerCopyStatus("正在同步…", ServerCopyTone.INFO)
    if (!same) return ServerCopyStatus("本机有改动，还没同步", ServerCopyTone.INFO)
    return ServerCopyStatus(
        if (timeLabel.isBlank()) "已同步" else "$timeLabel 已同步",
        ServerCopyTone.OK,
    )
}

/**
 * 把服务器回的 `serverTime`（ISO）变成界面上那句短时间：
 * 今天的只写 `HH:mm`，不是今天的加 `MM/dd`（昨天 10:31 的份量不能只写 10:31）。
 * 解析不出来返回空串（调用方少写半句，不显示假时间）。
 */
fun serverCopyTimeLabel(iso: String?, today: String = todayStr()): String {
    if (iso.isNullOrBlank()) return ""
    val hm = hmOf(iso)
    if (hm.isBlank()) return ""
    val date = localDateOf(iso)
    return if (date.isBlank() || date == today) hm else "${shortDate(date)} $hm"
}
