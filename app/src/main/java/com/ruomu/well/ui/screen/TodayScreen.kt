package com.ruomu.well.ui.screen
import com.ruomu.well.ui.theme.glassSurface
import com.ruomu.well.ui.theme.GlassState
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.LocalIndication
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import com.ruomu.well.ui.theme.wellCard

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ruomu.well.data.CheckIn
import com.ruomu.well.data.DEFAULT_POINTS
import com.ruomu.well.data.Pomo
import com.ruomu.well.data.Task
import com.ruomu.well.data.TaskKind
import com.ruomu.well.domain.PointSummary
import com.ruomu.well.domain.Streak
import com.ruomu.well.domain.WellViewModel
import com.ruomu.well.domain.CycleOccurrence
import com.ruomu.well.domain.bornAfterDeadline
import com.ruomu.well.domain.cycleVisibleAt
import com.ruomu.well.domain.daysBetween
import com.ruomu.well.domain.deadlineOf
import com.ruomu.well.domain.fmtPoints
import com.ruomu.well.domain.greeting
import com.ruomu.well.domain.hmOf
import com.ruomu.well.domain.isPastDeadline
import com.ruomu.well.domain.isScheduledToday
import com.ruomu.well.domain.localDateOf
import com.ruomu.well.domain.orderTodayRows
import com.ruomu.well.domain.pointsOfCheck
import com.ruomu.well.domain.prettyDate
import com.ruomu.well.domain.shortDate
import com.ruomu.well.domain.signedPoints
import com.ruomu.well.domain.todayStr
import com.ruomu.well.ui.common.HintOverlay
import com.ruomu.well.ui.common.ReorderItem
import com.ruomu.well.ui.sheet.MakeupSheet
import com.ruomu.well.ui.sheet.NotesSheet
import com.ruomu.well.ui.sheet.PomoHeaderChip
import com.ruomu.well.ui.sheet.PomodoroSheet
import com.ruomu.well.ui.sheet.TaskSheet
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.BrandDark
import com.ruomu.well.ui.theme.BrandLight
import com.ruomu.well.ui.theme.BrandMid
import com.ruomu.well.ui.theme.BrandSoft
import com.ruomu.well.ui.theme.Card
import com.ruomu.well.ui.theme.Danger
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.Line
import com.ruomu.well.ui.theme.Muted
import com.ruomu.well.ui.theme.Ok
import com.ruomu.well.ui.theme.OkSoft
import com.ruomu.well.ui.theme.TextMain
import com.ruomu.well.ui.theme.hexToColor
import com.ruomu.well.ui.theme.InsetBg
import com.ruomu.well.ui.theme.FieldBgDim
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Date

/** 打完卡后留在原位停顿的时长：看清「勾选 + 缩放 + 变淡 + 删除线」再沉底。 */
private const val DONE_HOLD_MS = 350L

/**
 * 今日页。
 *
 * 数据全部来自 [WellViewModel]，这个文件只负责「把状态画成 Web 版的观感」：
 * 标题区 → 概览卡 → 每日任务 / 今日待办 / 以后要做 三栏 → 右下角 + 按钮。
 * 每分钟自己结算一次（settlePoints）并刷新 now，这样「已过 23:00」和自动扣分
 * 不用用户手动下拉也能反映出来。
 */
