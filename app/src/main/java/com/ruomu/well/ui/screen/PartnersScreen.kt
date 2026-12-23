package com.ruomu.well.ui.screen
import com.ruomu.well.ui.theme.wellCard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import kotlinx.coroutines.delay
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ruomu.well.data.Partner
import com.ruomu.well.data.UNKNOWN_PARTNER_NAME
import com.ruomu.well.domain.PartnerTone
import com.ruomu.well.domain.SyncState
import com.ruomu.well.domain.WellViewModel
import com.ruomu.well.domain.chatTimeText
import com.ruomu.well.domain.latestIncoming
import com.ruomu.well.domain.lastChatWith
import com.ruomu.well.domain.partnerActiveText
import com.ruomu.well.domain.sortedPartners
import com.ruomu.well.domain.statusOf
import com.ruomu.well.domain.todayStr
import com.ruomu.well.domain.unreadOf
import com.ruomu.well.ui.common.CardBox
import com.ruomu.well.ui.common.Avatar
import com.ruomu.well.ui.common.HintOverlay
import com.ruomu.well.ui.common.copySensitive
import com.ruomu.well.ui.sheet.AddPartnerSheet
import com.ruomu.well.ui.sheet.NoticeSheet
import com.ruomu.well.ui.sheet.PartnerAvatarSheet
import com.ruomu.well.ui.sheet.PartnerDetailSheet
import com.ruomu.well.ui.sheet.RemovePartnerDialog
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.BrandDark
import com.ruomu.well.ui.theme.BrandSoft
import com.ruomu.well.ui.theme.Card
import com.ruomu.well.ui.theme.Danger
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.Line
import com.ruomu.well.ui.theme.Muted
import com.ruomu.well.ui.theme.Ok
import com.ruomu.well.ui.theme.TextMain

/**
 * 伙伴页（阶段 6）。
 *
 * 这一页同时是「看别人、聊天、看通知、加人」的入口：原来那个「消息」标签并进来了，
 * 少一个标签、少一次跳转。结构照使用说明第 4 章：
 * 顶部 → 连接状态 → 我的邀请码 → 通知入口 → 未读三格 → 待同意 → 伙伴列表。
 *
 * 所有「谁排前面、算不算未读」都在 `domain/Partners.kt` 里算好，这里只负责画。
 */
