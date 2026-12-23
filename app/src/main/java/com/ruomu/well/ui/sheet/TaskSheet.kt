package com.ruomu.well.ui.sheet
import androidx.compose.ui.draw.shadow

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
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
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruomu.well.data.CYCLE_DEFAULT_DAYS
import com.ruomu.well.data.CYCLE_MAX_DAYS
import com.ruomu.well.data.CYCLE_MIN_DAYS
import com.ruomu.well.data.CycleSlot
import com.ruomu.well.data.CycleTaskSetting
import com.ruomu.well.data.DEFAULT_SETTLE
import com.ruomu.well.data.MAX_TASK_IMAGES
import com.ruomu.well.data.TASK_COLORS
import com.ruomu.well.data.Task
import com.ruomu.well.data.TaskKind
import com.ruomu.well.domain.WellViewModel
import com.ruomu.well.domain.cycleDayAt
import com.ruomu.well.domain.normalizeHm
import com.ruomu.well.domain.dateToPickerMillis
import com.ruomu.well.domain.hmToMinutes
import com.ruomu.well.domain.pickerMillisToDate
import com.ruomu.well.domain.prettyDate
import com.ruomu.well.domain.todayStr
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.domain.takeCodePoints
import com.ruomu.well.ui.theme.BrandDark
import com.ruomu.well.ui.theme.BrandSoft
import com.ruomu.well.ui.theme.Card
import com.ruomu.well.ui.theme.GlassState
import com.ruomu.well.ui.theme.glassSurface
import com.ruomu.well.ui.theme.Danger
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.Line
import com.ruomu.well.ui.theme.Muted
import com.ruomu.well.ui.common.ImageViewer
import com.ruomu.well.ui.common.PhotoThumb
import com.ruomu.well.ui.common.rememberPhotoPicker
import com.ruomu.well.ui.theme.TextMain
import com.ruomu.well.ui.theme.WellSwitch
import com.ruomu.well.ui.theme.hexToColor

/** 面板保存时回传的草稿，避免把 Task 的 id / createdAt 泄漏到 UI 层。 */
data class TaskDraft(
    val title: String,
    val kind: TaskKind,
    val color: String,
    val weekdays: List<Int>,
    val deadline: String?,
    val dueDate: String?,
    /** 这条任务**今天这组**图片编号（按天归属，每天最多 20 张）。 */
    val images: List<String> = emptyList(),
    /** 自定义打卡周期任务的循环模式与每天时间 / 开关（其它类型为 null）。 */
    val cycle: CycleTaskSetting? = null,
)

private val WEEKDAY_LABELS = listOf("日", "一", "二", "三", "四", "五", "六")

/** 拖动条 / 未选中勾选框的灰，跟网页版一致。 */
private val NeutralGray = Color(0xFFD8DBE3)

