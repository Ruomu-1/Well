package com.ruomu.well.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.File
import kotlin.math.roundToInt

/**
 * 液态玻璃的「自定义图片背景」：从相册选一张图，压成 JPG 存在本机
 * `files/glass_bg.jpg`，只给玻璃背景采样用。
 *
 * - **只存本机**：不进同步、不进账号数据、不上传服务器，清空数据也不会删它（设备级界面偏好）；
 * - 选图后立刻裁成最长边 ≤ [MAX_EDGE] 的 JPG，不保留原始大图，也不依赖相册 Uri 的长期读取权限；
 * - 和 [ImageStore] 一样碰 BitmapFactory / ExifInterface，JVM 单测跑不了；纯计算在 domain 层。
 */
object GlassBgStore {

    private const val FILE_NAME = "glass_bg.jpg"
    private const val TMP_DIR = "glass"
    /** 背景图最长边（1080p / 2K 屏全屏铺满够清晰，纹理内存约 8MB 上下）。 */
    const val MAX_EDGE = 1920
    private const val JPEG_QUALITY = 92

    fun file(ctx: Context): File = File(ctx.applicationContext.filesDir, FILE_NAME)

    /** 本机有没有存过背景图（文件在且非空）。 */
    fun has(ctx: Context): Boolean = file(ctx).let { it.exists() && it.length() > 0L }

    fun clear(ctx: Context) {
        runCatching { file(ctx).delete() }
    }

    /** 读出已存的背景图（最长边已 ≤ [MAX_EDGE]）；没有 / 坏图返回 null。 */
    fun load(ctx: Context): Bitmap? {
        val f = file(ctx)
        if (!f.exists() || f.length() <= 0L) return null
        return runCatching {
            BitmapFactory.decodeFile(
                f.path,
                BitmapFactory.Options().apply { inPreferredConfig = Bitmap.Config.ARGB_8888 },
            )
        }.getOrNull()?.takeIf { it.width > 0 && it.height > 0 }
    }

    /**
     * 从相册选的 Uri 读出 → 按 EXIF 转正 → 缩到最长边 ≤ [MAX_EDGE] → JPEG 存进 `files/glass_bg.jpg`。
     * 失败（不是图片 / 读不出来 / 写盘失败）返回 false，原来的背景图不动。
     */
    fun saveFromUri(ctx: Context, uri: Uri): Boolean {
        val app = ctx.applicationContext
        val dir = File(app.cacheDir, TMP_DIR).apply { if (!exists()) mkdirs() }
        val tmp = File(dir, "pick-${System.nanoTime()}.tmp")
        val made = ArrayList<Bitmap>()
        try {
            val input = runCatching { app.contentResolver.openInputStream(uri) }.getOrNull() ?: return false
            input.use { src -> tmp.outputStream().use { dst -> src.copyTo(dst) } }
            if (tmp.length() <= 0L) return false

            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(tmp.path, bounds)
            if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return false

            var sample = 1
            while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_EDGE * 2) sample *= 2
            val decoded = BitmapFactory.decodeFile(
                tmp.path,
                BitmapFactory.Options().apply {
                    inSampleSize = sample
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                },
            ) ?: return false
            made += decoded

            val oriented = applyExifOrientation(tmp.path, decoded)
            if (oriented !== decoded) made += oriented

            val edge = maxOf(oriented.width, oriented.height)
            val src = if (edge > MAX_EDGE) {
                val s = MAX_EDGE.toFloat() / edge
                val w = (oriented.width * s).roundToInt().coerceAtLeast(1)
                val h = (oriented.height * s).roundToInt().coerceAtLeast(1)
                Bitmap.createScaledBitmap(oriented, w, h, true).also { made += it }
            } else {
                oriented
            }
            val out = ByteArrayOutputStream()
            if (!src.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)) return false
            val bytes = out.toByteArray()
            if (bytes.isEmpty()) return false

            val dest = file(app)
            val to = File(app.filesDir, "$FILE_NAME.tmp")
            to.writeBytes(bytes)
            if (dest.exists()) dest.delete()
            if (!to.renameTo(dest)) {
                dest.writeBytes(bytes)
                to.delete()
            }
            return dest.exists() && dest.length() > 0L
        } catch (e: Exception) {
            return false
        } catch (e: OutOfMemoryError) {
            return false
        } finally {
            runCatching { tmp.delete() }
            made.distinctBy { System.identityHashCode(it) }.forEach {
                runCatching { if (!it.isRecycled) it.recycle() }
            }
        }
    }

    /** 相册选出来的图可能只是带了方向标记，这里按 EXIF 把像素转正。 */
    private fun applyExifOrientation(path: String, bmp: Bitmap): Bitmap {
        val orientation = runCatching {
            ExifInterface(path).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            ExifInterface.ORIENTATION_TRANSPOSE -> {
                m.postRotate(90f); m.postScale(-1f, 1f)
            }
            ExifInterface.ORIENTATION_TRANSVERSE -> {
                m.postRotate(270f); m.postScale(-1f, 1f)
            }
            else -> return bmp
        }
        return runCatching {
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }.getOrNull() ?: bmp
    }
}