@Composable
fun PartnersScreen(onOpenChat: (String) -> Unit = {}) {
    val vm: WellViewModel = viewModel()
    val data = vm.data
    val today = todayStr()
    val partners = sortedPartners(data.partners)
    val unread = unreadOf(data)
    val progress = vm.todayProgress()

    var addOpen by remember { mutableStateOf(false) }
    var noticeOpen by remember { mutableStateOf(false) }
    var avatarFor by remember { mutableStateOf<String?>(null) }
    var detailFor by remember { mutableStateOf<String?>(null) }
    var removeFor by remember { mutableStateOf<String?>(null) }
    var hint by remember { mutableStateOf<String?>(null) }
    var copied by remember { mutableStateOf(false) }
    // 复制走系统的 ClipboardManager（要带敏感标记），不再用 Compose 的剪贴板封装
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // 和「我的」页一样：亮 2 秒复位，免得换账号后还显示旧账号的「已复制」
    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            copied = false
        }
    }

    val donePartners = partners.count { !it.tasksHidden && it.totalCount > 0 && it.doneCount >= it.totalCount }
    val head = when {
        !vm.hasIdentity -> "还没有身份，先在「我的」生成身份码"
        partners.isEmpty() -> "还没有伙伴"
        else -> buildString {
            append("${partners.size} 个人")
            append(" · 今天 $donePartners 个已经做完")
            if (unread.any) append(" · ${unread.total} 条未读")
        }
    }

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            // 连接状态不再是一条会自己出现/消失的横幅：横幅一插一拔，下面整页会往下跳一下
            // （断网时每重试一次跳一次）。现在压成一行小字，和「还没有伙伴」同一排、靠右，
            // 字号也一样——它只回答「现在能不能收到对方消息」，不占额外高度。
            var connected by remember { mutableStateOf(vm.syncState == SyncState.OK) }
            LaunchedEffect(vm.syncState) {
                when (vm.syncState) {
                    SyncState.OK -> connected = true
                    SyncState.ERROR, SyncState.OFF -> connected = false
                    // 每 5 秒一轮的「正在连接」不改字：否则那行绿字每 5 秒红一下，
                    // 比原来的横幅还晃眼
                    SyncState.SYNCING -> Unit
                }
            }
            // 绿灯还得看 poll 有没有在活着：只认 sync 的话，服务器停了
            // 45 秒这行字照样是绿的——`connected` 只在 sync 时翻，
            // 而同步已经不是每 5 秒一轮了，日常「还连着吗」全靠 poll。
            // `pollOffline` 由 poll 循环计数得出（连续 3 轮 ≈ 15 秒），成功一轮立刻回落；
            // 老服务端没有 /api/poll，那种失败不算掉线（判据在 `nextPollOffline`）。
            val live = connected && !vm.pollOffline
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("消息", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
                    Spacer(Modifier.height(4.dp))
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            head,
                            fontSize = 13.sp,
                            color = Muted,
                            lineHeight = 18.sp,
                            maxLines = 2,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(10.dp))
                        // 长按这行字 = 立刻重连一次（单击不响应，避免看进度时误触）
                        // 「没填地址」是第三种状态，不是「连接失败」——单机模式下
                        // 没有「未连接」这回事，显示成红色会让人以为网络坏了。
                        Text(
                            when {
                                !vm.hasServer -> "未配置服务器"
                                live -> "已连接服务器"
                                else -> "未连接服务器"
                            },
                            fontSize = 13.sp,
                            color = when {
                                !vm.hasServer -> Muted
                                live -> Ok
                                else -> Danger
                            },
                            maxLines = 1,
                            modifier = Modifier.pointerInput(vm.hasServer) {
                                detectTapGestures(onLongPress = {
                                    if (vm.hasServer) {
                                        vm.syncNow()
                                        hint = "正在重新连接…"
                                    } else {
                                        // 没地址时「重连」没有意义，告诉人去哪儿填
                                        hint = "还没填服务器地址：长按「我的 → 版本」填上服务器地址"
                                    }
                                })
                            },
                        )
                    }
                    // 同步失败的原因：以前这一页只按三个布尔翻成三种固定字，
                    // `vm.syncMessage` 写了六处、界面上零引用 —— 用户把服务器填成 http:// 域名，
                    // 面板保存成功、请求一个都不发（Net 里明文只放行环回和私网），屏幕上却只有
                    // 一句「未连接服务器」，真正的原因（「请把服务器地址改成 https://…」）被丢了。
                    //
                    // 三个条件缺一不可：`syncState == ERROR` 是「真的失败了」（`connected` 是
                    // remember 出来的，SYNCING 时故意保持不变，用它判会滞后一轮）；
                    // `hasServer` 挡掉单机模式（那时「未配置服务器」由上面那行负责，没配不是错）；
                    // `isNotBlank` 挡掉「OFF 时清空消息」的中间态，避免闪一条空行。
                    // 失败后 syncMessage 一直留着（只有同步成功或退出/注销/换账号才清），
                    // 所以这行不会自己反复插拔。
                    if (vm.syncState == SyncState.ERROR && vm.hasServer && vm.syncMessage.isNotBlank()) {
                        Spacer(Modifier.height(2.dp))
                        Text(
                            vm.syncMessage,
                            fontSize = 12.sp,
                            color = Danger,
                            lineHeight = 16.sp,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.height(2.dp))
                    }
                }
                if (partners.isNotEmpty()) {
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(BrandSoft)
                            .clickable { addOpen = true },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(Icons.Filled.Add, contentDescription = "添加伙伴", tint = BrandDark, modifier = Modifier.size(20.dp))
                    }
                }
            }

            Spacer(Modifier.height(14.dp))
            CodeCard(
                code = data.profile?.code.orEmpty(),
                copied = copied,
                onCopy = {
                    val code = data.profile?.code.orEmpty()
                    if (code.isNotBlank()) {
                        copySensitive(ctx, code)
                        copied = true
                        hint = "邀请码已复制"
                    }
                },
            )

            Spacer(Modifier.height(12.dp))
            NoticeRow(
                latest = latestIncoming(data)?.text.orEmpty(),
                badge = unread.notices + unread.requests,
                onClick = {
                    noticeOpen = true
                    vm.markNoticesRead()
                },
            )

            if (unread.any) {
                Spacer(Modifier.height(10.dp))
                UnreadChips(
                    messages = unread.messages,
                    notices = unread.notices,
                    requests = unread.requests,
                    onNotices = {
                        noticeOpen = true
                        vm.markNoticesRead()
                    },
                )
            }

            if (data.outgoing.isNotEmpty()) {
                Spacer(Modifier.height(14.dp))
                SectionTitle("等对方同意")
                Spacer(Modifier.height(8.dp))
                data.outgoing.forEach { out ->
                    OutgoingRow(nickname = out.nickname, at = out.at, today = today)
                    Spacer(Modifier.height(8.dp))
                }
            }

            Spacer(Modifier.height(16.dp))
            if (partners.isEmpty()) {
                EmptyPartners(
                    hasIdentity = vm.hasIdentity,
                    waiting = data.outgoing.isNotEmpty(),
                    onAdd = { addOpen = true },
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("今天的情况", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextMain)
                    Spacer(Modifier.weight(1f))
                    Text("点头像聊天和设置 · 点整行看进度", fontSize = 11.sp, color = Faint)
                }
                Spacer(Modifier.height(8.dp))
                partners.forEach { p ->
                    val last = lastChatWith(data, p.id)
                    PartnerRowContent(
                        partner = p,
                        today = today,
                        unreadChats = vm.unreadChatsOf(p.id),
                        lastChatText = last?.text.orEmpty(),
                        lastChatMine = last?.mine == true,
                        lastChatAt = last?.at.orEmpty(),
                        // 自己的积分关着时，别人那行的积分也一起收起来
                        showPoints = vm.data.pointsEnabled,
                        onAvatar = { avatarFor = p.id },
                        onRow = { detailFor = p.id },
                    )
                    Spacer(Modifier.height(10.dp))
                }
                if (progress.total > 0) {
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "你今天 ${progress.done}/${progress.total} 项" +
                            if (progress.done >= progress.total) "，全做完了" else "，还差 ${progress.total - progress.done} 个",
                        fontSize = 12.sp,
                        color = Faint,
                    )
                }
            }

            Spacer(Modifier.height(120.dp))
        }

    val avatarPartner = avatarFor?.let { id -> data.partners.firstOrNull { it.id == id } }
    val detailPartner = detailFor?.let { id -> data.partners.firstOrNull { it.id == id } }

    if (addOpen) {
        AddPartnerSheet(
            vm = vm,
            onDismiss = { addOpen = false },
            onHint = { hint = it },
            onDone = { addOpen = false },
        )
    }
    if (noticeOpen) {
        NoticeSheet(
            vm = vm,
            onDismiss = { noticeOpen = false },
            onHint = { hint = it },
        )
    }
    if (avatarPartner != null) {
        PartnerAvatarSheet(
            partner = avatarPartner,
            vm = vm,
            onDismiss = { avatarFor = null },
            onChat = {
                avatarFor = null
                onOpenChat(avatarPartner.id)
            },
            onProgress = {
                avatarFor = null
                detailFor = avatarPartner.id
            },
            onHint = { hint = it },
        )
    }
    if (detailPartner != null) {
        PartnerDetailSheet(
            partner = detailPartner,
            vm = vm,
            onDismiss = { detailFor = null },
            onChat = {
                detailFor = null
                onOpenChat(detailPartner.id)
            },
            onRemove = {
                removeFor = detailPartner.id
            },
            onHint = { hint = it },
        )
    }
    val removePartner = removeFor?.let { id -> data.partners.firstOrNull { it.id == id } }
    if (removePartner != null) {
        RemovePartnerDialog(
            partner = removePartner,
            vm = vm,
            onDismiss = { removeFor = null },
            onHint = { hint = it },
            onDone = {
                removeFor = null
                detailFor = null
            },
        )
    }

    // 放在所有面板之后：提示要盖在面板上，否则「已同意」「刚发过一句」这类话看不见
    HintOverlay(hint) { hint = null }
    }
}

