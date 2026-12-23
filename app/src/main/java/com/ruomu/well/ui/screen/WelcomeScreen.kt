package com.ruomu.well.ui.screen
import com.ruomu.well.ui.theme.GlassState
import com.ruomu.well.ui.theme.wellCard

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruomu.well.data.APP_VERSION
import com.ruomu.well.data.Identity
import com.ruomu.well.data.PRIVACY_VERSION
import com.ruomu.well.data.WellStore
import com.ruomu.well.domain.AccountSlot
import com.ruomu.well.domain.WellViewModel
import com.ruomu.well.domain.accountsSorted
import com.ruomu.well.domain.takeCodePoints
import com.ruomu.well.ui.common.Avatar
import com.ruomu.well.ui.sheet.PrimaryButton
import com.ruomu.well.ui.sheet.PrivacySheet
import com.ruomu.well.ui.sheet.SegButton
import com.ruomu.well.ui.sheet.SheetField
import com.ruomu.well.ui.theme.Bg
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.BrandDark
import com.ruomu.well.ui.theme.BrandSoft
import com.ruomu.well.ui.theme.Card
import com.ruomu.well.ui.theme.Danger
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.Line
import com.ruomu.well.ui.theme.Muted
import com.ruomu.well.ui.theme.TextMain
import com.ruomu.well.ui.theme.FieldBg
import kotlinx.coroutines.launch

/**
 * 启动页：没登录就停在这里。
 *
 * 三块内容：
 * 1. 这台手机上用过的账号——点一下直接进，**不用联网**（数据本机就有，各账号一份）；
 * 2. 「生成身份码」= 注册：第一次用的人走这儿；
 * 3. 「我有身份码」= 登录：换手机、重装、或者切回别的账号。
 *
 * 为什么要有这一页：一台手机放好几个账号时，「现在是谁」必须有个明确的地方问，
 * 否则一打开就是今日页，用户根本不知道自己正记在哪个账号名下。
 */
