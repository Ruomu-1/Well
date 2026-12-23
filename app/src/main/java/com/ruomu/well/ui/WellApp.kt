package com.ruomu.well.ui
import androidx.compose.foundation.layout.fillMaxWidth
import kotlinx.coroutines.launch
import com.ruomu.well.ui.theme.glassSurface
import com.ruomu.well.ui.theme.GlassState
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.animation.core.spring

import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Person
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.ruomu.well.domain.WellViewModel
import com.ruomu.well.domain.unreadOf
import com.ruomu.well.ui.sheet.LocalSheetBottomInset
import com.ruomu.well.ui.sheet.UpdateCenter
import com.ruomu.well.ui.sheet.UpdateDialog
import com.ruomu.well.ui.screen.ChatScreen
import com.ruomu.well.ui.screen.MeScreen
import com.ruomu.well.ui.screen.PartnersScreen
import com.ruomu.well.ui.screen.StatsScreen
import com.ruomu.well.ui.screen.TodayScreen
import com.ruomu.well.ui.screen.WelcomeScreen
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.BrandText
import com.ruomu.well.ui.theme.BrandSoft
import com.ruomu.well.ui.theme.Danger
import com.ruomu.well.data.WellStore
import com.ruomu.well.data.UiState
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.Muted

enum class Tab(val label: String, val icon: ImageVector) {
    Today("今日", Icons.Filled.Home),
    Partners("消息", Icons.Filled.Person),
    Stats("统计", Icons.AutoMirrored.Filled.List),
    Me("我的", Icons.Filled.Settings),
}

