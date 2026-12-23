package com.ruomu.well.ui.sheet
import com.ruomu.well.ui.theme.wellShadow
import com.ruomu.well.ui.theme.wellCard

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
import androidx.compose.foundation.layout.offset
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruomu.well.data.MAX_TASK_IMAGES
import com.ruomu.well.domain.MakeupItem
import com.ruomu.well.domain.WellViewModel
import com.ruomu.well.domain.prettyDate
import com.ruomu.well.ui.common.PhotoThumb
import com.ruomu.well.ui.common.rememberPhotoPicker
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.BrandSoft
import com.ruomu.well.ui.theme.BrandDark
import com.ruomu.well.ui.theme.Card
import com.ruomu.well.ui.theme.Danger
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.Line
import com.ruomu.well.ui.theme.Muted
import com.ruomu.well.ui.theme.TextMain
import com.ruomu.well.ui.theme.hexToColor

/**
 * 补卡清单：最近两周「那天该做但没打卡」的每日任务，按日期倒序分组。
 *
 * 点「补卡」先弹一个确认框——补上就固定 +1 分、条目立刻消失、不能撤回，
 * 误触一次就会在积分里留下一条假记录，所以这里宁可多问一句。
 */
@Composable
fun MakeupSheet(
    items: List<MakeupItem>,
    vm: WellViewModel,
    /** 补卡算不算分（「我的 → 数据 → 积分」里设的）。只影响说明文字，实际分值在算分时定。 */
    makeupScore: Boolean = true,
    onDismiss: () -> Unit,
    /** 确认补卡：第二项是可选挂的图片（归上传当天）。 */
    onMakeup: (MakeupItem, List<String>) -> Unit,
) {
    var pending by remember { mutableStateOf<MakeupItem?>(null) }
    // 补卡确认框里选的图（还没保存）：取消 / 关掉要删掉这些草稿文件
    var pendingImages by remember { mutableStateOf(emptyList<String>()) }
    var pendingAdded by remember { mutableStateOf(emptyList<String>()) }
    var photoError by remember { mutableStateOf("") }
    val picker = rememberPhotoPicker(vm) { id ->
        if (id == null) {
            photoError = "这张图片读不出来，换一张试试"
        } else if (pendingImages.size >= MAX_TASK_IMAGES || id in pendingImages) {
            vm.discardDraftImages(listOf(id))
        } else {
            photoError = ""
            pendingImages = pendingImages + id
            pendingAdded = pendingAdded + id
        }
    }
    fun closePending(discard: Boolean) {
        if (discard && pendingAdded.isNotEmpty()) vm.discardDraftImages(pendingAdded)
        pending = null
        pendingImages = emptyList()
        pendingAdded = emptyList()
        photoError = ""
    }

    AppSheet(onDismiss = onDismiss) {
        Column(
            Modifier
                .weight(1f, fill = false)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("补卡", fontSize = 20.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
                Spacer(Modifier.width(8.dp))
                Text(
                    text = "最近两周漏掉的",
                    fontSize = 12.sp,
                    color = Faint,
                    modifier = Modifier.padding(top = 4.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = if (makeupScore) "补一张算 1 分，补上以后不能撤回。" else "补一张不算分，补上以后不能撤回。",
                fontSize = 12.sp,
                color = Muted,
            )
            Spacer(Modifier.height(16.dp))

            if (items.isEmpty()) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(top = 48.dp, bottom = 40.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("🌱", fontSize = 36.sp)
                    Spacer(Modifier.height(10.dp))
                    Text("最近两周没有漏掉的，保持住", fontSize = 14.sp, color = Muted)
                }
            } else {
                val groups = items.groupBy { it.date }.toSortedMap(compareByDescending { it })
                groups.forEach { (date, list) ->
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            text = prettyDate(date),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = Muted,
                        )
                        Spacer(Modifier.weight(1f))
                        Text("${list.size} 项没做", fontSize = 12.sp, color = Faint)
                    }
                    Spacer(Modifier.height(8.dp))
                    val shape = RoundedCornerShape(14.dp)
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .wellShadow(2.dp, shape)
                            .clip(shape)
                            .background(wellCard()),
                    ) {
                        list.forEachIndexed { index, item ->
                            if (index > 0) {
                                Box(
                                    Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp)
                                        .height(1.dp)
                                        .background(Line),
                                )
                            }
                            MakeupRow(item = item, onMakeup = {
                                pendingImages = emptyList()
                                pendingAdded = emptyList()
                                photoError = ""
                                pending = item
                            })
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                }
            }
        }

        Row(
            Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 20.dp, top = 4.dp, bottom = 8.dp),
            horizontalArrangement = Arrangement.Center,
        ) {
            TextButton(onClick = onDismiss) {
                Text("收起", color = Muted, fontSize = 15.sp)
            }
        }
    }

    val target = pending
    if (target != null) {
        AlertDialog(
            onDismissRequest = { closePending(discard = true) },
            title = { Text("补这张卡？") },
            text = {
                Column {
                    Text(
                        "补 ${prettyDate(target.date)} 的「${target.task.title}」，" +
                            (if (makeupScore) "得 1 分。" else "不算分。") +
                            "补上以后不能撤回。",
                    )
                    Spacer(Modifier.height(10.dp))
                    Text(
                        "图（可选，${pendingImages.size}/$MAX_TASK_IMAGES）：补卡传的图算今天（上传当天）的，不挂在被补的那天。",
                        fontSize = 12.sp,
                        color = Muted,
                    )
                    if (pendingImages.isNotEmpty()) {
                        Spacer(Modifier.height(8.dp))
                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            pendingImages.forEach { imgId ->
                                Box {
                                    PhotoThumb(id = imgId, size = 56.dp, corner = 8.dp)
                                    Box(
                                        Modifier
                                            .align(Alignment.TopEnd)
                                            .offset(x = 4.dp, y = (-4).dp)
                                            .size(20.dp)
                                            .clip(CircleShape)
                                            .background(Color(0xCC1F2937))
                                            .clickable {
                                                pendingImages = pendingImages.filterNot { it == imgId }
                                                if (imgId in pendingAdded) {
                                                    vm.discardDraftImages(listOf(imgId))
                                                    pendingAdded = pendingAdded.filterNot { it == imgId }
                                                }
                                            },
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text("×", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        if (pendingImages.size < MAX_TASK_IMAGES) {
                            MiniPill("从相册选") { photoError = ""; picker.pickGallery() }
                            MiniPill("拍照") { photoError = ""; picker.takePhoto() }
                        } else {
                            Text("最多 $MAX_TASK_IMAGES 张", fontSize = 12.sp, color = Faint)
                        }
                    }
                    if (photoError.isNotBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(photoError, fontSize = 12.sp, color = Danger)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    val picked = pendingImages
                    pending = null
                    pendingImages = emptyList()
                    pendingAdded = emptyList()
                    photoError = ""
                    onMakeup(target, picked)
                }) { Text("补卡", color = Brand) }
            },
            dismissButton = {
                TextButton(onClick = { closePending(discard = true) }) { Text("取消", color = Muted) }
            },
        )
    }
}

@Composable
private fun MiniPill(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(BrandSoft)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp),
    ) {
        Text(label, fontSize = 12.sp, color = BrandDark, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun MakeupRow(item: MakeupItem, onMakeup: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 12.dp, top = 12.dp, bottom = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(4.dp)
                .height(24.dp)
                .clip(CircleShape)
                .background(hexToColor(item.task.color)),
        )
        Spacer(Modifier.width(12.dp))
        Text(
            text = item.task.title,
            fontSize = 15.sp,
            fontWeight = FontWeight.Medium,
            color = TextMain,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        Spacer(Modifier.width(10.dp))
        Box(
            Modifier
                .clip(RoundedCornerShape(50))
                .background(BrandSoft)
                .clickable(onClick = onMakeup)
                .padding(horizontal = 14.dp, vertical = 7.dp),
        ) {
            Text("补卡", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = Brand)
        }
    }
}
