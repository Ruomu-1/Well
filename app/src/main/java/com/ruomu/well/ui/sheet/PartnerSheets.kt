package com.ruomu.well.ui.sheet
import com.ruomu.well.ui.theme.WellSwitch

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.runtime.rememberCoroutineScope
import com.ruomu.well.data.AppMessage
import com.ruomu.well.data.Identity
import com.ruomu.well.data.Partner
import com.ruomu.well.data.PartnerTask
import com.ruomu.well.domain.ActResult
import com.ruomu.well.domain.DayStatus
import com.ruomu.well.domain.WellViewModel
import com.ruomu.well.domain.chatTimeText
import com.ruomu.well.domain.fmtPoints
import com.ruomu.well.domain.lastOutgoingWith
import com.ruomu.well.domain.partnerAllDone
import com.ruomu.well.domain.partnerSubtitle
import com.ruomu.well.domain.timeOf
import com.ruomu.well.domain.todayStr
import com.ruomu.well.domain.unreadChatsWith
import com.ruomu.well.ui.common.Avatar
import com.ruomu.well.ui.common.ImageViewer
import com.ruomu.well.ui.common.PhotoThumb
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.BrandDark
import com.ruomu.well.ui.theme.BrandSoft
import com.ruomu.well.ui.theme.Danger
import com.ruomu.well.ui.theme.DangerSoft
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.Line
import com.ruomu.well.ui.theme.Muted
import com.ruomu.well.ui.theme.Ok
import com.ruomu.well.ui.theme.OkSoft
import com.ruomu.well.ui.theme.TextMain
import com.ruomu.well.ui.theme.hexToColor
import com.ruomu.well.ui.theme.FieldBgMid
import com.ruomu.well.ui.theme.FieldBgSoft
import com.ruomu.well.ui.theme.FieldBgDim
import com.ruomu.well.ui.theme.BrandText
import kotlinx.coroutines.launch

/**
 * 伙伴相关的四张面板 + 解除确认框：添加伙伴、头像面板、详情面板、通知面板。
 *
 * 全部套 [AppSheet] 外壳（应用内自绘），**不碰 ModalBottomSheet**：
 * 那东西在 Android 10 上会把键盘顶掉、触摸坐标错位。
 * 面板里的开关、按钮都走 [WellViewModel]，这里不做任何业务判断。
 */

// ---------------------------------------------------------------- 添加伙伴

