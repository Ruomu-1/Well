package com.ruomu.well.ui.screen
import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.core.content.ContextCompat
import com.ruomu.well.data.REMINDER_MAX_MINUTES
import com.ruomu.well.data.REMINDER_MIN_MINUTES
import com.ruomu.well.data.REMINDER_PRESET_MINUTES
import com.ruomu.well.domain.clampReminderMinutes
import com.ruomu.well.service.TaskReminder
import com.ruomu.well.ui.sheet.GlassSheet
import com.ruomu.well.ui.sheet.GlassUnsupportedDialog
import com.ruomu.well.ui.sheet.sheetImePadding
import com.ruomu.well.ui.theme.GlassState
import com.ruomu.well.ui.theme.WellSwitch
import com.ruomu.well.ui.theme.GlassBgPreview
import com.ruomu.well.ui.theme.rememberGlassBg

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ruomu.well.domain.SyncState
import com.ruomu.well.data.APP_VERSION
import com.ruomu.well.data.Task
import com.ruomu.well.data.PRIVACY_VERSION
import com.ruomu.well.data.WellStore
import com.ruomu.well.domain.DEFAULT_THEME
import com.ruomu.well.domain.fmtPoints
import com.ruomu.well.domain.glassBlockedByOs
import com.ruomu.well.domain.pointEntries
import com.ruomu.well.domain.pointEntryCount
import com.ruomu.well.domain.WellViewModel
import com.ruomu.well.domain.currentTasks
import com.ruomu.well.domain.normalizeHex
import com.ruomu.well.domain.taskLines
import com.ruomu.well.domain.todayStr
import com.ruomu.well.ui.common.Avatar
import com.ruomu.well.ui.common.HintOverlay
import com.ruomu.well.ui.sheet.AvatarSheet
import com.ruomu.well.ui.sheet.BindSheet
import com.ruomu.well.ui.sheet.CheckLogSheet
import com.ruomu.well.ui.sheet.CodeSheet
import com.ruomu.well.ui.common.CardBox
import com.ruomu.well.ui.common.copySensitive
import com.ruomu.well.ui.sheet.DeleteAccountSheet
import com.ruomu.well.ui.sheet.CurrentTasksSheet
import com.ruomu.well.ui.sheet.LocalTasksSheet
import com.ruomu.well.ui.sheet.AccountSheet
import com.ruomu.well.ui.sheet.LoginSheet
import com.ruomu.well.ui.sheet.MakeupSheet
import com.ruomu.well.ui.sheet.NicknameSheet
import com.ruomu.well.ui.sheet.PasswordSheet
import com.ruomu.well.ui.sheet.PhoneSheet
import com.ruomu.well.ui.sheet.PartnersSheet
import com.ruomu.well.ui.sheet.PointsSheet
import com.ruomu.well.ui.sheet.PrivacySheet
import com.ruomu.well.ui.sheet.ServerSheet
import com.ruomu.well.ui.sheet.ThemeSheet
import com.ruomu.well.ui.sheet.TaskSheet
import com.ruomu.well.ui.sheet.UpdateCenter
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
import com.ruomu.well.ui.theme.hexToColor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 我的页：身份卡 + 补卡入口 + 同步状态。
 *
 * 阶段 4 的定位是「本地优先」：没有身份也能照常记任务，身份只决定能不能同步、
 * 能不能换手机找回。所以这里不放强制登录，只有一排「生成身份码 / 登录」的入口。
 */