@Composable
fun WellApp() {
    // 用 LocalActivity 拿宿主，不要从 LocalContext 强转 Activity：
    // lint 会直接报 ContextCastToActivity（唯一的 Error，会让 `gradlew lint` 失败），
    // 而且一旦宿主不是 Activity（把 WellApp 嵌进别的容器），返回键会静默失效。
    val activity = LocalActivity.current
    val vm: WellViewModel = viewModel()

    // 上次停在哪：初始值来自本机存储（见 UiState）。只靠 rememberSaveable 不够——
    // 真机上杀掉进程再回来，它并没有恢复，页面还是回今日页、草稿也没了（真机复现）。
    var tab by remember { mutableStateOf(Tab.entries.getOrElse(vm.ui.tab) { Tab.Today }) }
    // 非空 = 正在和这个人聊天（全屏），返回键先关它
    var chatWith by remember { mutableStateOf(vm.ui.chat.ifBlank { null }) }
    // 没发出去的草稿。和 chatWith 是一对：切到别人就清空，回到同一个人还在
    var draft by remember { mutableStateOf(vm.ui.draft) }

    // 冷启动查一次新版本：每次打开 App 都查一次，去掉 6 小时节流；
    // 退到后台再回来不重查（LaunchedEffect(Unit) 在这里只跑一次，别放进会被重建的分支）。
    // Well-1.0：应用里不内置任何更新站点，把用户填的那个传给检查器；留空时不会发请求。
    val updateCtx = LocalContext.current
    LaunchedEffect(Unit) { UpdateCenter.autoCheck(updateCtx, vm.updateBase) }

    // 隐私政策：已登录的人不再弹窗，改为在界面用红点提示。
    // 这个状态从「本机记的已同意版本」读出来；点开「我的 → 服务政策」即记为已看当前版，两处红点一起消。
    var privacyOk by remember { mutableStateOf(WellStore.privacyAgreed(updateCtx)) }
    // 在欢迎页点完同意再注册登录后，上面那份 remember 还是旧值 false：身份一出现就重读一次，避免底部红点一直亮着
    LaunchedEffect(vm.hasIdentity) {
        if (vm.hasIdentity) privacyOk = WellStore.privacyAgreed(updateCtx)
    }

    // 打开某个人的聊天室：换人就清掉草稿，避免把 A 没发出去的话当成跟 B 说的
    fun openChat(id: String) {
        if (id != chatWith) draft = ""
        chatWith = id
    }

    // 是否在前台：ON_START / ON_STOP 维护。
    // 3 秒轮询只在「前台 + 消息页 / 聊天页」时跑，退到后台、离开这两页都要停。
    var foreground by remember { mutableStateOf(false) }

    // 同步只在 App 打开着时跑：进前台开始、退到后台先补送一次再停。
    // 一并把「停在哪」写盘：系统回收进程多半发生在退到后台之后，这时候写刚好来得及。
    val owner = LocalLifecycleOwner.current
    val now = rememberUpdatedState(UiState(tab.ordinal, chatWith.orEmpty(), draft, vm.currentId))
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> {
                    foreground = true
                    vm.startSync()
                    // 打开应用 / 回到前台：单次轻拉一次（不再常驻 5 秒轮询）
                    vm.pollNow()
                }
                Lifecycle.Event.ON_STOP -> {
                    foreground = false
                    // 先停 poll 再停 sync：poll 只是取消息，停了不影响「补送一次」那条路径；
                    // stopSync 会把这次运行里「允许上传的数据」补推一次（退出应用也不丢刚改的东西）
                    vm.stopPoll()
                    vm.stopSync()
                    vm.rememberUi(now.value)
                }
                else -> Unit
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }

    // 3 秒轮询只属于「消息」页和聊天页：其他页面不周期拉取，
    // 只在打开应用（上面的 pollNow）和切换页面（下面 LaunchedEffect(tab)、进聊天页）时各拉一次。
    val pollActive = foreground && vm.hasIdentity && vm.hasServer &&
        (chatWith != null || tab == Tab.Partners)
    LaunchedEffect(pollActive) {
        if (pollActive) vm.startPoll() else vm.stopPoll()
    }

    // 切到「消息」页补一次**完整 sync**：伙伴的完成率 / 连续天数只在 sync 里下发
    // （poll 的回包不带伙伴视图，那是流量大头）。用 syncNowIfStale 而不是 syncNow：
    // 连点 tab（消息 → 今日 → 消息）一秒能触发好几次，距离上一次不足 5 秒就直接跳过。
    // 其他页面（今日 / 统计 / 我的）不再常驻轮询，切过来时轻拉一次 pollNow。
    LaunchedEffect(tab) {
        if (tab == Tab.Partners) vm.syncNowIfStale() else vm.pollNow()
    }

    // 切了账号：界面状态归这个账号自己，这里跟着回今日页，不带上一个账号的聊天和草稿。
    // uiFor 记住「当前状态属于谁」，第一次组合时两者相等，所以不会把恢复出来的页面又推回今日页。
    var uiFor by remember { mutableStateOf(vm.currentId) }
    LaunchedEffect(vm.currentId) {
        if (uiFor != vm.currentId) {
            uiFor = vm.currentId
            tab = Tab.Today
            chatWith = null
            draft = ""
        }
    }

    // 返回键：聊天室 → 关聊天室；不在「今日」→ 回「今日」；已经在「今日」→ 退到桌面。
    BackHandler {
        when {
            chatWith != null -> chatWith = null
            tab != Tab.Today -> tab = Tab.Today
            else -> activity?.moveTaskToBack(true)
        }
    }

    val chatPartner = chatWith?.let { id -> vm.data.partners.firstOrNull { it.id == id } }
    if (chatPartner != null) {
        // 聊天室是全屏的：不套 Scaffold，所以没有底部四个 tab
        ChatScreen(
            partner = chatPartner,
            draft = draft,
            onDraft = { draft = it },
            onBack = { chatWith = null },
        )
        // 顺序有意义：**最后声明的在最上层**。坏数据提示要压在更新弹窗上面：
        // 「你的记录读不出来」是必须马上看到的事，被一张「有新版本」盖住等于没说。
        BrokenDataDialog(vm)
        return
    }

    // 没登录就停在整个登录页：一台手机可以放好几个账号，「现在是谁」必须先问清楚，
    // 否则一打开就是今日页，用户不知道自己的打卡记在哪个账号名下。
    if (!vm.hasIdentity) {
        WelcomeScreen(vm)
        KickedDialog(vm)
        BrokenDataDialog(vm)
        return
    }

    val unreadTotal = unreadOf(vm.data).total

    Scaffold(
        // 液态玻璃开着时 Scaffold 透明，露出 GlassRoot 的整屏渐变
        containerColor = if (GlassState.on) Color.Transparent else MaterialTheme.colorScheme.background,
        bottomBar = {
            WellBottomBar(
                tab = tab,
                unreadTotal = unreadTotal,
                needPassword = !vm.hasPassword,
                privacyNeed = !privacyOk,
                onSelect = { tab = it },
            )
        },
    ) { inner ->
        // 把 Scaffold 已让出的底部高度（底部导航栏）告诉面板：面板的键盘让位要扣掉这一截，
        // 否则键盘弹出时面板会多抬一个底栏的高度、中间露出一条灰带。
        CompositionLocalProvider(LocalSheetBottomInset provides inner.calculateBottomPadding()) {
            Box(Modifier.padding(inner).fillMaxSize()) {
                when (tab) {
                    Tab.Today -> TodayScreen()
                    Tab.Partners -> PartnersScreen(onOpenChat = { openChat(it) })
                    Tab.Stats -> StatsScreen()
                    Tab.Me -> MeScreen(
                        onDataCleared = { tab = Tab.Today },
                        onPrivacyRead = { privacyOk = true },
                    )
                }
            }
        }
    }

    KickedDialog(vm)
    // 隐私政策有更新不再弹窗：只在「我的」图标和「我的」页那一行亮红点。
    // 更新弹窗先声明；坏数据提示放在最后声明，才会盖在更新弹窗之上
    UpdateDialog()
    BrokenDataDialog(vm)
}

