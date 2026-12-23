package com.ruomu.well.ui.sheet
import com.ruomu.well.ui.theme.wellCard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruomu.well.data.Partner
import com.ruomu.well.data.Task
import com.ruomu.well.domain.CurrentTaskItem
import com.ruomu.well.domain.POINTS_LIST_LIMIT
import com.ruomu.well.domain.PointEntry
import com.ruomu.well.domain.ServerCopyTone
import com.ruomu.well.domain.TaskLine
import com.ruomu.well.domain.WellViewModel
import com.ruomu.well.domain.fmtPoints
import com.ruomu.well.domain.hmOf
import com.ruomu.well.domain.serverCopyStatus
import com.ruomu.well.domain.serverCopyTimeLabel
import com.ruomu.well.domain.shortDate
import com.ruomu.well.domain.signedPoints
import com.ruomu.well.ui.common.Avatar
import com.ruomu.well.ui.common.PointsList
import com.ruomu.well.ui.common.TaskLineRow
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.WellSwitch
import com.ruomu.well.ui.theme.BrandSoft
import com.ruomu.well.ui.theme.Card
import com.ruomu.well.ui.theme.Danger
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.Line
import com.ruomu.well.ui.theme.Muted
import com.ruomu.well.ui.theme.TextMain
import com.ruomu.well.ui.theme.hexToColor
import com.ruomu.well.ui.theme.Ok

/**
 * 「我的 → 数据」三行点开的面板：本地任务 / 打卡记录 / 积分。
 *
 * 三块都只看不改——改名、加任务、改设置还是回各自的页面。
 * 全部套 [AppSheet] 外壳，和日历点某一天是同一个观感。
 */

// ---------------------------------------------------------------- 本地任务

@Composable
fun LocalTasksSheet(
    vm: WellViewModel,
    lines: List<TaskLine>,
    onDismiss: () -> Unit,
    onHint: (String) -> Unit = {},
) {
    var pendingDelete by remember { mutableStateOf<TaskLine?>(null) }
    val active = lines.count { !it.task.archived }
    val ended = lines.size - active
    DataSheetFrame(
        title = "本地任务",
        // 删除 / 改名留下的旧任务不再消失，在「本地任务」里和进行中的一起列出（带图片汇总）；
        // 副标题口径从「已归档」改成「已结束」，和行尾标签一致
        subtitle = "$active 个进行中" + if (ended > 0) " · $ended 个已结束" else "",
        onDismiss = onDismiss,
    ) {
        val copy = vm.data.serverCopy
        ServerCopyStrip(
            vm = vm,
            localText = "任务 ${lines.size} 个",
            serverText = copy?.let { "任务 ${it.tasks} 个" },
            same = copy != null && copy.tasks == lines.size,
        )
        if (lines.isEmpty()) {
            EmptyHint("这台手机上还没有任务")
        } else {
            val shape = RoundedCornerShape(14.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(wellCard()),
            ) {
                lines.forEachIndexed { index, line ->
                    if (index > 0) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .height(1.dp)
                                .background(Line),
                        )
                    }
                    TaskLineRow(
                        line = line,
                        showRate = false,
                        onDeleteAll = { pendingDelete = line },
                    )
                }
            }
        }
    }
    val del = pendingDelete
    if (del != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除「${del.task.title}」的全部记录？") },
            text = {
                Text(
                    "会删掉这个任务本身、它的全部打卡记录和积分、漏做扣分与所有天的图片；" +
                        "删除后不能恢复，同步过的服务器上也会一起删掉。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    vm.deleteTaskCompletely(del.task.id)
                    onHint("已删除")
                }) { Text("全部删除", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消", color = Muted) }
            },
        )
    }
}

// ---------------------------------------------------------------- 当前任务

/** 「我的 → 数据 → 当前任务」（2026-12-22）：列出所有还在执行 / 计划中的任务，精简两行；点一条打开任务编辑面板。 */
@Composable
fun CurrentTasksSheet(
    vm: WellViewModel,
    items: List<CurrentTaskItem>,
    onDismiss: () -> Unit,
    onEdit: (Task) -> Unit,
) {
    DataSheetFrame(
        title = "当前任务",
        subtitle = if (items.isNotEmpty()) "${items.size} 条" else "",
        onDismiss = onDismiss,
    ) {
        if (items.isEmpty()) {
            EmptyHint("现在没有进行中或计划中的任务")
            return@DataSheetFrame
        }
        val shape = RoundedCornerShape(14.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(wellCard()),
        ) {
            items.forEachIndexed { index, item ->
                if (index > 0) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .height(1.dp)
                            .background(Line),
                    )
                }
                CurrentTaskRow(item = item, onClick = { onEdit(item.task) })
            }
        }
    }
}