// ---------------------------------------------------------------- 顶部几块

@Composable
private fun CodeCard(code: String, copied: Boolean, onCopy: () -> Unit) {
    CardBox {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f)) {
                Text("我的邀请码", fontSize = 11.sp, color = Faint)
                Spacer(Modifier.height(5.dp))
                Text(
                    text = code.ifBlank { "还没有身份码" },
                    fontSize = if (code.isBlank()) 15.sp else 24.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = if (code.isBlank()) 0.sp else 2.sp,
                    color = if (code.isBlank()) Muted else BrandDark,
                )
            }
            if (code.isNotBlank()) {
                Text(
                    text = if (copied) "已复制" else "复制",
                    fontSize = 13.sp,
                    color = Brand,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(BrandSoft)
                        .clickable(onClick = onCopy)
                        .padding(horizontal = 12.dp, vertical = 7.dp),
                )
            }
        }
    }
}

@Composable
private fun NoticeRow(latest: String, badge: Int, onClick: () -> Unit) {
    CardBox {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onClick).padding(horizontal = 16.dp, vertical = 13.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(
                Modifier.size(34.dp).clip(RoundedCornerShape(10.dp)).background(BrandSoft),
                contentAlignment = Alignment.Center,
            ) {
                Icon(Icons.Filled.Notifications, contentDescription = null, tint = Brand, modifier = Modifier.size(18.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text("通知", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TextMain)
                Spacer(Modifier.height(3.dp))
                Text(
                    text = latest.ifBlank { "还没有收到消息" },
                    fontSize = 12.sp,
                    color = Faint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (badge > 0) {
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier.clip(CircleShape).background(Danger).padding(horizontal = 7.dp, vertical = 2.dp),
                ) {
                    Text(if (badge > 99) "99+" else "$badge", fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.SemiBold)
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = Faint, modifier = Modifier.size(20.dp))
        }
    }
}

/** 三格：消息 / 通知 / 申请。为 0 的格子是灰的，三样都 0 时整行不出现。 */
@Composable
private fun UnreadChips(messages: Int, notices: Int, requests: Int, onNotices: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .background(wellCard())
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Chip("消息", messages)
        Chip("通知", notices)
        Chip("申请", requests)
        Spacer(Modifier.weight(1f))
        Text(
            "看通知 ›",
            fontSize = 12.sp,
            color = Brand,
            modifier = Modifier.clickable(onClick = onNotices),
        )
    }
}

@Composable
private fun Chip(label: String, count: Int) {
    Text(
        text = "$label $count",
        fontSize = 12.sp,
        color = if (count > 0) BrandDark else Faint,
        fontWeight = if (count > 0) FontWeight.Medium else FontWeight.Normal,
    )
}

@Composable
private fun OutgoingRow(nickname: String, at: String, today: String) {
    // 服务器不在「等对方同意」里下发昵称（对方还没同意，我不该知道他叫什么），
    // 所以这里的 nickname 通常是占位的「对方」。那种情况把整行标题换成「已发送申请」——
    // 否则一列条目全写着「对方」，看起来像数据坏了。
    val showsName = nickname != UNKNOWN_PARTNER_NAME
    val title = if (showsName) nickname else "已发送申请"
    CardBox {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Avatar(name = if (showsName) nickname else "?", color = "#9ca3af", size = 34.dp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(title, fontSize = 15.sp, color = TextMain, fontWeight = FontWeight.Medium)
                    Spacer(Modifier.width(8.dp))
                    Text(chatTimeText(at, today), fontSize = 11.sp, color = Faint)
                }
                Spacer(Modifier.height(3.dp))
                Text("已发送申请 · 等对方在「通知」里同意", fontSize = 12.sp, color = Faint)
            }
        }
    }
}