/**
 * 底部四栏：玻璃关着时就是原来的 M3 NavigationBar；开着时底栏是一整块液态玻璃：
 * - 玻璃面用 [glassSurface] 取样整屏渐变（圆角 28dp）；
 * - 左右拖动时底栏顺着方向横向拉长、纵向略压扁，松手弹簧回弹（阻尼 0.45 带回弹）；
 * - 选中态的胶囊底改成半透明品牌色，压在玻璃上更通透。
 */
@Composable
private fun WellBottomBar(
    tab: Tab,
    unreadTotal: Int,
    needPassword: Boolean,
    privacyNeed: Boolean,
    onSelect: (Tab) -> Unit,
) {
    val glass = GlassState.on
    val scope = rememberCoroutineScope()
    val stretch = remember { androidx.compose.animation.core.Animatable(0f) }
    val strength = GlassState.params.strength

    @Composable
    fun Items() {
        NavigationBar(
            containerColor = if (glass) Color.Transparent else MaterialTheme.colorScheme.surface,
            tonalElevation = 0.dp,
        ) {
            Tab.entries.forEach { item ->
                NavigationBarItem(
                    selected = tab == item,
                    onClick = { onSelect(item) },
                    icon = {
                        Box {
                            // 下面 label 已经念了名字，图标再写一遍读屏会念两次
                            Icon(item.icon, contentDescription = null)
                            when {
                                // 伙伴：聊天未读 + 通知未读 + 待处理申请
                                item == Tab.Partners && unreadTotal > 0 -> Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 11.dp, y = (-7).dp)
                                        .clip(CircleShape)
                                        .background(Danger)
                                        .padding(horizontal = 4.dp, vertical = 1.dp),
                                ) {
                                    Text(
                                        if (unreadTotal > 99) "99+" else "$unreadTotal",
                                        fontSize = 9.sp,
                                        color = Color.White,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                // 我的：还没设密码，或者服务政策有更新还没看过（只点红点，
                                // 不弹窗）——都在「我的」页里处理，这里合并成一个提醒点（不带数字）
                                item == Tab.Me && tab != Tab.Me && (needPassword || privacyNeed) -> Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .offset(x = 6.dp, y = (-3).dp)
                                        .size(7.dp)
                                        .clip(CircleShape)
                                        .background(Danger),
                                )
                            }
                        }
                    },
                    label = { Text(item.label) },
                    colors = NavigationBarItemDefaults.colors(
                        // 用 BrandText 而不是 Brand：琥珀底色的主题下，
                        // 原色写 12sp 的字对比度只有 2.15:1，基本看不出「选中」
                        selectedIconColor = BrandText,
                        selectedTextColor = BrandText,
                        indicatorColor = if (glass) Brand.copy(alpha = 0.18f) else BrandSoft,
                        unselectedIconColor = Faint,
                        unselectedTextColor = Muted,
                    ),
                )
            }
        }
    }
    if (!glass) {
        Items()
        return
    }
    Box(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val f = stretch.value / 90f
                val a = kotlin.math.abs(f)
                scaleX = 1f + 0.045f * a * (0.5f + 0.5f * strength)
                scaleY = 1f - 0.014f * a
                translationX = f * 8f
            }
            .glassSurface(corner = 28.dp)
            .pointerInput(Unit) {
                detectHorizontalDragGestures(
                    onDragStart = {},
                    onHorizontalDrag = { change, dragAmount ->
                        change.consume()
                        val next = (stretch.value + dragAmount).coerceIn(-90f, 90f)
                        scope.launch { stretch.snapTo(next) }
                    },
                    onDragEnd = {
                        scope.launch {
                            stretch.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = 260f))
                        }
                    },
                    onDragCancel = {
                        scope.launch {
                            stretch.animateTo(0f, spring(dampingRatio = 0.45f, stiffness = 260f))
                        }
                    },
                )
            },
    ) {
        Items()
    }
}