@Composable
private fun CurrentTaskRow(item: CurrentTaskItem, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(26.dp)
                .clip(CircleShape)
                .background(hexToColor(item.task.color)),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = item.task.title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = TextMain,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = item.subtitle,
                fontSize = 11.sp,
                color = if (item.overdue) Danger else Faint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Text("›", fontSize = 16.sp, color = Muted)
    }
}

// ---------------------------------------------------------------- 打卡记录

@Composable
fun CheckLogSheet(
    vm: WellViewModel,
    entries: List<PointEntry>,
    total: Int,
    onDismiss: () -> Unit,
    /** 删掉某条历史打卡记录（只传 CheckIn.id）；不传 = 不显示删除按钮。 */
    onDelete: ((checkInId: String) -> Unit)? = null,
) {
    var pendingDelete by remember { mutableStateOf<PointEntry?>(null) }
    DataSheetFrame(
        title = "打卡记录",
        subtitle = if (total > 0) "共 $total 条" else "",
        onDismiss = onDismiss,
    ) {
        val copy = vm.data.serverCopy
        ServerCopyStrip(
            vm = vm,
            localText = "打卡 $total 条",
            serverText = copy?.let { "打卡 ${it.checkIns} 条" },
            same = copy != null && copy.checkIns == total,
        )
        if (entries.isEmpty()) {
            EmptyHint("还没有打过卡")
            return@DataSheetFrame
        }
        val shape = RoundedCornerShape(14.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .clip(shape)
                .background(wellCard()),
        ) {
            entries.forEachIndexed { index, entry ->
                if (index > 0) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp)
                            .height(1.dp)
                            .background(Line),
                    )
                }
                CheckRow(
                    entry = entry,
                    onDelete = if (onDelete != null && entry.checkInId.isNotBlank()) {
                        { pendingDelete = entry }
                    } else {
                        null
                    },
                )
            }
            if (total > POINTS_LIST_LIMIT) {
                Text(
                    "只显示最近 $POINTS_LIST_LIMIT 条",
                    fontSize = 11.sp,
                    color = Faint,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
    }
    val del = pendingDelete
    if (del != null && onDelete != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删掉这条打卡记录？") },
            text = {
                Text(
                    "会删掉「${del.title}」在 ${del.date} 的这条打卡记录和它带来的积分；" +
                        "任务本身、图片和已经生成的漏做扣分都不会动。删除后不能恢复，同步过的服务器上也会一起删掉。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    onDelete(del.checkInId)
                }) { Text("删除", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消", color = Muted) }
            },
        )
    }
}

@Composable
private fun CheckRow(entry: PointEntry, onDelete: (() -> Unit)? = null) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.width(64.dp)) {
            Text(shortDate(entry.date), fontSize = 12.sp, color = Muted)
            val at = hmOf(entry.at)
            if (at.isNotBlank()) {
                Text(at, fontSize = 10.sp, color = Faint)
            }
        }
        Column(Modifier.weight(1f)) {
            Text(
                text = entry.title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = TextMain,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(entry.kind.label(entry.points), fontSize = 11.sp, color = Faint, maxLines = 1)
        }
        Spacer(Modifier.width(10.dp))
        Text(
            text = entry.signed,
            fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold,
            color = if (entry.points > 0) Ok else Danger,
        )
        if (onDelete != null) {
            Spacer(Modifier.width(6.dp))
            Text(
                text = "删记录",
                fontSize = 11.sp,
                color = Danger,
                modifier = Modifier
                    .clip(RoundedCornerShape(6.dp))
                    .clickable(onClick = onDelete)
                    .padding(horizontal = 4.dp, vertical = 4.dp),
            )
        }
    }
}

// ---------------------------------------------------------------- 积分

