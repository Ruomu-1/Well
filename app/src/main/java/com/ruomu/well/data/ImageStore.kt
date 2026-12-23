package com.ruomu.well.data

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.LruCache
import com.ruomu.well.domain.FALLBACK_IMAGE_EDGES
import com.ruomu.well.domain.JPEG_QUALITIES
import com.ruomu.well.domain.MAX_IMAGE_BYTES
import com.ruomu.well.domain.MAX_IMAGE_EDGE
import com.ruomu.well.domain.TARGET_IMAGE_BYTES
import com.ruomu.well.domain.isValidImageId
import com.ruomu.well.domain.scaledImageSize
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID

/**
 * 本机图片文件。
 *
 * 图片存在 `filesDir/images/<id>.jpg`（**不是缓存目录**：缓存随时会被系统清掉，用户的任务图就没了）。
 * 数据库 / 同步里只放编号（`Task.dayImages` / `Profile.avatarImage`），文件本身按编号找。
 *
 * 这里碰 BitmapFactory / ExifInterface，JVM 单测跑不了；能抽成纯函数的判断在 `domain/Images.kt`。
 */
object ImageStore {

    private const val DIR_NAME = "images"
    private const val CAMERA_DIR = "camera"

    /** 解码缓存：按 `id@maxPx` 存，最多 16MB（超了自动淘汰最久没用的）。 */
    private val cache = object : LruCache<String, Bitmap>(16 * 1024) {
        override fun sizeOf(key: String, value: Bitmap): Int =
            (value.byteCount / 1024).coerceAtLeast(1)
    }

    fun dir(ctx: Context): File = File(ctx.applicationContext.filesDir, DIR_NAME)

    fun file(ctx: Context, id: String): File = File(dir(ctx), "$id.jpg")

    /** 本机有没有这张图（编号不合法 / 文件空都算没有）。 */
    fun has(ctx: Context, id: String): Boolean {
        if (!isValidImageId(id)) return false
        val f = file(ctx, id)
        return f.exists() && f.length() > 0
    }

    /**
     * 本机这张图是什么时候存下来的（本地日期 yyyy-MM-dd）；文件不在 / 时间读不出返回 null。
     * 只给的旧数据迁移用：老的 `Task.images` 按文件保存日期归到上传当天。
     */
    fun savedDate(ctx: Context, id: String): String? {
        if (!isValidImageId(id)) return null
        val f = file(ctx, id)
        if (!f.exists()) return null
        val ms = f.lastModified()
        if (ms <= 0L) return null
        return java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
            .format(java.util.Date(ms))
    }