/**
 * 新建 / 编辑任务面板。
 *
 * **不用 ModalBottomSheet**：它是独立的系统对话框窗口，在 Android 10 真机上
 * 键盘弹出会改窗口尺寸/焦点，导致这个对话框窗口被系统收起、并且触摸坐标与绘制错位
 * （点保存没反应）。所以这里改成画在应用里的普通层：
 * 遮罩 + 从底部滑入的 Surface，触摸和键盘都和主界面处在同一个窗口里，不存在坐标错位。
 *
 * @param initial 传 null 表示新建，传任务表示编辑（此时显示删除按钮）
 * @param defaultSettle 每日任务的截止时间默认值，取当前生效的结算时间
 * @param defaultKind 新建时的默认类型（日历「给这天做一个规划」会预选一次性）
 * @param defaultDueDate 新建一次性待办时的默认到期日（日历里就是点开的那天）
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TaskSheet(
    initial: Task?,
    defaultSettle: String,
    vm: WellViewModel,
    onDismiss: () -> Unit,
    onSave: (TaskDraft) -> Unit,
    onDelete: (() -> Unit)? = null,
    defaultKind: TaskKind = TaskKind.DAILY,
    defaultDueDate: String = todayStr(),
) {
    // 最多占 85% 屏高，剩下的留给用户看见"这是个面板"；超出就滚动
    val maxHeight = LocalConfiguration.current.screenHeightDp.dp * 0.85f

    var title by remember { mutableStateOf(initial?.title ?: "") }
    var kind by remember(defaultKind) { mutableStateOf(initial?.kind ?: defaultKind) }
    var color by remember { mutableStateOf(initial?.color ?: TASK_COLORS.first()) }
    var weekdays by remember { mutableStateOf(initial?.weekdays ?: emptyList()) }
    var deadline by remember {
        mutableStateOf(
            initial?.deadline?.ifBlank { null } ?: defaultSettle.ifBlank { DEFAULT_SETTLE },
        )
    }
    // key 只认任务本身：defaultDueDate 是「今天」，面板开着跨过 00:00 会变，
    // 拿它当 key 会把用户已经选好的到期日重置掉
    var dueDate by remember(initial?.id) {
        mutableStateOf(initial?.dueDate?.ifBlank { null } ?: defaultDueDate)
    }

    var showTimePicker by remember { mutableStateOf(false) }
    var showDatePicker by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    // 自定义打卡周期（2026-12-22：每条任务独立配置，不再共用循环模式）：
    // - 新建任务默认：7 天循环 · 今天第 1 天 · 每天开 · 23:00；
    // - 编辑已有周期任务带出它自己的天数 / 今天第几天 / 每天的开关与时间，可自由修改；
    // - 改动从保存当天起生效，过去日期仍按当时那份快照推算，不影响其它任务。
    val today = todayStr()
    val initCycle = remember(initial?.id) {
        if (initial != null && initial.kind == TaskKind.CYCLE) vm.cycleOfTask(initial.id) else null
    }
    val initCycleDays = initCycle?.days?.coerceIn(CYCLE_MIN_DAYS, CYCLE_MAX_DAYS) ?: CYCLE_DEFAULT_DAYS
    var cycleDays by remember(initial?.id) { mutableIntStateOf(initCycleDays) }
    var cycleTodayDay by remember(initial?.id) {
        val raw = if (initCycle != null) {
            cycleDayAt(initCycle, today).let { if (it in 1..initCycleDays) it else initCycle.anchor }
        } else {
            1
        }
        mutableIntStateOf(raw.coerceIn(1, initCycleDays))
    }
    var cycleSlots by remember(initial?.id) {
        val existing = if (initCycle != null && initial != null) {
            initCycle.slots.filter { it.taskId == initial.id }
        } else {
            emptyList()
        }
        mutableStateOf(buildCycleSlots(initCycleDays, existing, defaultOn = initCycle == null))
    }
    var cycleWheelOpen by remember { mutableStateOf(false) }
    var cycleTimeDay by remember { mutableStateOf<Int?>(null) }

    // 图片草稿：只编辑「今天」这一组；往天的组保存时原样保留。
    // 点保存才交给 addTask / updateTask 登记进待传队列；取消 / 删掉的草稿图就地删文件。
    var images by remember(initial?.id) { mutableStateOf(initial?.dayImages?.get(today) ?: emptyList()) }
    // 这次在面板里新导入、还没保存的图：取消 / 换掉 / 删掉时要删本机文件，否则留下孤儿
    var added by remember(initial?.id) { mutableStateOf(emptyList<String>()) }
    var viewing by remember { mutableStateOf<String?>(null) }
    var photoError by remember { mutableStateOf("") }
    val picker = rememberPhotoPicker(vm) { id ->
        if (id == null) {
            photoError = "这张图片读不出来，换一张试试"
        } else {
            photoError = ""
            if (images.size >= MAX_TASK_IMAGES || id in images) {
                vm.discardDraftImages(listOf(id))
            } else {
                images = images + id
                added = added + id
            }
        }
    }
    // 把「这次新导入但已不在最终列表里」的图文件删掉（[keep] 里的是要留下的）
    fun discardAdded(keep: List<String>) {
        val drop = added.filterNot { it in keep }
        if (drop.isNotEmpty()) {
            vm.discardDraftImages(drop)
            added = added.filter { it in keep }
        }
    }
    fun closeSheet() {
        discardAdded(emptyList())
        onDismiss()
    }

    // 返回键先收起面板，不要直接退到桌面
    BackHandler { closeSheet() }

    Box(Modifier.fillMaxSize()) {
        // 遮罩：点一下收起。不带水波纹，纯变暗
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black.copy(alpha = if (GlassState.on) 0.20f else 0.32f))
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = { closeSheet() },
                ),
        )

        AnimatedVisibility(
            visible = true,
            enter = slideInVertically(initialOffsetY = { it }),
            exit = slideOutVertically(targetOffsetY = { it }),
            modifier = Modifier.align(Alignment.BottomCenter),
        ) {
            // 面板外壳：玻璃开着用玻璃底（圆角 24、无大阴影），关着保持原来的白底 + 16dp 阴影。
            // 里面结构不变：拖动条 + 可滚动表单区 + 底部按钮。
            Box(
                Modifier
                    .fillMaxWidth()
                    .sheetImePadding()
                    .heightIn(max = maxHeight)
                    .then(
                        if (GlassState.on) {
                            Modifier.glassSurface(
                                corner = 24.dp,
                                fogAlpha = (GlassState.params.fogAlpha + 0.10f).coerceAtMost(0.92f),
                            )
                        } else {
                            val sheetShape = RoundedCornerShape(topStart = 20.dp, topEnd = 20.dp)
                            Modifier
                                .shadow(elevation = 16.dp, shape = sheetShape)
                                .clip(sheetShape)
                                .background(Card)
                        },
                    ),
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(bottom = 8.dp),
                ) {
                    // 顶部拖动条（现在是装饰，不接手势：层本身是普通 Composable，没有可拖的 scaffold state）
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            Modifier
                                .width(36.dp)
                                .height(4.dp)
                                .clip(RoundedCornerShape(2.dp))
                                .background(if (GlassState.on) Color.White.copy(alpha = 0.85f) else NeutralGray),
                        )
                    }

                    // 可滚动的表单区。weight(fill = false) + 有上界的高度：
                    // 键盘弹出时这块被压缩并滚动，下面的「保存」始终贴在面板底部、露在键盘上方。
                    Column(
                        Modifier
                            .weight(1f, fill = false)
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp),
                    ) {
                        Text(
                            text = if (initial == null) "新建任务" else "编辑任务",
                            fontSize = 20.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = TextMain,
                        )
                        Spacer(Modifier.height(16.dp))

                        OutlinedTextField(
                            value = title,
                            // 限 30 个字（码点）：原来完全不限长，一条长标题会一路存进服务器、
                            // 还会参与每 5 秒的指纹计算；伙伴那边按 UTF-16 单元截断还会切出半个 emoji
                            // 30 个字对「跑步 30 分钟」这类标题绰绰有余。
                            onValueChange = { title = it.takeCodePoints(30) },
                            modifier = Modifier.fillMaxWidth(),
                            label = { Text("要做什么") },
                            placeholder = { Text("比如：跑步 30 分钟") },
                            singleLine = true,
                            shape = RoundedCornerShape(12.dp),
                        )
                        // 改了任务名称 = 按新任务算：提前说清旧任务会留下、新任务从头开始
                        if (initial != null && title.trim() != initial.title.trim()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "改了任务名称会按一条新任务算：原来那条连同打卡、积分和图片转为「已结束」留在统计里，" +
                                    "新任务从现在开始。",
                                fontSize = 11.sp,
                                color = Faint,
                                lineHeight = 16.sp,
                            )
                        }
                        Spacer(Modifier.height(18.dp))

                        FieldLabel("类型")
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            KindPill("日常", kind == TaskKind.DAILY) { kind = TaskKind.DAILY }
                            KindPill("一次性", kind == TaskKind.TODO) { kind = TaskKind.TODO }
                            KindPill("自定义打卡周期", kind == TaskKind.CYCLE) { kind = TaskKind.CYCLE }
                        }
                        Spacer(Modifier.height(18.dp))

                        if (kind == TaskKind.DAILY) {
                            FieldLabel("哪几天")
                            Row(
                                Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                            ) {
                                WEEKDAY_LABELS.forEachIndexed { index, label ->
                                    WeekdayDot(
                                        label = label,
                                        selected = weekdays.contains(index),
                                        onClick = {
                                            weekdays = if (weekdays.contains(index)) {
                                                weekdays - index
                                            } else {
                                                weekdays + index
                                            }
                                        },
                                    )
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = if (weekdays.isEmpty()) "都不选 = 每天都做" else "只在这几天出现",
                                fontSize = 12.sp,
                                color = Faint,
                            )
                            Spacer(Modifier.height(18.dp))

                            FieldLabel("截止时间")
                            ValueRow(text = deadline) { showTimePicker = true }
                        } else if (kind == TaskKind.TODO) {
                            FieldLabel("到期日")
                            ValueRow(text = prettyDate(dueDate)) { showDatePicker = true }
                        } else {
                            // 自定义打卡周期（2026-12-22：每条任务独立配置）：
                            // 顺序：任务名称 → 类型「自定义打卡周期」→ 循环天数 / 今天第几天（点开滚轮改）
                            //       → 每天截止时间与开关 → 保存。
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                                CycleField(
                                    label = "循环天数",
                                    value = "$cycleDays 天",
                                    modifier = Modifier.weight(1f),
                                ) { cycleWheelOpen = true }
                                CycleField(
                                    label = "今天是第几天",
                                    value = "第 $cycleTodayDay 天",
                                    modifier = Modifier.weight(1f),
                                ) { cycleWheelOpen = true }
                            }
                            Spacer(Modifier.height(14.dp))

                            FieldLabel("每天安排（这条任务）")
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(12.dp))
                                    .border(1.dp, Line, RoundedCornerShape(12.dp))
                                    .padding(horizontal = 12.dp, vertical = 4.dp),
                            ) {
                                for (d in 1..cycleDays) {
                                    val slot = cycleSlots.firstOrNull { it.day == d }
                                        ?: CycleSlot(d, "", "23:00", true)
                                    Row(
                                        Modifier.fillMaxWidth().padding(vertical = 6.dp),
                                        verticalAlignment = Alignment.CenterVertically,
                                    ) {
                                        Column(Modifier.weight(1f)) {
                                            Text(
                                                text = "第 $d 天" + if (d == cycleTodayDay) " · 今天" else "",
                                                fontSize = 14.sp,
                                                fontWeight = if (d == cycleTodayDay) FontWeight.SemiBold else FontWeight.Normal,
                                                color = if (slot.enabled) TextMain else Faint,
                                            )
                                            if (!slot.enabled) {
                                                Text("休息日", fontSize = 11.sp, color = Faint)
                                            }
                                        }
                                        Text(
                                            text = "截止 ${slot.time}",
                                            fontSize = 14.sp,
                                            fontWeight = FontWeight.Medium,
                                            color = if (slot.enabled) BrandDark else Faint,
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(8.dp))
                                                .clickable { cycleTimeDay = d }
                                                .padding(horizontal = 8.dp, vertical = 4.dp),
                                        )
                                        Spacer(Modifier.width(4.dp))
                                        WellSwitch(
                                            checked = slot.enabled,
                                            onCheckedChange = { on ->
                                                cycleSlots = cycleSlots.map {
                                                    if (it.day == d) it.copy(enabled = on) else it
                                                }
                                            },
                                        )
                                    }
                                }
                            }
                            Spacer(Modifier.height(6.dp))
                            Text(
                                "每天默认开、默认 23:00；点某天的时间用滚轮改截止时间，关掉开关那天这条任务就是休息日。",
                                fontSize = 11.sp,
                                color = Faint,
                                lineHeight = 16.sp,
                            )
                        }
                        Spacer(Modifier.height(18.dp))

                        FieldLabel("颜色")
                        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            TASK_COLORS.forEach { hex ->
                                val selected = hex == color
                                Box(
                                    Modifier
                                        .size(34.dp)
                                        .clip(CircleShape)
                                        .background(hexToColor(hex))
                                        .border(
                                            width = if (selected) 2.5.dp else 0.dp,
                                            color = if (selected) TextMain else Color.Transparent,
                                            shape = CircleShape,
                                        )
                                        .clickable { color = hex },
                                )
                            }
                        }
                        Spacer(Modifier.height(18.dp))

                        // ---- 图片（按天归属）：今天这组独立编辑，往天在统计的日明细里看 ----
                        FieldLabel("今天的图（${images.size}/$MAX_TASK_IMAGES）")
                        if (images.isNotEmpty()) {
                            FlowRow(
                                horizontalArrangement = Arrangement.spacedBy(8.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                images.forEach { imgId ->
                                    Box {
                                        PhotoThumb(id = imgId, size = 72.dp, onClick = { viewing = imgId })
                                        Box(
                                            Modifier
                                                .align(Alignment.TopEnd)
                                                .offset(x = 6.dp, y = (-6).dp)
                                                .size(22.dp)
                                                .clip(CircleShape)
                                                .background(Color(0xCC1F2937))
                                                .clickable {
                                                    images = images.filterNot { it == imgId }
                                                    if (imgId in added) {
                                                        vm.discardDraftImages(listOf(imgId))
                                                        added = added.filterNot { it == imgId }
                                                    }
                                                },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Text("×", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                            Spacer(Modifier.height(10.dp))
                        }
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                            if (images.size < MAX_TASK_IMAGES) {
                                PhotoPill("从相册选") { photoError = ""; picker.pickGallery() }
                                PhotoPill("拍照") { photoError = ""; picker.takePhoto() }
                            } else {
                                Text("最多 $MAX_TASK_IMAGES 张，先删掉一些再加", fontSize = 12.sp, color = Faint)
                            }
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "可在「日历」「我的任务」「本地任务」中查看。",
                            fontSize = 11.sp,
                            color = Faint,
                            lineHeight = 16.sp,
                        )
                        if (photoError.isNotBlank()) {
                            Spacer(Modifier.height(4.dp))
                            Text(photoError, fontSize = 12.sp, color = Danger)
                        }
                        Spacer(Modifier.height(20.dp))
                    }

                    // 底部操作区：不随表单滚动，键盘弹起时也点得到
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, top = 12.dp, bottom = 16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        if (initial != null && onDelete != null) {
                            TextButton(onClick = { confirmDelete = true }) {
                                Text("删除", color = Danger, fontSize = 15.sp)
                            }
                            Spacer(Modifier.width(8.dp))
                        }
                        Spacer(Modifier.weight(1f))
                        if (title.isBlank()) {
                            Text("先填任务名称才能保存", fontSize = 11.sp, color = Faint)
                            Spacer(Modifier.width(8.dp))
                        }
                        Button(
                            onClick = {
                                // 加了又删掉的图先删文件；留下来的图交给 addTask / updateTask 登记
                                discardAdded(images)
                                val safeDays = cycleDays.coerceIn(CYCLE_MIN_DAYS, CYCLE_MAX_DAYS)
                                onSave(
                                    TaskDraft(
                                        title = title.trim(),
                                        kind = kind,
                                        color = color,
                                        weekdays = weekdays,
                                        deadline = if (kind == TaskKind.DAILY) deadline else null,
                                        dueDate = if (kind == TaskKind.TODO) dueDate else null,
                                        images = images,
                                        cycle = if (kind == TaskKind.CYCLE) {
                                            CycleTaskSetting(
                                                days = safeDays,
                                                anchor = cycleTodayDay.coerceIn(1, safeDays),
                                                slots = (1..safeDays).map { d ->
                                                    val sl = cycleSlots.firstOrNull { it.day == d }
                                                    CycleSlot(
                                                        day = d,
                                                        taskId = "",
                                                        time = normalizeHm(sl?.time ?: "23:00"),
                                                        enabled = sl?.enabled ?: true,
                                                    )
                                                },
                                            )
                                        } else {
                                            null
                                        },
                                    ),
                                )
                            },
                            enabled = title.isNotBlank(),
                            shape = RoundedCornerShape(12.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = Brand,
                                contentColor = Card,
                            ),
                            modifier = Modifier
                                .height(46.dp)
                                .width(120.dp),
                        ) {
                            Text("保存", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                        }
                    }
                }
            }
        }
    }

    if (cycleWheelOpen) {
        CycleWheelDialog(
            days = cycleDays,
            todayDay = cycleTodayDay,
            onDismiss = { cycleWheelOpen = false },
            onConfirm = { d, day ->
                cycleDays = d
                cycleTodayDay = day.coerceIn(1, d)
                cycleSlots = resizeCycleSlots(cycleSlots, d)
                cycleWheelOpen = false
            },
        )
    }

    val editingCycleDay = cycleTimeDay
    if (editingCycleDay != null) {
        val cur = cycleSlots.firstOrNull { it.day == editingCycleDay }?.time ?: "23:00"
        TimeWheelDialog(
            initial = cur,
            onDismiss = { cycleTimeDay = null },
            onConfirm = { picked ->
                cycleSlots = cycleSlots.map {
                    if (it.day == editingCycleDay) it.copy(time = normalizeHm(picked)) else it
                }
                cycleTimeDay = null
            },
        )
    }


    if (showTimePicker) {
        // 改为上下循环滚动的滚轮（代替 Material3 表盘，用户要求）。
        TimeWheelDialog(
            initial = deadline,
            onDismiss = { showTimePicker = false },
            onConfirm = { picked ->
                deadline = picked
                showTimePicker = false
            },
        )
    }

    if (showDatePicker) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = dateToPickerMillis(dueDate),
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val millis = state.selectedDateMillis
                    if (millis != null) dueDate = pickerMillisToDate(millis)
                    showDatePicker = false
                }) { Text("确定", color = Brand) }
            },
            dismissButton = {
                TextButton(onClick = { showDatePicker = false }) { Text("取消", color = Muted) }
            },
        ) {
            DatePicker(state = state)
        }
    }

    if (confirmDelete && onDelete != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("删除这条任务？") },
            text = { Text("删除后它不再出现在今日列表，但它的打卡记录、积分和图片会保留，在「统计」和「本地任务」里还能看到。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    discardAdded(emptyList())
                    onDelete()
                }) { Text("删除", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("取消", color = Muted) }
            },
        )
    }

    // 点缩略图看大图：全屏黑底，点一下 / 返回键关掉
    val viewingId = viewing
    if (viewingId != null) {
        ImageViewer(viewingId) { viewing = null }
    }
}

@Composable
private fun PhotoPill(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(BrandSoft)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 8.dp),
    ) {
        Text(label, fontSize = 13.sp, color = BrandDark, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun FieldLabel(text: String) {
    Text(
        text = text,
        fontSize = 13.sp,
        color = Muted,
        modifier = Modifier.padding(bottom = 8.dp),
    )
}

@Composable
private fun KindPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Brand else BrandSoft)
            .clickable(onClick = onClick)
            .padding(horizontal = 18.dp, vertical = 9.dp),
    ) {
        Text(
            text = label,
            fontSize = 14.sp,
            fontWeight = FontWeight.Medium,
            color = if (selected) Card else Muted,
        )
    }
}

@Composable
private fun WeekdayDot(label: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .size(36.dp)
            .clip(CircleShape)
            .background(if (selected) Brand else BrandSoft)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = label,
            fontSize = 13.sp,
            color = if (selected) Card else Muted,
        )
    }
}

/** 点一下弹选择器的行（截止时间 / 到期日共用）。 */
@Composable
private fun ValueRow(text: String, onClick: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, Line, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(text = "点击修改", fontSize = 13.sp, color = Faint)
        Spacer(Modifier.weight(1f))
        Text(text = text, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Brand)
    }
}