@Composable
fun PointsSheet(vm: WellViewModel, onDismiss: () -> Unit) {
    val d = vm.data
    // 开关只反映**真实状态**：没开就是灰的、标题写「已关闭」。
    // 拨开的一瞬间进「规则页」，选完点「开始计算」才真的开。
    // 早前版本为了让手指不「弹回去」，让开关在没生效时也显示成开 —— 结果开关和
    // 标题一个说开、一个说关，真机上当场就对不上。
    var rulePage by remember { mutableStateOf(false) }

    if (rulePage) {
        PointsRuleSheet(vm, onBack = { rulePage = false })
        return
    }

    val summary = vm.pointsSummary()
    val entries = vm.pointEntriesAll()
    val entryTotal = vm.pointEntryCountAll()
    // 「服务器那份」对照：积分关着时本机算出来恒为 0（me() 也传 0 给服务器）
    val copy = d.serverCopy
    val localTotal = if (d.pointsEnabled) summary.total else 0.0
    val localToday = if (d.pointsEnabled) summary.today else 0.0
    val localPointsText = if (d.pointsEnabled) {
        "总分 ${fmtPoints(summary.total)} · 今日 ${signedPoints(summary.today)}"
    } else {
        "积分已关闭"
    }
    val serverPointsText = copy?.let { "总分 ${fmtPoints(it.pointsTotal)} · 今日 ${signedPoints(it.pointsToday)}" }
    val pointsSame = copy != null &&
        fmtPoints(copy.pointsTotal) == fmtPoints(localTotal) &&
        fmtPoints(copy.pointsToday) == fmtPoints(localToday)

    DataSheetFrame(title = "积分", subtitle = if (d.pointsEnabled) "" else "已关闭", onDismiss = onDismiss) {
        ServerCopyStrip(
            vm = vm,
            localText = localPointsText,
            serverText = serverPointsText,
            same = pointsSame,
        )
        // 总开关就放在这里：积分的一切设置和明细都从这一行进
        Row(
            Modifier.fillMaxWidth().padding(bottom = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("积分计算", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TextMain)
                Spacer(Modifier.height(3.dp))
                Text(
                    if (d.pointsEnabled) "开着：按下面的规则算分，伙伴也能看到你的积分"
                    else "关着：不算分、不扣分，伙伴只看得到你的任务进度",
                    fontSize = 11.sp,
                    color = Faint,
                    lineHeight = 16.sp,
                )
            }
            WellSwitch(
                checked = d.pointsEnabled,
                onCheckedChange = { on ->
                    if (on) rulePage = true else vm.setPointsEnabled(false)
                },
            )
        }

        if (d.pointsEnabled) {
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(wellCard())
                    .clickable { rulePage = true }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("怎么算", fontSize = 13.sp, color = TextMain)
                Spacer(Modifier.weight(1f))
                Text(
                    "补卡" + (if (d.makeupScore) "算 1 分" else "不算分") +
                        " · 漏做" + (if (d.deductScore) "扣 2 分" else "不扣") + " ›",
                    fontSize = 12.sp,
                    color = Muted,
                )
            }
        }

        if (d.pointsEnabled) {
            Spacer(Modifier.height(12.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(BrandSoft)
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("累计", fontSize = 11.sp, color = Muted)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        "${fmtPoints(summary.total)} 分",
                        fontSize = 24.sp,
                        fontWeight = FontWeight.Bold,
                        color = Brand,
                    )
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("今日", fontSize = 11.sp, color = Muted)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        signedPoints(summary.today),
                        fontSize = 18.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (summary.today >= 0) Ok else Danger,
                    )
                }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "现在：补卡" + (if (d.makeupScore) "算 1 分" else "不算分") +
                    " · 漏做" + (if (d.deductScore) "扣 2 分" else "不扣") +
                    " · 从 ${d.pointsSince.ifBlank { "今天" }} 起算",
                fontSize = 11.sp,
                color = Faint,
                lineHeight = 17.sp,
            )
            Spacer(Modifier.height(10.dp))
            PointsList(entries = entries, totalCount = entryTotal)
        } else {
            Spacer(Modifier.height(10.dp))
            Text(
                "关着的时候打卡照常记，只是不算分；重新打开可以选从今天开始，或者把以前的都算上。",
                fontSize = 11.sp,
                color = Faint,
                lineHeight = 17.sp,
            )
        }
    }
}