/**
 * 本地那份数据读不出来时，说一次。
 *
 * 「留档 + 不覆盖」只解决了一半：用户在界面上看到的是空白，会以为记录凭空消失了。
 * 这里把话说清楚——原始内容还在、没被覆盖、现在看到的是新的。
 */
@Composable
private fun BrokenDataDialog(vm: WellViewModel) {
    if (vm.brokenDataBackup.isBlank()) return
    AlertDialog(
        onDismissRequest = { vm.ackBrokenData() },
        title = { Text("本地记录读不出来", fontSize = 17.sp) },
        text = {
            Text(
                "这次启动时没能读出台上的记录。为了不把它覆盖掉，已经把原始内容另存了一份" +
                    "（${vm.brokenDataBackup}），没有删除。\n\n" +
                    "现在看到的是空白数据。如果那些记录很重要，先别急着重新录，" +
                    "把手机留着，之后可以试着救回来。",
                fontSize = 14.sp,
                lineHeight = 21.sp,
                color = Muted,
            )
        },
        confirmButton = {
            TextButton(onClick = { vm.ackBrokenData() }) { Text("知道了", color = Brand) }
        },
    )
}

/**
 * 同一账号在另一台手机上登录了 → 这台被顶下线。
 *
 * 一定要让它看见，不能只是静默把通行证清掉：
 * 用户会以为「打卡没同步」，实际上是账号在别处登录了。确认后回登录页，账号还在列表里。
 */
@Composable
private fun KickedDialog(vm: WellViewModel) {
    if (!vm.kicked) return
    AlertDialog(
        onDismissRequest = { vm.acknowledgeKick() },
        title = { Text("这个账号在另一台手机上登录了", fontSize = 18.sp, fontWeight = FontWeight.SemiBold) },
        text = {
            Text(
                "同一个账号一次只能在一台手机上用，这台已经下线。\n" +
                    "刚才没同步上去的打卡还在这台手机的账号里，重新登录后会自动补齐。",
                fontSize = 14.sp,
                color = Muted,
                lineHeight = 21.sp,
            )
        },
        confirmButton = {
            TextButton(onClick = { vm.acknowledgeKick() }) { Text("知道了", color = Brand) }
        },
    )
}
