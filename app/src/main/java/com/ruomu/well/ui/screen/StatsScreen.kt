package com.ruomu.well.ui.screen
import com.ruomu.well.ui.theme.wellShadow
import com.ruomu.well.ui.theme.wellCard
import com.ruomu.well.ui.theme.glassSurface
import com.ruomu.well.ui.theme.GlassState

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ruomu.well.data.Task
import com.ruomu.well.data.TaskKind
import com.ruomu.well.domain.CALENDAR_COLUMNS
import com.ruomu.well.domain.DayCell
import com.ruomu.well.domain.POINTS_LIST_LIMIT
import com.ruomu.well.domain.RankRow
import com.ruomu.well.domain.PointEntry
import com.ruomu.well.domain.TREND_DAYS_MONTH
import com.ruomu.well.domain.TREND_DAYS_WEEK
import com.ruomu.well.domain.TaskLine
import com.ruomu.well.domain.TrendBar
import com.ruomu.well.domain.WellViewModel
import com.ruomu.well.domain.fmtPoints
import com.ruomu.well.domain.heatLevel
import com.ruomu.well.domain.monthGrid
import com.ruomu.well.domain.pointEntries
import com.ruomu.well.domain.pointEntryCount
import com.ruomu.well.domain.shiftMonth
import com.ruomu.well.domain.shortDate
import com.ruomu.well.domain.signedPoints
import com.ruomu.well.domain.taskLines
import com.ruomu.well.domain.todayStr
import com.ruomu.well.domain.trendBars
import com.ruomu.well.domain.weekdayOf
import com.ruomu.well.domain.yearMonthOf
import com.ruomu.well.ui.common.CardBox
import com.ruomu.well.ui.common.Avatar
import com.ruomu.well.ui.common.HintOverlay
import com.ruomu.well.ui.common.PointsList
import com.ruomu.well.ui.common.TaskLineRow
import com.ruomu.well.ui.sheet.DaySheet
import com.ruomu.well.ui.sheet.TaskSheet
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.Card
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.Line
import com.ruomu.well.ui.theme.Muted
import com.ruomu.well.ui.theme.Ok
import com.ruomu.well.ui.theme.BrandSoft
import com.ruomu.well.ui.theme.BrandText
import com.ruomu.well.ui.theme.FieldBgMid
import com.ruomu.well.ui.theme.FieldBgSoft
import com.ruomu.well.ui.theme.RowMe
import com.ruomu.well.ui.theme.TextMain

/** 色阶档位 → 底色。0 是浅灰，之后按档位加深，最高一档直接用品牌色。 */
private fun heatColor(level: Int): Color = when (level) {
    0 -> FieldBgMid
    1 -> Brand.copy(alpha = 0.28f)
    2 -> Brand.copy(alpha = 0.50f)
    3 -> Brand.copy(alpha = 0.74f)
    else -> Brand
}

/** 深色底（3 档及以上）上的字用白色，浅色底用正文色。 */
private fun heatTextColor(level: Int): Color = if (level >= 3) Card else TextMain

private const val WEEK_HEADER = "一二三四五六日"

/**
 * 统计页。
 *
 * 从上到下：一行小字 → 三张数字卡 → 打卡趋势 → 打卡日历 → 我的每个任务 → 积分明细。
 * 「今日排行」用的是伙伴数据（实现在本文件后面的 rank 那段），没伙伴时显示「还没有伙伴」。
 *
 * 日历与趋势跟随当前主题色（paletteOf / Palette），色阶走 [heatColor] /
 * [heatTextColor] 两个入口，到时候只换颜色来源，不改布局。
 */