/**
 * 积分规则页。
 *
 * 拨开开关就进这一页 —— 也就是「规则在开启之后弹出」；已经开着时，
 * 点积分面板里的「怎么算」也进这一页，只改那两条，不改起算日。
 * 分值不给改（用户口径：每条固定 2 分），能选的就三件。
 */
@Composable
private fun PointsRuleSheet(vm: WellViewModel, onBack: () -> Unit) {
    val d = vm.data
    var makeup by remember { mutableStateOf(d.makeupScore) }
    var deduct by remember { mutableStateOf(d.deductScore) }
    var fromAll by remember { mutableStateOf(false) }
    val opening = !d.pointsEnabled

    DataSheetFrame(
        title = if (opening) "开启积分计算" else "积分怎么算",
        subtitle = if (opening) "" else "改完点保存",
        onDismiss = onBack,
        dismissText = if (opening) "先不算" else "返回",
    ) {
        Text(
            "每条任务固定 2 分：按时完成 +2；迟到完成 +1；漏做 −2（每个任务每天只扣一次）。" +
                "累计可以为负，不清零。",
            fontSize = 12.sp,
            color = Faint,
            lineHeight = 18.sp,
        )
        Spacer(Modifier.height(16.dp))

        Text("补卡算不算分", fontSize = 13.sp, color = TextMain)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            SegButton("算 1 分", selected = makeup, modifier = Modifier.weight(1f)) { makeup = true }
            Spacer(Modifier.width(8.dp))
            SegButton("不算分", selected = !makeup, modifier = Modifier.weight(1f)) { makeup = false }
        }
        Spacer(Modifier.height(14.dp))

        Text("漏做扣不扣分", fontSize = 13.sp, color = TextMain)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth()) {
            SegButton("扣 2 分", selected = deduct, modifier = Modifier.weight(1f)) { deduct = true }
            Spacer(Modifier.width(8.dp))
            SegButton("不扣", selected = !deduct, modifier = Modifier.weight(1f)) { deduct = false }
        }

        // 起算方式只在「还没开」的时候选：开着以后再改会凭空改写历史分数，不做
        if (opening) {
            Spacer(Modifier.height(14.dp))
            Text("从哪天开始算", fontSize = 13.sp, color = TextMain)
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth()) {
                SegButton("从今天开始", selected = !fromAll, modifier = Modifier.weight(1f)) { fromAll = false }
                Spacer(Modifier.width(8.dp))
                SegButton("计算所有", selected = fromAll, modifier = Modifier.weight(1f)) { fromAll = true }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (fromAll) {
                    "从最早一条打卡那天算起。历史里没做的会按上面的设置一次性扣分，" +
                        "可能一下变成很大的负数；不想补扣就把「漏做扣分」选成「不扣」。"
                } else {
                    "今天之前的打卡不进总分，也不补扣；旧记录仍然留着，只是不算。"
                },
                fontSize = 11.sp,
                color = if (fromAll) Danger else Faint,
                lineHeight = 17.sp,
            )
        }

        Spacer(Modifier.height(18.dp))
        PrimaryButton(
            text = if (opening) "开始计算" else "保存设置",
            enabled = true,
        ) {
            vm.setMakeupScore(makeup)
            vm.setDeductScore(deduct)
            if (opening) vm.setPointsEnabled(true, fromAll)
            onBack()
        }
    }
}

// ---------------------------------------------------------------- 外壳

// ---------------------------------------------------------------- 已绑定伙伴

/**
 * 「我的 → 数据 → 已绑定伙伴」（6.10 第四行）。
 * 只看不改：加人、解除、许可都在「消息」页。
 */
