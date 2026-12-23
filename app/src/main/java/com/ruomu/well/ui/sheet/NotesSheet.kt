package com.ruomu.well.ui.sheet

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruomu.well.data.Note
import com.ruomu.well.domain.WellViewModel
import com.ruomu.well.domain.noteGroups
import com.ruomu.well.domain.notesSorted
import com.ruomu.well.domain.todayStr
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.BrandSoft
import com.ruomu.well.domain.takeCodePoints
import com.ruomu.well.ui.theme.Danger
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.Line
import com.ruomu.well.ui.theme.Muted
import com.ruomu.well.ui.theme.TextMain
import com.ruomu.well.ui.theme.FieldBgDim
import com.ruomu.well.ui.theme.FieldBgSoft
import kotlinx.coroutines.delay

/**
 * 随手记面板：写一句、记下来、过去按天翻、删掉。
 *
 * 和网页版一样是「极简、没有目录」：不设标题、不分类、不能编辑（改就删了重写）。
 * **只存本机**，不传服务器、不进伙伴页、不被统计读到。
 */
@Composable
fun NotesSheet(vm: WellViewModel, onDismiss: () -> Unit, onHint: (String) -> Unit = {}) {
    var text by remember { mutableStateOf("") }
    var expanded by remember { mutableStateOf(false) }
    var flash by remember { mutableStateOf(false) }
    var pendingDelete by remember { mutableStateOf<Note?>(null) }
    val today = todayStr()
    val list = notesSorted(vm.data.notes)

    LaunchedEffect(flash) {
        if (flash) {
            delay(1500)
            flash = false
        }
    }

    AppSheet(onDismiss = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Text("随手记", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
            Spacer(Modifier.height(6.dp))
            Text(
                "写什么都行，不用标题。只有你自己看得到，不会传到服务器。",
                fontSize = 13.sp,
                color = Muted,
                lineHeight = 19.sp,
            )

            Spacer(Modifier.height(12.dp))
            OutlinedTextField(
                value = text,
                onValueChange = { text = it.takeCodePoints(2000) },  // 按码点截断，不吞掉也不切出半个 emoji
                placeholder = { Text("今天做了什么、想到什么、有什么没做完…", fontSize = 14.sp, color = Faint) },
                minLines = 4,
                maxLines = 8,
                modifier = Modifier.fillMaxWidth(),
            )

            Spacer(Modifier.height(10.dp))
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .clip(RoundedCornerShape(13.dp))
                    .background(if (text.isBlank()) FieldBgDim else Brand)
                    .clickable(enabled = text.isNotBlank()) {
                        if (vm.addNote(text)) {
                            text = ""
                            flash = true
                        }
                    },
                contentAlignment = Alignment.Center,
            ) {
                Text("记下来", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = Color.White)
            }
            if (flash) {
                Spacer(Modifier.height(6.dp))
                Text("记下了", fontSize = 12.sp, color = Brand)
            }

            Spacer(Modifier.height(18.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("过去的记录", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextMain)
                Spacer(Modifier.weight(1f))
                Text("共 ${list.size} 条", fontSize = 12.sp, color = Faint)
                if (list.isNotEmpty()) {
                    Spacer(Modifier.width(10.dp))
                    Text(
                        if (expanded) "收起" else "展开",
                        fontSize = 12.sp,
                        color = Brand,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .background(BrandSoft)
                            .clickable { expanded = !expanded }
                            .padding(horizontal = 10.dp, vertical = 5.dp),
                    )
                }
            }

            if (list.isEmpty()) {
                Spacer(Modifier.height(20.dp))
                Column(
                    Modifier.fillMaxWidth(),
                    horizontalAlignment = Alignment.CenterHorizontally,
                ) {
                    Text("✍️", fontSize = 32.sp)
                    Spacer(Modifier.height(8.dp))
                    Text("还没有记过。", fontSize = 14.sp, color = TextMain)
                    Spacer(Modifier.height(4.dp))
                    Text("今天先写一句试试，比如「今天没跑步，明天补」。", fontSize = 12.sp, color = Faint)
                }
            } else if (expanded) {
                noteGroups(vm.data.notes, today).forEach { group ->
                    Spacer(Modifier.height(14.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(group.label, fontSize = 12.sp, color = Muted)
                        Spacer(Modifier.weight(1f))
                        Text("${group.notes.size} 条", fontSize = 11.sp, color = Faint)
                    }
                    Spacer(Modifier.height(6.dp))
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(FieldBgSoft),
                    ) {
                        group.notes.forEachIndexed { index, note ->
                            if (index > 0) {
                                Box(Modifier.fillMaxWidth().padding(horizontal = 12.dp).height(1.dp).background(Line))
                            }
                            Row(
                                Modifier.fillMaxWidth().padding(start = 12.dp, end = 6.dp, top = 10.dp, bottom = 10.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text(note.text, fontSize = 14.sp, color = TextMain, lineHeight = 21.sp)
                                    Spacer(Modifier.height(3.dp))
                                    Text(timeOfNote(note.at), fontSize = 11.sp, color = Faint)
                                }
                                Text(
                                    "删除",
                                    fontSize = 12.sp,
                                    color = Danger,
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { pendingDelete = note }
                                        .padding(horizontal = 10.dp, vertical = 6.dp),
                                )
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Row(horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                Text(
                    "收起",
                    fontSize = 14.sp,
                    color = Muted,
                    modifier = Modifier
                        .clip(RoundedCornerShape(12.dp))
                        .clickable(onClick = onDismiss)
                        .padding(horizontal = 24.dp, vertical = 10.dp),
                )
            }
            Spacer(Modifier.height(14.dp))
        }
    }

    val target = pendingDelete
    if (target != null) {
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            title = { Text("删除这条记录") },
            text = { Text("删掉就找不回来了。") },
            confirmButton = {
                TextButton(onClick = {
                    vm.deleteNote(target.id)
                    pendingDelete = null
                    // 删完由页面层的 HintOverlay 飘一句「已删除」
                    onHint("已删除")
                }) { Text("删除", color = Danger) }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text("取消", color = Muted) }
            },
        )
    }
}

/** 一条记录的时间：今天的写 "14:32"，不是今天的写 "12/02 14:32"。 */
internal fun timeOfNote(iso: String): String {
    val d = com.ruomu.well.domain.localDateOf(iso)
    val hm = com.ruomu.well.domain.hmOf(iso)
    if (hm.isBlank()) return ""
    return if (d == todayStr()) hm else "${com.ruomu.well.domain.shortDate(d)} $hm"
}