@Composable
private fun EmptyPartners(hasIdentity: Boolean, waiting: Boolean, onAdd: () -> Unit) {
    CardBox {
        Column(
            Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 26.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text("还没有伙伴", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
            Spacer(Modifier.height(6.dp))
            Text(
                text = when {
                    waiting -> "等对方同意后，就会出现在这里"
                    hasIdentity -> "把邀请码告诉朋友，或者拿对方的身份码加一个"
                    else -> "先去「我的」生成身份码，才能加伙伴"
                },
                fontSize = 12.sp,
                color = Muted,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(16.dp))
            Text(
                "添加伙伴",
                fontSize = 14.sp,
                color = Color.White,
                fontWeight = FontWeight.Medium,
                modifier = Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Brand)
                    .clickable(onClick = onAdd)
                    .padding(horizontal = 22.dp, vertical = 10.dp),
            )
        }
    }
}

// ---------------------------------------------------------------- 伙伴一行

/** 伙伴一行：头像可点、整行可点、右边数字不可点。 */
@Composable
private fun PartnerRowContent(
    partner: Partner,
    today: String,
    unreadChats: Int,
    lastChatText: String,
    lastChatMine: Boolean,
    lastChatAt: String,
    showPoints: Boolean,
    onAvatar: () -> Unit,
    onRow: () -> Unit,
) {
    val status = statusOf(partner)
    // 今天没有任务时不显示「今天还没打卡」、不画空进度条，右边和「未开放」一样写「—」
    val activeText = partnerActiveText(partner)
    val noTasks = !partner.tasksHidden && partner.totalCount <= 0
    CardBox {
        Row(
            Modifier.fillMaxWidth().clickable(onClick = onRow).padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.Top,
        ) {
            Box(Modifier.clickable(onClick = onAvatar)) {
                Avatar(
                    name = partner.nickname,
                    color = partner.avatarColor,
                    size = 44.dp,
                    badge = unreadChats,
                    emoji = partner.avatarEmoji,
                    image = partner.avatarImage,
                )
            }
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        partner.nickname,
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Medium,
                        color = TextMain,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (!partner.tasksHidden) {
                        Spacer(Modifier.width(8.dp))
                        Text("连续 ${partner.streak} 天", fontSize = 11.sp, color = Faint, maxLines = 1)
                        // 积分：自己关着积分、或对方只开放任务时都不显示，不写「0 分」这种假话
                        if (showPoints && !partner.pointsHidden) {
                            Spacer(Modifier.width(6.dp))
                            Text(
                                "积分 ${partner.points?.let { fmtShort(it) } ?: "0"}",
                                fontSize = 11.sp,
                                color = Faint,
                                maxLines = 1,
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    if (lastChatAt.isNotBlank()) {
                        Text(chatTimeText(lastChatAt, today), fontSize = 11.sp, color = Faint)
                    }
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        status.text,
                        fontSize = 12.sp,
                        color = when (status.tone) {
                            PartnerTone.DONE -> Ok
                            PartnerTone.LATE -> Danger
                            PartnerTone.HIDDEN -> Faint
                            else -> Muted
                        },
                    )
                    // 「没开放」和「今天没任务」是两件事，必须说清是前者
                    if (partner.tasksHidden) {
                        Spacer(Modifier.width(8.dp))
                        Text("TA还没开放任务和积分", fontSize = 11.sp, color = Faint)
                    }
                }
                if (!partner.tasksHidden && !noTasks) {
                    Spacer(Modifier.height(7.dp))
                    ProgressBar(done = partner.doneCount, total = partner.totalCount)
                }
                if (lastChatText.isNotBlank()) {
                    Spacer(Modifier.height(7.dp))
                    Text(
                        text = (if (lastChatMine) "你：" else "") + lastChatText,
                        fontSize = 12.sp,
                        color = if (!lastChatMine && unreadChats > 0) TextMain else Muted,
                        fontWeight = if (!lastChatMine && unreadChats > 0) FontWeight.Medium else FontWeight.Normal,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(10.dp))
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    if (partner.tasksHidden || noTasks) "—" else "${partner.doneCount}/${partner.totalCount}",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (partner.tasksHidden || noTasks) Faint else TextMain,
                )
                // 没开放时右边只有一个「—」：积分和打卡时间都没下发，编不出来也不该编；
                // 今天没任务时也一样，不写「今天还没打卡」（没任务无所谓打没打卡）
                if (activeText.isNotBlank()) {
                    Spacer(Modifier.height(3.dp))
                    Text(
                        activeText,
                        fontSize = 10.sp,
                        color = Faint,
                        maxLines = 1,
                    )
                }
            }
        }
    }
}

@Composable
private fun ProgressBar(done: Int, total: Int) {
    val fraction = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
    Box(
        Modifier
            .fillMaxWidth()
            .height(5.dp)
            .clip(RoundedCornerShape(3.dp))
            .background(Line),
    ) {
        Box(
            Modifier
                .fillMaxWidth(fraction)
                .height(5.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(if (fraction >= 1f) Ok else Brand),
        )
    }
}

// ---------------------------------------------------------------- 小件

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextMain)
}

/** 积分小字：整数不带小数点，避免「积分 12.0」。 */
private fun fmtShort(v: Double): String =
    // 必须指定 Locale：阿拉伯语等地区 default 会输出 ١٢.٥，和页面上其它 ASCII 数字混在一起
    if (v == v.toLong().toDouble()) v.toLong().toString() else String.format(java.util.Locale.US, "%.1f", v)