@Composable
fun MeScreen(onDataCleared: () -> Unit = {}, onPrivacyRead: () -> Unit = {}) {
    val vm: WellViewModel = viewModel()
    val today = todayStr()
    val makeupCount = vm.makeupItems(today).size
    var makeupOpen by remember { mutableStateOf(false) }
    var loginOpen by remember { mutableStateOf(false) }
    var bindOpen by remember { mutableStateOf(false) }
    var codeOpen by remember { mutableStateOf(false) }
    var passwordOpen by remember { mutableStateOf(false) }
    var phoneOpen by remember { mutableStateOf(false) }
    var serverOpen by remember { mutableStateOf(false) }
    var clearAsk by remember { mutableStateOf(false) }
    var clearError by remember { mutableStateOf("") }
    // 正在清空：按钮变灰、对话框关不掉。不这样的话连点会并发清两次，
    // 点完立刻关框再切页签还会把协程取消在「服务器已清、本机没清」的缝里。
    var clearing by remember { mutableStateOf(false) }
    var accountOpen by remember { mutableStateOf(false) }
    var deleteOpen by remember { mutableStateOf(false) }
    // 切账号失败但**不该**把人踢回登录页的原因（本机那份数据读不出来）
    var switchErr by remember { mutableStateOf("") }
    var policyOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    var avatarOpen by remember { mutableStateOf(false) }
    var nicknameOpen by remember { mutableStateOf(false) }
    var themeOpen by remember { mutableStateOf(false) }
    var glassOpen by remember { mutableStateOf(false) }
    var glassWarn by remember { mutableStateOf(false) }
    var fbErr by remember { mutableStateOf("") }
    var dataPanel by remember { mutableStateOf<DataPanel?>(null) }
    // 从「当前任务」点一条进来编辑时，打开的是同一个任务编辑面板（2026-12-22）
    var editTask by remember { mutableStateOf<Task?>(null) }
    // 复制走系统的 ClipboardManager（要带敏感标记），不再用 Compose 的剪贴板封装
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val focusManager = LocalFocusManager.current
    // 自动检查更新是设备级设置（不跟账号走）：进来读一次，拨动就立刻写回
    var autoUp by remember { mutableStateOf(WellStore.autoUpdate(ctx)) }
    // 服务政策有更新还没看过：已登录不弹窗，只在「我的」页这一行和底部「我的」图标上亮红点。
    // 点开那一行只是打开全文，**不再点开就算同意**——要在全文里滑到最底部、点「我已看完，同意」
    // 才算看过：清红点、把当前版记为已同意，并通知上层的图标红点一起消。
    var privacyNeed by remember { mutableStateOf(!WellStore.privacyAgreed(ctx)) }
    // 轻提示：保存头像 / 昵称 / 主题色 / 服务器地址、补卡后飘一句
    var hint by remember { mutableStateOf<String?>(null) }
    // 任务快结束前提醒（2026-12-22）：设备级开关 + 全局提前分钟数
    var remindOn by remember { mutableStateOf(WellStore.taskRemindOn(ctx)) }
    var remindMin by remember { mutableStateOf(WellStore.taskRemindMinutes(ctx)) }
    var remindMinText by remember { mutableStateOf(remindMin.toString()) }
    // 自定义输入框聚焦状态 + 滚动定位（2026-12-22）：键盘弹出时把输入框和反馈滚到键盘上方
    var remindFocus by remember { mutableStateOf(false) }
    val remindBring = remember { BringIntoViewRequester() }
    var remindPermOk by remember {
        mutableStateOf(
            Build.VERSION.SDK_INT < 33 ||
                ContextCompat.checkSelfPermission(ctx, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val notifyPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
    ) { granted ->
        remindPermOk = granted || Build.VERSION.SDK_INT < 33
        if (granted) {
            remindOn = true
            WellStore.setTaskRemindOn(ctx, true)
            TaskReminder.sync(ctx)
            hint = "任务快结束前会提醒你"
        } else {
            remindOn = false
            WellStore.setTaskRemindOn(ctx, false)
            TaskReminder.sync(ctx)
            hint = "没给通知权限，系统通知发不出来"
        }
    }
    var copied by remember { mutableStateOf(false) }
    // 只亮 2 秒就复位：不复位的话切了账号还写着「已复制」，
    // 而剪贴板里是上一个账号的码，粘出去会加到错的人
    LaunchedEffect(copied) {
        if (copied) {
            delay(2000)
            copied = false
        }
    }

    val tasks = vm.data.tasks
    val checkIns = vm.data.checkIns
    val cycleHistory = vm.data.cycleHistory
    val cycle = vm.data.cycle
    val settle = vm.effectiveSettle()
    // 这些统计每次重组都会遍历所有任务 / 周期日；只在任务、打卡、周期或今天变了时重算（2026-12-22）
    val taskStats = remember(tasks, checkIns, today, settle, cycleHistory, cycle) {
        taskLines(tasks, checkIns, today, settle, cycleHistory = cycleHistory, cycle = cycle)
    }
    val currentTaskItems = remember(tasks, checkIns, today, settle, cycleHistory, cycle) {
        currentTasks(
            tasks = tasks,
            checkIns = checkIns,
            today = today,
            settle = settle,
            cycleHistory = cycleHistory,
            cycle = cycle,
        )
    }
    val pointTotal = vm.pointsSummary(today)

    Column(
        Modifier
            .fillMaxSize()
            // 键盘弹出时让出底部高度：内容区已坐在底部导航栏上面，只需抬「ime − 导航栏高度」，
            // 直接用 imePadding() 会多抬一个导航栏高度，输入框和键盘之间空出一条（2026-12-22）
            .sheetImePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
    ) {
        Spacer(Modifier.height(10.dp))
        Text("我的", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
        Spacer(Modifier.height(4.dp))
        Text("身份、补卡、同步", fontSize = 13.sp, color = Muted)
        Spacer(Modifier.height(18.dp))

        if (!vm.hasIdentity) {
            IdentityEmptyCard(
                onBind = { bindOpen = true },
                onLogin = { loginOpen = true },
            )
        } else {
            IdentityCard(
                nickname = vm.data.profile?.nickname.orEmpty().ifBlank { "我" },
                code = vm.data.profile?.code.orEmpty(),
                hasPassword = vm.hasPassword,
                phone = vm.data.profile?.phone.orEmpty(),
                avatarColor = vm.data.profile?.avatarColor.orEmpty(),
                avatarEmoji = vm.data.profile?.avatarEmoji.orEmpty(),
                avatarImage = vm.data.profile?.avatarImage.orEmpty(),
                copied = copied,
                onCopy = {
                    // 复制到系统剪贴板，并标记为敏感内容（Android 13 的复制预览会打码）
                    copySensitive(ctx, vm.data.profile?.code.orEmpty())
                    copied = true
                },
                onAvatar = { avatarOpen = true },
                onNickname = { nicknameOpen = true },
                onPassword = { passwordOpen = true },
                onPhone = { phoneOpen = true },
            )
            // 同步状态卡已整块删除：连接状态只看伙伴（消息）页右上角那行字，
            // 「配额超限」那条提醒挪进「通知」。这里不再有会自己出现 / 消失的卡片。
        }

        Spacer(Modifier.height(18.dp))
        CardBox {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { makeupOpen = true }
                    .padding(horizontal = 16.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(BrandSoft),
                    contentAlignment = Alignment.Center,
                ) {
                    Text("补", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = Brand)
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("补卡", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TextMain)
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = if (makeupCount > 0) "$makeupCount 条 ›" else "暂时没有",
                    fontSize = 13.sp,
                    fontWeight = if (makeupCount > 0) FontWeight.Medium else FontWeight.Normal,
                    color = if (makeupCount > 0) BrandDark else Faint,
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        CardBox {
            Row(
                Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("数据", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextMain)
                Spacer(Modifier.weight(1f))
                // 「都在本机」写死过：这里明明是「数据存在哪」的说明，
                // 连上服务器、同步成功后服务器也有一份，却一直写「都在本机」——
                // 用户看到这句会以为服务器没存，换手机时才怀疑「是不是没同步」。
                // 按 hasServer + hasIdentity 分两句：填了地址却还没登录身份时服务器上
                // 没有这个人，写「本机 + 服务器」同样是假话——只有真连上服务器且有身份才这么写。
                // 点开后的明细顶部会分别列出「本机 / 服务器」两边实际份量（见 ServerCopyStrip）。
                Text(
                    if (vm.hasServer && vm.hasIdentity) "本机 + 服务器，点开看明细" else "都在本机，点开看明细",
                    fontSize = 11.sp,
                    color = Faint,
                )
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Line))
            DataRow("当前任务", "${currentTaskItems.size} 条") { dataPanel = DataPanel.CURRENT_TASKS }
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Line))
            DataRow("本地任务", "${taskStats.size} 个") { dataPanel = DataPanel.TASKS }
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Line))
            DataRow("打卡记录", "${vm.data.checkIns.size} 条") { dataPanel = DataPanel.CHECKS }
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Line))
            DataRow(
                "积分",
                if (vm.data.pointsEnabled) "${fmtPoints(pointTotal.total)} 分" else "已关闭",
            ) { dataPanel = DataPanel.POINTS }
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Line))
            DataRow("已绑定伙伴", "${vm.data.partners.size} 人") { dataPanel = DataPanel.PARTNERS }
        }

        Spacer(Modifier.height(18.dp))
        CardBox {
            Column(Modifier.padding(16.dp)) {
                if (vm.hasIdentity) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                "让伙伴看我的任务和积分",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextMain,
                            )
                        }
                        WellSwitch(
                            checked = vm.data.share.global,
                            onCheckedChange = { vm.setShareGlobal(it) },
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "只对没单独设置过的伙伴生效；想单独给某个人开或关，去「消息」页点 TA 的头像。",
                        fontSize = 11.sp,
                        color = Faint,
                        lineHeight = 16.sp,
                    )
                    Spacer(Modifier.height(12.dp))
                    Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
                    Spacer(Modifier.height(12.dp))
                }
                // 任务快结束前提醒（2026-12-22）：和伙伴许可同一张卡；本机功能，没登录也能用
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            "任务快结束前提醒",
                            fontSize = 15.sp,
                            fontWeight = FontWeight.Medium,
                            color = TextMain,
                        )
                        // 不写说明小字；只在没给通知权限时保留一条红字提醒
                        if (remindOn && !remindPermOk) {
                            Spacer(Modifier.height(3.dp))
                            Text(
                                "系统通知权限没开，提醒发不出来；到系统设置里允许通知",
                                fontSize = 11.sp,
                                color = Danger,
                                lineHeight = 16.sp,
                            )
                        }
                    }
                    WellSwitch(
                        checked = remindOn,
                        onCheckedChange = { on ->
                            if (on) {
                                val granted = Build.VERSION.SDK_INT < 33 ||
                                    ContextCompat.checkSelfPermission(
                                        ctx,
                                        Manifest.permission.POST_NOTIFICATIONS,
                                    ) == PackageManager.PERMISSION_GRANTED
                                remindPermOk = granted
                                if (granted) {
                                    remindOn = true
                                    WellStore.setTaskRemindOn(ctx, true)
                                    TaskReminder.sync(ctx)
                                    hint = "任务快结束前会提醒你"
                                } else {
                                    // 先向系统要通知权限，允许后在回调里再打开开关
                                    notifyPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                                }
                            } else {
                                remindOn = false
                                WellStore.setTaskRemindOn(ctx, false)
                                TaskReminder.sync(ctx)
                                hint = "已关闭任务提醒"
                            }
                        },
                    )
                }
                if (remindOn) {
                    Spacer(Modifier.height(12.dp))
                    Text("提前多久提醒", fontSize = 12.sp, color = Muted)
                    Spacer(Modifier.height(8.dp))
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        for (m in REMINDER_PRESET_MINUTES) {
                            val selected = remindMin == m
                            Box(
                                Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(if (selected) Brand else Color.Transparent)
                                    .border(1.dp, if (selected) Brand else Line, RoundedCornerShape(10.dp))
                                    .clickable {
                                        val v = clampReminderMinutes(m)
                                        remindMin = v
                                        remindMinText = v.toString()
                                        WellStore.setTaskRemindMinutes(ctx, v)
                                        TaskReminder.sync(ctx)
                                        hint = "提前 $v 分钟提醒"
                                    }
                                    .padding(vertical = 8.dp),
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(
                                    "$m 分",
                                    fontSize = 12.sp,
                                    fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                                    color = if (selected) Color.White else TextMain,
                                )
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    val typedMin = remindMinText.toIntOrNull()
                    val typedValid = typedMin != null && typedMin in REMINDER_MIN_MINUTES..REMINDER_MAX_MINUTES
                    // 输入框聚焦或内容变化时把「自定义」整块（含校验 / 生效反馈）滚到键盘上方（2026-12-22）
                    LaunchedEffect(remindFocus, remindMinText) {
                        if (remindFocus) {
                            delay(260)
                            remindBring.bringIntoView()
                        }
                    }
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .bringIntoViewRequester(remindBring),
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("自定义", fontSize = 12.sp, color = Muted)
                            Spacer(Modifier.width(8.dp))
                            OutlinedTextField(
                                value = remindMinText,
                                onValueChange = { raw ->
                                    val digits = raw.filter { it.isDigit() }.take(4)
                                    remindMinText = digits
                                    val v = digits.toIntOrNull()
                                    if (v != null && v in REMINDER_MIN_MINUTES..REMINDER_MAX_MINUTES) {
                                        remindMin = v
                                        WellStore.setTaskRemindMinutes(ctx, v)
                                        TaskReminder.sync(ctx)
                                    }
                                },
                                singleLine = true,
                                modifier = Modifier
                                    .width(96.dp)
                                    .onFocusChanged { state ->
                                        // 填完收起键盘（失焦）时飘一句，和点档位后的反馈一致（2026-12-22）
                                        val tv = typedMin
                                        if (remindFocus && !state.isFocused && tv != null &&
                                            tv in REMINDER_MIN_MINUTES..REMINDER_MAX_MINUTES
                                        ) {
                                            hint = "提前 $tv 分钟提醒"
                                        }
                                        remindFocus = state.isFocused
                                    },
                                textStyle = TextStyle(fontSize = 14.sp, color = TextMain),
                                // 键盘右下角「完成」：收起键盘并清焦点 → 触发上面失焦的轻提示（2026-12-22）
                                keyboardOptions = KeyboardOptions(
                                    keyboardType = KeyboardType.Number,
                                    imeAction = ImeAction.Done,
                                ),
                                keyboardActions = KeyboardActions(onDone = { focusManager.clearFocus() }),
                                shape = RoundedCornerShape(10.dp),
                                colors = OutlinedTextFieldDefaults.colors(
                                    focusedBorderColor = Brand,
                                    unfocusedBorderColor = Line,
                                    cursorColor = Brand,
                                ),
                            )
                            Spacer(Modifier.width(8.dp))
                            Text("分钟（1–720）", fontSize = 12.sp, color = Muted)
                        }
                        if (remindMinText.isNotEmpty() && !typedValid) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "请填 1–720 之间的整数；填对之前先按上一次的分钟数提醒。",
                                fontSize = 11.sp,
                                color = Danger,
                            )
                        } else if (typedValid && typedMin == remindMin && typedMin !in REMINDER_PRESET_MINUTES) {
                            // 非档位数值的生效反馈（档位数值由上面的胶囊高亮反馈）
                            Spacer(Modifier.height(4.dp))
                            Text(
                                "已生效：提前 $typedMin 分钟提醒",
                                fontSize = 11.sp,
                                color = Ok,
                            )
                        }
                    }
                }
            }
        }

        Spacer(Modifier.height(18.dp))
        CardBox {
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { avatarOpen = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(
                    name = vm.data.profile?.nickname.orEmpty().ifBlank { "我" },
                    color = vm.data.profile?.avatarColor.orEmpty(),
                    size = 36.dp,
                    emoji = vm.data.profile?.avatarEmoji.orEmpty(),
                    image = vm.data.profile?.avatarImage.orEmpty(),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("头像", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TextMain)
                }
                Text("换 ›", fontSize = 13.sp, color = Muted)
            }
            // 图片上传被拒时（空间满了 / 格式不支持）在这里给一行原因，点一下关掉
            if (vm.imageNotice.isNotBlank()) {
                Text(
                    vm.imageNotice,
                    fontSize = 12.sp,
                    color = Danger,
                    lineHeight = 18.sp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clickable { vm.clearImageNotice() }
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                )
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Line))
            val themeHex = normalizeHex(vm.data.profile?.themeColor.orEmpty()) ?: DEFAULT_THEME
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { themeOpen = true }
                    .padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(11.dp))
                        .background(hexToColor(themeHex)),
                )
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("主题色", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TextMain)
                }
                Text("换 ›", fontSize = 13.sp, color = Muted)
            }
            // 液态玻璃：放在头像、主题色下面。整行点开面板调强度与背景，右边开关直接开关。
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Line))
            val glassOn = GlassState.on
            val glassStrength = GlassState.strength
            val glassBg = rememberGlassBg()
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { glassOpen = true }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Box(
                    Modifier
                        .size(36.dp)
                        .clip(RoundedCornerShape(11.dp)),
                    contentAlignment = Alignment.Center,
                ) {
                    GlassBgPreview(glassBg, Modifier.matchParentSize())
                    Box(
                        Modifier
                            .size(14.dp)
                            .clip(CircleShape)
                            .background(Color.White.copy(alpha = 0.82f)),
                    )
                }
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text("液态玻璃", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TextMain)
                    Text(
                        when {
                            glassBlockedByOs(Build.VERSION.SDK_INT) -> "需要 Android 13 及以上 · 这台手机用不了"
                            glassOn -> "已开启 · 强度 $glassStrength% · 点按调样式"
                            else -> "关闭中 · 可调强度与背景"
                        },
                        fontSize = 11.sp,
                        color = Faint,
                        lineHeight = 16.sp,
                    )
                }
                WellSwitch(
                    checked = glassOn,
                    onCheckedChange = { on ->
                        // 低于 Android 13 的系统开不了，弹提示、开关保持关闭
                        if (on && glassBlockedByOs(Build.VERSION.SDK_INT)) {
                            glassWarn = true
                        } else {
                            GlassState.enable(on)
                            WellStore.setGlassOn(ctx, on)
                            hint = if (on) "已开启" else "已关闭"
                        }
                    },
                )
            }
        }

        Spacer(Modifier.height(18.dp))
        CardBox {
            // 问题反馈是**可选**功能（Well-1.0）：只有服务器面板里填了「反馈页地址」才显示这一行，
            // 留空就整行不出现；点开直接打开那个反馈网页，不经过数据服务器，也不用先有身份码
            if (vm.feedbackPage.isNotBlank()) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable {
                            if (!UpdateCenter.openFeedback(ctx, vm.feedbackPage)) {
                                fbErr = "这个反馈页打不开，检查一下地址和网络。"
                            }
                        }
                        .padding(horizontal = 16.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("问题反馈", fontSize = 15.sp, color = TextMain, modifier = Modifier.weight(1f))
                    Text("去网站 ›", fontSize = 13.sp, color = Muted)
                }
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Line))
            }
            // 检查更新 + 自动检查更新（成一行）：
            // 左边「检查更新」+ 自动检查的说明，右边查询状态 + 开关。
            // 点整行（开关以外）立刻手动查一次；开关控制启动时自动查不查。
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { UpdateCenter.check(ctx, vm.updateBase) }
                    .padding(horizontal = 16.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text("检查更新", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TextMain)
                }
                // 右侧那行字跟着状态走：查到新版就直说，已最新也留个记号，没查过才是「查一下」
                val found = UpdateCenter.ui.info
                Text(
                    when {
                        found != null -> "有新版 ${found.versionName}"
                        UpdateCenter.ui.latestName.isNotBlank() -> "已是最新"
                        else -> "查一下 ›"
                    },
                    fontSize = if (found != null) 13.sp else 12.sp,
                    color = if (found != null) Brand else if (UpdateCenter.ui.latestName.isNotBlank()) Faint else Muted,
                )
                Spacer(Modifier.width(8.dp))
                WellSwitch(
                    checked = autoUp,
                    onCheckedChange = {
                        autoUp = it
                        WellStore.setAutoUpdate(ctx, it)
                    },
                )
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Line))
            Row(
                Modifier
                    .fillMaxWidth()
                    // 点这一行只打开全文，同意要在全文里滑到底后点按钮才算
                    .clickable { policyOpen = true }
                    .padding(horizontal = 16.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("服务政策", fontSize = 15.sp, color = TextMain, modifier = Modifier.weight(1f))
                if (privacyNeed) {
                    Box(
                        Modifier
                            .size(7.dp)
                            .clip(CircleShape)
                            .background(Danger),
                    )
                    Spacer(Modifier.width(5.dp))
                }
                Text("看全文 ›", fontSize = 13.sp, color = Muted)
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Line))
            Row(
                Modifier
                    .fillMaxWidth()
                    // 服务器地址不再摆在界面上：普通用户没有服务器可改，看见只会困惑。
                    // 需要改地址的人（自己部署的）长按版本号即可打开。
                    .pointerInput(Unit) { detectTapGestures(onLongPress = { serverOpen = true }) }
                    .padding(horizontal = 16.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("版本", fontSize = 15.sp, color = TextMain, modifier = Modifier.weight(1f))
                Text(APP_VERSION, fontSize = 13.sp, color = Muted)
            }
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Line))
            // 清空数据放在版本下面：它是「这台手机 + 这个账号」的最后一件事，不是日常操作
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { clearAsk = true }
                    .padding(horizontal = 16.dp, vertical = 15.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("清空所有数据", fontSize = 15.sp, color = Danger, modifier = Modifier.weight(1f))
                Text("本机和服务器一起 ›", fontSize = 12.sp, color = Faint)
            }
        }
        if (vm.hasIdentity) {
            Spacer(Modifier.height(18.dp))
            CardBox {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .clickable { accountOpen = true }
                        .padding(horizontal = 16.dp, vertical = 15.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text("账号", fontSize = 15.sp, color = TextMain, modifier = Modifier.weight(1f))
                    Text(
                        vm.currentSlot?.nickname ?: "当前账号",
                        fontSize = 13.sp,
                        color = Muted,
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("切换 ›", fontSize = 13.sp, color = Brand)
                }
            }
        }

        Spacer(Modifier.height(20.dp))
    }

    if (makeupOpen) {
        MakeupSheet(
            items = vm.makeupItems(today),
            vm = vm,
            makeupScore = vm.data.pointsEnabled && vm.data.makeupScore,
            onDismiss = { makeupOpen = false },
            onMakeup = { item, imgs ->
                vm.makeUpCheck(item.task.id, item.date, imgs)
                hint = "已补卡"
            },
        )
    }
    if (bindOpen) {
        BindSheet(
            vm = vm,
            onDismiss = { bindOpen = false },
            onCreated = {
                bindOpen = false
                codeOpen = true
            },
        )
    }
    if (loginOpen) {
        LoginSheet(vm = vm, onDismiss = { loginOpen = false }, onSuccess = { loginOpen = false })
    }
    if (codeOpen) {
        CodeSheet(code = vm.data.profile?.code.orEmpty(), onDismiss = { codeOpen = false })
    }
    if (passwordOpen) {
        PasswordSheet(vm = vm, onDismiss = { passwordOpen = false })
    }
    if (phoneOpen) {
        PhoneSheet(vm = vm, onDismiss = { phoneOpen = false })
    }
    if (serverOpen) {
        ServerSheet(vm = vm, onDismiss = { serverOpen = false }, onSaved = { hint = "已保存" })
    }
    if (avatarOpen) {
        AvatarSheet(vm = vm, onDismiss = { avatarOpen = false }, onSaved = { hint = "已保存" })
    }
    if (nicknameOpen) {
        NicknameSheet(vm = vm, onDismiss = { nicknameOpen = false }, onSaved = { hint = "已保存" })
    }
    if (themeOpen) {
        ThemeSheet(vm = vm, onDismiss = { themeOpen = false }, onSaved = { hint = "已保存" })
    }
    if (glassOpen) {
        GlassSheet(onDismiss = { glassOpen = false }, onHint = { hint = it })
    }
    if (glassWarn) {
        GlassUnsupportedDialog { glassWarn = false }
    }
    if (fbErr.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { fbErr = "" },
            title = { Text("问题反馈", fontSize = 17.sp) },
            text = { Text(fbErr, fontSize = 14.sp, lineHeight = 21.sp, color = Muted) },
            confirmButton = {
                TextButton(onClick = { fbErr = "" }) { Text("知道了", color = Brand) }
            },
        )
    }
    // 检查更新的弹窗不在这里：它挂在主界面（WellApp），因为启动自动查到结果时也要能弹
    // 切账号失败：说清是「本机这份数据坏了」，并给出下一步（别只弹回登录页让人猜）
    if (switchErr.isNotBlank()) {
        AlertDialog(
            onDismissRequest = { switchErr = "" },
            title = { Text("这个账号在本机进不去", fontSize = 17.sp) },
            text = {
                Text(
                    switchErr,
                    fontSize = 14.sp,
                    lineHeight = 21.sp,
                    color = Muted,
                )
            },
            confirmButton = {
                TextButton(onClick = { switchErr = "" }) {
                    Text("知道了", color = Brand)
                }
            },
        )
    }

    if (clearAsk) {
        AlertDialog(
            // 清空中不许关：关掉就看不到结果，界面还会以为你放弃了
            onDismissRequest = { if (!clearing) { clearAsk = false; clearError = "" } },
            title = { Text("清空所有数据") },
            text = {
                Column {
                    Text(
                        if (clearing) "正在等服务器确认…" else
                            "任务、打卡、积分、随手记、番茄钟记录、聊天，本机和服务器上都会删掉，不能恢复。\n" +
                            "身份码、密码、头像和伙伴关系留着，服务器上仍然有你这个账号。",
                        fontSize = 14.sp,
                        color = Muted,
                        lineHeight = 21.sp,
                    )
                    if (clearError.isNotBlank()) {
                        Spacer(Modifier.height(10.dp))
                        Text(clearError, fontSize = 13.sp, color = Danger)
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = !clearing,
                    onClick = {
                        if (clearing) return@TextButton
                        clearing = true
                        clearError = ""
                        // 服务器没清成就不动本机：两边必须一致，否则下次登录又全回来了
                        scope.launch {
                            val err = vm.clearAllData()
                            clearing = false
                            if (err.isEmpty()) {
                                clearAsk = false
                                clearError = ""
                                onDataCleared()
                            } else {
                                clearError = err
                            }
                        }
                    },
                ) { Text(if (clearing) "正在清空…" else "清空", color = if (clearing) Muted else Danger) }
            },
            dismissButton = {
                TextButton(
                    enabled = !clearing,
                    onClick = { clearAsk = false; clearError = "" },
                ) { Text("取消", color = Muted) }
            },
        )
    }

    if (accountOpen) {
        AccountSheet(
            slots = vm.accounts,
            currentId = vm.currentId,
            onPick = { id ->
                accountOpen = false
                // 切账号要先把「坏数据留档」写到磁盘（IO 线程里做），所以走协程
                scope.launch {
                    if (!vm.switchAccount(id)) {
                        // 被别的手机顶下去的账号：通行证已作废，送回登录页重新登录。
                        // 本机那份数据坏掉的：**别登出**，弹一句说清怎么了、去哪儿恢复。
                        if (vm.switchError.isNotBlank()) {
                            switchErr = vm.switchError
                            vm.clearSwitchError()
                        } else {
                            vm.logout()
                        }
                    }
                }
            },
            onAdd = {
                accountOpen = false
                vm.logout()
            },
            onLogout = {
                accountOpen = false
                vm.logout()
            },
            onRemove = { slot -> vm.forgetAccount(slot.id) },
            onDeleteAccount = {
                accountOpen = false
                deleteOpen = true
            },
            onDismiss = { accountOpen = false },
        )
    }

    if (deleteOpen) {
        DeleteAccountSheet(
            vm = vm,
            onDismiss = { deleteOpen = false },
            onDeleted = {
                deleteOpen = false
                // 本机这一份已经删掉、currentId 也清空了：主界面会自然回到登录页
            },
            // 没设过密码的账号走这条：先去设一个，再回来注销（不然注销永远核不过）
            onSetPassword = {
                deleteOpen = false
                passwordOpen = true
            },
        )
    }

    if (policyOpen) {
        PrivacySheet(
            onDismiss = { policyOpen = false },
            // 有未读更新（privacyNeed）：必须滑到最底部，「我已看完，同意」才可点
            requireReadToEnd = privacyNeed,
            confirmLabel = if (privacyNeed) "我已看完，同意" else "我知道了",
            onConfirm = {
                // 不管本地 privacyNeed 是不是已经过期，都写一次并通知上层，避免底部红点残留
                privacyNeed = false
                WellStore.setPrivacyAgreed(ctx, PRIVACY_VERSION)
                onPrivacyRead()
                policyOpen = false
            },
        )
    }

    when (dataPanel) {
        DataPanel.CURRENT_TASKS -> CurrentTasksSheet(
            vm = vm,
            items = currentTaskItems,
            onDismiss = { dataPanel = null },
            onEdit = { editTask = it },
        )
        DataPanel.TASKS -> LocalTasksSheet(
            vm = vm,
            lines = taskStats,
            onDismiss = { dataPanel = null },
            onHint = { hint = it },
        )
        DataPanel.CHECKS -> CheckLogSheet(
            vm = vm,
            entries = pointEntries(
                checkIns = vm.data.checkIns,
                misses = emptyList(),
                tasks = vm.data.tasks,
                settle = settle,
            ),
            total = vm.data.checkIns.size,
            onDismiss = { dataPanel = null },
            onDelete = { checkInId ->
                vm.deleteCheckIn(checkInId)
                hint = "已删除"
            },
        )
        DataPanel.PARTNERS -> PartnersSheet(
            vm = vm,
            partners = vm.data.partners,
            showPoints = vm.data.pointsEnabled,
            onDismiss = { dataPanel = null },
        )
        DataPanel.POINTS -> PointsSheet(
            vm = vm,
            onDismiss = { dataPanel = null },
        )
        null -> Unit
    }

    // 「当前任务」里点一条任务 → 同一个任务编辑面板（2026-12-22）：保存 / 删除后列表和计数即时刷新
    val currentEdit = editTask
    if (currentEdit != null) {
        TaskSheet(
            initial = currentEdit,
            defaultSettle = settle,
            vm = vm,
            onDismiss = { editTask = null },
            onSave = { draft ->
                vm.updateTask(
                    id = currentEdit.id,
                    title = draft.title,
                    kind = draft.kind,
                    color = draft.color,
                    weekdays = draft.weekdays,
                    deadline = draft.deadline,
                    dueDate = draft.dueDate,
                    images = draft.images,
                    cycle = draft.cycle,
                )
                editTask = null
                hint = "已保存"
            },
            onDelete = {
                vm.deleteTask(currentEdit.id)
                editTask = null
                hint = "已删除"
            },
        )
    }

    // 放在所有面板之后：补卡、改头像 / 昵称 / 主题色、保存服务器地址后飘一句
    HintOverlay(hint) { hint = null }
}

