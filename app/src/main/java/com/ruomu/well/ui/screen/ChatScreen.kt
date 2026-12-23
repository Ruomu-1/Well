package com.ruomu.well.ui.screen
import com.ruomu.well.ui.theme.GlassState
import com.ruomu.well.ui.theme.wellCard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ruomu.well.data.ChatMessage
import com.ruomu.well.data.Partner
import com.ruomu.well.domain.SyncState
import com.ruomu.well.domain.WellViewModel
import com.ruomu.well.domain.chatTimeText
import com.ruomu.well.domain.chatWith
import com.ruomu.well.domain.todayStr
import com.ruomu.well.domain.takeCodePoints
import com.ruomu.well.ui.common.Avatar
import com.ruomu.well.ui.common.HintOverlay
import com.ruomu.well.ui.theme.Bg
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.BrandSoft
import com.ruomu.well.ui.theme.Card
import com.ruomu.well.ui.theme.Danger
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.Line
import com.ruomu.well.ui.theme.Muted
import com.ruomu.well.ui.theme.Ok
import com.ruomu.well.ui.theme.TextMain
import kotlinx.coroutines.launch

/**
 * 和某个伙伴的全屏聊天室（4.11）。
 *
 * 三条规矩：
 * 1. **进来就把这个人的未读标为已读**——所以头像上的红数字在退出去时已经没了；
 * 2. 发出去先上屏，失败就撤掉并说原因，不留「已发出」的假象（[WellViewModel.sendChat] 负责）；
 * 3. 自己的靠右主题色、对方的靠左灰底，每条下面带时间。
 *
 * 用 `WindowInsets.safeDrawing` 一次盖住状态栏、导航栏和键盘：
 * 键盘弹起时消息列表变矮、输入框跟着上去，不会被挡住。
 */
