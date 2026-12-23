package com.ruomu.well.ui.sheet

import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruomu.well.data.GlassBgStore
import com.ruomu.well.data.WellStore
import com.ruomu.well.domain.GLASS_BG_CUSTOM_ID
import com.ruomu.well.domain.GLASS_BG_DEFAULT
import com.ruomu.well.domain.GLASS_BG_IMAGE_ID
import com.ruomu.well.domain.GLASS_BG_PRESETS
import com.ruomu.well.domain.GLASS_BG_SWATCHES
import com.ruomu.well.domain.glassBgOf
import com.ruomu.well.domain.glassBlockedByOs
import com.ruomu.well.domain.glassCustomAt
import com.ruomu.well.domain.glassCustomWith
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.GlassBgPreview
import com.ruomu.well.ui.theme.GlassSlider
import com.ruomu.well.ui.theme.GlassState
import com.ruomu.well.ui.theme.Muted
import com.ruomu.well.ui.theme.Palette
import com.ruomu.well.ui.theme.TextMain
import com.ruomu.well.ui.theme.WellSwitch
import com.ruomu.well.ui.theme.glassSupportNote
import com.ruomu.well.ui.theme.hexToColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 液态玻璃面板：从「我的 → 头像 / 主题色」下面那一行点开。
 *
 * 三段：
 * 1. 开关 + 当前设备说明（Android 13+ 完整效果；低于 Android 13 开不了，点开关弹提示）；
 * 2. 表现强度 0–100%（玻璃滑条，按住时滑块放大成放大镜；所有改动即时生效、即时存盘）；
 * 3. 背景：跟随主题 / 晨雾 / 极光 / 落日 / 薄荷 / 薰衣草 / 自定义 / 图片
 *    （自定义可挑主色、辅色；图片从相册选一张，只存在本机、不上传不同步）。
 *
 * 这里所有改动都只写设备级偏好（[WellStore] 的 glass* 键）与本机 `files/glass_bg.jpg`：
 * 不进同步、不进账号数据。
 */