@Composable
fun TodayScreen() {
    val vm: WellViewModel = viewModel()
    var now by remember { mutableStateOf(Date()) }
    var sheetOpen by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Task?>(null) }
    var makeupOpen by remember { mutableStateOf(false) }
    var pomoOpen by remember { mutableStateOf(false) }
    var notesOpen by remember { mutableStateOf(false) }
    // 轻提示：保存 / 删除 / 补卡后在本页中下方飘一句，1.8 秒自动消失
    var hint by remember { mutableStateOf<String?>(null) }
    val listState = rememberLazyListState()

    // 打卡后的「确认 → 停顿 → 下沉」节奏。
    // 点完立刻落库（概览卡、积分、勾选、文字变淡/删除线当场生效），但把任务 id 记进 heldIds
    // 停顿 DONE_HOLD_MS 毫秒——期间排序仍当它未完成，留在原位；到点移除后列表才把它沉到
    // 已完成区末尾，行位移动画交给 ReorderItem 平滑处理。
    val heldIds = remember { mutableStateMapOf<String, Boolean>() }
    val holdJobs = remember { mutableMapOf<String, Job>() }
    val scope = rememberCoroutineScope()
    fun toggleRow(row: TodayRow, commit: () -> Unit) {
        val id = row.task.id
        val wasDone = row.done
        commit()
        holdJobs.remove(id)?.cancel()
        if (wasDone) {
            // 撤销打卡：立刻回到未完成区原位（平滑移回），不用停
            heldIds.remove(id)
        } else {
            heldIds[id] = true
            holdJobs[id] = scope.launch {
                delay(DONE_HOLD_MS)
                heldIds.remove(id)
                holdJobs.remove(id)
            }
        }
    }

    LaunchedEffect(Unit) {
        vm.settlePoints()
        now = Date()
        while (true) {
            delay(60_000L)
            vm.settlePoints()
            now = Date()
        }
    }

    // 番茄钟在走的时候，标题右边那个「还剩几分」要每秒更新；没在走就不空转
    var pomoNow by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(vm.pomo.started) {
        while (vm.pomo.started) {
            pomoNow = System.currentTimeMillis()
            delay(1000L)
        }
    }

    // 第一次打开番茄钟面板时顺手要通知权限（安卓 13+）。不给也能计时，只是看不到常驻通知
    val context = LocalContext.current
    val permLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    var askedNotify by remember { mutableStateOf(false) }
    LaunchedEffect(pomoOpen) {
        if (pomoOpen && !askedNotify && Build.VERSION.SDK_INT >= 33) {
            askedNotify = true
            val granted = ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS,
            ) == PackageManager.PERMISSION_GRANTED
            if (!granted) permLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val data = vm.data
    val today = todayStr(now)
    val settle = vm.effectiveSettle()
    val summary = vm.pointsSummary(today)
    val nickname = data.profile?.nickname?.ifBlank { "我" } ?: "我"

    val active = data.tasks.filter { !it.archived }

    // 每日任务：今天该做的，按创建顺序
    val dailyRows = active
        .filter { it.kind == TaskKind.DAILY && isScheduledToday(it.weekdays, today) }
        .sortedBy { it.createdAt }
        .map { t ->
            val c = vm.checkOf(t.id, today)
            val dl = deadlineOf(t, settle)
            TodayRow(
                task = t,
                done = c != null,
                check = c,
                overdue = c == null && isPastDeadline(dl, now) && !bornAfterDeadline(t, today, dl),
            )
        }
    // 自定义打卡周期：此刻在「截止前 20 小时 ~ 截止后 3 小时」窗口里的计划打卡。
    // 提前打卡归计划日；超过截止 + 3 小时就结算超时并从今日页移除。
    val cycleRows = cycleVisibleAt(data.cycleHistory, data.cycle, active, now).map { occ ->
        val c = vm.checkOf(occ.task.id, occ.date)
        TodayRow(
            task = occ.task,
            done = c != null,
            check = c,
            overdue = c == null && now.time > occ.deadlineMs,
            cycle = occ,
        )
    }
    // 未完成在前；完成的沉底，按打卡先后，刚打完的排最末。
    // 刚点完、还在原位停顿里的（heldIds）暂时仍按未完成排，留在它的原位
    val dailyList = orderTodayRows(
        rows = dailyRows + cycleRows,
        heldIds = heldIds.keys,
        idOf = { it.task.id },
        isDone = { it.done },
        doneAt = { it.check?.at ?: "" },
    )

    // 今日待办：今天做完的，或者到期日到了还没做的
    val todoRows = active
        .filter { it.kind == TaskKind.TODO && vm.isTodoForToday(it, today) }
        .map { t ->
            val c = vm.lastCheckOf(t.id)
            TodayRow(
                task = t,
                done = vm.todoDone(t.id),
                check = c,
                overdue = (t.dueDate ?: today) < today,
            )
        }
    val todoList = orderTodayRows(
        rows = todoRows.sortedBy { it.task.dueDate ?: "" },
        heldIds = heldIds.keys,
        idOf = { it.task.id },
        isDone = { it.done },
        doneAt = { it.check?.at ?: "" },
    )

    // 以后要做：到期日还没到的。**今天提前打勾的也留在这儿**——
    // 「以后某天要做」今天提前做了而已，不该算进今天的待办，也不该跳到上面那栏去。
    val futureRows = active
        .filter { it.kind == TaskKind.TODO && (it.dueDate ?: "") > today }
        .sortedBy { it.dueDate ?: "" }
        .map { t ->
            TodayRow(
                task = t,
                done = vm.todoDone(t.id),
                check = vm.lastCheckOf(t.id),
                overdue = false,
            )
        }
    // 未完成在前；提前做完的沉底，但仍留在「以后要做」里，随时能撤销
    val futureList = orderTodayRows(
        rows = futureRows.sortedBy { it.task.dueDate ?: "" },
        heldIds = heldIds.keys,
        idOf = { it.task.id },
        isDone = { it.done },
        doneAt = { it.check?.at ?: "" },
    )

    val todayTotal = dailyList.size + todoList.size
    val todayDone = dailyList.count { it.done } + todoList.count { it.done }
    val isEmpty = todayTotal == 0 && futureList.isEmpty()
    // 有任务但今天一条都没排上（比如「每天」只勾了周一/周三，今天周二）：
    // 这种空不能喊「还没有任务」，否则人会以为任务丢了、再建一个重复的
    val hasAnyTask = vm.data.tasks.any { !it.archived }

    // 有漏掉的才出现：这一条是今日页唯一会主动「提醒过去」的地方
    val makeupCount = vm.makeupItems(today).size

    Box(Modifier.fillMaxSize()) {
        // 逐行渲染（LazyColumn）而不是一整块 Column：只有前者的子项在位置变化时
        // 才有位移动画（Modifier.animateItem），勾完才会平滑滑到底部，而不是瞬间跳过去。
        LazyColumn(
            state = listState,
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 20.dp),
        ) {
            item(key = "top-gap") { Spacer(Modifier.height(10.dp)) }
            item(key = "header") {
                Header(
                    nickname = nickname,
                    today = today,
                    now = now,
                    summary = summary,
                    showPoints = vm.data.pointsEnabled,
                    pomo = vm.pomo,
                    pomoNow = pomoNow,
                    onPomodoro = { pomoOpen = true },
                    onNotes = { notesOpen = true },
                )
            }
            item(key = "overview") {
                Column {
                    Spacer(Modifier.height(14.dp))
                    OverviewCard(done = todayDone, total = todayTotal)
                }
            }
            if (makeupCount > 0) {
                item(key = "makeup") {
                    Column {
                        Spacer(Modifier.height(10.dp))
                        MakeupBanner(count = makeupCount) { makeupOpen = true }
                    }
                }
            }

            if (isEmpty) {
                item(key = "empty") { EmptyState(hasTask = hasAnyTask) }
            } else {
                taskSection(
                    key = "daily",
                    title = "每天要做的",
                    rows = dailyList,
                    today = today,
                    settle = settle,
                    vm = vm,
                    onToggle = { row ->
                        toggleRow(row) {
                            val occ = row.cycle
                            if (occ != null) vm.toggleCycleCheck(row.task.id, occ.date)
                            else vm.toggleCheck(row.task.id, today)
                        }
                    },
                    onOpen = { editing = it.task; sheetOpen = true },
                )
                taskSection(
                    key = "todo",
                    title = "今日待办",
                    rows = todoList,
                    today = today,
                    settle = settle,
                    vm = vm,
                    onToggle = { row -> toggleRow(row) { vm.toggleTodo(row.task.id) } },
                    onOpen = { editing = it.task; sheetOpen = true },
                )
                taskSection(
                    key = "future",
                    title = "以后要做",
                    rows = futureList,
                    today = today,
                    settle = settle,
                    vm = vm,
                    onToggle = { row -> toggleRow(row) { vm.toggleTodo(row.task.id) } },
                    onOpen = { editing = it.task; sheetOpen = true },
                )
            }

            // 给导航栏 + FAB 留位置（156dp），别把最后一张卡压住
            item(key = "bottom-gap") { Spacer(Modifier.height(156.dp)) }
        }

        Fab(onClick = { editing = null; sheetOpen = true }, modifier = Modifier.align(Alignment.BottomEnd))
    }

    if (sheetOpen) {
        val target = editing
        TaskSheet(
            initial = target,
            defaultSettle = settle,
            vm = vm,
            onDismiss = {
                sheetOpen = false
                editing = null
            },
            onSave = { draft ->
                if (target == null) {
                    vm.addTask(
                        title = draft.title,
                        kind = draft.kind,
                        color = draft.color,
                        weekdays = draft.weekdays,
                        deadline = draft.deadline,
                        dueDate = draft.dueDate,
                        images = draft.images,
                        cycle = draft.cycle,
                    )
                } else {
                    vm.updateTask(
                        id = target.id,
                        title = draft.title,
                        kind = draft.kind,
                        color = draft.color,
                        weekdays = draft.weekdays,
                        deadline = draft.deadline,
                        dueDate = draft.dueDate,
                        images = draft.images,
                        cycle = draft.cycle,
                    )
                }
                sheetOpen = false
                editing = null
                hint = "已保存"
            },
            onDelete = target?.let {
                {
                    vm.deleteTask(it.id)
                    sheetOpen = false
                    editing = null
                    hint = "已删除"
                }
            },
        )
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

    if (pomoOpen) {
        PomodoroSheet(vm = vm, onDismiss = { pomoOpen = false })
    }

    if (notesOpen) {
        NotesSheet(vm = vm, onDismiss = { notesOpen = false }, onHint = { hint = it })
    }

    // 放在所有面板之后：面板开着时（补卡、随手记删一条）也能压在面板上面显示
    HintOverlay(hint) { hint = null }
}