@Composable
fun PartnersSheet(vm: WellViewModel, partners: List<Partner>, showPoints: Boolean, onDismiss: () -> Unit) {
    DataSheetFrame(
        title = "已绑定伙伴",
        subtitle = if (partners.isEmpty()) "" else "${partners.size} 人",
        onDismiss = onDismiss,
    ) {
        val copy = vm.data.serverCopy
        ServerCopyStrip(
            vm = vm,
            localText = "伙伴 ${partners.size} 人",
            serverText = copy?.let { "伙伴 ${it.partners} 人" },
            same = copy != null && copy.partners == partners.size,
        )
        if (partners.isEmpty()) {
            EmptyHint("还没有伙伴，去「消息」页加一个。")
        } else {
            val shape = RoundedCornerShape(14.dp)
            Column(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(wellCard()),
            ) {
                partners.forEachIndexed { index, p ->
                    if (index > 0) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 16.dp)
                                .height(1.dp)
                                .background(Line),
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(name = p.nickname, color = p.avatarColor, size = 34.dp, emoji = p.avatarEmoji, image = p.avatarImage)
                        Spacer(Modifier.width(10.dp))
                        Column(Modifier.weight(1f)) {
                            Text(p.nickname, fontSize = 14.sp, color = TextMain, fontWeight = FontWeight.Medium)
                            Spacer(Modifier.height(2.dp))
                            Text(
                                if (p.tasksHidden) {
                                    "TA 还没开放任务和积分"
                                } else if (!showPoints || p.pointsHidden) {
                                    "连续 ${p.streak} 天"
                                } else {
                                    "连续 ${p.streak} 天 · 积分 ${fmtPoints(p.points ?: 0.0)}"
                                },
                                fontSize = 11.sp,
                                color = Faint,
                            )
                        }
                        Text(
                            if (p.tasksHidden) "未开放" else "今天 ${p.doneCount}/${p.totalCount}",
                            fontSize = 12.sp,
                            color = if (p.tasksHidden) Faint else Muted,
                        )
                    }
                }
            }
        }
    }
}

/**
 * 明细顶部的「本机 / 服务器」并排对照条。
 *
 * 页面上的「数据 · 本机 + 服务器，点开看明细」以前点开后只有本机一份（数字也全是本机的），
 * 服务器那份到底有没有、传了几条完全看不见。这里把同一类的两个数字并排摆出来：
 * 左边本机、右边是服务器上次 sync 回报的实际份量，下面一行说明当前同步状态；
 * 没连服务器 / 没身份 / 老服务器 / 连不上时各写各的实话，不拿本机数字冒充服务器。
 */
@Composable
private fun ServerCopyStrip(
    vm: WellViewModel,
    localText: String,
    serverText: String?,
    same: Boolean,
) {
    val copy = vm.data.serverCopy
    val status = serverCopyStatus(
        hasServer = vm.hasServer,
        hasIdentity = vm.hasIdentity,
        syncState = vm.syncState,
        snapshot = copy,
        same = same,
        timeLabel = serverCopyTimeLabel(copy?.at),
    )
    val statusColor = when (status.tone) {
        ServerCopyTone.OK -> Ok
        ServerCopyTone.WARN -> Danger
        ServerCopyTone.INFO -> Muted
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(bottom = 12.dp)
            .clip(RoundedCornerShape(14.dp))
            .background(wellCard())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text("本机", fontSize = 11.sp, color = Faint)
            Spacer(Modifier.height(2.dp))
            Text(localText, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextMain)
        }
        Box(
            Modifier
                .padding(horizontal = 10.dp)
                .width(1.dp)
                .height(34.dp)
                .background(Line),
        )
        Column(Modifier.weight(1f)) {
            Text("服务器", fontSize = 11.sp, color = Faint)
            Spacer(Modifier.height(2.dp))
            Text(
                serverText ?: "—",
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = if (serverText == null) Muted else TextMain,
            )
            Spacer(Modifier.height(2.dp))
            Text(status.text, fontSize = 11.sp, color = statusColor, lineHeight = 15.sp)
        }
    }
}

@Composable
private fun DataSheetFrame(
    title: String,
    subtitle: String,
    onDismiss: () -> Unit,
    dismissText: String = "收起",
    content: @Composable () -> Unit,
) {
    AppSheet(onDismiss = onDismiss) {
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(title, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
                Spacer(Modifier.weight(1f))
                if (subtitle.isNotBlank()) {
                    Text(subtitle, fontSize = 12.sp, color = Faint)
                }
            }
            Spacer(Modifier.height(14.dp))
            content()
            Spacer(Modifier.height(16.dp))
        }
        TextButton(
            onClick = onDismiss,
            modifier = Modifier.align(Alignment.CenterHorizontally),
        ) {
            Text(dismissText, color = Muted, fontSize = 15.sp)
        }
    }
}

@Composable
private fun EmptyHint(text: String) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 36.dp, bottom = 28.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text, fontSize = 14.sp, color = Muted)
    }
}