@Composable
fun ChatScreen(
    partner: Partner,
    draft: String,
    onDraft: (String) -> Unit,
    onBack: () -> Unit,
) {
    val vm: WellViewModel = viewModel()
    val today = todayStr()
    val lines = chatWith(vm.data, partner.id)
    // 草稿由外面持有并落盘（见 WellApp / UiState）：进程被系统回收再回来，没发出去的字还在。
    // 只放在这里用 rememberSaveable 实测不恢复，页面回来时是空的（真机复现后改的）。
    val text = draft
    var sending by remember { mutableStateOf(false) }
    var hint by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()
    val listState = rememberLazyListState()
    val keyboard = LocalSoftwareKeyboardController.current

    // 顶栏右上角的连接状态：和「消息」页同一口径——
    // 只看 syncState 不够（sync 不是常驻的），还要看 3 秒一轮 poll 的掉线标记 pollOffline。
    var connected by remember { mutableStateOf(vm.syncState == SyncState.OK) }
    LaunchedEffect(vm.syncState) {
        when (vm.syncState) {
            SyncState.OK -> connected = true
            SyncState.ERROR, SyncState.OFF -> connected = false
            // 同步进行中保持原值：否则正常推一次时这行字会闪一下红
            SyncState.SYNCING -> Unit
        }
    }
    val live = connected && !vm.pollOffline

    // 进聊天页先轻拉一次：3 秒循环本来也会拉，这里让刚点进来那一下不掉队
    LaunchedEffect(partner.id) { vm.pollNow() }

    // 停在聊天页时新到的消息也要标已读：只按 partner.id 触发的话，
    // 后面同步下来的消息一直是未读，退出去红点又亮起来
    LaunchedEffect(partner.id, lines.size) { vm.markChatRead(partner.id) }
    LaunchedEffect(lines.size) {
        if (lines.isNotEmpty()) listState.animateScrollToItem(lines.lastIndex)
    }

    fun send() {
        val body = text.trim()
        if (body.isEmpty() || sending) return
        sending = true
        scope.launch {
            val err = vm.sendChat(partner.id, body)
            sending = false
            if (err.isEmpty()) {
                onDraft("")
                keyboard?.hide()
            } else {
                hint = err
            }
        }
    }

    // 液态玻璃开着时透明，露出 GlassRoot 的整屏渐变
    Box(
        Modifier
            .fillMaxSize()
            .then(if (GlassState.on) Modifier else Modifier.background(Bg))
            .windowInsetsPadding(WindowInsets.safeDrawing)
            .imePadding(),
    ) {
        Column(Modifier.fillMaxSize()) {
            // 顶栏
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(wellCard())
                    .padding(horizontal = 8.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(38.dp)
                        .clip(CircleShape)
                        .clickable(onClick = onBack),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回", tint = TextMain, modifier = Modifier.size(21.dp))
                }
                Avatar(name = partner.nickname, color = partner.avatarColor, size = 36.dp, emoji = partner.avatarEmoji, image = partner.avatarImage)
                Spacer(Modifier.width(10.dp))
                Column(Modifier.weight(1f)) {
                    Text(partner.nickname, fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
                    if (!partner.tasksHidden) {
                        Spacer(Modifier.height(2.dp))
                        Text("连续 ${partner.streak} 天", fontSize = 11.sp, color = Faint)
                    }
                }
                // 右上角：服务器连接情况。三态同消息页；长按立刻重连（单击不反应，避免误触）
                Spacer(Modifier.width(6.dp))
                Text(
                    when {
                        !vm.hasServer -> "未配置服务器"
                        live -> "已连接服务器"
                        else -> "未连接服务器"
                    },
                    fontSize = 12.sp,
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
                                hint = "还没填服务器地址：长按「我的 → 版本」填上服务器地址"
                            }
                        })
                    },
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Line))

            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                state = listState,
                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (lines.isEmpty()) {
                    item {
                        Text(
                            "还没聊过。说句话试试，比如约个时间一起打卡。",
                            fontSize = 12.sp,
                            color = Faint,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.fillMaxWidth().padding(top = 40.dp, start = 24.dp, end = 24.dp),
                            lineHeight = 19.sp,
                        )
                    }
                }
                items(lines, key = { it.id }) { m ->
                    Bubble(m, partner, today)
                }
            }

            // 输入区
            Row(
                Modifier
                    .fillMaxWidth()
                    .background(wellCard())
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                OutlinedTextField(
                    value = text,
                    // 按码点截：按 UTF-16 截会把最后一个 emoji 切成半个
                    onValueChange = { onDraft(it.takeCodePoints(200)) },
                    modifier = Modifier.weight(1f),
                    placeholder = { Text("说点什么…", fontSize = 14.sp, color = Faint) },
                    maxLines = 4,
                    shape = RoundedCornerShape(14.dp),
                    textStyle = androidx.compose.ui.text.TextStyle(fontSize = 15.sp),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                    keyboardActions = KeyboardActions(onSend = { send() }),
                    colors = OutlinedTextFieldDefaults.colors(
                        focusedBorderColor = Brand,
                        unfocusedBorderColor = Line,
                        cursorColor = Brand,
                    ),
                )
                Spacer(Modifier.width(8.dp))
                Box(
                    Modifier
                        .height(46.dp)
                        .widthIn(min = 60.dp)
                        .clip(RoundedCornerShape(13.dp))
                        .background(if (text.isBlank() || sending) Brand.copy(alpha = 0.35f) else Brand)
                        .clickable(enabled = text.isNotBlank() && !sending) { send() },
                    contentAlignment = Alignment.Center,
                ) {
                    Text("发送", fontSize = 14.sp, color = Color.White, fontWeight = FontWeight.Medium)
                }
            }
        }

        HintOverlay(hint) { hint = null }
    }
}

@Composable
private fun Bubble(m: ChatMessage, partner: Partner, today: String) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (m.mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        if (!m.mine) {
            Avatar(name = partner.nickname, color = partner.avatarColor, size = 30.dp, emoji = partner.avatarEmoji, image = partner.avatarImage)
            Spacer(Modifier.width(8.dp))
        }
        Column(horizontalAlignment = if (m.mine) Alignment.End else Alignment.Start) {
            Box(
                Modifier
                    .widthIn(max = 250.dp)
                    .clip(
                        RoundedCornerShape(
                            topStart = 14.dp,
                            topEnd = 14.dp,
                            bottomStart = if (m.mine) 14.dp else 4.dp,
                            bottomEnd = if (m.mine) 4.dp else 14.dp,
                        ),
                    )
                    .background(if (m.mine) Brand else wellCard())
                    .padding(horizontal = 12.dp, vertical = 9.dp),
            ) {
                Text(
                    m.text,
                    fontSize = 14.sp,
                    color = if (m.mine) Color.White else TextMain,
                    lineHeight = 20.sp,
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(chatTimeText(m.at, today), fontSize = 10.sp, color = Faint)
        }
        if (m.mine) {
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier.size(30.dp).clip(CircleShape).background(BrandSoft),
                contentAlignment = Alignment.Center,
            ) {
                Text("我", fontSize = 11.sp, color = Brand, fontWeight = FontWeight.Medium)
            }
        }
    }
}
