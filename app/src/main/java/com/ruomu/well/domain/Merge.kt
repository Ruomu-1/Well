package com.ruomu.well.domain

import com.ruomu.well.data.AppData
import com.ruomu.well.data.CYCLE_HISTORY_MAX
import com.ruomu.well.data.CycleConfig
import com.ruomu.well.data.Profile
import com.ruomu.well.data.RemoteData

/**
 * 「用身份码恢复」时两份数据的合并规则。**纯函数，全部走单测**。
 *
 * 规则：
 * - 任务、打卡、扣分三类都按 id 取并集，**同 id 以手机本地这份为准**；
 * - 服务器有、本地没有的补进来，所以换新手机能拿回全部记录；
 * - 本地有、服务器没有的留着，不会被「恢复」删掉；
 * - 减分起点（pointsSince）取更早的那天，否则恢复后旧账会被漏掉；
 * - 身份信息：本地还没身份就整份接收；本地已有别的身份，则以服务器这个为准
 *   （毕竟用户刚输入的是这个身份码），但昵称还用本地改过的那个。
 */
fun mergeRemote(local: AppData, remote: RemoteData, fallbackName: String = "我"): AppData {
    val tasks = unionById(local.tasks, remote.tasks) { it.id }
    // 已删除打卡记录的墓碑：本地和服务器都认的删除优先，
    // 并集之后把墓碑编号滤掉——否则服务器旧副本 / 本机旧副本会把用户手动删掉的记录并回来。
    val deletedCheckIns = (local.deletedCheckIns + remote.deletedCheckIns).distinct()
        .takeLast(com.ruomu.well.data.MAX_CHECKIN_TOMBSTONES)
    val tombstoned = deletedCheckIns.toHashSet()
    val checkIns = unionById(local.checkIns, remote.checkIns) { it.id }.filterNot { it.id in tombstoned }
    val misses = unionById(local.misses, remote.misses) { it.id }

    val lp = local.profile ?: Profile()
    val sameIdentity = lp.id.isNotBlank() && lp.id == remote.id
    val identity = lp.copy(
        id = remote.id.ifBlank { lp.id },
        code = remote.code.ifBlank { lp.code },
        phone = remote.phone.ifBlank { lp.phone },
        avatarColor = remote.avatarColor.ifBlank { lp.avatarColor },
        // 头像表情跟着身份走：换手机恢复时带回来，本机选过就以服务器为准（同一身份）
        avatarEmoji = remote.avatarEmoji.ifBlank { lp.avatarEmoji },
        // 头像照片编号同理：换手机恢复时带回编号，图片文件按需从服务器下载
        avatarImage = remote.avatarImage.ifBlank { lp.avatarImage },
        nickname = if (sameIdentity) lp.nickname else remote.nickname.ifBlank { lp.nickname.ifBlank { fallbackName } },
        settleTime = remote.settleTime.ifBlank { lp.settleTime },
        // 结算时间：服务器有明确设置才采纳，否则保持本机
        useCustomSettle = if (remote.useCustomSettle) true else lp.useCustomSettle,
        // 密码散列由调用方用刚刚输入的明文重算后写入，这里先保留本地的
        password = lp.password,
    )

    // 自定义打卡周期（多套循环模式）：按「模式编号 + 生效日」合并快照（同一份留本机的），
    // 最近写的一份当当前设置，其余放历史；换手机恢复时本机没有的就从服务器带回来。
    val allCycles = (local.cycleHistory + local.cycle + remote.cycleHistory + remote.cycle)
        .filter { it.ready }
        .distinctBy { it.modeId to it.from }
        .sortedBy { it.from }
    val cycle = allCycles.lastOrNull() ?: CycleConfig()
    val cycleHistory = allCycles.dropLast(1).takeLast(CYCLE_HISTORY_MAX)

    return local.copy(
        profile = identity,
        tasks = tasks,
        checkIns = checkIns,
        misses = misses,
        pointsSince = earlierDate(local.pointsSince, remote.pointsSince, local.pointsSince),
        deletedCheckIns = deletedCheckIns,
        cycle = cycle,
        cycleHistory = cycleHistory,
    )
}

/** 两段日期（yyyy-MM-dd）取更早的；空值当作「没有」，不参与比较。 */
fun earlierDate(a: String, b: String, fallback: String): String = when {
    a.isBlank() -> b.ifBlank { fallback }
    b.isBlank() -> a
    else -> if (a <= b) a else b
}

/**
 * 按 id 取并集，**先出现的赢**。调用时把本地放前面，就实现了「同 id 本地为准」。
 * 没有 id 的记录（老数据、坏数据）不能互相覆盖，按出现顺序全部保留。
 */
fun <T> unionById(local: List<T>, remote: List<T>, idOf: (T) -> String): List<T> {
    val seen = HashSet<String>(local.size + remote.size)
    val out = ArrayList<T>(local.size + remote.size)
    for (item in local) {
        val id = idOf(item)
        if (id.isNotBlank() && !seen.add(id)) continue
        out += item
    }
    for (item in remote) {
        val id = idOf(item)
        if (id.isNotBlank() && !seen.add(id)) continue
        out += item
    }
    return out
}