@Composable
fun AddPartnerSheet(
    vm: WellViewModel,
    onDismiss: () -> Unit,
    onHint: (String) -> Unit,
    onDone: () -> Unit,
) {
    var byPhone by remember { mutableStateOf(false) }
    var key by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var sending by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AppSheet(onDismiss = onDismiss, maxHeightFraction = 0.8f) {
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            SheetTitle("添加伙伴", "填对方的身份码或手机号，对方同意后你们才互相看得见。")
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SegButton("按身份码", selected = !byPhone, modifier = Modifier.weight(1f)) {
                    byPhone = false
                    key = ""
                    error = ""
                }
                SegButton("按手机号", selected = byPhone, modifier = Modifier.weight(1f)) {
                    byPhone = true
                    key = ""
                    error = ""
                }
            }
            Spacer(Modifier.height(14.dp))
            OutlinedTextField(
                value = key,
                onValueChange = { raw ->
                    key = if (byPhone) raw.filter { it.isDigit() }.take(11) else Identity.normalizeCode(raw)
                    error = ""
                },
                label = { Text(if (byPhone) "手机号" else "身份码", fontSize = 13.sp) },
                placeholder = {
                    Text(if (byPhone) "13800000000" else "K7M2QP4X", fontSize = 14.sp, color = Faint)
                },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(12.dp),
                textStyle = androidx.compose.ui.text.TextStyle(
                    fontSize = 16.sp,
                    fontFamily = if (byPhone) FontFamily.Default else FontFamily.Monospace,
                    letterSpacing = if (byPhone) 0.sp else 2.sp,
                ),
                keyboardOptions = KeyboardOptions(
                    keyboardType = if (byPhone) KeyboardType.Number else KeyboardType.Ascii,
                ),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Brand,
                    unfocusedBorderColor = Line,
                    focusedLabelColor = Brand,
                    unfocusedLabelColor = Muted,
                    cursorColor = Brand,
                ),
            )
            if (error.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(error, fontSize = 13.sp, color = Danger)
            }
            Spacer(Modifier.height(12.dp))
            Text(
                "对方还没在这台服务器上登记过、或者码抄错了，都会提示「没找到这个人」。申请不会过期。",
                fontSize = 12.sp,
                color = Faint,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(8.dp))
        }
        SheetFooter {
            PrimaryButton(
                text = if (sending) "正在发送…" else "发送申请",
                enabled = !sending && if (byPhone) key.length == 11 else key.length == 8,
            ) {
                sending = true
                scope.launch {
                    val r = vm.addPartner(if (byPhone) "phone" else "code", key)
                    sending = false
                    if (r.ok) {
                        onHint(r.message)
                        onDone()
                    } else {
                        error = r.message
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 头像面板

@Composable
fun PartnerAvatarSheet(
    partner: Partner,
    vm: WellViewModel,
    onDismiss: () -> Unit,
    onChat: () -> Unit,
    onProgress: () -> Unit,
    onHint: (String) -> Unit,
) {
    val unread = unreadChatsWith(vm.data, partner.id)
    val custom = vm.hasCustomShare(partner.id)
    val allowed = vm.shareFor(partner.id)
    val systemDefault = vm.data.share.global

    AppSheet(onDismiss = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(name = partner.nickname, color = partner.avatarColor, size = 46.dp, emoji = partner.avatarEmoji, image = partner.avatarImage)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(partner.nickname, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
                    Spacer(Modifier.height(3.dp))
                    // 文案交给纯函数：今天没任务不写「今天还没打卡」；自己关了积分不说别人的分
                    Text(
                        text = partnerSubtitle(partner, vm.data.pointsEnabled),
                        fontSize = 12.sp,
                        color = Faint,
                        lineHeight = 17.sp,
                    )
                }
            }

            Spacer(Modifier.height(16.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = onChat,
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Brand, contentColor = Color.White),
                ) {
                    // 带未读时字更长，13sp + 单行，避免「未读」被挤到第二行
                    Text(
                        if (unread > 0) "发消息 · $unread 条未读" else "发消息",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                    )
                }
                Button(
                    onClick = onProgress,
                    modifier = Modifier.weight(1f).height(46.dp),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandSoft, contentColor = BrandDark),
                ) { Text("看进度", fontSize = 14.sp, fontWeight = FontWeight.Medium) }
            }

            Spacer(Modifier.height(20.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
            Spacer(Modifier.height(16.dp))

            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("让不让 TA 看我的任务和积分", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextMain)
                Spacer(Modifier.weight(1f))
                Text(
                    "系统默认：${if (systemDefault) "打开" else "关闭"}",
                    fontSize = 11.sp,
                    color = Faint,
                )
            }
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        "${partner.nickname} 能看到我的任务和积分",
                        fontSize = 13.sp,
                        color = TextMain,
                    )
                    Spacer(Modifier.height(3.dp))
                    Text(
                        if (custom) {
                            "已单独设置"
                        } else {
                            "跟随系统默认（现在${if (systemDefault) "打开" else "关闭"}）"
                        },
                        fontSize = 11.sp,
                        color = if (custom) Brand else Faint,
                    )
                }
                WellSwitch(
                    checked = allowed,
                    onCheckedChange = { on ->
                        vm.setShareFor(partner.id, on)
                        onHint(
                            if (on) "已让 ${partner.nickname} 看我的任务和积分"
                            else "已不让 ${partner.nickname} 看我的任务和积分",
                        )
                    },
                )
            }
            if (custom) {
                Spacer(Modifier.height(6.dp))
                Text(
                    "恢复跟随系统默认",
                    fontSize = 12.sp,
                    color = Brand,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable {
                            vm.setShareFor(partner.id, null)
                            onHint("${partner.nickname} 改为跟随系统默认")
                        }
                        .padding(vertical = 6.dp),
                )
            }
            Spacer(Modifier.height(10.dp))
        }
        SheetFooter {
            SecondaryButton("收起", onDismiss)
        }
    }
}

// ---------------------------------------------------------------- 详情面板