/** 「数据」卡片里的一行。 */
@Composable
private fun DataRow(label: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(label, fontSize = 15.sp, color = TextMain, modifier = Modifier.weight(1f))
        Text("$value ›", fontSize = 13.sp, color = Muted)
    }
}

/** 「数据」里点开的是哪一块。 */
private enum class DataPanel { CURRENT_TASKS, TASKS, CHECKS, POINTS, PARTNERS }

// ---------------------------------------------------------------- 卡片

@Composable
private fun IdentityEmptyCard(onBind: () -> Unit, onLogin: () -> Unit) {
    CardBox {
        Column(Modifier.padding(18.dp)) {
            Text("还没有身份", fontSize = 17.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
            Spacer(Modifier.height(6.dp))
            Text(
                "没有身份也能照常记任务，只是换手机带不走。生成一个身份码，任务和打卡就会存一份到服务器。",
                fontSize = 13.sp,
                color = Muted,
                lineHeight = 19.sp,
            )
            Spacer(Modifier.height(14.dp))
            Button(
                onClick = onBind,
                modifier = Modifier.fillMaxWidth().height(46.dp),
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Brand, contentColor = Color.White),
            ) { Text("生成我的身份码", fontSize = 15.sp, fontWeight = FontWeight.Medium) }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onLogin, modifier = Modifier.fillMaxWidth()) {
                Text("我已经有身份码了", fontSize = 14.sp, color = BrandDark)
            }
        }
    }
}