@Composable
fun StatsScreen() {
    val vm: WellViewModel = viewModel()
    val today = todayStr()
    var yearMonth by remember(today) {
        mutableStateOf(yearMonthOf(today) ?: (2026 to 1))
    }
    var openDay by remember { mutableStateOf<String?>(null) }
    // 从「打卡趋势」柱子点开的当天清单只读（只查看不能删改）；从日历点开的才可改
    var openDayReadOnly by remember { mutableStateOf(false) }
    var addForDate by remember { mutableStateOf<String?>(null) }
    // 日历未来日清单里点任务行打开的编辑对象；关闭 / 保存后回到原来那天的清单
    var editTask by remember { mutableStateOf<Task?>(null) }
    var trendDays by remember { mutableIntStateOf(TREND_DAYS_WEEK) }
    var tasksOpen by remember { mutableStateOf(false) }
    var pointsOpen by remember { mutableStateOf(false) }
    // 轻提示：保存任务 / 日明细删图后飘一句
    var hint by remember { mutableStateOf<String?>(null) }

    // 统计量每次重组都会遍历所有任务 / 周期日：按依赖的数据 remember，界面状态变化时不重算（2026-12-22）
    val data = vm.data
    val settle = vm.effectiveSettle()
    val progress = remember(data.tasks, data.checkIns, data.cycleHistory, data.cycle, today) { vm.todayProgress() }
    val best = remember(data.tasks, data.checkIns, data.cycleHistory, data.cycle, today) { vm.bestStreak() }
    val summary = remember(
        data.checkIns, data.misses, data.pointsEnabled, data.pointsSince, data.deductScore, today,
    ) { vm.pointsSummary() }
    val bars = remember(data.checkIns, today, trendDays) { trendBars(data.checkIns, today, trendDays) }
    val lines = remember(data.tasks, data.checkIns, data.cycleHistory, data.cycle, settle, today) { vm.taskLines() }
    // 积分关着时明细和总分都不显示；开关在「我的 → 数据 → 积分」
    val pointsOn = data.pointsEnabled
    val entries = remember(
        pointsOn, data.checkIns, data.misses, data.pointsEnabled, data.pointsSince, data.deductScore, data.tasks, settle,
    ) { if (pointsOn) vm.pointEntriesAll() else emptyList() }
    val entryTotal = remember(
        pointsOn, data.checkIns, data.misses, data.pointsEnabled, data.pointsSince, data.deductScore,
    ) { if (pointsOn) vm.pointEntryCountAll() else 0 }
    val rankOn = vm.rankingVisible()
    // ranking() 会连带算完成率 / 连续天数 / 积分，只算一次（myRank 一并从这份结果里取）
    val ranking = remember(data, today) { vm.ranking() }
    val rank = remember(ranking) {
        val i = ranking.indexOfFirst { it.me }
        (if (i >= 0) i + 1 else 1) to ranking.size
    }

    val cells = monthGrid(yearMonth.first, yearMonth.second)
    val monthTotal = cells.sumOf { cell -> cell.date?.let { vm.checkCountOn(it) } ?: 0 }

    val head = if (progress.total <= 0) "今天还没有任务" else "今天 ${progress.done}/${progress.total} 完成"

    Box(Modifier.fillMaxSize()) {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("统计", fontSize = 24.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
                Spacer(Modifier.weight(1f))
                // 排名开关放在这里而不是排名卡里：关掉之后卡就没了，
                // 开关跟着一起消失就再也打不开
                if (vm.data.partners.isNotEmpty()) {
                    RankPill(on = rankOn) { vm.setRankShow(!rankOn) }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                buildString {
                    append(head)
                    append(" · 累计打卡 ${vm.data.checkIns.size} 次")
                    if (pointsOn) append(" · 积分 ${fmtPoints(summary.total)}")
                },
                fontSize = 13.sp,
                color = Muted,
            )
            Spacer(Modifier.height(16.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                StatCard(
                    value = if (progress.total <= 0) "—" else "${progress.percent}%",
                    label = "今日完成",
                    hint = if (progress.total <= 0) "还没有任务" else "${progress.done}/${progress.total} 项",
                    modifier = Modifier.weight(1f),
                )
                StatCard(
                    value = "$best 天",
                    label = "最长连续",
                    hint = "所有任务里",
                    modifier = Modifier.weight(1f),
                )
                if (rankOn) {
                    StatCard(
                        value = "${rank.first}/${rank.second}",
                        label = "今日排名",
                        hint = "${rank.second - 1} 个伙伴",
                        modifier = Modifier.weight(1f),
                    )
                }
            }

            Spacer(Modifier.height(14.dp))

            TrendCard(
                bars = bars,
                days = trendDays,
                today = today,
                onDays = { trendDays = it },
                onPick = { openDayReadOnly = true; openDay = it },
            )

            Spacer(Modifier.height(14.dp))

            CalendarCard(
                yearMonth = yearMonth,
                cells = cells,
                today = today,
                monthTotal = monthTotal,
                onPrev = { yearMonth = shiftMonth(yearMonth.first, yearMonth.second, -1) },
                onNext = { yearMonth = shiftMonth(yearMonth.first, yearMonth.second, 1) },
                countOf = { date -> vm.checkCountOn(date) },
                hasTodoOf = { date -> vm.hasPendingTodoOn(date) },
                onPick = { date -> openDayReadOnly = false; openDay = date },
            )

            if (rankOn) {
                Spacer(Modifier.height(14.dp))
                RankingCard(rows = ranking, showPoints = pointsOn)
            }

            Spacer(Modifier.height(14.dp))

            MyTasksCard(
                lines = lines,
                open = tasksOpen,
                onToggle = { tasksOpen = !tasksOpen },
            )

            if (pointsOn) {
                Spacer(Modifier.height(14.dp))

                PointsCard(
                    total = summary.total,
                    todayPoints = summary.today,
                    entries = entries,
                    entryTotal = entryTotal,
                    open = pointsOpen,
                    onToggle = { pointsOpen = !pointsOpen },
                )
            }

            // 给底部导航留位置
            Spacer(Modifier.height(120.dp))
        }
    }

    val day = openDay
    if (day != null) {
        // 打卡趋势柱子点开 = 只读清单（不传任何删改回调）；日历点开 = 按原规则可改 / 可删记录
        val editable = !openDayReadOnly
        DaySheet(
            date = day,
            today = today,
            items = vm.itemsOn(day),
            settle = settle,
            showPoints = pointsOn,
            onDismiss = { openDay = null },
            onAddTodo = if (editable) ({ addForDate = day }) else null,
            onEdit = if (editable) ({ task: Task -> editTask = task }) else null,
            onDeleteImage = if (editable) ({ taskId: String, imgId: String ->
                vm.removeDayImage(taskId, day, imgId)
                hint = "已删除"
            }) else null,
            onDeleteCheck = if (editable) ({ checkInId: String ->
                vm.deleteCheckIn(checkInId)
                hint = "已删除"
            }) else null,
        )
    }

    val targetDate = addForDate
    if (targetDate != null) {
        TaskSheet(
            initial = null,
            defaultSettle = settle,
            vm = vm,
            defaultKind = TaskKind.TODO,
            defaultDueDate = targetDate,
            onDismiss = { addForDate = null },
            onSave = { draft ->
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
                addForDate = null
                hint = "已保存"
            },
        )
    }

    // 未来日清单里点任务行（一次性计划 / 日常任务都算）→ 复用任务编辑面板：
    // 改名沿用「按新任务算」，改日期 / 改类型 / 改哪几天 / 删除都走 updateTask / deleteTask 同一套；
    // 关掉面板时 openDay 不动，自然回到原来那天的清单。
    val editingTask = editTask
    if (editingTask != null) {
        TaskSheet(
            initial = editingTask,
            defaultSettle = settle,
            vm = vm,
            // 日常任务改成一次性时，到期日默认落在正在看的这一天（vgrid 里 day 就是那天的清单）
            defaultDueDate = day ?: today,
            onDismiss = { editTask = null },
            onSave = { draft ->
                vm.updateTask(
                    id = editingTask.id,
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
                vm.deleteTask(editingTask.id)
                editTask = null
                hint = "已删除"
            },
        )
    }

    // 放在日明细 / 新建面板之后：面板开着时（日明细里删图）提示也能压在面板上面
    HintOverlay(hint) { hint = null }
}

/**
 * 「今日排名 开 / 关」小胶囊。常驻在统计页标题右边，关了也还看得见、点得回来。
 */
@Composable
private fun RankPill(on: Boolean, onClick: () -> Unit) {
    Row(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (on) BrandSoft else FieldBgMid)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            "今日排名",
            fontSize = 11.sp,
            color = if (on) BrandText else Muted,
            fontWeight = if (on) FontWeight.Medium else FontWeight.Normal,
        )
        Spacer(Modifier.width(4.dp))
        Text(
            if (on) "开" else "关",
            fontSize = 11.sp,
            color = if (on) Brand else Faint,
        )
    }
}

