package com.ruomu.well.ui.sheet

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.ruomu.well.data.TASK_COLORS
import com.ruomu.well.domain.DEFAULT_THEME
import com.ruomu.well.domain.THEME_PRESETS
import com.ruomu.well.domain.WellViewModel
import com.ruomu.well.domain.hslOf
import com.ruomu.well.domain.hslToHex
import com.ruomu.well.domain.normalizeHex
import com.ruomu.well.ui.common.Avatar
import com.ruomu.well.ui.common.rememberPhotoPicker
import com.ruomu.well.domain.codePointLen
import com.ruomu.well.domain.takeCodePoints
import com.ruomu.well.ui.common.copySensitive
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.BrandDark
import com.ruomu.well.ui.theme.BrandSoft
import com.ruomu.well.ui.theme.Danger
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.Line
import kotlinx.coroutines.delay
import com.ruomu.well.ui.theme.Muted
import com.ruomu.well.ui.theme.Ok
import com.ruomu.well.ui.theme.TextMain
import com.ruomu.well.ui.theme.hexToColor
import com.ruomu.well.ui.theme.FieldBg
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

/** 头像可选的底色：任务色 6 个 + 两个中性色，凑成 8 个。 */
private val AVATAR_COLORS = TASK_COLORS + listOf("#0F172A", "#DC2626")

/** 头像可选的表情（一个人一个，够用且一眼能认）。 */
private val AVATAR_EMOJIS = listOf(
    "🙂", "😀", "🐱", "🐶", "🌱", "🔥",
    "⭐", "🌙", "🍀", "🐳", "☕", "🎯",
)

/**
 * 头像面板：传照片，或选底色 + 一个 emoji（支持照片）。
 *
 * 照片：从相册选或直接拍照，压成 JPG 存本机并同步到服务器（伙伴也能看到）；
 * 传了照片就显示照片，不传 / 点「恢复默认」仍是原来的底色 + 表情。
 * 换照片会删掉本机旧文件，服务器在 upsertUser 里看到 avatarImage 变了会自己删旧头像。
 */
