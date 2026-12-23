package com.ruomu.well.ui.sheet
import com.ruomu.well.ui.theme.glassSurface
import com.ruomu.well.ui.theme.GlassState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruomu.well.domain.AccountSlot
import com.ruomu.well.domain.DeleteScope
import com.ruomu.well.domain.WellViewModel
import com.ruomu.well.domain.deleteScopeOf
import com.ruomu.well.domain.serverUrlErrorText
import com.ruomu.well.domain.takeCodePoints
import com.ruomu.well.ui.common.Avatar
import com.ruomu.well.ui.common.copySensitive
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.BrandDark
import com.ruomu.well.ui.theme.BrandSoft
import com.ruomu.well.ui.theme.Danger
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.Line
import com.ruomu.well.ui.theme.Muted
import com.ruomu.well.ui.theme.Ok
import com.ruomu.well.ui.theme.TextMain
import com.ruomu.well.ui.theme.FieldBg
import kotlinx.coroutines.launch

/**
 * 身份相关的几个面板：登录 / 生成身份码 / 看身份码 / 设密码 / 绑手机号 / 改服务器地址。
 *
 * 全部套 [AppSheet] 外壳（应用内自绘，不用系统对话框），键盘弹起时保存按钮固定在底部，
 * 不会被键盘顶走——这是在 Android 10 真机上踩过的坑。
 */

// ---------------------------------------------------------------- 登录