@Composable
fun GlassSheet(onDismiss: () -> Unit, onHint: (String) -> Unit = {}) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var on by remember { mutableStateOf(GlassState.on) }
    var strength by remember { mutableIntStateOf(GlassState.strength) }
    var bgId by remember { mutableStateOf(GlassState.bgId) }
    var custom by remember { mutableStateOf(GlassState.customColors) }
    var hasImg by remember { mutableStateOf(GlassState.bgBitmap != null) }
    var saving by remember { mutableStateOf(false) }
    var unsupportedTip by remember { mutableStateOf(false) }

    fun applyOn(v: Boolean) {
        // 低于 Android 13 的系统开不了，弹提示并保持关闭
        if (v && glassBlockedByOs(Build.VERSION.SDK_INT)) {
            unsupportedTip = true
            return
        }
        on = v
        GlassState.enable(v)
        WellStore.setGlassOn(ctx, v)
    }

    fun applyStrength(v: Int) {
        val c = v.coerceIn(0, 100)
        strength = c
        GlassState.changeStrength(c)
        WellStore.setGlassStrength(ctx, c)
    }

    fun applyBg(id: String, c: String = custom) {
        bgId = id
        custom = c
        GlassState.changeBg(id, c)
        WellStore.setGlassBg(ctx, id)
        WellStore.setGlassBgCustom(ctx, c)
    }

    // 从相册选图（系统照片选择器，不用申请存储权限）：后台压成本机 JPG 再切到「图片」背景
    val pickLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        saving = true
        scope.launch {
            val ok = withContext(Dispatchers.IO) { GlassBgStore.saveFromUri(ctx, uri) }
            saving = false
            if (ok) {
                applyBg(GLASS_BG_IMAGE_ID)
                GlassState.refreshBgImage(ctx, force = true)
                hasImg = GlassState.bgBitmap != null
                onHint(if (hasImg) "已保存图片" else "图片读取失败")
            } else {
                onHint("图片读取失败")
            }
        }
    }

    fun launchPicker() {
        if (saving) return
        runCatching {
            pickLauncher.launch(
                PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
            )
        }.onFailure { onHint("没有可用的相册") }
    }

    fun removeImage() {
        GlassBgStore.clear(ctx)
        GlassState.refreshBgImage(ctx, force = true)
        hasImg = false
        applyBg(GLASS_BG_DEFAULT)
        onHint("已移除图片")
    }

    AppSheet(onDismiss = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp),
        ) {
            Text("液态玻璃", fontSize = 19.sp, fontWeight = FontWeight.SemiBold, color = TextMain)
            Spacer(Modifier.height(6.dp))
            Text(
                glassSupportNote(),
                fontSize = 11.sp,
                color = Faint,
                lineHeight = 17.sp,
            )

            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    "液态玻璃界面",
                    fontSize = 15.sp,
                    fontWeight = FontWeight.Medium,
                    color = TextMain,
                    modifier = Modifier.weight(1f),
                )
                WellSwitch(checked = on, onCheckedChange = { applyOn(it) })
            }

            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("表现强度", fontSize = 13.sp, color = Muted, modifier = Modifier.weight(1f))
                Text("$strength%", fontSize = 13.sp, fontWeight = FontWeight.Medium, color = TextMain)
            }
            Spacer(Modifier.height(2.dp))
            GlassSlider(
                value = strength / 100f,
                onValueChange = { applyStrength((it * 100f).roundToInt()) },
            )

            Spacer(Modifier.height(18.dp))
            Text("整体背景", fontSize = 15.sp, fontWeight = FontWeight.Medium, color = TextMain)
            Spacer(Modifier.height(10.dp))
            Row(
                Modifier
                    .fillMaxWidth()
                    .horizontalScroll(rememberScrollState()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                GLASS_BG_PRESETS.forEach { preset ->
                    val selected = bgId == preset.id
                    val spec = glassBgOf(Palette.hex, preset.id, custom)
                    Column(
                        Modifier
                            .width(62.dp)
                            .clickable {
                                if (preset.id == GLASS_BG_IMAGE_ID) {
                                    if (hasImg || GlassState.imageActive) applyBg(GLASS_BG_IMAGE_ID) else launchPicker()
                                } else {
                                    applyBg(preset.id)
                                }
                            },
                        horizontalAlignment = Alignment.CenterHorizontally,
                    ) {
                        Box(
                            Modifier
                                .size(56.dp)
                                .clip(RoundedCornerShape(16.dp)),
                            contentAlignment = Alignment.Center,
                        ) {
                            GlassBgPreview(
                                spec,
                                Modifier.matchParentSize(),
                                showImage = preset.id == GLASS_BG_IMAGE_ID,
                            )
                            Box(
                                Modifier
                                    .matchParentSize()
                                    .border(
                                        width = if (selected) 2.dp else 1.dp,
                                        color = if (selected) Brand else Color(0x33111827),
                                        shape = RoundedCornerShape(16.dp),
                                    ),
                            )
                            if (selected) {
                                Box(
                                    Modifier
                                        .size(22.dp)
                                        .clip(CircleShape)
                                        .background(Color.White.copy(alpha = 0.92f)),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        Icons.Filled.Check,
                                        contentDescription = "当前背景",
                                        tint = Brand,
                                        modifier = Modifier.size(14.dp),
                                    )
                                }
                            }
                        }
                        Spacer(Modifier.height(5.dp))
                        Text(
                            preset.label,
                            fontSize = 11.sp,
                            color = if (selected) Brand else Muted,
                            fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal,
                            maxLines = 1,
                        )
                    }
                }
            }

            if (bgId == GLASS_BG_IMAGE_ID) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(
                        Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                            .border(1.dp, Color(0x2A111827), RoundedCornerShape(16.dp)),
                        contentAlignment = Alignment.Center,
                    ) {
                        if (hasImg) {
                            GlassBgPreview(
                                glassBgOf(Palette.hex, GLASS_BG_IMAGE_ID, custom),
                                Modifier.matchParentSize(),
                            )
                        } else {
                            Text("未选图", fontSize = 10.sp, color = Faint)
                        }
                    }
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (hasImg) "已选择图片" else "还没有选择图片",
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium,
                            color = TextMain,
                        )
                    }
                }
                Spacer(Modifier.height(10.dp))
                PrimaryButton(
                    text = when {
                        saving -> "正在保存图片…"
                        hasImg -> "换一张图片"
                        else -> "从相册选择图片"
                    },
                    enabled = !saving,
                ) { launchPicker() }
                if (hasImg) {
                    Box(
                        Modifier
                            .fillMaxWidth()
                            .clickable(enabled = !saving) { removeImage() }
                            .padding(vertical = 8.dp),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text("移除这张图片", fontSize = 13.sp, color = Muted)
                    }
                }
            }

            if (bgId == GLASS_BG_CUSTOM_ID) {
                Spacer(Modifier.height(12.dp))
                Text("自定义 · 主色", fontSize = 11.sp, color = Faint)
                Spacer(Modifier.height(6.dp))
                SwatchRow(
                    current = glassCustomAt(custom, 0),
                    onPick = { hex -> applyBg(GLASS_BG_CUSTOM_ID, glassCustomWith(custom, 0, hex)) },
                )
                Spacer(Modifier.height(8.dp))
                Text("自定义 · 辅色", fontSize = 11.sp, color = Faint)
                Spacer(Modifier.height(6.dp))
                SwatchRow(
                    current = glassCustomAt(custom, 1),
                    onPick = { hex -> applyBg(GLASS_BG_CUSTOM_ID, glassCustomWith(custom, 1, hex)) },
                )
            }

            Spacer(Modifier.height(20.dp))
            PrimaryButton("完成", enabled = true) { onDismiss() }
            Spacer(Modifier.height(14.dp))
        }
    }
    if (unsupportedTip) {
        GlassUnsupportedDialog { unsupportedTip = false }
    }
}

/**
 * 「液态玻璃需要 Android 13 及以上」的提示。
 * 低于 Android 13 的手机点开关时弹：只说明原因、不提供开启；「我的」页那一行和面板里共用。
 */
@Composable
fun GlassUnsupportedDialog(onDismiss: () -> Unit) {
    val osName = remember { Build.VERSION.RELEASE.orEmpty() }
    val head = if (osName.isBlank()) "这台手机的系统低于 Android 13"
    else "这台手机是 Android $osName，低于 Android 13"
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("液态玻璃需要 Android 13 及以上", fontSize = 17.sp) },
        text = {
            Text(
                "$head：实时模糊、边缘折射和色散在系统层面用不了，这个功能先不开启。升级系统后再来试试。",
                fontSize = 14.sp,
                lineHeight = 21.sp,
                color = Muted,
            )
        },
        confirmButton = {
            TextButton(onClick = onDismiss) { Text("知道了", color = Brand) }
        },
    )
}

@Composable
private fun SwatchRow(current: String, onPick: (String) -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        GLASS_BG_SWATCHES.forEach { hex ->
            val selected = hex.equals(current, ignoreCase = true)
            Box(
                Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .background(hexToColor(hex))
                    .border(
                        width = if (selected) 2.dp else 1.dp,
                        color = if (selected) TextMain else Color(0x40111827),
                        shape = CircleShape,
                    )
                    .clickable { onPick(hex) },
            )
        }
    }
}