@Composable
private fun StatCard(value: String, label: String, hint: String, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(14.dp)
    Column(
        modifier
            .then(
                if (GlassState.on) Modifier.glassSurface(corner = 14.dp)
                else Modifier.wellShadow(2.dp, shape).clip(shape).background(wellCard()),
            )
            .padding(horizontal = 12.dp, vertical = 14.dp),
    ) {
        Text(
            text = value,
            fontSize = 22.sp,
            fontWeight = FontWeight.Bold,
            color = TextMain,
            maxLines = 1,
        )
        Spacer(Modifier.height(4.dp))
        Text(text = label, fontSize = 12.sp, color = Muted, maxLines = 1)
        Spacer(Modifier.height(2.dp))
        Text(text = hint, fontSize = 10.sp, color = Faint, maxLines = 1)
    }
}

// ---------------------------------------------------------------- 趋势

/**
 * 打卡趋势：每天一条卡就一根柱。
 *
 * 刻意不引第三方图表库：这里只要竖柱 + 点击，Canvas 都不用，用 Row/Box 按比例给高度就够了，
 * 少一个依赖、少一份混淆配置，颜色也能直接用主题里的 Brand。
 *
 * 点任意一根柱 → 打开那天的清单，和点日历格子是同一个面板。
 */
@Composable
private fun TrendCard(
    bars: List<TrendBar>,
    days: Int,
    today: String,
    onDays: (Int) -> Unit,
    onPick: (String) -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    val maxCount = maxOf(1, bars.maxOfOrNull { it.count } ?: 0)
    val weekMode = days == TREND_DAYS_WEEK

    Column(
        Modifier
            .fillMaxWidth()
            .then(
                if (GlassState.on) Modifier.glassSurface(corner = 16.dp)
                else Modifier.wellShadow(2.dp, shape).clip(shape).background(wellCard()),
            )
            .padding(horizontal = 14.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("打卡趋势", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
            Spacer(Modifier.width(8.dp))
            Text("每天打卡条数", fontSize = 11.sp, color = Faint)
            Spacer(Modifier.weight(1f))
            SegPill("7 天", weekMode) { onDays(TREND_DAYS_WEEK) }
            Spacer(Modifier.width(4.dp))
            SegPill("30 天", !weekMode) { onDays(TREND_DAYS_MONTH) }
        }
        Spacer(Modifier.height(12.dp))

        if (bars.isEmpty()) {
            Text("今天还没有数据", fontSize = 13.sp, color = Muted)
            return@Column
        }

        Row(
            Modifier
                .fillMaxWidth()
                // 30 天时每根柱子只有约 10dp 宽，单根可点会误点到隔壁那天。
                // 改成整块按 x 坐标换算成第几根：柱子之间不留缝，点哪儿都算数
                .pointerInput(bars) {
                    detectTapGestures { offset ->
                        val step = size.width.toFloat() / bars.size.coerceAtLeast(1)
                        val idx = (offset.x / step).toInt().coerceIn(0, bars.lastIndex)
                        onPick(bars[idx].date)
                    }
                },
            verticalAlignment = Alignment.Bottom,
        ) {
            bars.forEach { bar ->
                // 0 条也留一条细灰线：中断本身就是这张图要说的
                val barHeight = if (bar.count <= 0) 3.dp else (10 + 62 * bar.count / maxCount).dp
                Column(
                    // 点击交给上面整块 Row 处理（按坐标换算），这里不再逐列挂 clickable
                    Modifier
                        .weight(1f)
                        .padding(horizontal = if (weekMode) 4.dp else 1.dp, vertical = 2.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Box(
                        Modifier.height(96.dp),
                        contentAlignment = Alignment.BottomCenter,
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (weekMode && bar.count > 0) {
                                Text("${bar.count}", fontSize = 10.sp, color = Muted)
                                Spacer(Modifier.height(3.dp))
                            }
                            Box(
                                Modifier
                                    .fillMaxWidth(if (weekMode) 0.62f else 1f)
                                    .height(barHeight)
                                    .clip(RoundedCornerShape(if (weekMode) 6.dp else 3.dp))
                                    .background(if (bar.count <= 0) Line else Brand),
                            )
                        }
                    }
                    if (weekMode) {
                        Spacer(Modifier.height(5.dp))
                        Text(
                            text = weekdayLabel(bar.date),
                            fontSize = 10.sp,
                            color = if (bar.date == today) Brand else Faint,
                            fontWeight = if (bar.date == today) FontWeight.Bold else FontWeight.Normal,
                        )
                    }
                }
            }
        }

        if (!weekMode) {
            Spacer(Modifier.height(10.dp))
            val total = bars.sumOf { it.count }
            Text(
                text = "${shortDate(bars.first().date)} – ${shortDate(bars.last().date)} · 共 $total 次",
                fontSize = 11.sp,
                color = Faint,
            )
        }
    }
}

@Composable
private fun SegPill(text: String, selected: Boolean, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Brand else FieldBgMid)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 5.dp),
    ) {
        Text(
            text = text,
            fontSize = 11.sp,
            color = if (selected) Card else Muted,
            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
        )
    }
}