// ------------------------------------------------------------------ 行模型

/** 一行要展示的东西：任务本体 + 今天是否完成 + 完成时那条打卡 + 是否已过截止。 */
private data class TodayRow(
    val task: Task,
    val done: Boolean,
    val check: CheckIn?,
    val overdue: Boolean,
    /** 自定义打卡周期任务这一次排班的计划日 / 截止时刻；普通任务为 null。 */
    val cycle: CycleOccurrence? = null,
)

// ------------------------------------------------------------------ 各个部件

@Composable
private fun Header(
    nickname: String,
    today: String,
    now: Date,
    summary: PointSummary,
    showPoints: Boolean,
    pomo: Pomo,
    pomoNow: Long,
    onPomodoro: () -> Unit,
    onNotes: () -> Unit,
) {
    Column {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    text = "${greeting(now)}，$nickname",
                    fontSize = 24.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = TextMain,
                )
                Spacer(Modifier.height(4.dp))
                Text(text = prettyDate(today), fontSize = 13.sp, color = Muted)
            }
            Spacer(Modifier.width(8.dp))
            // 标题右边两个入口：番茄钟（在走时变成「7′」）、随手记
            PomoHeaderChip(p = pomo, now = pomoNow, onClick = onPomodoro)
            Spacer(Modifier.width(8.dp))
            Box(
                Modifier
                    .size(40.dp)
                    .then(
                        if (GlassState.on) {
                            Modifier.glassSurface(corner = 20.dp, shadowElevation = 3.dp)
                        } else {
                            Modifier.clip(RoundedCornerShape(50)).background(BrandSoft)
                        },
                    )
                    .clickable(onClick = onNotes),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Filled.Edit,
                    contentDescription = "随手记",
                    tint = if (GlassState.on) Brand else BrandDark,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
        // 积分关着时整颗胶囊都不出现；开关在「我的 → 数据 → 积分」
        if (showPoints) {
            Spacer(Modifier.height(10.dp))
            PointsPill(summary)
        }
    }
}

