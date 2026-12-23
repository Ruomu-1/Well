package com.ruomu.well.ui.sheet
import com.ruomu.well.ui.theme.wellCard

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruomu.well.data.Task
import com.ruomu.well.data.TaskKind
import com.ruomu.well.domain.DayItem
import com.ruomu.well.domain.DayStatus
import com.ruomu.well.domain.dayImagesOn
import com.ruomu.well.domain.dayStats
import com.ruomu.well.domain.deadlineOf
import com.ruomu.well.domain.daysBetween
import com.ruomu.well.domain.fmtPoints
import com.ruomu.well.domain.hmOf
import com.ruomu.well.domain.planFirstOrder
import com.ruomu.well.domain.pointsOfCheck
import com.ruomu.well.domain.prettyDate
import com.ruomu.well.domain.shortDate
import com.ruomu.well.domain.weekdayLabel
import com.ruomu.well.ui.common.ImageViewer
import com.ruomu.well.ui.common.PhotoThumb
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.BrandSoft
import com.ruomu.well.ui.theme.Card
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

/**
 * 「那天清单」面板：日历里点某一天打开。
 *
 *  - 过去和今天：只读，不提供改历史（补卡去补卡清单，那里要二次确认）；**当天的任务图片可回看 / 手动删**
 *    （往天的图只存在本机，服务器按上传时间 3 天清，本机不自动删）
 *  - 未来：列出那天会轮到的任务（**一次性计划排在最上边、日常任务在下**），底部给一个「给这天做一个规划」
 *    直接建当天到期的待办；**所有行都可点开改**（行尾带小铅笔，复用任务编辑面板，保存后回到
 *    这一天的清单）；日常（固定）任务也在未来日可改，副标题小字按所选周几显示。
 */
@Composable
fun DaySheet(
    date: String,
    today: String,
    items: List<DayItem>,
    settle: String,
    showPoints: Boolean,
    onDismiss: () -> Unit,
    onAddTodo: (() -> Unit)? = null,
    /** 未来日点任务行打开编辑面板（一次性计划和日常任务都可改）；不传 = 整张清单只读。 */
    onEdit: ((Task) -> Unit)? = null,
    /** 删某条任务在 [date] 这一天的某张图；不传 = 只读（不显示 × 按钮）。 */
    onDeleteImage: ((taskId: String, imageId: String) -> Unit)? = null,
    /** 删掉某条历史打卡记录（只传 CheckIn.id）；不传 = 不显示删记录按钮。 */
    onDeleteCheck: ((checkInId: String) -> Unit)? = null,
) {
    val stats = dayStats(items)
    val isFuture = date > today
    var viewing by remember { mutableStateOf<String?>(null) }
    var pendingDelete by remember { mutableStateOf<Pair<String, String>?>(null) }
    var pendingDeleteCheck by remember { mutableStateOf<DayItem?>(null) }
    val relative = when {
        date == today -> "今天"
        isFuture -> "${daysBetween(today, date)} 天后"
        else -> "${daysBetween(date, today)} 天前"
    }

    AppSheet(onDismiss = onDismiss) {
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(prettyDate(date), fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
                Spacer(Modifier.weight(1f))
                Text(relative, fontSize = 12.sp, color = Faint)
            }
            Spacer(Modifier.height(14.dp))

            if (items.isEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 36.dp, bottom = 32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("这天没有安排", fontSize = 14.sp, color = Muted)
                }
            } else {
                val shape = RoundedCornerShape(14.dp)
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(shape)
                        .background(wellCard()),
                ) {
                    // 未来日：一次性计划排在最上边、日常任务在下（过去 / 今天保持原顺序）
                val shown = if (isFuture) planFirstOrder(items) else items
                shown.forEachIndexed { index, item ->
                        if (index > 0) {
                            Box(
                                Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 16.dp)
                                    .height(1.dp)
                                    .background(Line),
                            )
                        }
                        // 未来日一次性计划和日常任务都可点开改；过去 / 今天仍只读
                        val editable = isFuture && onEdit != null
                        DayRow(
                            item = item,
                            date = date,
                            today = today,
                            settle = settle,
                            showPoints = showPoints,
                            onOpenImage = { viewing = it },
                            editable = editable,
                            onEdit = if (editable) ({ onEdit?.invoke(item.task) }) else null,
                            onDeleteImage = onDeleteImage?.let { del ->
                                { taskId, imgId -> pendingDelete = taskId to imgId }
                            },
                            onDeleteCheck = onDeleteCheck?.let { cb ->
                                { item -> pendingDeleteCheck = item }
                            },
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        Column(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, bottom = 8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                text = when {
                    items.isEmpty() -> ""
                    isFuture -> "这天共 ${stats.total} 项计划"
                    date == today -> "这天完成 ${stats.done}/${stats.total} 项"
                    else -> "这天完成 ${stats.done}/${stats.total} 项，漏了 ${stats.missed} 项"
                },
                fontSize = 13.sp,
                color = Muted,
            )
            if (isFuture && onAddTodo != null) {
                Spacer(Modifier.height(10.dp))
                Button(
                    onClick = onAddTodo,
                    shape = RoundedCornerShape(12.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Brand, contentColor = Card),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(46.dp),
                ) {
                    Text("给这天做一个规划", fontSize = 15.sp, fontWeight = FontWeight.Medium)
                }
            }
            TextButton(onClick = onDismiss) {
                Text("收起", color = Muted, fontSize = 15.sp)
            }
        }
    }

    val viewId = viewing
    if (viewId != null) {
        ImageViewer(id = viewId, onDismiss = { viewing = null })
    }

    val delCheck = pendingDeleteCheck
    if (delCheck != null && delCheck.check != null && onDeleteCheck != null) {
        val check = delCheck.check
        AlertDialog(
            onDismissRequest = { pendingDeleteCheck = null },
            title = { Text("删掉这条打卡记录？") },
            text = {
                Text(
                    "会删掉「${delCheck.task.title}」在 ${prettyDate(date)} 的这条打卡记录和它带来的积分；" +
                        "任务本身、当天图片和已经生成的漏做扣分都不会动。删除后不能恢复，同步过的服务器上也会一起删掉。",
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    pendingDeleteCheck = null
                    onDeleteCheck(check.id)
                }) { Text("删除", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDeleteCheck = null }) { Text("取消", color = Muted) }
            },
        )
    }

    val del = pendingDelete
    if (del != null && onDeleteImage != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删掉这张图？") },
            text = { Text("只删这一天的这一张图，不影响打卡记录；删了以后不能恢复。") },
            confirmButton = {
                TextButton(onClick = {
                    pendingDelete = null
                    onDeleteImage(del.first, del.second)
                }) { Text("删除", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消", color = Muted) }
            },
        )
    }
}