@Composable
fun WelcomeScreen(vm: WellViewModel) {
    var mode by remember { mutableStateOf(Way.CHOOSE) }
    var serverOpen by remember { mutableStateOf(false) }
    // 隐私政策：第一次用（或升级到有这个功能的版本后第一次打开）先问一句。
    // 同意与否记在账号数据之外，换账号、清数据都不会让它重新弹。
    val ctx = LocalContext.current
    var agreed by remember { mutableStateOf(WellStore.privacyAgreed(ctx)) }
    var consentOpen by remember { mutableStateOf(!agreed) }
    var policyOpen by remember { mutableStateOf(false) }
    // 从账号列表上「去登录」带进来的身份码：登录表单预填它，省得再抄一遍
    var prefill by remember { mutableStateOf("") }
    val slots = remember(vm.accounts) { accountsSorted(vm.accounts) }
    val scroll = rememberScrollState()
    // 切账号要先把「坏数据留档」写到磁盘，那一步在 IO 线程（见 switchAccount）
    val scope = rememberCoroutineScope()
    // 键盘一弹起来就滚到底：注册表单的提交按钮在内容末尾，
    // 不滚的话被键盘盖住，得手动往上滑一段才点得到（真人会滑，但这一步纯属白费）。
    val density = LocalDensity.current
    val keyboardOpen = WindowInsets.ime.getBottom(density) > 0
    // 依赖里带上 maxValue：输入法弹出时内容高度会变，只盯 keyboardOpen 会漏掉「键盘已经开着、
    // 但可滚动范围刚变大」的情况，那样按钮还是停在键盘后面。
    LaunchedEffect(keyboardOpen, mode, scroll.maxValue) {
        if (keyboardOpen && mode != Way.CHOOSE) scroll.animateScrollTo(scroll.maxValue)
    }

    // 液态玻璃开着时透明，露出 GlassRoot 的整屏渐变
    Box(Modifier.fillMaxSize().then(if (GlassState.on) Modifier else Modifier.background(Bg))) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(scroll)
                .imePadding()
                .padding(horizontal = 24.dp),
        ) {
            Spacer(Modifier.height(64.dp))
            Text("Well", fontSize = 32.sp, fontWeight = FontWeight.Bold, color = TextMain)
            Spacer(Modifier.height(8.dp))
            Text(
                "把答应自己的事，一条条做掉。",
                fontSize = 14.sp,
                color = Muted,
                lineHeight = 21.sp,
            )

            if (slots.isNotEmpty()) {
                Spacer(Modifier.height(26.dp))
                Text("这台手机上的账号", fontSize = 12.sp, color = Faint)
                Spacer(Modifier.height(8.dp))
                AccountList(
                    slots = slots,
                    onPick = { id ->
                        if (agreed) scope.launch { vm.switchAccount(id) } else consentOpen = true
                    },
                    onRelogin = { slot ->
                        if (agreed) {
                            prefill = slot.code
                            mode = Way.LOGIN
                        } else {
                            consentOpen = true
                        }
                    },
                )
            }

            Spacer(Modifier.height(24.dp))

            when (mode) {
                Way.CHOOSE -> {
                    PrimaryButton(text = "生成身份码（第一次用）", enabled = !vm.busy && agreed) {
                        mode = Way.REGISTER
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlineButton("我已经有身份码了", enabled = agreed) { mode = Way.LOGIN }
                    Spacer(Modifier.height(14.dp))
                    if (!agreed) {
                        // 不同意就不放行：这个 App 的每一件事（建档、同步、伙伴）都要处理个人信息。
                        // 未登录时政策要求「看完」——必须点开全文滑到最底部才能点同意。
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .clickable { consentOpen = true }
                                .padding(vertical = 4.dp),
                        ) {
                            Box(
                                Modifier
                                    .size(7.dp)
                                    .clip(CircleShape)
                                    .background(Danger),
                            )
                            Spacer(Modifier.width(5.dp))
                            Text(
                                "使用前需要先同意《服务政策》。",
                                fontSize = 12.sp,
                                color = Danger,
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                    }
                    // 老版本升级上来时，本机可能已经记了一些东西但还没归属任何账号
                    val orphan = vm.orphan
                    if (orphan != null) {
                        Box(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(BrandSoft)
                                .padding(12.dp),
                        ) {
                            Text(
                                "这台手机上还有 ${orphan.tasks} 个任务、${orphan.checkIns} 条打卡没归到账号。" +
                                    "「生成身份码」会把它们归到新账号；登录已有账号会把它们清掉。",
                                fontSize = 12.sp,
                                color = BrandDark,
                                lineHeight = 18.sp,
                            )
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                    Text(
                        "身份码即账号，可绑定手机号（可选），可使用身份码+密码或手机号+密码登录。",
                        fontSize = 12.sp,
                        color = Faint,
                        lineHeight = 18.sp,
                    )
                }

                Way.REGISTER -> RegisterForm(vm) { mode = Way.CHOOSE }
                Way.LOGIN -> LoginForm(vm, prefill) { mode = Way.CHOOSE; prefill = "" }
            }

            Spacer(Modifier.height(32.dp))
            // 服务器地址不摆在登录页上：普通用户没有服务器可改，写一串 127.0.0.1 只会让人困惑。
            // 自己部署的人长按版本号就能改。
            Text(
                APP_VERSION,
                fontSize = 11.sp,
                color = Faint,
                modifier = Modifier
                    .pointerInput(Unit) { detectTapGestures(onLongPress = { serverOpen = true }) }
                    .padding(vertical = 10.dp, horizontal = 4.dp),
            )
            Spacer(Modifier.height(30.dp))
        }
    }

    if (serverOpen) {
        var value by remember { mutableStateOf(vm.data.serverUrl) }
        AlertDialog(
            onDismissRequest = { serverOpen = false },
            title = { Text("服务器地址") },
            text = {
                Column {
                    // 和「我的 → 服务器地址」保持一致：只留输入框，不写任何说明文字。
                    // 输入框里也不预填默认地址：没配过就应该是空的
                    SheetField(
                        label = "地址",
                        value = value,
                        onValueChange = { value = it },
                        placeholder = "",
                    )
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (vm.setServerUrl(value)) serverOpen = false
                }) { Text("保存", color = Brand) }
            },
            dismissButton = {
                TextButton(onClick = { serverOpen = false }) { Text("取消", color = Muted) }
            },
        )
    }

    if (consentOpen) {
        AlertDialog(
            onDismissRequest = { consentOpen = false },
            title = {
                // 答应过旧版政策的用户：明说是「有更新」，不是第一次问
                Text(
                    if (WellStore.privacyVersion(ctx) > 0) "服务政策有更新" else "服务政策",
                    fontSize = 17.sp,
                )
            },
            text = {
                Column {
                    Text(
                        "Well 默认只把数据存在这台手机上：昵称、任务、打卡、随手记，不联网也能用。\n" +
                            "填了自建服务器之后，这些数据和伙伴聊天才会同步到那台服务器；" +
                            "机器是谁的就由谁负责，开发者看不到。\n" +
                            "不收集通讯录、位置、相册，没有广告和统计 SDK；密码只保存散列。",
                        fontSize = 14.sp,
                        color = Muted,
                        lineHeight = 21.sp,
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        "点下面的「看全文并同意」，把全文滑到最底部，「我已看完，同意」按钮才可点。",
                        fontSize = 12.sp,
                        color = Faint,
                        lineHeight = 18.sp,
                    )
                }
            },
            confirmButton = {
                // 对话框是独立窗口，会盖住全文面板；点开全文前先把对话框收掉，没看完退出来再放回去
                TextButton(onClick = { consentOpen = false; policyOpen = true }) {
                    Text("看全文并同意", color = Brand)
                }
            },
            dismissButton = {
                TextButton(onClick = { consentOpen = false }) { Text("先不用", color = Muted) }
            },
        )
    }

    // 全文面板：必须滑到最底部才能确认；确认即记为同意当前版并关掉两层
    if (policyOpen) PrivacySheet(
        onDismiss = {
            policyOpen = false
            // 没看完就退出来 = 还没同意：把同意弹窗放回来
            if (!agreed) consentOpen = true
        },
        requireReadToEnd = true,
        confirmLabel = "我已看完，同意",
        onConfirm = {
            WellStore.setPrivacyAgreed(ctx, PRIVACY_VERSION)
            agreed = true
            policyOpen = false
            consentOpen = false
        },
    )
}

private enum class Way { CHOOSE, REGISTER, LOGIN }

@Composable
private fun AccountList(
    slots: List<AccountSlot>,
    onPick: (String) -> Unit,
    onRelogin: (AccountSlot) -> Unit,
) {
    Column(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(14.dp))
            .background(wellCard())
            .border(1.dp, Line, RoundedCornerShape(14.dp)),
    ) {
        slots.forEachIndexed { index, slot ->
            if (index > 0) {
                Box(Modifier.fillMaxWidth().padding(start = 64.dp).height(1.dp).background(Line))
            }
            Row(
                Modifier
                    .fillMaxWidth()
                    .clickable { if (slot.needLogin) onRelogin(slot) else onPick(slot.id) }
                    .padding(horizontal = 14.dp, vertical = 12.dp),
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
                    Text(slot.nickname, fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TextMain)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (slot.needLogin) "在别的手机登录过，要重新登录" else slot.code.ifBlank { "—" },
                        fontSize = 12.sp,
                        color = if (slot.needLogin) Danger else Faint,
                        fontFamily = if (slot.needLogin) FontFamily.Default else FontFamily.Monospace,
                    )
                }
                Text(
                    if (slot.needLogin) "去登录 ›" else "进入 ›",
                    fontSize = 13.sp,
                    color = if (slot.needLogin) Danger else Brand,
                )
            }
        }
    }
}