private fun weekdayLabel(date: String): String {
    val w = weekdayOf(date)
    return if (w in 0..6) "日一二三四五六"[w].toString() else ""
}

// ---------------------------------------------------------------- 我的每个任务

@Composable
private fun MyTasksCard(lines: List<TaskLine>, open: Boolean, onToggle: () -> Unit) {
    CardBox {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("我的每个任务", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
            Spacer(Modifier.width(8.dp))
            Text("共 ${lines.size} 个", fontSize = 11.sp, color = Faint)
            Spacer(Modifier.weight(1f))
            Text(
                if (open) "收起" else "展开",
                fontSize = 12.sp,
                color = Brand,
                fontWeight = FontWeight.Medium,
            )
        }
        if (open) {
            if (lines.isEmpty()) {
                Text(
                    "还没有任务",
                    fontSize = 13.sp,
                    color = Muted,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 16.dp),
                )
            } else {
                Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Line))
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
                    TaskLineRow(line)
                }
                Spacer(Modifier.height(6.dp))
            }
        }
    }
}

// ---------------------------------------------------------------- 积分明细

@Composable
private fun PointsCard(
    total: Double,
    todayPoints: Double,
    entries: List<PointEntry>,
    entryTotal: Int,
    open: Boolean,
    onToggle: () -> Unit,
) {
    CardBox {
        Row(
            Modifier
                .fillMaxWidth()
                .clickable(onClick = onToggle)
                .padding(horizontal = 16.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("积分明细", fontSize = 16.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
            Spacer(Modifier.weight(1f))
            Text(
                "累计 ${fmtPoints(total)} · 今日 ${signedPoints(todayPoints)}",
                fontSize = 11.sp,
                color = Faint,
            )
            Spacer(Modifier.width(10.dp))
            Text(
                if (open) "收起" else "展开",
                fontSize = 12.sp,
                color = Brand,
                fontWeight = FontWeight.Medium,
            )
        }
        if (open) {
            Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Line))
            PointsList(
                entries = entries,
                totalCount = entryTotal,
                maxShown = POINTS_LIST_LIMIT,
                modifier = Modifier.padding(bottom = 4.dp),
            )
        }
    }
}