@Composable
private fun PointsPill(summary: PointSummary) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(BrandSoft)
            .padding(horizontal = 12.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("今日", fontSize = 12.sp, color = Muted)
        Text(
            text = signedPoints(summary.today),
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
            color = when {
                summary.today > 1e-9 -> Ok
                summary.today < -1e-9 -> Danger
                else -> TextMain
            },
        )
        Text(" · 累计 ", fontSize = 12.sp, color = Muted)
        Text(
            text = fmtPoints(summary.total),
            // 用 BrandDark 而不是 Brand：13sp 的 #736EEC 在 #EEF0FF 底上偏灰，
            // 加一档深度 + 1sp 才看得出是紫的
            fontSize = 14.sp,
            fontWeight = FontWeight.SemiBold,
            color = BrandDark,
        )
    }
}

/**
 * 概览卡：普通模式是紫渐变（135°，Brand → #8B87F2 → #A5A2F6）、白字、白进度条——
 * 在页面最上面当"视觉锚点"，不用白卡是为了不跟下面的任务卡糊成一片。
 * 液态玻璃开着时整张卡也换成冷白玻璃（淡冷白 tint + 极淡品牌色 14%，深色字），
 * 进度条改用品牌色，跟其它玻璃卡一致、不再是一块突兀的实色紫块。
 */
