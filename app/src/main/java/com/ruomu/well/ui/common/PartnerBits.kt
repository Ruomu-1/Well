package com.ruomu.well.ui.common

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.ruomu.well.domain.firstCodePoint
import com.ruomu.well.domain.onColorFor
import com.ruomu.well.ui.theme.Brand
import com.ruomu.well.ui.theme.Danger
import com.ruomu.well.ui.theme.hexToColor
import kotlinx.coroutines.delay

/**
 * 头像：一个纯色圆 + 一个 emoji（没选过 emoji 时用昵称首字）；传了照片就显示照片。
 *
 * 颜色空着就用品牌紫，不至于出现一个透明圆。
 * emoji 由用户自己选（「我的 → 点头像」），随同步上服务器，伙伴那边看到的是同一个。
 * [image] 是头像照片编号：本机有文件（或能从服务器拉回来）就画照片，
 * 没传 / 文件拿不到都退回原来的底色 + 表情，不会出现空白圆。
 */
@Composable
fun Avatar(
    name: String,
    color: String,
    size: Dp = 40.dp,
    badge: Int = 0,
    emoji: String = "",
    modifier: Modifier = Modifier,
    image: String = "",
) {
    val bg = if (color.isBlank()) Brand else hexToColor(color)
    // 字号按圆的像素大小算，不跟着系统字体缩放：圆是固定 dp 的，
    // 字体放大到 1.5× 时字会溢出圆被裁掉
    val density = LocalDensity.current
    val nameSize = with(density) { (size.toPx() * 0.4f).toSp() }
    val emojiSize = with(density) { (size.toPx() * 0.48f).toSp() }
    val photoPx = with(density) { (size.toPx() * 2).toInt().coerceAtLeast(128) }
    val photo = rememberPhotoBitmap(image, photoPx)
    Box(modifier.size(size)) {
        Box(
            Modifier
                .fillMaxSize()
                .clip(CircleShape)
                .background(bg),
            contentAlignment = Alignment.Center,
        ) {
            if (photo != null) {
                Image(
                    bitmap = photo,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Crop,
                )
            } else {
                Text(
                    text = emoji.ifBlank { name.trim().firstCodePoint().ifBlank { "?" } },
                    // 按底色亮度选字色：琥珀/青绿这类亮底配白字只有 2.2:1，会糊掉
                    color = hexToColor(onColorFor(color)),
                    fontSize = if (emoji.isBlank()) nameSize else emojiSize,
                    fontWeight = FontWeight.SemiBold,
                )
            }
        }
        if (badge > 0) {
            Box(
                Modifier
                    .align(Alignment.TopEnd)
                    .size(if (size >= 44.dp) 19.dp else 16.dp)
                    .clip(CircleShape)
                    .background(Danger),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = if (badge > 99) "99+" else "$badge",
                    color = Color.White,
                    fontSize = if (badge > 99) 8.sp else 10.sp,
                    fontWeight = FontWeight.SemiBold,
                    textAlign = TextAlign.Center,
                )
            }
        }
    }
}

/**
 * 屏幕中下方的一条深色提示，1.8 秒后自动消失。
 *
 * 和网页版一样是「轻提示」：不拦操作、不需要点确定。用 [onDone] 把状态清掉，
 * 上层只要 `var hint by remember { mutableStateOf<String?>(null) }` 就够了。
 */
@Composable
fun HintOverlay(text: String?, onDone: () -> Unit = {}) {
    if (text.isNullOrBlank()) return
    LaunchedEffect(text) {
        delay(1800)
        onDone()
    }
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.BottomCenter) {
        Box(
            Modifier
                .padding(bottom = 110.dp, start = 32.dp, end = 32.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(Color(0xFF1F2937).copy(alpha = 0.94f))
                .padding(horizontal = 16.dp, vertical = 10.dp),
        ) {
            Text(text, color = Color.White, fontSize = 13.sp, lineHeight = 19.sp)
        }
    }
}