@Composable
private fun OutlineButton(text: String, enabled: Boolean = true, onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .height(50.dp)
            .clip(RoundedCornerShape(13.dp))
            .background((if (GlassState.on) FieldBg else Card).let { if (enabled) it else it.copy(alpha = 0.5f) })
            .border(1.dp, Line, RoundedCornerShape(13.dp))
            .clickable(enabled = enabled, onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = if (enabled) TextMain else Faint,
        )
    }
}

/** 注册：生成一个属于这台手机的新账号。 */
@Composable
private fun RegisterForm(vm: WellViewModel, onBack: () -> Unit) {
    var nickname by remember { mutableStateOf("") }
    var phone by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var confirm by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    val scope = rememberCoroutineScope()
    val mismatch = confirm.isNotEmpty() && confirm != password

    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
        Spacer(Modifier.height(16.dp))
        Text("生成身份码", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
        Spacer(Modifier.height(6.dp))
        Text(
            "身份码即账号，可绑定手机号（可选），可使用身份码+密码或手机号+密码登录。" +
                "密码用来换手机时把数据拿回来，别忘了。",
            fontSize = 13.sp,
            color = Muted,
            lineHeight = 19.sp,
        )
        Spacer(Modifier.height(14.dp))
        SheetField("昵称", nickname, { nickname = it.takeCodePoints(12); error = "" }, "不填就叫「我」")
        Spacer(Modifier.height(10.dp))
        SheetField(
            "手机号（可选）",
            phone,
            { phone = it.filter { c -> c.isDigit() }.take(11); error = "" },
            "绑了多一条找回路径",
            KeyboardType.Number,
        )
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
        Spacer(Modifier.height(16.dp))
        PrimaryButton(
            text = if (vm.busy) "正在登记…" else "生成身份码",
            enabled = !vm.busy && password.length >= 6 && password == confirm,
        ) {
            scope.launch {
                val err = vm.createIdentity(nickname, phone, password)
                if (err.isNotBlank()) error = err
            }
        }
        Spacer(Modifier.height(6.dp))
        TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
            Text("返回", fontSize = 13.sp, color = Muted)
        }
    }
}

