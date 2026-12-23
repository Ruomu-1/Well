package com.ruomu.well.ui.common

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.core.content.FileProvider
import com.ruomu.well.data.ImageStore
import com.ruomu.well.domain.WellViewModel
import com.ruomu.well.ui.theme.Faint
import com.ruomu.well.ui.theme.GlassState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * 图片文件的版本号（[WellViewModel.imageVersion]）：新增 / 下载完 / 删除一张图就 +1。
 * 界面读到它变化就会重新解码对应文件（文件是 side effect，Compose 不会自己知道它变了）。
 */
val LocalImageVersion = compositionLocalOf { 0 }

/**
 * 「这张图本机没有，去服务器拉一下」。默认空实现（单测 / 预览里不联网）。
 * [com.ruomu.well.ui.WellApp] 外面在 MainActivity 里用 vm.requestImage 提供。
 */
val LocalImageRequester = compositionLocalOf<(String) -> Unit> { {} }

private val PhotoMissingBg: Color get() = if (GlassState.on) Color(0x14111827) else Color(0xFFE5E7EB)

/**
 * 按图片编号取一张已解码的图。本机没有文件就请求下载；下载完会自动重解。
 * 编号空 / 文件不在 / 读不出来返回 null，调用方自己画占位（头像回退底色 + 表情）。
 */
@Composable
fun rememberPhotoBitmap(id: String, maxPx: Int): ImageBitmap? {
    if (id.isBlank()) return null
    val ctx = LocalContext.current
    val version = LocalImageVersion.current
    val requester = LocalImageRequester.current
    // 保留上一次解出来的位图：版本号变了只是去重解，不要先清成 null 闪一下
    val holder = remember(id, maxPx) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(id, version, maxPx) {
        if (!ImageStore.has(ctx, id)) requester(id)
        val decoded = withContext(Dispatchers.IO) {
            ImageStore.decode(ctx, id, maxPx)?.asImageBitmap()
        }
        holder.value = decoded
    }
    return holder.value
}

/**
 * 方形圆角缩略图（任务面板 / 伙伴任务里用）。点一下由调用方决定开大图。
 */
@Composable
fun PhotoThumb(
    id: String,
    size: Dp,
    modifier: Modifier = Modifier,
    corner: Dp = 10.dp,
    onClick: (() -> Unit)? = null,
) {
    val density = LocalDensity.current
    val maxPx = with(density) { (size.toPx() * 2).toInt().coerceAtLeast(160) }
    val bmp = rememberPhotoBitmap(id, maxPx)
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(corner))
            .background(PhotoMissingBg)
            .let { m -> if (onClick != null) m.clickable(onClick = onClick) else m },
        contentAlignment = Alignment.Center,
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp,
                contentDescription = "任务图片",
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Crop,
            )
        } else {
            Text("…", color = Faint, fontSize = 14.sp)
        }
    }
}

/**
 * 全屏看大图。点任意地方 / 返回键关掉。
 *
 * 用 Dialog 而不是在面板里画一层：面板内容被裁在底部那张卡里，盖不住整屏。
 * 这里没有输入框，不涉及 Android 10 上键盘与带输入框对话框的坐标问题。
 */
@Composable
fun ImageViewer(id: String, onDismiss: () -> Unit) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(
            usePlatformDefaultWidth = false,
            decorFitsSystemWindows = false,
        ),
    ) {
        val ctx = LocalContext.current
        val bmp by produceState<ImageBitmap?>(initialValue = null, id) {
            value = withContext(Dispatchers.IO) {
                ImageStore.decode(ctx, id, 2048)?.asImageBitmap()
            }
        }
        Box(
            Modifier
                .fillMaxSize()
                .background(Color.Black)
                .clickable(
                    interactionSource = remember { MutableInteractionSource() },
                    indication = null,
                    onClick = onDismiss,
                ),
            contentAlignment = Alignment.Center,
        ) {
            if (bmp != null) {
                Image(
                    bitmap = bmp!!,
                    contentDescription = "大图",
                    modifier = Modifier.fillMaxWidth().padding(8.dp),
                    contentScale = ContentScale.Fit,
                )
            } else {
                Text("图片加载中…", color = Color.White, fontSize = 13.sp)
            }
        }
    }
}

/**
 * 选图入口：相册 / 拍照各一个 launcher。
 *
 * 拍照走系统相机的 `TakePicture`（不需要自己申请相机权限）：先在本应用缓存 `camera/` 下
 * 开一个临时文件，把它的 FileProvider URI 交给相机；拍完压成 JPG 存进 `files/images/`，
 * 临时文件随即删掉（file_paths.xml 只开了这一个子目录）。
 */
class PhotoPickerState internal constructor(
    val pickGallery: () -> Unit,
    val takePhoto: () -> Unit,
)

@Composable
fun rememberPhotoPicker(vm: WellViewModel, onPicked: (String?) -> Unit): PhotoPickerState {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val latest by rememberUpdatedState(onPicked)
    var pendingFile by remember { mutableStateOf<File?>(null) }

    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri == null) {
            latest(null)
        } else {
            scope.launch { latest(vm.importImage(uri)) }
        }
    }
    val cameraLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.TakePicture(),
    ) { ok ->
        val f = pendingFile
        pendingFile = null
        if (f == null) {
            latest(null)
        } else if (!ok) {
            runCatching { f.delete() }
            latest(null)
        } else {
            scope.launch {
                val id = vm.importCameraImage(f)
                runCatching { f.delete() }
                latest(id)
            }
        }
    }

    return remember(vm, ctx) {
        PhotoPickerState(
            pickGallery = {
                galleryLauncher.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                )
            },
            takePhoto = {
                val file = ImageStore.newCameraFile(ctx)
                pendingFile = file
                val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.fileprovider", file)
                cameraLauncher.launch(uri)
            },
        )
    }
}