// ---------------------------------------------------------------- 日历

@Composable
private fun CalendarCard(
    yearMonth: Pair<Int, Int>,
    cells: List<DayCell>,
    today: String,
    monthTotal: Int,
    onPrev: () -> Unit,
    onNext: () -> Unit,
    countOf: (String) -> Int,
    hasTodoOf: (String) -> Boolean,
    onPick: (String) -> Unit,
) {
    val shape = RoundedCornerShape(16.dp)
    Column(
        Modifier
            .fillMaxWidth()
            .then(
                if (GlassState.on) Modifier.glassSurface(corner = 16.dp)
                else Modifier.wellShadow(2.dp, shape).clip(shape).background(wellCard()),
            )
            .padding(horizontal = 14.dp, vertical = 16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "${yearMonth.first} 年 ${yearMonth.second} 月",
                fontSize = 16.sp,
                fontWeight = FontWeight.SemiBold,
                color = TextMain,
            )
            Spacer(Modifier.width(10.dp))
            Text("共 $monthTotal 次", fontSize = 12.sp, color = Faint)
            Spacer(Modifier.weight(1f))
            ArrowButton(Icons.AutoMirrored.Filled.KeyboardArrowLeft, "上个月", onPrev)
            Spacer(Modifier.width(4.dp))
            ArrowButton(Icons.AutoMirrored.Filled.KeyboardArrowRight, "下个月", onNext)
        }
        Spacer(Modifier.height(14.dp))

        // 表头：周一到周日
        Row(Modifier.fillMaxWidth()) {
            WEEK_HEADER.forEach { c ->
                Text(
                    text = c.toString(),
                    fontSize = 11.sp,
                    color = Faint,
                    textAlign = TextAlign.Center,
                    modifier = Modifier
                        .weight(1f)
                        .padding(bottom = 6.dp),
                )
            }
        }

        cells.chunked(CALENDAR_COLUMNS).forEach { week ->
            Row(Modifier.fillMaxWidth()) {
                week.forEach { cell ->
                    DayCellView(
                        cell = cell,
                        today = today,
                        count = cell.date?.let(countOf) ?: 0,
                        hasTodo = cell.date?.let(hasTodoOf) ?: false,
                        onPick = onPick,
                        modifier = Modifier.weight(1f),
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
        }

        Spacer(Modifier.height(8.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("少", fontSize = 10.sp, color = Faint)
            Spacer(Modifier.width(6.dp))
            listOf(0, 1, 2, 3, 4).forEach { level ->
                Box(
                    Modifier
                        .size(width = 18.dp, height = 10.dp)
                        .clip(RoundedCornerShape(3.dp))
                        .background(heatColor(level)),
                )
                Spacer(Modifier.width(4.dp))
            }
            Text("多", fontSize = 10.sp, color = Faint)
        }
    }
}

@Composable
private fun ArrowButton(
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    description: String,
    onClick: () -> Unit,
) {
    Box(
        Modifier
            .size(32.dp)
            .clip(CircleShape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Icon(icon, contentDescription = description, tint = Muted, modifier = Modifier.size(22.dp))
    }
}

@Composable
private fun DayCellView(
    cell: DayCell,
    today: String,
    count: Int,
    hasTodo: Boolean,
    onPick: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    Box(
        modifier = modifier.height(40.dp),
        contentAlignment = Alignment.Center,
    ) {
        val date = cell.date ?: return@Box
        if (cell.blank) return@Box
        val isToday = date == today
        val isFuture = date > today
        val level = heatLevel(count)
        val bg = if (isFuture) FieldBgSoft else heatColor(level)
        val fg = when {
            isFuture -> Faint
            count == 0 -> Muted
            else -> heatTextColor(level)
        }
        Box(
            Modifier
                .size(34.dp)
                .clip(RoundedCornerShape(10.dp))
                .background(bg)
                .then(
                    if (isToday) {
                        Modifier.border(1.5.dp, Brand, RoundedCornerShape(10.dp))
                    } else {
                        Modifier
                    },
                )
                .clickable { onPick(date) },
            contentAlignment = Alignment.Center,
        ) {
            Text(
                text = "${cell.day}",
                fontSize = 13.sp,
                fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                color = fg,
            )
            // 待办圆点：未来日期也要画——「提前安排了还没做」正是它要提示的情况
            if (hasTodo) {
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .padding(bottom = 4.dp)
                        .size(4.dp)
                        .clip(CircleShape)
                        .background(Brand),
                )
            }
        }
    }
}

/**
 * 今天的排行（5.4）：我 + 所有伙伴，完成率高的在前，一样就比连续天数。
 * 没开放的伙伴排在最后，右边不显示百分比、只写「未开放」。这一整块不能点。
 */
@Composable
private fun RankingCard(rows: List<RankRow>, showPoints: Boolean) {
    Column(Modifier.fillMaxWidth()) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("今天的排行", fontSize = 14.sp, fontWeight = FontWeight.Medium, color = TextMain)
            Spacer(Modifier.weight(1f))
            Text("完成率高的在前", fontSize = 11.sp, color = Faint)
        }
        Spacer(Modifier.height(8.dp))
        CardBox {
            rows.forEachIndexed { i, row ->
                if (i > 0) {
                    Box(Modifier.fillMaxWidth().padding(horizontal = 16.dp).height(1.dp).background(Line))
                }
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(if (row.me) RowMe else Color.Transparent)
                        .padding(horizontal = 14.dp, vertical = 11.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${i + 1}",
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (i < 3) Brand else Faint,
                        modifier = Modifier.width(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Avatar(name = row.name, color = row.color, size = 30.dp, image = row.avatarImage)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                row.name,
                                fontSize = 14.sp,
                                fontWeight = if (row.me) FontWeight.Bold else FontWeight.Medium,
                                color = TextMain,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            if (row.me) {
                                Spacer(Modifier.width(6.dp))
                                Text("我", fontSize = 10.sp, color = Brand)
                            }
                        }
                        Spacer(Modifier.height(2.dp))
                        Text(
                            if (row.hidden) {
                                "还没开放任务和积分"
                            } else if (!showPoints || row.pointsHidden) {
                                "连续 ${row.streak} 天"
                            } else {
                                "连续 ${row.streak} 天 · 积分 ${fmtPoints(row.points)}"
                            },
                            fontSize = 11.sp,
                            color = Faint,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        if (row.hidden) "未开放" else "${row.percent}%",
                        fontSize = 15.sp,
                        fontWeight = FontWeight.Bold,
                        color = when {
                            row.hidden -> Faint
                            row.percent >= 100 -> Ok
                            else -> TextMain
                        },
                    )
                }
            }
        }
    }
}