@Composable
fun PartnerDetailSheet(
    partner: Partner,
    vm: WellViewModel,
    onDismiss: () -> Unit,
    onChat: () -> Unit,
    onRemove: () -> Unit,
    onHint: (String) -> Unit,
) {
    val unread = unreadChatsWith(vm.data, partner.id)
    val allDone = partnerAllDone(partner)
    var sending by remember { mutableStateOf(false) }
    var sentMsg by remember { mutableStateOf<String?>(null) }
    // 点伙伴任务上的缩略图看大图
    var viewingTaskImage by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    // 发出去的那句原文：直接从本机记录里取（鼓励 / 夸奖都带「你给 …」前缀）。
    // 同步合并后列表是新的在前，所以按时刻取最近一条，不能 lastOrNull。
    val lastOutgoing = lastOutgoingWith(vm.data, partner.id)

    AppSheet(onDismiss = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Avatar(name = partner.nickname, color = partner.avatarColor, size = 44.dp, emoji = partner.avatarEmoji, image = partner.avatarImage)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(partner.nickname, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
                    Spacer(Modifier.height(3.dp))
                    Text(
                        partnerSubtitle(partner, vm.data.pointsEnabled),
                        fontSize = 12.sp,
                        color = Faint,
                    )
                }
                Text(
                    if (unread > 0) "发消息 · $unread" else "发消息",
                    fontSize = 13.sp,
                    color = Brand,
                    modifier = Modifier
                        .clip(RoundedCornerShape(9.dp))
                        .background(BrandSoft)
                        .clickable(onClick = onChat)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }

            if (unread > 0) {
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(10.dp))
                        .background(BrandSoft)
                        .clickable(onClick = onChat)
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "TA 给你发了 $unread 条消息",
                        fontSize = 12.sp,
                        color = BrandDark,
                        modifier = Modifier.weight(1f),
                    )
                    Text("去聊天 ›", fontSize = 12.sp, color = Brand, fontWeight = FontWeight.Medium)
                }
            }

            Spacer(Modifier.height(16.dp))
            if (partner.tasksHidden) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(FieldBgMid)
                        .padding(14.dp),
                ) {
                    Text("TA还没开放任务和积分", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = Muted)
                    Spacer(Modifier.height(5.dp))
                    Text(
                        "${partner.nickname} 没有允许伙伴看任务和积分，这里看不到 TA 的任务、进度和积分。想让 TA 开放，可以直接发消息说一声。",
                        fontSize = 12.sp,
                        color = Faint,
                        lineHeight = 18.sp,
                    )
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("今天的任务", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextMain)
                    Spacer(Modifier.weight(1f))
                    Text("${partner.doneCount}/${partner.totalCount}", fontSize = 12.sp, color = Faint)
                }
                Spacer(Modifier.height(8.dp))
                if (partner.tasks.isEmpty()) {
                    Text("TA 今天没有任务", fontSize = 13.sp, color = Faint, modifier = Modifier.padding(vertical = 12.dp))
                } else {
                    partner.tasks.forEach { t ->
                        PartnerTaskRow(t, onOpenImage = { viewingTaskImage = it })
                        Spacer(Modifier.height(8.dp))
                    }
                }
                if (allDone) {
                    Spacer(Modifier.height(4.dp))
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(OkSoft)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                        Text("${partner.nickname} 今天一项没漏，不用提醒了", fontSize = 12.sp, color = Ok)
                    }
                }
            }

            if (sentMsg != null) {
                Spacer(Modifier.height(14.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(BrandSoft)
                        .padding(14.dp),
                ) {
                    Text(sentMsg!!, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = BrandDark)
                    val line = lastOutgoing?.text.orEmpty().substringAfter("：", "")
                    if (line.isNotBlank()) {
                        Spacer(Modifier.height(5.dp))
                        Text("「$line」", fontSize = 12.sp, color = BrandDark, lineHeight = 18.sp)
                    }
                    Spacer(Modifier.height(5.dp))
                    Text("${partner.nickname} 打开 App 就能看到", fontSize = 11.sp, color = Brand)
                }
            }
            Spacer(Modifier.height(12.dp))
        }

        SheetFooter {
            if (!partner.tasksHidden) {
                PrimaryButton(
                    text = when {
                        sending -> "正在发…"
                        else -> if (allDone) "夸他一句" else "发句鼓励"
                    },
                    enabled = !sending,
                ) {
                    sending = true
                    scope.launch {
                        val r: ActResult = vm.urgePartner(partner)
                        sending = false
                        if (r.ok) {
                            sentMsg = r.message
                        } else {
                            onHint(r.message)
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
            SecondaryButton("解除伙伴关系", onRemove, danger = true)
        }
    }

    // 大图查看放在面板外层：面板内容被裁在底部那张卡里，盖不住整屏
    val viewingId = viewingTaskImage
    if (viewingId != null) {
        ImageViewer(viewingId) { viewingTaskImage = null }
    }
}

@Composable
private fun PartnerTaskRow(t: PartnerTask, onOpenImage: (String) -> Unit = {}) {
    val (label, labelColor, sub) = when {
        t.done -> Triple("已完成", Ok, "${t.doneAt} 打卡 · 截止 ${t.deadline}")
        t.late -> Triple("已超时", Danger, "已过 ${t.deadline}，还没做")
        else -> Triple("待做", Muted, "截止 ${t.deadline}")
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(FieldBgSoft)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(Modifier.padding(top = 5.dp).size(8.dp).clip(CircleShape).background(hexToColor(t.color)))
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    t.title,
                    fontSize = 14.sp,
                    color = TextMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                Spacer(Modifier.width(8.dp))
                Text(label, fontSize = 12.sp, color = labelColor, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(3.dp))
            Text(sub, fontSize = 11.sp, color = Faint)
            // 对方任务上的图片：跟着「让伙伴看我的任务」开关走，服务器不给看就不带图
            if (t.images.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    t.images.forEach { id ->
                        PhotoThumb(id = id, size = 52.dp, corner = 8.dp, onClick = { onOpenImage(id) })
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 通知面板

@Composable
fun NoticeSheet(
    vm: WellViewModel,
    onDismiss: () -> Unit,
    onHint: (String) -> Unit,
) {
    val today = todayStr()
    val data = vm.data
    val progress = vm.todayProgress()
    // 只算还在进行的任务：已结束（也会出现在日明细里）不再催
    val todayItems = vm.itemsOn(today).filter { !it.task.archived }
    // 迟到的卡也算「超时」，催人时只数还没打卡的
    val overdue = todayItems.count { it.status == DayStatus.OVERDUE && it.check == null }
    val undone = todayItems.filter { it.check == null }.map { it.task.title }
    var handling by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    val received = data.messages.filter { !it.outgoing }.sortedByDescending { timeOf(it.at) }
    val sent = data.messages.filter { it.outgoing }.sortedByDescending { timeOf(it.at) }

    AppSheet(onDismiss = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Text("通知", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
            Spacer(Modifier.height(12.dp))

            // 给我的提醒
            val (bg, fg, text) = when {
                progress.total <= 0 -> Triple(FieldBgMid, Muted, "今天还没有任务")
                progress.done >= progress.total -> Triple(OkSoft, Ok, "今天的任务都做完了，可以歇着")
                overdue > 0 -> Triple(DangerSoft, Danger, "有 $overdue 项已经过了截止时间")
                else -> Triple(BrandSoft, BrandDark, "还有 ${progress.total - progress.done} 项没做，结算时间 ${vm.effectiveSettle()}")
            }
            Column(
                Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(bg).padding(14.dp),
            ) {
                Text(text, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = fg)
                if (undone.isNotEmpty() && progress.done < progress.total) {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        undone.take(4).joinToString("、") + if (undone.size > 4) " 等 ${undone.size} 项" else "",
                        fontSize = 12.sp,
                        color = fg.copy(alpha = 0.8f),
                        lineHeight = 18.sp,
                    )
                }
            }

            // 服务器配额超限：从【我的】那张同步卡搬到这里。
            // 「我的」页不再有会自己冒出来的提示条，这条只在通知里说清楚。
            if (vm.quotaNotice.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(DangerSoft)
                        .padding(14.dp),
                ) {
                    Text(
                        "有记录没传上去",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Medium,
                        color = Danger,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        vm.quotaNotice,
                        fontSize = 12.sp,
                        color = Danger,
                        lineHeight = 18.sp,
                    )
                }
            }

            if (data.requests.isNotEmpty()) {
                Spacer(Modifier.height(16.dp))
                Text("伙伴申请", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextMain)
                Spacer(Modifier.height(8.dp))
                data.requests.forEach { req ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(FieldBgSoft)
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(name = req.fromName, color = req.avatarColor, size = 32.dp, image = req.avatarImage)
                        Spacer(Modifier.width(10.dp))
                        Text(
                            "${req.fromName} 想加你为伙伴",
                            fontSize = 13.sp,
                            color = TextMain,
                            modifier = Modifier.weight(1f),
                        )
                        if (handling == req.id) {
                            Text("处理中…", fontSize = 12.sp, color = Faint)
                        } else {
                            Text(
                                "拒绝",
                                fontSize = 13.sp,
                                color = Muted,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .clickable {
                                        handling = req.id
                                        scope.launch {
                                            val r = vm.respondRequest(req.id, false)
                                            handling = ""
                                            if (!r.ok) onHint(r.message)
                                        }
                                    }
                                    .padding(horizontal = 8.dp, vertical = 6.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "同意",
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Medium,
                                color = Color.White,
                                modifier = Modifier
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Brand)
                                    .clickable {
                                        handling = req.id
                                        scope.launch {
                                            val r = vm.respondRequest(req.id, true)
                                            handling = ""
                                            onHint(r.message)
                                        }
                                    }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                }
            }

            Spacer(Modifier.height(16.dp))
            Text("收到的 ${received.size} 条", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextMain)
            Spacer(Modifier.height(8.dp))
            if (received.isEmpty()) {
                Text("还没有收到消息", fontSize = 13.sp, color = Faint, modifier = Modifier.padding(vertical = 8.dp))
            } else {
                received.forEach { m ->
                    NoticeItem(m, today)
                    Spacer(Modifier.height(8.dp))
                }
            }

            if (sent.isNotEmpty()) {
                Spacer(Modifier.height(12.dp))
                Text("我发出的 ${sent.size} 条", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextMain)
                Spacer(Modifier.height(8.dp))
                sent.take(20).forEach { m ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(FieldBgSoft)
                            .padding(horizontal = 12.dp, vertical = 9.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "我",
                            fontSize = 10.sp,
                            color = Muted,
                            modifier = Modifier
                                .clip(CircleShape)
                                .background(FieldBgDim)
                                .padding(horizontal = 5.dp, vertical = 2.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            m.text,
                            fontSize = 12.sp,
                            color = Muted,
                            modifier = Modifier.weight(1f),
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(chatTimeText(m.at, today), fontSize = 10.sp, color = Faint)
                    }
                    Spacer(Modifier.height(6.dp))
                }
            }

            Spacer(Modifier.height(12.dp))
            Text("提醒只在这个 App 里出现，不会推到手机通知栏。", fontSize = 11.sp, color = Faint)
            Spacer(Modifier.height(10.dp))
        }
        SheetFooter {
            SecondaryButton("收起", onDismiss)
        }
    }
}

@Composable
private fun NoticeItem(m: AppMessage, today: String) {
    val (tag, color) = when (m.kind) {
        "praise" -> "夸" to Color(0xFFF59E0B)
        "result" -> "提" to Brand
        else -> "励" to Ok
    }
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(FieldBgSoft)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            Modifier.size(24.dp).clip(CircleShape).background(color.copy(alpha = 0.14f)),
            contentAlignment = Alignment.Center,
        ) {
            Text(tag, fontSize = 11.sp, color = color, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(m.text, fontSize = 13.sp, color = if (m.read) Muted else TextMain, lineHeight = 19.sp)
            Spacer(Modifier.height(3.dp))
            Text(chatTimeText(m.at, today), fontSize = 10.sp, color = Faint)
        }
    }
}

// ---------------------------------------------------------------- 解除确认

@Composable
fun RemovePartnerDialog(
    partner: Partner,
    vm: WellViewModel,
    onDismiss: () -> Unit,
    onHint: (String) -> Unit,
    onDone: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("解除伙伴关系") },
        text = {
            Text("解除后，你和 ${partner.nickname} 两边都看不到对方的任务和进度，聊天记录也会收起来。对方会在「通知」里看到一条提醒。")
        },
        confirmButton = {
            TextButton(
                enabled = !vm.busy,
                onClick = {
                    scope.launch {
                        val r = vm.removePartner(partner.id)
                        onHint(r.message)
                        if (r.ok) onDone()
                    }
                },
            ) {
                Text(
                    if (vm.busy) "正在解除…" else "解除和 ${partner.nickname} 的伙伴关系",
                    color = Danger,
                    fontSize = 13.sp,
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("再想想", color = Muted) }
        },
    )
}

// ---------------------------------------------------------------- 小件

@Composable
private fun SecondaryButton(text: String, onClick: () -> Unit, danger: Boolean = false) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(46.dp)
            .clip(RoundedCornerShape(12.dp))
            .background(if (danger) DangerSoft else FieldBgMid)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = if (danger) Danger else Muted,
        )
    }
}