@Composable
private fun CycleField(
    label: String,
    value: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier
            .clip(RoundedCornerShape(12.dp))
            .border(1.dp, Line, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
    ) {
        Text(label, fontSize = 11.sp, color = Muted)
        Spacer(Modifier.height(2.dp))
        Text(value, fontSize = 16.sp, fontWeight = FontWeight.Medium, color = Brand)
    }
}

/** 这条任务的每天排班：已有的天沿用原时间 / 开关；没有的天按 [defaultOn]（新任务默认开 23:00，老数据缺的天算休息）。 */
private fun buildCycleSlots(days: Int, existing: List<CycleSlot>, defaultOn: Boolean): List<CycleSlot> =
    (1..days).map { d ->
        existing.firstOrNull { it.day == d }?.let {
            CycleSlot(day = d, taskId = "", time = normalizeHm(it.time), enabled = it.enabled)
        } ?: CycleSlot(day = d, taskId = "", time = "23:00", enabled = defaultOn)
    }

/** 改循环天数后保留已有的每天时间 / 开关，新多出来的天默认开、23:00。 */
private fun resizeCycleSlots(old: List<CycleSlot>, days: Int): List<CycleSlot> =
    (1..days).map { d ->
        old.firstOrNull { it.day == d } ?: CycleSlot(day = d, taskId = "", time = "23:00", enabled = true)
    }