    fun read(ctx: Context, id: String): ByteArray? {
        if (!isValidImageId(id)) return null
        val f = file(ctx, id)
        if (!f.exists()) return null
        return runCatching { f.readBytes() }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    fun save(ctx: Context, id: String, bytes: ByteArray): Boolean {
        if (!isValidImageId(id) || bytes.isEmpty()) return false
        return runCatching {
            val d = dir(ctx)
            if (!d.exists() && !d.mkdirs()) return false
            val tmp = File(d, "$id.jpg.tmp")
            tmp.writeBytes(bytes)
            val dest = File(d, "$id.jpg")
            if (dest.exists()) dest.delete()
            if (!tmp.renameTo(dest)) {
                // 个别文件系统 rename 覆盖失败：退回直接写
                dest.writeBytes(bytes)
                tmp.delete()
            }
            dest.exists() && dest.length() > 0
        }.getOrDefault(false)
    }

    fun delete(ctx: Context, id: String) {
        if (!isValidImageId(id)) return
        cache.remove("$id@${MAX_IMAGE_EDGE}")
        // 其他尺寸的缓存键清不掉就留着，反正文件没了下次解码会失败、不会显示旧图
        runCatching { file(ctx, id).delete() }
    }

    fun deleteIds(ctx: Context, ids: Collection<String>) {
        ids.forEach { delete(ctx, it) }
    }

    /** 拍照临时文件放 `cacheDir/camera/`（FileProvider 只开了这一个子目录）。 */
    fun cameraDir(ctx: Context): File = File(ctx.applicationContext.cacheDir, CAMERA_DIR).apply {
        if (!exists()) mkdirs()
    }

    fun newCameraFile(ctx: Context): File = File(cameraDir(ctx), "capture-${System.nanoTime()}.jpg")

    /**
     * 解码缩略 / 大图。按 [maxPx] 采样解码（不把整张 4000px 的原图读进内存）。
     * 文件不存在 / 坏图返回 null。
     */
    fun decode(ctx: Context, id: String, maxPx: Int): Bitmap? {
        if (!isValidImageId(id)) return null
        val f = file(ctx, id)
        if (!f.exists() || f.length() <= 0) return null
        val key = "$id@$maxPx"
        cache.get(key)?.let { if (!it.isRecycled) return it }
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        runCatching { BitmapFactory.decodeFile(f.path, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
        var sample = 1
        val target = maxPx.coerceAtLeast(64) * 2
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > target) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val bmp = runCatching { BitmapFactory.decodeFile(f.path, opts) }.getOrNull() ?: return null
        cache.put(key, bmp)
        return bmp
    }

    // ------------------------------------------------------------ 导入（相册 / 拍照）

    /** 从相册选的 Uri 导入。失败 / 不是图片返回 null。 */
    suspend fun importUri(ctx: Context, uri: Uri): String? = withContext(Dispatchers.IO) {
        val tmp = File(cameraDir(ctx), "import-${System.nanoTime()}.tmp")
        try {
            val input = runCatching { ctx.contentResolver.openInputStream(uri) }.getOrNull()
                ?: return@withContext null
            input.use { src -> tmp.outputStream().use { dst -> src.copyTo(dst) } }
            if (tmp.length() <= 0) return@withContext null
            importFile(ctx, tmp.path)
        } catch (e: Exception) {
            null
        } finally {
            runCatching { tmp.delete() }
        }
    }

    /** 拍照生成的临时文件导入（同样会压成 JPG、写进 images/）。 */
    suspend fun importFile(ctx: Context, path: String): String? = withContext(Dispatchers.IO) {
        try {
            compressToJpeg(path)?.let { bytes ->
                val id = UUID.randomUUID().toString()
                if (save(ctx, id, bytes)) id else null
            }
        } catch (e: Exception) {
            null
        } catch (e: OutOfMemoryError) {
            null
        }
    }

    /**
     * 把任意图片文件压成一张 JPG（最长边 1280、目标 300KB 以内、绝不超过 800KB）。
     * 先按质量阶梯试；还是太大再缩边长。压不到 800KB 以内返回 null（不让导出一张过不了服务器的图）。
     */
    private fun compressToJpeg(path: String): ByteArray? {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(path, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / sample > MAX_IMAGE_EDGE * 2) sample *= 2
        val decoded = BitmapFactory.decodeFile(
            path,
            BitmapFactory.Options().apply {
                inSampleSize = sample
                inPreferredConfig = Bitmap.Config.ARGB_8888
            },
        ) ?: return null
        val made = ArrayList<Bitmap>()
        made += decoded
        try {
            val oriented = applyExifOrientation(path, decoded)
            if (oriented !== decoded) made += oriented
            val src = fitEdge(oriented, MAX_IMAGE_EDGE)
            if (src !== oriented) made += src

            // 第一轮：1280 长边，按质量阶梯找第一个 <= 300KB 的
            var best: ByteArray? = null
            for (q in JPEG_QUALITIES) {
                val out = ByteArrayOutputStream()
                src.compress(Bitmap.CompressFormat.JPEG, q, out)
                val bytes = out.toByteArray()
                if (bytes.size <= TARGET_IMAGE_BYTES) return bytes
                if (best == null || bytes.size < best!!.size) best = bytes
            }
            // 第二轮：质量降到底还超 300KB，就逐档缩边长再按 70 质量压
            for (edge in FALLBACK_IMAGE_EDGES) {
                val small = fitEdge(oriented, edge)
                if (small !== oriented && small !== decoded) made += small
                val out = ByteArrayOutputStream()
                small.compress(Bitmap.CompressFormat.JPEG, 70, out)
                val bytes = out.toByteArray()
                if (bytes.size <= TARGET_IMAGE_BYTES) return bytes
                if (best == null || bytes.size < best!!.size) best = bytes
            }
            return best?.takeIf { it.size <= MAX_IMAGE_BYTES }
        } finally {
            // 同一张图只回收一次（fitEdge / 旋转在不需要时返回的是同一个对象）
            made.distinctBy { System.identityHashCode(it) }.forEach { recycleQuietly(it) }
        }
    }

    /** 按 EXIF 方向把图转正（相机拍出来的常常只是打了个方向标记，像素是横的）。 */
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
        val rotated = runCatching {
            Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, m, true)
        }.getOrNull() ?: return bmp
        return rotated
    }

    /** 等比缩到最长边 <= [edge]；本来就小就返回原图（同一个对象）。 */
    private fun fitEdge(bmp: Bitmap, edge: Int): Bitmap {
        val (w, h) = scaledImageSize(bmp.width, bmp.height, edge)
        if (w <= 0 || h <= 0) return bmp
        if (w == bmp.width && h == bmp.height) return bmp
        return runCatching { Bitmap.createScaledBitmap(bmp, w, h, true) }.getOrDefault(bmp)
    }

    private fun recycleQuietly(b: Bitmap?) {
        if (b != null && !b.isRecycled) runCatching { b.recycle() }
    }
}