/** 登录：走已有账号，身份码或手机号 + 密码。 */
@Composable
private fun LoginForm(vm: WellViewModel, initialCode: String = "", onBack: () -> Unit) {
    var byPhone by remember { mutableStateOf(false) }
    // 带上 initialCode 当 key：本机有两个被顶下线的账号时，先点一个进表单、再点另一个，
    // 不重建的话输入框还停在第一个账号的码上，人会拿 B 的密码去登 A
    var account by remember(initialCode) { mutableStateOf(Identity.normalizeCode(initialCode)) }
    var password by remember { mutableStateOf("") }
    var error by remember { mutableStateOf("") }
    var askClear by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val ready = if (byPhone) Identity.isValidPhone(account) else Identity.isValidCode(Identity.normalizeCode(account))
    val orphan = vm.orphan
    // 从账号列表「去登录」点进来的：这个账号刚被别的手机顶下线，要说清为什么还得输密码
    val relogin = initialCode.isNotBlank()

    fun go() {
        scope.launch {
            val err = if (byPhone) vm.loginWithPhone(account, password) else vm.loginWithCode(account, password)
            if (err.isNotBlank()) error = err
        }
    }

    Column(Modifier.fillMaxWidth()) {
        Box(Modifier.fillMaxWidth().height(1.dp).background(Line))
        Spacer(Modifier.height(16.dp))
        Text("登录", fontSize = 18.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
        // 普通登录的说明句已删（2026-12-16，纯界面文字改动，未升版本）；只留「被顶下线」时的原因说明
        if (relogin) {
            Spacer(Modifier.height(6.dp))
            Text(
                "这个账号在另一台手机上登录过，这台已经下线。输一次密码就换一张新通行证，" +
                    "这台手机上记的打卡都还在，登录完自动补齐。",
                fontSize = 13.sp,
                color = BrandDark,
                lineHeight = 19.sp,
            )
        }
        Spacer(Modifier.height(14.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            SegButton("按身份码", selected = !byPhone, modifier = Modifier.weight(1f)) {
                byPhone = false
                account = ""
                error = ""
            }
            SegButton("按手机号", selected = byPhone, modifier = Modifier.weight(1f)) {
                byPhone = true
                account = ""
                error = ""
            }
        }
        Spacer(Modifier.height(12.dp))
        SheetField(
            label = if (byPhone) "手机号" else "身份码",
            value = account,
            onValueChange = { raw ->
                account = if (byPhone) raw.filter { it.isDigit() }.take(11) else Identity.normalizeCode(raw)
                error = ""
            },
            placeholder = if (byPhone) "11 位手机号" else "8 位身份码",
            keyboardType = if (byPhone) KeyboardType.Number else KeyboardType.Text,
            monospace = !byPhone,
        )
        Spacer(Modifier.height(10.dp))
        SheetField("密码", password, { password = it; error = "" }, "至少 6 位", KeyboardType.Password, isPassword = true)
        if (error.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Text(error, fontSize = 13.sp, color = Danger)
        }
        // 「从没设过密码？回到原来那台手机…」的静态提示按要求删除（2026-12-16，纯界面文字改动，未升版本）
        Spacer(Modifier.height(16.dp))
        PrimaryButton(
            text = if (vm.busy) "正在登录…" else "登录",
            enabled = !vm.busy && ready && password.length >= 6,
        ) {
            // 本机还有没归属的旧记录：先问一句，别让它们悄没声地消失
            if (orphan != null && orphan.hasAny) askClear = true else go()
        }
        Spacer(Modifier.height(6.dp))
        TextButton(onClick = onBack, modifier = Modifier.fillMaxWidth()) {
            Text("返回", fontSize = 13.sp, color = Muted)
        }
    }

    if (askClear && orphan != null) {
        AlertDialog(
            onDismissRequest = { askClear = false },
            title = { Text("本机还有没归属的记录") },
            text = {
                Text(
                    "这台手机上还有 ${orphan.tasks} 个任务、${orphan.checkIns} 条打卡，不属于任何账号。\n" +
                        "登录后会把这些清掉（只清这台手机上的，服务器上那个账号的数据不受影响）。\n" +
                        "想留下它们，先返回去「生成身份码」，它们会归到新账号。",
                    fontSize = 14.sp,
                    color = Muted,
                    lineHeight = 21.sp,
                )
            },
            confirmButton = {
                TextButton(onClick = { askClear = false; go() }) {
                    Text("清掉并登录", color = Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { askClear = false }) { Text("先留着", color = Muted) }
            },
        )
    }
}
