package com.ruomu.well.ui.common

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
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
import com.ruomu.well.data.TaskKind
import com.ruomu.well.domain.TaskLine
import com.ruomu.well.domain.TodoState
import com.ruomu.well.domain.scheduleLabel
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.Danger
import com.ruomu.well.ui.theme.DangerSoft
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.Line
import com.ruomu.well.ui.theme.Muted
import com.ruomu.well.ui.theme.Ok
import com.ruomu.well.ui.theme.OkSoft
import com.ruomu.well.ui.theme.TextMain
import com.ruomu.well.ui.theme.hexToColor

/**
 * 一个任务一行。统计页「我的每个任务」和「我的 → 数据 → 本地任务」共用。
 *
 * [showRate] 决定副标题写什么：
 *  - true（统计页）：`周一至周五 · 近 30 天 40% · 共 12 次 · 最长 3 天`，右边是当前连续天数；
 *  - false（数据面板）：`周一至周五 · 打卡 12 次`，右边仍是连续 / 待做标签。
 *
 *
 *  - 这一行末尾把该任务**所有天**的图片汇总画出来（[TaskLine.images]），点缩略图看大图；
 *    统计页和「本地任务」面板都有，任务删了 / 改过名也照样能看到它留下的图；
 *  - 已结束（删除或改名后留下的旧任务，`task.archived`）标题变灰、右侧挂「已结束」标签。
 */
@Composable
fun TaskLineRow(
    line: TaskLine,
    modifier: Modifier = Modifier,
    showRate: Boolean = true,
    /** 非空时在行内显示「删除全部记录」小按钮（本地任务面板用；统计页不传）。 */
    onDeleteAll: (() -> Unit)? = null,
) {
    val t = line.task
    var viewing by remember(line.task.id) { mutableStateOf<String?>(null) }
    Row(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.Top,
    ) {
        Box(
            Modifier
                .padding(top = 2.dp)
                .width(4.dp)
                .height(26.dp)
                .clip(CircleShape)
                .background(hexToColor(t.color)),
        )
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(
                text = t.title,
                fontSize = 14.sp,
                fontWeight = FontWeight.Medium,
                color = if (t.archived) Muted else TextMain,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(3.dp))
            Text(
                text = when {
                    t.kind == TaskKind.TODO -> "${scheduleLabel(t)} · 打卡 ${line.checks} 次"
                    // 只写周期 + 完成率：一行放得下，不会被窄屏截掉后半句
                    showRate -> "${scheduleLabel(t)} · 近 30 天 ${line.percent30?.let { "$it%" } ?: "—"}"
                    else -> "${scheduleLabel(t)} · 打卡 ${line.checks} 次"
                },
                fontSize = 11.sp,
                color = Faint,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            // 次数与历史最长单独一行：和上面那行挤在一起时，窄屏会把「最长」吃掉
            if (showRate && t.kind != TaskKind.TODO) {
                Spacer(Modifier.height(2.dp))
                Text(
                    "共 ${line.checks} 次 · 最长 ${line.best} 天",
                    fontSize = 11.sp,
                    color = Faint,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            // 该任务所有天的图片汇总：按日期升序平铺，点开看大图
            if (line.images.isNotEmpty()) {
                Spacer(Modifier.height(8.dp))
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    line.images.forEach { imgId ->
                        PhotoThumb(
                            id = imgId,
                            size = 44.dp,
                            corner = 8.dp,
                            onClick = { viewing = imgId },
                        )
                    }
                }
            }
            if (onDeleteAll != null) {
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "删除全部记录",
                    fontSize = 11.sp,
                    color = Danger,
                    modifier = Modifier
                        .clip(RoundedCornerShape(4.dp))
                        .clickable(onClick = onDeleteAll)
                        .padding(vertical = 4.dp),
                )
            }
        }
        Spacer(Modifier.width(10.dp))
        if (t.kind == TaskKind.TODO) {
            when {
                // 做过的待办：不管是进行中还是后来结束 / 删掉，都按「完成」显示
                line.todoState == TodoState.DONE -> TagPill("完成", OkSoft, Ok)
                t.archived -> TagPill("已结束", Line, Muted)
                else -> TodoTag(line)
            }
        } else if (t.archived) {
            TagPill("已结束", Line, Muted)
        } else {
            Column(horizontalAlignment = Alignment.End) {
                Text(
                    "${line.current}",
                    fontSize = 18.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = if (line.current > 0) Brand else Faint,
                )
                Text("连续", fontSize = 10.sp, color = Faint)
            }
        }
    }

    val viewId = viewing
    if (viewId != null) {
        ImageViewer(viewId) { viewing = null }
    }
}

@Composable
private fun TagPill(text: String, bg: Color, fg: Color) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(bg)
            .padding(horizontal = 8.dp, vertical = 3.dp),
    ) {
        Text(text, fontSize = 11.sp, color = fg)
    }
}

/** 一次性待办的右侧标签：完成 / 待做 / 逾期。 */
@Composable
private fun TodoTag(line: TaskLine) {
    val (text, bg, fg) = when (line.todoState) {
        TodoState.DONE -> Triple("完成", OkSoft, Ok)
        TodoState.PENDING -> Triple("待做", Line, Muted)  // 原来硬编码 #F2F3F7，和卡片底色几乎一样
        TodoState.OVERDUE -> Triple(
            if (line.overdueDays > 0) "逾期 ${line.overdueDays} 天" else "逾期",
            DangerSoft,
            Danger,
        )
    }
    TagPill(text, bg, fg)
}