@Composable
private fun OverviewCard(done: Int, total: Int) {
    val fraction = if (total <= 0) 0f else (done.toFloat() / total).coerceIn(0f, 1f)
    val shape = RoundedCornerShape(16.dp)
    val label = when {
        total == 0 -> "还没有任务"
        done >= total -> "今天全做完了"
        else -> "还差 ${total - done} 个"
    }
    val glass = GlassState.on
    val base = Modifier.fillMaxWidth()
    val card = if (glass) {
        base.glassSurface(
            corner = 18.dp,
            tint = Brand,
            tintAlpha = 0.14f,
            shadowElevation = 6.dp,
        )
    } else {
        base
            .shadow(
                elevation = 8.dp,
                shape = shape,
                ambientColor = Brand.copy(alpha = 0.25f),
                spotColor = Brand.copy(alpha = 0.25f),
            )
            .clip(shape)
            .background(
                Brush.linearGradient(
                    listOf(Brand, BrandMid, BrandLight),
                ),
            )
    }
    Row(
        card.padding(horizontal = 18.dp, vertical = 16.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column {
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    text = "$done",
                    fontSize = 30.sp,
                    fontWeight = FontWeight.Bold,
                    color = if (glass) TextMain else Card,
                )
                Text(
                    text = "/$total",
                    fontSize = 15.sp,
                    color = if (glass) Muted else Card.copy(alpha = 0.75f),
                    modifier = Modifier.padding(start = 2.dp, bottom = 4.dp),
                )
            }
            Spacer(Modifier.height(3.dp))
            Text(
                text = label,
                fontSize = 13.sp,
                color = if (glass) Muted else Card.copy(alpha = 0.85f),
            )
        }
        Spacer(Modifier.width(18.dp))
        // 右侧进度条：轨道（玻璃下品牌色 16% / 普通白 25%），填充（玻璃下品牌色 / 普通纯白），6dp 全圆角
        Box(
            Modifier
                .weight(1f)
                .height(6.dp)
                .clip(RoundedCornerShape(3.dp))
                .background(if (glass) Brand.copy(alpha = 0.16f) else Card.copy(alpha = 0.25f)),
        ) {
            if (fraction > 0f) {
                Box(
                    Modifier
                        .fillMaxWidth(fraction)
                        .fillMaxHeight()
                        .clip(RoundedCornerShape(3.dp))
                        .background(if (glass) Brand else Card),
                )
            }
        }
    }
}

/**
 * 「最近两周有 N 条可以补」的横条。
 * 只在真有漏掉的时候出现，没漏的时候今日页保持干净。
 */
@Composable
private fun MakeupBanner(count: Int, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .background(BrandSoft)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 11.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("最近两周有 $count 条可以补", fontSize = 13.sp, color = BrandDark)
        Spacer(Modifier.weight(1f))
        Text("去补卡 ›", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = BrandDark)
    }
}