@Composable
private fun DayRow(
    item: DayItem,
    date: String,
    today: String,
    settle: String,
    showPoints: Boolean,
    onOpenImage: (String) -> Unit,
    editable: Boolean = false,
    onEdit: (() -> Unit)? = null,
    onDeleteImage: ((String, String) -> Unit)?,
    onDeleteCheck: ((DayItem) -> Unit)? = null,
) {
    val t = item.task
    val dayImages = dayImagesOn(t.dayImages, date)
    Row(
        Modifier
            .fillMaxWidth()
            .then(if (onEdit != null) Modifier.clickable(onClick = onEdit) else Modifier)
            .padding(horizontal = 16.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(26.dp)
                .clip(CircleShape)
                .background(hexToColor(t.color)),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = t.title,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = if (item.status == DayStatus.OVERDUE && item.check == null) Muted else TextMain,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (t.archived) {
                    Spacer(Modifier.width(6.dp))
                    // 任务本身已结束，和当天打卡状态（还没做 / 已完成 / 超时）分开标
                    Box(
                        Modifier
                            .clip(RoundedCornerShape(50))
                            .background(Line)
                            .padding(horizontal = 6.dp, vertical = 1.dp),
                    ) {
                        Text("已结束", fontSize = 10.sp, color = Muted)
                    }
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = subText(item, date, settle, showPoints),
                fontSize = 12.sp,
                color = if (item.status == DayStatus.OVERDUE && item.check == null && date == today) Danger else Faint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // 这一天的任务图片：点缩略图看大图，点右上角 × 删除这张
            if (dayImages.isNotEmpty()) {
                Spacer(Modifier.height(6.dp))
                FlowRow(
                    horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp),
                ) {
                    dayImages.forEach { imgId ->
                        Box {
                            PhotoThumb(
                                id = imgId,
                                size = 52.dp,
                                corner = 8.dp,
                                onClick = { onOpenImage(imgId) },
                            )
                            if (onDeleteImage != null) {
                                Box(
                                    Modifier
                                        .align(Alignment.TopEnd)
                                        .size(20.dp)
                                        .clip(CircleShape)
                                        .background(Color(0xCC1F2937))
                                        .clickable { onDeleteImage(t.id, imgId) },
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Text("×", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                    }
                }
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                StatusTag(item)
                if (editable) {
                    Spacer(Modifier.width(6.dp))
                    Icon(
                        imageVector = Icons.Filled.Edit,
                        contentDescription = "可以修改",
                        tint = Faint,
                        modifier = Modifier.size(15.dp),
                    )
                }
            }
            if (item.check != null && onDeleteCheck != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    "删除当日记录",
                    fontSize = 11.sp,
                    color = Danger,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable { onDeleteCheck(item) }
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                )
            }
        }
    }
}

private fun subText(item: DayItem, date: String, settle: String, showPoints: Boolean): String {
    val t = item.task
    val c = item.check
    if (c != null) {
        val head = if (item.checkedOn != null) {
            "${shortDate(item.checkedOn)} ${hmOf(c.at)} 打的卡"
        } else if (c.makeup) {
            "补的卡"
        } else {
            "${hmOf(c.at)} 打卡"
        }
        return if (c.makeup && showPoints) "$head · 得 ${fmtPoints(pointsOfCheck(c))} 分" else head
    }
    return when (t.kind) {
        TaskKind.DAILY -> "${weekdayLabel(t.weekdays)} · 截止 ${deadlineOf(t, settle)}"
        TaskKind.CYCLE -> {
            val day = item.cycleDay
            val time = item.cycleTime
            if (day != null && time != null) "第 $day 天 · 截止 $time" else "自定义打卡周期"
        }
        TaskKind.TODO -> {
            val due = t.dueDate
            if (due == null) "一次性" else "一次性 · ${shortDate(due)} 到期"
        }
    }
}

/**
 * 当天状态标签：还没做 / 已完成 / 超时。
 * 「超时」涵盖原本的漏做、已过截止和迟到卡；超时里如果是补的卡，标成「超时 · 已补卡」。
 * 任务已结束是另一个维度的标签，挂在标题后面。
 */
@Composable
private fun StatusTag(item: DayItem) {
    val status = item.status
    val makeup = item.check?.makeup == true
    val (text, bg, fg) = when (status) {
        DayStatus.DONE -> Triple("已完成", OkSoft, Ok)
        DayStatus.PENDING -> Triple("还没做", FieldBgMid, Muted)
        DayStatus.OVERDUE -> if (makeup) {
            Triple("超时 · 已补卡", DangerSoft, Danger)
        } else {
            Triple("超时", DangerSoft, Danger)
        }
    }
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(text, fontSize = 11.sp, color = fg)
    }
}