@Composable
fun LoginSheet(vm: WellViewModel, onDismiss: () -> Unit, onSuccess: () -> Unit) {
    var byPhone by remember { mutableStateOf(false) }
    var account by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    AppSheet(onDismiss = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            SheetTitle("用已有身份进入", "换手机、重装、清过数据，都靠身份码 + 密码把任务和打卡拿回来。")
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SegButton("身份码", selected = !byPhone, Modifier.weight(1f)) {
                    byPhone = false; account = ""; error = ""
                }
                SegButton("手机号", selected = byPhone, Modifier.weight(1f)) {
                    byPhone = true; account = ""; error = ""
                }
            }
            Spacer(Modifier.height(14.dp))
            SheetField(
                label = if (byPhone) "手机号" else "身份码",
                value = account,
                onValueChange = { raw ->
                    account = if (byPhone) raw.filter { it.isDigit() }.take(11)
                    else com.ruomu.well.data.Identity.normalizeCode(raw)
                    error = ""
                },
                placeholder = if (byPhone) "13800000000" else "K7M2QP4X",
                keyboardType = if (byPhone) KeyboardType.Number else KeyboardType.Ascii,
                monospace = !byPhone,
            )
            Spacer(Modifier.height(10.dp))
            SheetField(
                label = "密码",
                value = password,
                onValueChange = { password = it; error = "" },
                placeholder = "至少 6 位",
                keyboardType = KeyboardType.Password,
                isPassword = true,
            )
            if (error.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(error, fontSize = 13.sp, color = Danger)
            }
            Spacer(Modifier.height(8.dp))
        }
        SheetFooter {
            PrimaryButton(
                text = if (vm.busy) "正在核对…" else "登录并恢复",
                enabled = !vm.busy && account.length >= (if (byPhone) 11 else 8) && password.length >= 6,
            ) {
                scope.launch {
                    val err = if (byPhone) vm.loginWithPhone(account, password) else vm.loginWithCode(account, password)
                    if (err.isBlank()) onSuccess() else error = err
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 生成身份码

@Composable
fun BindSheet(vm: WellViewModel, onDismiss: () -> Unit, onCreated: (String) -> Unit) {
    var nickname by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val mismatch = confirm.isNotEmpty() && confirm != password

    AppSheet(onDismiss = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            SheetTitle(
                "生成我的身份码",
                "身份码即账号，可绑定手机号（可选），可使用身份码+密码或手机号+密码登录。",
            )
            Spacer(Modifier.height(14.dp))
            SheetField("昵称", nickname, { nickname = it.takeCodePoints(12); error = "" }, "不填就叫「我」")
            Spacer(Modifier.height(10.dp))
            SheetField("手机号（可选）", phone, { phone = it.filter { c -> c.isDigit() }.take(11); error = "" }, "绑了多一条找回路径", KeyboardType.Number)
            Spacer(Modifier.height(10.dp))
            SheetField("密码", password, { password = it; error = "" }, "至少 6 位", KeyboardType.Password, isPassword = true)
            Spacer(Modifier.height(10.dp))
            SheetField("再输一次", confirm, { confirm = it; error = "" }, "两次要一样", KeyboardType.Password, isPassword = true)
            if (mismatch) {
                Spacer(Modifier.height(8.dp))
                Text("两次密码不一样", fontSize = 13.sp, color = Danger)
            }
            if (error.isNotBlank()) {
                Spacer(Modifier.height(8.dp))
                Text(error, fontSize = 13.sp, color = Danger)
            }
            Spacer(Modifier.height(8.dp))
        }
        SheetFooter {
            PrimaryButton(
                text = if (vm.busy) "正在登记…" else "生成身份码",
                enabled = !vm.busy && password.length >= 6 && password == confirm,
            ) {
                scope.launch {
                    val err = vm.createIdentity(nickname, phone, password)
                    if (err.isBlank()) onCreated(vm.data.profile?.code.orEmpty()) else error = err
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 看身份码

@Composable
fun CodeSheet(code: String, onDismiss: () -> Unit) {
    // 不用 Compose 自带的剪贴板封装，改走 copySensitive，
    // 和「我的」页复制身份码同一个入口——Android 13+ 的系统剪贴板预览会打码、不进输入法历史
    val ctx = LocalContext.current
    var copied by remember { mutableStateOf(false) }

    AppSheet(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            SheetTitle("我的身份码", "换手机、重装、清数据，都靠它回来。现在先记下来。")
            Spacer(Modifier.height(16.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .background(BrandSoft)
                    .padding(vertical = 20.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    code,
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    fontFamily = FontFamily.Monospace,
                    color = BrandDark,
                )
            }
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(
                    onClick = {
                        copySensitive(ctx, code)
                        copied = true
                    },
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandSoft, contentColor = BrandDark),
                ) { Text(if (copied) "已复制 ✓" else "复制身份码", fontSize = 14.sp) }
                Button(
                    onClick = onDismiss,
                    modifier = Modifier.weight(1f),
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Brand, contentColor = androidx.compose.ui.graphics.Color.White),
                ) { Text("我记好了", fontSize = 14.sp) }
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "密码不在这里显示。真忘了密码，只能在这台手机上重新设一个。",
                fontSize = 12.sp,
                color = Faint,
            )
            Spacer(Modifier.height(10.dp))
        }
    }
}

// ---------------------------------------------------------------- 设密码

@Composable
fun PasswordSheet(vm: WellViewModel, onDismiss: () -> Unit) {
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()

    AppSheet(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            SheetTitle(
                if (vm.hasPassword) "改身份码密码" else "设一个身份码密码",
                if (vm.hasPassword) "改完以后，用身份码登录就要新密码。"
                else "没有密码的身份，换手机就没法恢复了。现在就设一个。",
            )
            Spacer(Modifier.height(14.dp))
            SheetField("新密码", password, { password = it; error = "" }, "至少 6 位", KeyboardType.Password, isPassword = true)
            Spacer(Modifier.height(10.dp))
            SheetField("再输一次", confirm, { confirm = it; error = "" }, "两次要一样", KeyboardType.Password, isPassword = true)
            if (error.isNotBlank()) {
                Spacer(Modifier.height(8.dp)); Text(error, fontSize = 13.sp, color = Danger)
            }
            Spacer(Modifier.height(8.dp))
        }
        SheetFooter {
            PrimaryButton(
                text = if (vm.busy) "正在保存…" else "保存",
                enabled = !vm.busy && password.length >= 6 && password == confirm,
            ) {
                scope.launch {
                    val err = vm.setPassword(password)
                    // 保存成功自动关闭面板
                    if (err.isBlank()) onDismiss() else error = err
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 手机号

@Composable
fun PhoneSheet(vm: WellViewModel, onDismiss: () -> Unit) {
    var phone by remember { mutableStateOf(vm.data.profile?.phone.orEmpty()) }
    var error by remember { mutableStateOf("") }
    var done by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    AppSheet(onDismiss = onDismiss) {
        Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
            SheetTitle("手机号", "绑了手机号，可以用「手机号 + 密码」进来，多一条找回路径。清空就是解绑。")
            Spacer(Modifier.height(14.dp))
            SheetField(
                "手机号",
                phone,
                { phone = it.filter { c -> c.isDigit() }.take(11); error = ""; done = false },
                "11 位手机号",
                KeyboardType.Number,
            )
            if (error.isNotBlank()) {
                Spacer(Modifier.height(8.dp)); Text(error, fontSize = 13.sp, color = Danger)
            }
            if (done) {
                Spacer(Modifier.height(8.dp)); Text("存好了", fontSize = 13.sp, color = Ok)
            }
            Spacer(Modifier.height(8.dp))
        }
        SheetFooter {
            PrimaryButton(
                text = if (vm.busy) "正在保存…" else "保存",
                enabled = !vm.busy && (phone.isEmpty() || phone.length == 11),
            ) {
                scope.launch {
                    val err = vm.setPhone(phone)
                    if (err.isBlank()) done = true else error = err
                }
            }
        }
    }
}

// ---------------------------------------------------------------- 服务器地址

/**
 * [onSaved]：地址保存成功后回调（页面层用它飘一句「已保存」）。
 * 单独一个回调、不在 onDismiss 里写：点遮罩 / 返回键也会走 onDismiss，那不是保存成功。
 */
@Composable
fun ServerSheet(vm: WellViewModel, onDismiss: () -> Unit, onSaved: () -> Unit = {}) {
    // 只显示**你自己填过的**地址：没配过就是空的。
    // 以前这里预填默认地址，一个从没配过服务器的人打开面板会看到一串真实地址，
    // 以为 App 已经连着某台机器。
    // 空地址 = 单机模式（不再有「数据线默认地址」这回事）。
    var url by remember { mutableStateOf(vm.data.serverUrl) }
    var urlError by remember { mutableStateOf("") }
    // 更新站点（Well-1.0）：第二行，空 = 未配置（检查更新不发请求，界面提示来填）。
    // 反馈页地址：第三行，**选填**，留空就不显示「我的 → 问题反馈」入口，不影响检查更新。
    // 应用不内置任何站点，更新站点、版本清单、详情页、反馈页全部由使用者自己搭建。
    // 三个地址的校验错误**分开**存：共用一个 error 会让「改上面那行」把下面那行的提示擦掉。
    var update by remember { mutableStateOf(vm.data.updateBase) }
    var updateError by remember { mutableStateOf("") }
    var feedback by remember { mutableStateOf(vm.data.feedbackPage) }
    var feedbackError by remember { mutableStateOf("") }

    AppSheet(onDismiss = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState()),
        ) {
            Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
                // 只留标题、输入框、按钮：说明文字全部去掉。
                // 这个面板本身是给自建服务器的人留的入口（长按「我的 → 版本」），
                // 普通用户看不到，写一堆解释只会让人以为「要自己配一台电脑」。
                Spacer(Modifier.height(6.dp))
                Text("服务器地址", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
                Spacer(Modifier.height(14.dp))
                SheetField("输入服务器地址", url, { url = it.trim(); urlError = "" }, "", KeyboardType.Uri)
                if (urlError.isNotBlank()) {
                    Spacer(Modifier.height(8.dp)); Text(urlError, fontSize = 13.sp, color = Danger)
                }
                Spacer(Modifier.height(10.dp))
                // 保存后不再由界面补 syncNow：setServerUrl 自己会按新地址推一次
                //（并把时间戳占住，避免和 startSync 的首推撞成两个请求）。
                PrimaryButton("保存并同步", enabled = !vm.busy) {
                    if (vm.setServerUrl(url)) {
                        onDismiss()
                        onSaved()
                    } else {
                        // 两种错分开提示：格式没写对、和「填了手机自己的地址」
                        // 改法完全不同——后者要换成服务器地址，提示必须直说。
                        urlError = serverUrlErrorText(url)
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text("更新站点地址（可选）", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
                Spacer(Modifier.height(14.dp))
                SheetField(
                    "输入更新站点地址",
                    update,
                    { update = it.trim(); updateError = "" },
                    "",
                    KeyboardType.Uri,
                )
                if (updateError.isNotBlank()) {
                    Spacer(Modifier.height(8.dp)); Text(updateError, fontSize = 13.sp, color = Danger)
                }
                Spacer(Modifier.height(10.dp))
                PrimaryButton("保存更新站点地址", enabled = !vm.busy) {
                    if (vm.setUpdateBase(update)) {
                        onDismiss()
                        onSaved()
                    } else {
                        // 下载安装那条链路只认 https（见 downloadUrlAllowed）
                        updateError = "地址要写成 https://域名 的样子，比如 https://well.example.com"
                    }
                }
                Spacer(Modifier.height(22.dp))
                Text("反馈页地址（可选）", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
                Spacer(Modifier.height(14.dp))
                SheetField(
                    "输入反馈页地址",
                    feedback,
                    { feedback = it.trim(); feedbackError = "" },
                    "",
                    KeyboardType.Uri,
                )
                if (feedbackError.isNotBlank()) {
                    Spacer(Modifier.height(8.dp)); Text(feedbackError, fontSize = 13.sp, color = Danger)
                }
                Spacer(Modifier.height(10.dp))
                PrimaryButton("保存反馈页地址", enabled = !vm.busy) {
                    if (vm.setFeedbackPage(feedback)) {
                        onDismiss()
                        onSaved()
                    } else {
                        feedbackError = "地址要写成 https://域名/页面 的样子，比如 https://well.example.com/feedback.html"
                    }
                }
                Spacer(Modifier.height(10.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- 共用小件

@Composable
internal fun SheetTitle(title: String, hint: String) {
    Text(title, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
    Spacer(Modifier.height(6.dp))
    Text(hint, fontSize = 13.sp, color = Muted, lineHeight = 19.sp)
}

@Composable
internal fun SheetField(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    placeholder: String,
    keyboardType: KeyboardType = KeyboardType.Text,
    isPassword: Boolean = false,
    monospace: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onValueChange,
        label = { Text(label, fontSize = 13.sp) },
        placeholder = { Text(placeholder, fontSize = 14.sp, color = Faint) },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(12.dp),
        textStyle = androidx.compose.ui.text.TextStyle(
            fontSize = 16.sp,
            fontFamily = if (monospace) FontFamily.Monospace else FontFamily.Default,
            letterSpacing = if (monospace) 2.sp else 0.sp,
        ),
        visualTransformation = if (isPassword) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = Brand,
            unfocusedBorderColor = Line,
            focusedLabelColor = Brand,
            unfocusedLabelColor = Muted,
            cursorColor = Brand,
        ),
    )
}

@Composable
internal fun SheetFooter(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().padding(horizontal = 20.dp)) {
        Spacer(Modifier.height(4.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
        Spacer(Modifier.height(12.dp))
        content()
        Spacer(Modifier.height(10.dp))
    }
}

@Composable
internal fun PrimaryButton(text: String, enabled: Boolean, onClick: () -> Unit) {
    // 液态玻璃：开启时按钮变成品牌色玻璃块，按下压扁、松手弹簧回弹；
    // 关着时还是原来的实心品牌色按钮。
    if (GlassState.on) {
        val src = remember { MutableInteractionSource() }
        val pressed by src.collectIsPressedAsState()
        val press by animateFloatAsState(
            targetValue = if (pressed && enabled) 1f else 0f,
            animationSpec = spring(dampingRatio = 0.55f, stiffness = 620f),
            label = "primaryPress",
        )
        val sc = GlassState.params.pressScale
        Box(
            Modifier
                .fillMaxWidth()
                .height(50.dp)
                .graphicsLayer {
                    scaleX = 1f + sc * 1.0f * press
                    scaleY = 1f - sc * 1.4f * press
                    alpha = if (enabled) 1f else 0.55f
                }
                .glassSurface(
                    corner = 13.dp,
                    tint = Brand,
                    tintAlpha = if (enabled) 0.80f else 0.32f,
                )
                .clickable(
                    enabled = enabled,
                    interactionSource = src,
                    indication = null,
                    role = Role.Button,
                    onClick = onClick,
                ),
            contentAlignment = Alignment.Center,
        ) {
            Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = androidx.compose.ui.graphics.Color.White)
        }
        return
    }
    Button(
        onClick = onClick,
        enabled = enabled,
        modifier = Modifier.fillMaxWidth().height(50.dp),
        shape = RoundedCornerShape(13.dp),
        colors = ButtonDefaults.buttonColors(
            containerColor = Brand,
            contentColor = androidx.compose.ui.graphics.Color.White,
            disabledContainerColor = androidx.compose.ui.graphics.Color(0xFFD8DBE3),
            disabledContentColor = androidx.compose.ui.graphics.Color.White,
        ),
    ) {
        Text(text, fontSize = 15.sp, fontWeight = FontWeight.Medium)
    }
}

@Composable
internal fun SegButton(text: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier
            .clip(RoundedCornerShape(11.dp))
            .background(if (selected) BrandSoft else FieldBg)
            .clickable(onClick = onClick)
            .padding(vertical = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = 14.sp,
            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
            color = if (selected) BrandDark else Muted,
        )
    }
}

// ---------------------------------------------------------------- 账号

/**
 * 账号面板：看这台手机上有哪几个账号、切过去、加一个、退出当前。
 *
 * 「切换」不联网：每个账号的数据都在本机各存一份，切过去立刻能用；
 * 切完再同步，服务器那边对应账号的数据也会补上。
 */
@Composable
fun AccountSheet(
    slots: List<AccountSlot>,
    currentId: String,
    onPick: (String) -> Unit,
    onAdd: () -> Unit,
    onLogout: () -> Unit,
    onRemove: (AccountSlot) -> Unit,
    onDeleteAccount: () -> Unit,
    onDismiss: () -> Unit,
) {
    var removeAsk by remember { mutableStateOf<AccountSlot?>(null) }
    AppSheet(onDismiss = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            SheetTitle("账号", "这台手机上可以放好几个账号，各记各的，互不影响。")
            Spacer(Modifier.height(14.dp))
            Column {
                slots.forEach { slot ->
                    val current = slot.id == currentId
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable { onPick(slot.id) }
                            .padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Avatar(
                            name = slot.nickname,
                            color = slot.avatarColor,
                            size = 40.dp,
                            emoji = slot.avatarEmoji,
                            image = slot.avatarImage,
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                slot.nickname,
                                fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                color = TextMain,
                            )
                            Spacer(Modifier.height(2.dp))
                            Text(
                                slot.code.ifBlank { "—" },
                                fontSize = 12.sp,
                                color = Faint,
                                fontFamily = FontFamily.Monospace,
                            )
                        }
                        Text(
                            when {
                                current -> "正在用"
                                slot.needLogin -> "要重新登录"
                                else -> "切过去"
                            },
                            fontSize = 13.sp,
                            color = when {
                                current -> Ok
                                slot.needLogin -> Danger
                                else -> Brand
                            },
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "移除",
                            fontSize = 12.sp,
                            color = Faint,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { removeAsk = slot }
                                .padding(horizontal = 6.dp, vertical = 4.dp),
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
            Spacer(Modifier.height(12.dp))
            PrimaryButton("添加一个账号", enabled = true) { onAdd() }
            Spacer(Modifier.height(4.dp))
            Text(
                "添加会回到登录页，用另一个身份码登录，或者生成一个新的。这个账号的数据不会被动。",
                fontSize = 12.sp,
                color = Faint,
                lineHeight = 18.sp,
            )
            Spacer(Modifier.height(8.dp))
            TextButtonRow("退出当前账号", onClick = onLogout)
            Spacer(Modifier.height(4.dp))
            // 注销是「连人带记录一起删」，和上面的「退出 / 移除」是两件事：
            // 退出只清本机这份「现在是谁」，移除只删这台手机上的副本，服务器上都还在。
            TextButtonRow("注销这个账号（不可恢复）", danger = true, onClick = onDeleteAccount)
            Spacer(Modifier.height(12.dp))
        }
    }

    val ask = removeAsk
    if (ask != null) {
        AlertDialog(
            onDismissRequest = { removeAsk = null },
            title = { Text("从这台手机上移除「${ask.nickname}」", fontSize = 17.sp) },
            text = {
                Text(
                    "只删这台手机上这一份，服务器上那个账号和它的数据都还在，" +
                        "以后用身份码「${ask.code.ifBlank { "—" }}」+ 密码还能登回来。\n" +
                        "这台手机上还没同步上去的打卡会一起没了。",
                    fontSize = 14.sp,
                    color = Muted,
                    lineHeight = 21.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    onRemove(ask)
                    removeAsk = null
                }) { Text("移除", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { removeAsk = null }) { Text("算了", color = Muted) }
            },
        )
    }
}

@Composable
private fun TextButtonRow(text: String, danger: Boolean = false, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, fontSize = 14.sp, color = if (danger) Danger else Muted)
    }
}

// ---------------------------------------------------------------- 注销账号

/**
 * 注销账号：服务器上真的删掉这个身份，不可恢复。
 *
 * 为什么还要输密码：注销是终局操作，不能只凭「手机在手上、App 开着」就执行——
 * 手机借给别人、没锁屏的时候，这一步必须再确认一次是本人。
 * 密码由服务器核对（客户端不拿本地散列做判断：本机数据能被改，服务器上的才算）。
 */
@Composable
fun DeleteAccountSheet(
    vm: WellViewModel,
    onDismiss: () -> Unit,
    onDeleted: () -> Unit,
    onSetPassword: () -> Unit = {},
) {
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    /**
     * 纯单机账号（一次都没连过服务器）：服务器上压根没有这份身份，
     * 「由服务器核对密码」这条路不存在，本机那份散列又可能已经坏了。
     * 所以这一步只是「再确认一次」，输入什么都行（6 位以上）——政策第七节是这么写的，
     * 界面上也不能写「请输入密码」。
     */
    val localOnly = deleteScopeOf(vm.data) == DeleteScope.LocalOnly
    // 这个账号根本没有密码：服务器只认「散列对得上」才肯删，没有散列就永远核对不过，
    // 面板上再让人输密码就是一条死路。改成明说原因 + 给「先去设密码」的出口。
    //
    // **`&& !localOnly` 不能少**：纯单机 + 从没设过密码的账号原来会落进
    // 「先设一个密码再回来注销」那条路，可它根本不需要密码——政策第七节承诺的是随便输 6 位就能删。
    // 也就是说，那条承诺在「典型场景」（单机用了半年、从没设过密码）里原来是不成立的。
    val needPwFirst = !vm.hasPassword && !localOnly

    AppSheet(onDismiss = onDismiss, dismissEnabled = !vm.busy) {
        Column(
            Modifier
                .fillMaxWidth()
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            SheetTitle(
                "注销这个账号",
                "注销之后，这个身份码就再也登不回来了。和「清空数据」「退出登录」都不一样。",
            )
            Spacer(Modifier.height(14.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(Danger.copy(alpha = 0.08f))
                    .padding(14.dp),
            ) {
                Column {
                    Text("会被删掉", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Danger)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "身份码、昵称、手机号、密码、头像；全部任务、打卡、积分、随手记；" +
                            "与伙伴的聊天和通知；伙伴关系（对方那边也会一并消失）。" +
                            // 反馈走自建的更新与反馈站点，这台数据服务器上没有这一项
                            "你在反馈页面提交过的反馈不在这台服务器上，不会跟着删。",
                        fontSize = 12.sp,
                        color = TextMain,
                        lineHeight = 19.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    Text("不会动", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = Ok)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "别人自己的任务和打卡。注销是删掉你这个人，不是删掉别人的账本。",
                        fontSize = 12.sp,
                        color = TextMain,
                        lineHeight = 19.sp,
                    )
                }
            }
            Spacer(Modifier.height(14.dp))
            if (needPwFirst) {
                Box(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(Danger.copy(alpha = 0.08f))
                        .padding(14.dp),
                ) {
                    Text(
                        "这个账号还没设过密码。注销要核对一次密码才能确认是本人，" +
                            "所以先在下面设一个，再回来注销。",
                        fontSize = 13.sp,
                        color = TextMain,
                        lineHeight = 20.sp,
                    )
                }
                Spacer(Modifier.height(12.dp))
            } else {
                SheetField(
                    label = if (localOnly) "再次输入以确认" else "输入密码确认",
                    value = password,
                    onValueChange = { password = it; error = "" },
                    placeholder = if (localOnly) "至少 6 位，随便填" else "至少 6 位",
                    keyboardType = KeyboardType.Password,
                    // 纯单机时不做遮挡：这一步本来就不是核对密码，挡住只会让人以为自己打错了
                    isPassword = !localOnly,
                )
            }
            if (error.isNotBlank()) {
                Spacer(Modifier.height(10.dp))
                Text(error, fontSize = 13.sp, color = Danger, lineHeight = 19.sp)
            }
            Spacer(Modifier.height(8.dp))
        }
        SheetFooter {
            if (needPwFirst) {
                PrimaryButton("先去设密码", enabled = !vm.busy) { onSetPassword() }
            } else {
                PrimaryButton(
                    text = if (vm.busy) "正在注销…" else "永久注销",
                    enabled = !vm.busy && password.length >= 6,
                ) {
                    scope.launch {
                        val err = vm.deleteAccount(password)
                        if (err.isBlank()) onDeleted() else error = err
                    }
                }
            }
        }
    }
}