/**
 * 一栏：标题在卡片外面（上 22dp、下 8dp），卡片里只放行，行间 1dp 分隔线，最后一行不画。
 *
 * 整栏是一块玻璃，不再每行各画一块（接缝处会叠出半透明暗带），所以行不是
 * 独立的 Lazy 项、没有 `animateItem()`。每行外面包一层 `key(任务id)` +
 * [ReorderItem]：勾完停顿结束、顺序一变，行靠 FLIP 平滑滑到新位置，其余任务向上补位。
 */
private fun LazyListScope.taskSection(
    key: String,
    title: String,
    rows: List<TodayRow>,
    today: String,
    settle: String,
    vm: WellViewModel,
    onToggle: (TodayRow) -> Unit,
    onOpen: (TodayRow) -> Unit,
) {
    if (rows.isEmpty()) return
    item(key = "header-$key") {
        SectionHeader(title = title, count = rows.size)
    }
    // 整栏只有一块玻璃（和统计页「我的每个任务」同款）——增删任务只改变这块玻璃的长度，
    // 行与行之间是同一条两端各缩进 16dp 的细线，不再每行各画一块玻璃（接缝处会叠出半透明暗带）。
    item(key = "card-$key") {
        val shape = RoundedCornerShape(16.dp)
        Column(
            Modifier
                .fillMaxWidth()
                .animateContentSize()
                .then(
                    if (GlassState.on) {
                        Modifier.glassSurface(corner = 16.dp)
                    } else {
                        Modifier.clip(shape).background(wellCard())
                    },
                ),
        ) {
            rows.forEachIndexed { index, row ->
                key(row.task.id) {
                    ReorderItem {
                        Column {
                            if (index > 0) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                        .height(1.dp)
                                        .background(Line),
                                )
                            }
                            TaskRowView(
                                row = row,
                                today = today,
                                settle = settle,
                                streak = vm.streakFor(row.task.id),
                                showPoints = vm.data.pointsEnabled,
                                onToggle = { onToggle(row) },
                                onOpen = { onOpen(row) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionHeader(title: String, count: Int) {
    Column {
        Spacer(Modifier.height(22.dp))
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = title,
                fontSize = 13.sp,
                fontWeight = FontWeight.Medium,
                color = Muted,
            )
            Spacer(Modifier.weight(1f))
            Text(text = "$count 项", fontSize = 13.sp, color = Faint)
        }
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun TaskRowView(
    row: TodayRow,
    today: String,
    settle: String,
    streak: Streak,
    showPoints: Boolean,
    onToggle: () -> Unit,
    onOpen: () -> Unit,
) {
    // 未完成 → 完成的那一下，整行原地轻微缩一下（约 3%）再弹回，
    // 配合标题变淡 + 删除线，先给出「确认」的反馈；停顿结束的沉底交给 ReorderItem。
    // wasDone 保证首次进入页面时已完成的旧任务不会补放一次动画。
    val donePulse = remember { Animatable(0f) }
    var wasDone by remember { mutableStateOf(row.done) }
    LaunchedEffect(row.done) {
        if (row.done && !wasDone) {
            donePulse.snapTo(0f)
            donePulse.animateTo(1f, tween(durationMillis = 110, easing = FastOutSlowInEasing))
            donePulse.animateTo(0f, spring(dampingRatio = 0.6f, stiffness = 420f))
        }
        wasDone = row.done
    }
    val titleColor by animateColorAsState(
        targetValue = if (row.done) Faint else TextMain,
        animationSpec = tween(durationMillis = 180),
        label = "taskTitleColor",
    )

    Row(
        Modifier
            .fillMaxWidth()
            .graphicsLayer {
                val s = 1f - 0.03f * donePulse.value
                scaleX = s
                scaleY = s
            }
            .padding(horizontal = 16.dp, vertical = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 点正文进编辑，点右侧圆圈才是打卡：两个热区分开，误触少
        Row(
            Modifier
                .weight(1f)
                .clickable(onClick = onOpen),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 左侧任务色竖条（4×28 全圆角），比小圆点更好认
            Box(
                Modifier
                    .width(4.dp)
                    .height(28.dp)
                    .clip(CircleShape)
                    .background(hexToColor(row.task.color)),
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = row.task.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = titleColor,
                    textDecoration = if (row.done) TextDecoration.LineThrough else null,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // meta 单行不换行：过截止整条变红，其余用 Faint
                    Text(
                        text = metaFor(row, today, settle, showPoints),
                        fontSize = 12.sp,
                        color = if (row.overdue) Danger else Faint,
                        maxLines = 1,
                        softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    if (row.check?.makeup == true) {
                        Spacer(Modifier.width(6.dp))
                        Tag("补", BrandSoft, Brand)
                    }
                    if (streak.current > 1) {
                        Spacer(Modifier.width(6.dp))
                        Tag("连续 ${streak.current} 天", OkSoft, Ok)
                    }
                }
            }
        }
        Spacer(Modifier.width(10.dp))
        CheckDot(done = row.done, onToggle = onToggle)
    }
}

/**
 * 勾选按钮：视觉 26dp，热区做到 44dp（手指好点）。
 * 已完成用 Ok 绿而不是品牌紫，跟网页版一致，也和"得分"的语义对上。
 */
@Composable
private fun CheckDot(done: Boolean, onToggle: () -> Unit) {
    // 打完的那一下圆圈轻微缩放——先缩到 0.78、弹到 1.16 再回 1.0，
    // 底色/边框用 140ms 渐变到 Ok 绿（撤销反向渐变，不播弹跳）。
    val pop = remember { Animatable(1f) }
    var wasDone by remember { mutableStateOf(done) }
    LaunchedEffect(done) {
        if (done && !wasDone) {
            pop.snapTo(0.78f)
            pop.animateTo(1.16f, tween(durationMillis = 120, easing = FastOutSlowInEasing))
            pop.animateTo(1f, spring(dampingRatio = 0.5f, stiffness = 520f))
        }
        wasDone = done
    }
    val bg by animateColorAsState(
        targetValue = if (done) Ok else InsetBg,
        animationSpec = tween(durationMillis = 140),
        label = "checkDotBg",
    )
    val rim by animateColorAsState(
        targetValue = if (done) Ok else FieldBgDim,
        animationSpec = tween(durationMillis = 140),
        label = "checkDotRim",
    )
    Box(
        Modifier
            .size(44.dp)
            .clip(CircleShape)
            .clickable(onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            Modifier
                .size(26.dp)
                .graphicsLayer {
                    scaleX = pop.value
                    scaleY = pop.value
                }
                .clip(CircleShape)
                .background(bg)
                .border(width = 2.dp, color = rim, shape = CircleShape),
            contentAlignment = Alignment.Center,
        ) {
            if (done) {
                Icon(
                    imageVector = Icons.Filled.Check,
                    contentDescription = "已完成",
                    tint = Card,
                    modifier = Modifier.size(15.dp),
                )
            }
        }
    }
}

@Composable
private fun Tag(text: String, bg: androidx.compose.ui.graphics.Color, fg: androidx.compose.ui.graphics.Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 6.dp, vertical = 1.dp),
    ) {
        Text(text = text, fontSize = 10.sp, color = fg)
    }
}

@Composable
private fun EmptyState(hasTask: Boolean = false) {
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 56.dp, bottom = 40.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(text = if (hasTask) "🗓" else "🎯", fontSize = 40.sp)
        Spacer(Modifier.height(12.dp))
        Text(
            text = if (hasTask) "今天没有安排。" else "还没有任务。",
            fontSize = 15.sp,
            color = TextMain,
        )
        Spacer(Modifier.height(6.dp))
        Text(
            text = if (hasTask) {
                "已有的任务今天都不在排期里，去「以后要做」看看，或者点右下角的 + 加一件今天要做的。"
            } else {
                "点右下角的 + 添加第一个，比如「跑步 30 分钟」。"
            },
            fontSize = 13.sp,
            color = Muted,
        )
    }
}

@Composable
private fun Fab(onClick: () -> Unit, modifier: Modifier = Modifier) {
    val glass = GlassState.on
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    // 按下被压扁、松手弹簧回弹：幅度跟着玻璃强度走
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.55f, stiffness = 620f),
        label = "fabPress",
    )
    val sc = GlassState.params.pressScale
    Box(
        modifier = modifier
            .padding(end = 24.dp, bottom = 24.dp)
            .size(56.dp)
            .graphicsLayer {
                if (glass) {
                    scaleX = 1f + sc * 1.1f * press
                    scaleY = 1f - sc * 1.5f * press
                }
            }
            .then(
                if (glass) {
                    Modifier.glassSurface(corner = 28.dp, tint = Brand, tintAlpha = 0.78f, shadowElevation = 10.dp)
                } else {
                    Modifier
                        .shadow(elevation = 8.dp, shape = CircleShape)
                        .clip(CircleShape)
                        .background(Brand)
                },
            )
            .clickable(
                interactionSource = src,
                indication = if (glass) null else LocalIndication.current,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = Icons.Filled.Add,
            contentDescription = "新建任务",
            tint = if (glass) Color.White else Card,
            modifier = Modifier.size(26.dp),
        )
    }
}

// ------------------------------------------------------------------ 文案拼装

/**
 * 一行的第二行小字。顺序照 Web 版：
 *  - 每日未完成：`截止 23:00 · 2 分`（过点了换成 `已过 23:00，还没做`，整条用 Danger 红）
 *  - 每日已完成：`07:32 打卡 · 得 2 分`（不是今天就带 `12/02` 前缀）
 *  - 待办：`今天到期` / `逾期 2 天` / `12/05 到期`，后面接分值
 * 颜色不在这里给：过截止整条红的规则由调用处统一控制，避免局部彩色反而更乱。
 */
private fun metaFor(row: TodayRow, today: String, settle: String, showPoints: Boolean): String {
    val t = row.task
    if (t.kind == TaskKind.CYCLE && row.cycle != null) {
        val occ = row.cycle
        val dl = if (occ.date == today) occ.time else "${shortDate(occ.date)} ${occ.time}"
        if (row.done) {
            val c = row.check
            val head = if (c != null) {
                val d = localDateOf(c.at)
                val hm = hmOf(c.at)
                if (d == today) "$hm 打卡" else "${shortDate(d)} $hm 打卡"
            } else {
                "已完成"
            }
            if (!showPoints) return head
            val pts = if (c != null) pointsOfCheck(c) else DEFAULT_POINTS
            return "$head · 得 ${fmtPoints(pts)} 分"
        }
        if (!showPoints) return if (row.overdue) "已过 $dl，还没做" else "截止 $dl"
        if (row.overdue) return "已过 $dl，还没做 · ${fmtPoints(DEFAULT_POINTS)} 分"
        return "截止 $dl · ${fmtPoints(DEFAULT_POINTS)} 分"
    }
    if (t.kind == TaskKind.DAILY) {
        val dl = deadlineOf(t, settle)
        if (row.done) {
            val c = row.check
            val head = if (c != null) {
                val d = localDateOf(c.at)
                val hm = hmOf(c.at)
                if (d == today) "$hm 打卡" else "${shortDate(d)} $hm 打卡"
            } else {
                "已完成"
            }
            if (!showPoints) return head
            val pts = if (c != null) pointsOfCheck(c) else DEFAULT_POINTS
            return "$head · 得 ${fmtPoints(pts)} 分"
        }
        if (!showPoints) return if (row.overdue) "已过 $dl，还没做" else "截止 $dl"
        if (row.overdue) return "已过 $dl，还没做 · ${fmtPoints(DEFAULT_POINTS)} 分"
        return "截止 $dl · ${fmtPoints(DEFAULT_POINTS)} 分"
    }

    val due = t.dueDate
    val head = when {
        due == null -> "没有到期日"
        due == today -> "今天到期"
        due < today -> "逾期 ${daysBetween(due, today)} 天"
        else -> "${shortDate(due)} 到期"
    }
    if (!showPoints) return head
    val tail = if (row.done) {
        val pts = row.check?.let { pointsOfCheck(it) } ?: DEFAULT_POINTS
        " · 得 ${fmtPoints(pts)} 分"
    } else {
        " · ${fmtPoints(DEFAULT_POINTS)} 分"
    }
    return head + tail
}