@Composable
private fun IdentityCard(
    nickname: String,
    code: String,
    hasPassword: Boolean,
    phone: String,
    avatarColor: String,
    avatarEmoji: String,
    avatarImage: String,
    copied: Boolean,
    onCopy: () -> Unit,
    onAvatar: () -> Unit,
    onNickname: () -> Unit,
    onPassword: () -> Unit,
    onPhone: () -> Unit,
) {
    CardBox {
        Column(Modifier.padding(18.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onAvatar),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Avatar(name = nickname, color = avatarColor, size = 42.dp, emoji = avatarEmoji, image = avatarImage)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    // 点昵称打开「改昵称」小面板（之前昵称没有修改入口）
                    Row(
                        Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClick = onNickname)
                            .padding(vertical = 2.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(nickname, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = TextMain)
                        Spacer(Modifier.width(6.dp))
                        Text("改 ›", fontSize = 12.sp, color = Brand)
                    }
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (phone.isBlank()) "还没关联手机号，靠身份码进入" else maskPhone(phone),
                        fontSize = 12.sp,
                        color = Faint,
                    )
                }
                Text("换头像 ›", fontSize = 12.sp, color = Brand)
            }
            Spacer(Modifier.height(16.dp))
            Text("身份码", fontSize = 12.sp, color = Faint)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    code,
                    fontSize = 26.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    letterSpacing = 2.sp,
                    color = BrandDark,
                    modifier = Modifier.weight(1f),
                )
                Text(
                    if (copied) "已复制 ✓" else "复制",
                    fontSize = 13.sp,
                    color = Brand,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable(onClick = onCopy)
                        .padding(horizontal = 10.dp, vertical = 6.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onPassword).padding(vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("身份码密码", fontSize = 14.sp, color = TextMain, modifier = Modifier.weight(1f))
                Text(
                    if (hasPassword) "已设置 ›" else "还没设 · 换手机恢复不了",
                    fontSize = 13.sp,
                    color = if (hasPassword) Muted else Danger,
                )
            }
            Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
            Row(
                Modifier.fillMaxWidth().clickable(onClick = onPhone).padding(vertical = 13.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text("手机号", fontSize = 14.sp, color = TextMain, modifier = Modifier.weight(1f))
                Text(
                    if (phone.isBlank()) "未绑定 ›" else maskPhone(phone) + " ›",
                    fontSize = 13.sp,
                    color = Muted,
                )
            }
        }
    }
}

/** 138****8000：界面上不把完整手机号摆在明面上。 */
private fun maskPhone(phone: String): String =
    if (phone.length == 11) phone.substring(0, 3) + "****" + phone.substring(7) else phone