@Composable
fun AvatarSheet(vm: WellViewModel, onDismiss: () -> Unit, onSaved: () -> Unit = {}) {
    val p = vm.data.profile
    val nickname = p?.nickname.orEmpty().ifBlank { "我" }
    var color by remember { mutableStateOf(p?.avatarColor.orEmpty().ifBlank { AVATAR_COLORS.first() }) }
    var emoji by remember { mutableStateOf(p?.avatarEmoji.orEmpty()) }
    // 照片草稿：点「保存」才真正写进账号；新导入还没保存的图，取消 / 换掉时要删文件
    var photo by remember { mutableStateOf(p?.avatarImage.orEmpty()) }
    var added by remember { mutableStateOf(emptyList<String>()) }
    var photoError by remember { mutableStateOf("") }
    val picker = rememberPhotoPicker(vm) { id ->
        if (id == null) {
            photoError = "这张图片读不出来，换一张试试"
        } else {
            photoError = ""
            val stale = added.filter { it != id }
            if (stale.isNotEmpty()) {
                vm.discardDraftImages(stale)
                added = added.filter { it == id }
            }
            if (id !in added) added = added + id
            photo = id
        }
    }
    fun discardDrafts(keep: String) {
        val drop = added.filter { it != keep }
        if (drop.isNotEmpty()) {
            vm.discardDraftImages(drop)
            added = added.filter { it == keep }
        }
    }

    AppSheet(onDismiss = { discardDrafts(""); onDismiss() }) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Text("头像", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
            Spacer(Modifier.height(6.dp))
            Text(
                "可以传一张照片当头像，也可以选一个底色和一个表情。都会同步给伙伴，TA 那边看到的就是这个。",
                fontSize = 13.sp,
                color = Muted,
                lineHeight = 19.sp,
            )

            Spacer(Modifier.height(18.dp))
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                Avatar(name = nickname, color = color, size = 76.dp, emoji = emoji, image = photo)
                Spacer(Modifier.height(8.dp))
                Text(
                    when {
                        photo.isNotBlank() -> nickname
                        emoji.isBlank() -> "$nickname（用名字首字）"
                        else -> nickname
                    },
                    fontSize = 13.sp,
                    color = Muted,
                )
            }

            Spacer(Modifier.height(16.dp))
            Text("照片", fontSize = 12.sp, color = Faint)
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                OptionPill("从相册选") { photoError = ""; picker.pickGallery() }
                OptionPill("拍照") { photoError = ""; picker.takePhoto() }
                if (photo.isNotBlank()) {
                    OptionPill("恢复默认") { photoError = ""; photo = "" }
                }
            }
            Spacer(Modifier.height(6.dp))
            Text(
                if (photo.isBlank()) {
                    "现在没传照片，用下面的底色 + 表情当头像。"
                } else {
                    "现在用照片当头像，伙伴也看得到；下面的底色和表情留着当默认。"
                },
                fontSize = 11.sp,
                color = Faint,
                lineHeight = 16.sp,
            )
            if (photoError.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(photoError, fontSize = 12.sp, color = Danger)
            }

            Spacer(Modifier.height(20.dp))
            Text("底色", fontSize = 12.sp, color = Faint)
            Spacer(Modifier.height(8.dp))
            // 8 个色块一行 38dp 需要 374dp，360dp 的机器会挤出屏幕（点不到最后一个），
            // 所以用 FlowRow：宽就一行、窄就自动折行。
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                AVATAR_COLORS.forEach { hex ->
                    val selected = normalizeHex(hex) == normalizeHex(color)
                    Box(
                        Modifier
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(hexToColor(hex))
                            .border(
                                width = if (selected) 3.dp else 0.dp,
                                color = if (selected) Color.White else Color.Transparent,
                                shape = CircleShape,
                            )
                            .clickable { color = hex },
                        contentAlignment = Alignment.Center,
                    ) {
                        if (selected) {
                            Icon(Icons.Filled.Check, contentDescription = "已选", tint = Color.White, modifier = Modifier.size(18.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            Text("表情", fontSize = 12.sp, color = Faint)
            Spacer(Modifier.height(8.dp))
            // 12 个表情分两行，每行 6 个
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                AVATAR_EMOJIS.chunked(6).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        row.forEach { e ->
                            val selected = emoji == e
                            Box(
                                Modifier
                                    .size(44.dp)
                                    .clip(RoundedCornerShape(12.dp))
                                    .background(if (selected) BrandSoft else FieldBg)
                                    .clickable { emoji = if (selected) "" else e },
                                contentAlignment = Alignment.Center,
                            ) {
                                Text(e, fontSize = 22.sp)
                            }
                        }
                    }
                }
                Text(
                    "再点一下已选的表情就取消，改回用名字首字。",
                    fontSize = 11.sp,
                    color = Faint,
                )
            }

            Spacer(Modifier.height(20.dp))
            PrimaryButton("保存", enabled = true) {
                discardDrafts(photo)
                vm.setAvatar(color, emoji, photo)
                onDismiss()
                // 保存成功才回调（点遮罩 / 返回键关掉不算），页面层据此飘「已保存」
                onSaved()
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

/** 面板里的一个小胶囊按钮（头像面板选照片 / 恢复默认用）。 */
@Composable
private fun OptionPill(label: String, onClick: () -> Unit) {
    Box(
        Modifier
            .clip(RoundedCornerShape(50))
            .background(BrandSoft)
            .clickable(onClick = onClick)
            .padding(horizontal = 14.dp, vertical = 8.dp),
    ) {
        Text(label, fontSize = 13.sp, color = BrandDark, fontWeight = FontWeight.Medium)
    }
}

/**
 * 改昵称面板：从「我的 → 身份卡」点昵称打开。
 *
 * 只改昵称：身份码、密码、手机号原样不动；保存时非 quiet 的 commit 会立刻触发一次同步，
 * 服务器以手机上的昵称为准（sync 里会更新），伙伴那边也看得到新名字。
 */
@Composable
fun NicknameSheet(vm: WellViewModel, onDismiss: () -> Unit, onSaved: () -> Unit = {}) {
    var name by remember { mutableStateOf(vm.data.profile?.nickname.orEmpty()) }

    AppSheet(onDismiss = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp),
        ) {
            SheetTitle("改昵称", "最多 12 个字，不填就叫「我」。改了之后伙伴那边也会看到新名字。")
            Spacer(Modifier.height(14.dp))
            SheetField("昵称", name, { name = it.takeCodePoints(12) }, "不填就叫「我」")
            Spacer(Modifier.height(16.dp))
            PrimaryButton("保存", enabled = true) {
                vm.setNickname(name)
                onDismiss()
                onSaved()
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

/**
 * 主题色面板：8 个预设 + 自定义（色相 / 饱和度 / 明度三条滑条）。
 *
 * 点预设**立刻生效**（整页马上换色，所见即所得）；滑条上拖的时候只改预览，
 * 点「用这个颜色」才写进设置，避免拖一下写几十次盘。
 */
@Composable
fun ThemeSheet(vm: WellViewModel, onDismiss: () -> Unit, onSaved: () -> Unit = {}) {
    val current = normalizeHex(vm.data.profile?.themeColor.orEmpty()) ?: DEFAULT_THEME
    val (h0, s0, l0) = hslOf(current)
    var h by remember { mutableIntStateOf(h0) }
    var s by remember { mutableIntStateOf(s0) }
    var l by remember { mutableIntStateOf(l0) }
    val preview = hslToHex(h.toFloat(), s / 100f, l / 100f)

    AppSheet(onDismiss = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Text("主题色", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = TextMain)

            Spacer(Modifier.height(18.dp))
            Text("预设", fontSize = 12.sp, color = Faint)
            Spacer(Modifier.height(10.dp))
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                THEME_PRESETS.chunked(4).forEach { row ->
                    Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                        row.forEach { hex ->
                            val selected = normalizeHex(hex) == current
                            Box(
                                Modifier
                                    .size(48.dp)
                                    .clip(CircleShape)
                                    .background(hexToColor(hex))
                                    .clickable {
                                        vm.setThemeColor(hex)
                                        val (nh, ns, nl) = hslOf(hex)
                                        h = nh
                                        s = ns
                                        l = nl
                                    },
                                contentAlignment = Alignment.Center,
                            ) {
                                if (selected) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = "当前主题",
                                        tint = Color.White,
                                        modifier = Modifier.size(20.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(22.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("自定义", fontSize = 12.sp, color = Faint)
                Spacer(Modifier.weight(1f))
                Box(
                    Modifier
                        .size(28.dp)
                        .clip(CircleShape)
                        .background(hexToColor(preview))
                        .border(1.dp, Color(0x22000000), CircleShape),
                )
                Spacer(Modifier.width(8.dp))
                Text(preview, fontSize = 13.sp, color = TextMain, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(10.dp))
            // 三条滑条的底色都按「拖到这儿会得到什么颜色」来画：
            // 色相是整圈彩虹，饱和从灰到纯色，明度从黑到白。拖的时候不用猜。
            GradientSlider(
                label = "色相",
                value = h.toFloat(),
                range = 0f..360f,
                stops = listOf(0f, 60f, 120f, 180f, 240f, 300f, 360f).map {
                    hexToColor(hslToHex(it, 0.85f, 0.55f))
                },
            ) { h = it.roundToInt() }
            GradientSlider(
                label = "饱和",
                value = s.toFloat(),
                range = 0f..100f,
                stops = listOf(
                    hexToColor(hslToHex(h.toFloat(), 0f, (l / 100f).coerceIn(0.35f, 0.75f))),
                    hexToColor(hslToHex(h.toFloat(), 1f, (l / 100f).coerceIn(0.35f, 0.75f))),
                ),
            ) { s = it.roundToInt() }
            GradientSlider(
                label = "明度",
                value = l.toFloat(),
                range = 0f..100f,
                stops = listOf(
                    Color(0xFF000000),
                    hexToColor(hslToHex(h.toFloat(), (s / 100f).coerceIn(0.25f, 1f), 0.5f)),
                    Color(0xFFFFFFFF),
                ),
            ) { l = it.roundToInt() }

            Spacer(Modifier.height(14.dp))
            PrimaryButton("用这个颜色", enabled = true) {
                vm.setThemeColor(preview)
                onDismiss()
                onSaved()
            }
            Spacer(Modifier.height(14.dp))
        }
    }
}

/**
 * 带渐变色轨的滑条。
 *
 * 为什么不用默认轨道：默认轨道永远是主题色，拖「色相」时整条都是一个颜色，
 * 看不出往左往右会变成什么。
 * 这里把「拖到某个位置会得到什么色」直接画在轨道上：
 * 色相 = 整圈彩虹，饱和 = 灰到纯色，明度 = 黑到白。
 */
@OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
@Composable
private fun GradientSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    stops: List<Color>,
    onChange: (Float) -> Unit,
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, fontSize = 12.sp, color = Muted, modifier = Modifier.width(36.dp))
        Slider(
            value = value,
            onValueChange = onChange,
            valueRange = range,
            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
            track = { _ ->
                val span = (range.endInclusive - range.start).takeIf { it > 0f } ?: 1f
                val fraction = ((value - range.start) / span).coerceIn(0f, 1f)
                Box(Modifier.fillMaxWidth().height(10.dp)) {
                    // 渐变轨道自己画（M3 的默认轨道只有一个颜色）
                    Box(
                        Modifier
                            .matchParentSize()
                            .clip(RoundedCornerShape(5.dp))
                            .background(Brush.horizontalGradient(stops)),
                    )
                    // 滑块也自己画：M3 那个白点在白底上面等于隐形，只剩轨道被挖开一道口子。
                    // 白圆 + 一层淡黑描边，放在哪个位置一眼能看到，又不抢渐变的颜色。
                    Canvas(Modifier.matchParentSize()) {
                        val r = 8.dp.toPx()
                        val cx = (size.width - 2 * r) * fraction + r
                        val cy = size.height / 2f
                        drawCircle(Color.White, radius = r, center = Offset(cx, cy))
                        drawCircle(
                            Color(0x33000000),
                            radius = r,
                            center = Offset(cx, cy),
                            style = Stroke(1.dp.toPx()),
                        )
                    }
                }
            },
            // 滑块交给轨道自己画，这里留空——不然 M3 会在白圆上面再盖一个白点
            thumb = {},
            colors = SliderDefaults.colors(
                thumbColor = Color.White,
                activeTrackColor = Color.Transparent,
                inactiveTrackColor = Color.Transparent,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent,
            ),
        )
        Text(
            value.roundToInt().toString(),
            fontSize = 12.sp,
            color = TextMain,
            modifier = Modifier.width(34.dp),
        )
    }
}
