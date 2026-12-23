package com.ruomu.well.ui.theme

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import com.ruomu.well.domain.GLASS_BLUR_STEPS_DP
import com.ruomu.well.domain.GlassBgColors
import com.ruomu.well.domain.glassCover
import com.ruomu.well.domain.rgbOf
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/**
 * 液态玻璃：预生成「糊版」。
 *
 * 玻璃要透出**真的被糊开的背景**：把整屏背景（浅色渐变或图片）先画成 1/4 缩略图，
 * 再做盒式模糊，按 9 档半径（[GLASS_BLUR_STEPS_DP]，0 = 清晰底图 → 30dp）各存一张。
 * 玻璃面（着色器或简易回退）按当前强度的连续半径，在相邻两档糊版之间线性插值采样：
 * 卡片外还是清晰背景，卡片里是柔和化后的同一块画面；拖强度条时糊度平滑渐变、不跳档。
 *
 * 只在后台线程跑一次（换背景 / 换图 / 换主题才重算），滑条拖动不重算。
 * 纯 Android 位图运算，不引第三方库。
 */
object GlassBlur {

    /** 糊版相对屏幕的缩放倍数（宽高各缩 4 倍）。 */
    const val SCALE = 4

    /** 背景图本身垫的一层冷白（0..1）：把花哨背景压得干净冷柔（线条与色彩细节仍保留），玻璃的 tint 交给表面层。 */
    const val IMAGE_VEIL = 0.30f

    /**
     * 生成 9 档糊版。屏幕尺寸不合法或内存不足时返回 null（界面会退回半透明白玻璃）。
     * 必须调用在后台线程。
     */
    fun build(bg: GlassBgColors, image: Bitmap?, screenW: Int, screenH: Int, density: Float): List<Bitmap>? {
        if (screenW <= 0 || screenH <= 0) return null
        val bw = max(1, screenW / SCALE)
        val bh = max(1, screenH / SCALE)
        val base = basePixels(bg, image, bw, bh) ?: return null
        val out = ArrayList<Bitmap>(GLASS_BLUR_STEPS_DP.size)
        for (dp in GLASS_BLUR_STEPS_DP) {
            val radius = ((dp * density) / SCALE).roundToInt()
            val pix = if (radius <= 0) base.copyOf() else boxBlur3(base, bw, bh, radius)
            out.add(Bitmap.createBitmap(pix, bw, bh, Bitmap.Config.ARGB_8888))
        }
        return out
    }

    /** 清晰底图（1/4 缩略）的像素：有图就按 cover 画图 + 极薄冷白罩，没图就按浅色渐变公式逐像素算。 */
    private fun basePixels(bg: GlassBgColors, image: Bitmap?, bw: Int, bh: Int): IntArray? {
        if (image != null && !image.isRecycled) {
            val bmp = Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            val rect = glassCover(image.width.toFloat(), image.height.toFloat(), bw.toFloat(), bh.toFloat())
            val dst = RectF(rect[0], rect[1], rect[0] + image.width * rect[2], rect[1] + image.height * rect[2])
            val paint = Paint(Paint.FILTER_BITMAP_FLAG)
            canvas.drawBitmap(image, null, dst, paint)
            canvas.drawColor(android.graphics.Color.argb((IMAGE_VEIL * 255f).roundToInt(), 255, 255, 255))
            val pix = IntArray(bw * bh)
            bmp.getPixels(pix, 0, bw, 0, 0, bw, bh)
            bmp.recycle()
            return pix
        }
        val c1 = f3(bg.c1)
        val c2 = f3(bg.c2)
        val c3 = f3(bg.c3)
        val g1 = f3(bg.glow1)
        val g2 = f3(bg.glow2)
        val aspect = bw.toFloat() / bh.toFloat()
        val pix = IntArray(bw * bh)
        var i = 0
        for (y in 0 until bh) {
            val v = (y + 0.5f) / bh
            for (x in 0 until bw) {
                val u = (x + 0.5f) / bw
                val d = (0.60f * u + 0.40f * v).coerceIn(0f, 1f)
                var cr: Float
                var cg: Float
                var cb: Float
                if (d < 0.5f) {
                    val k = d * 2f
                    cr = c1[0] + (c2[0] - c1[0]) * k
                    cg = c1[1] + (c2[1] - c1[1]) * k
                    cb = c1[2] + (c2[2] - c1[2]) * k
                } else {
                    val k = (d - 0.5f) * 2f
                    cr = c2[0] + (c3[0] - c2[0]) * k
                    cg = c2[1] + (c3[1] - c2[1]) * k
                    cb = c2[2] + (c3[2] - c2[2]) * k
                }
                val q1x = (u - 0.80f) * aspect
                val q1y = v - 0.10f
                val a1 = (1f - sqrt(q1x * q1x + q1y * q1y) / 0.85f).coerceIn(0f, 1f)
                val m1 = bg.glow1Alpha * a1.pow(2.2f)
                cr += (g1[0] - cr) * m1
                cg += (g1[1] - cg) * m1
                cb += (g1[2] - cb) * m1
                val q2x = (u - 0.10f) * aspect
                val q2y = v - 0.88f
                val a2 = (1f - sqrt(q2x * q2x + q2y * q2y) / 0.95f).coerceIn(0f, 1f)
                val m2 = bg.glow2Alpha * a2.pow(2.2f)
                cr += (g2[0] - cr) * m2
                cg += (g2[1] - cg) * m2
                cb += (g2[2] - cb) * m2
                pix[i++] = argb(cr, cg, cb)
            }
        }
        return pix
    }

    private fun f3(hex: String): FloatArray {
        val (r, g, b) = rgbOf(hex) ?: Triple(0, 0, 0)
        return floatArrayOf(r / 255f, g / 255f, b / 255f)
    }

    private fun argb(r: Float, g: Float, b: Float): Int {
        val ri = (r.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val gi = (g.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        val bi = (b.coerceIn(0f, 1f) * 255f + 0.5f).toInt()
        return (0xFF shl 24) or (ri shl 16) or (gi shl 8) or bi
    }

    /** 盒式模糊跑 3 遍（横竖分别滑窗），近似高斯。 */
    private fun boxBlur3(src: IntArray, w: Int, h: Int, r: Int): IntArray {
        val a = src.copyOf()
        val b = IntArray(src.size)
        repeat(3) {
            boxH(a, b, w, h, r)
            boxV(b, a, w, h, r)
        }
        return a
    }

    private fun boxH(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val win = 2 * r + 1
        val last = w - 1
        for (y in 0 until h) {
            val row = y * w
            var sa = 0
            var sr = 0
            var sg = 0
            var sb = 0
            for (x in -r..r) {
                val p = src[row + x.coerceIn(0, last)]
                sa += p ushr 24
                sr += (p shr 16) and 0xFF
                sg += (p shr 8) and 0xFF
                sb += p and 0xFF
            }
            for (x in 0 until w) {
                dst[row + x] = ((sa / win) shl 24) or ((sr / win) shl 16) or ((sg / win) shl 8) or (sb / win)
                val op = src[row + (x - r).coerceIn(0, last)]
                val ip = src[row + (x + r + 1).coerceIn(0, last)]
                sa += (ip ushr 24) - (op ushr 24)
                sr += ((ip shr 16) and 0xFF) - ((op shr 16) and 0xFF)
                sg += ((ip shr 8) and 0xFF) - ((op shr 8) and 0xFF)
                sb += (ip and 0xFF) - (op and 0xFF)
            }
        }
    }

    private fun boxV(src: IntArray, dst: IntArray, w: Int, h: Int, r: Int) {
        val win = 2 * r + 1
        val last = h - 1
        for (x in 0 until w) {
            var sa = 0
            var sr = 0
            var sg = 0
            var sb = 0
            for (y in -r..r) {
                val p = src[y.coerceIn(0, last) * w + x]
                sa += p ushr 24
                sr += (p shr 16) and 0xFF
                sg += (p shr 8) and 0xFF
                sb += p and 0xFF
            }
            for (y in 0 until h) {
                dst[y * w + x] = ((sa / win) shl 24) or ((sr / win) shl 16) or ((sg / win) shl 8) or (sb / win)
                val op = src[(y - r).coerceIn(0, last) * w + x]
                val ip = src[(y + r + 1).coerceIn(0, last) * w + x]
                sa += (ip ushr 24) - (op ushr 24)
                sr += ((ip shr 16) and 0xFF) - ((op shr 16) and 0xFF)
                sg += ((ip shr 8) and 0xFF) - ((op shr 8) and 0xFF)
                sb += (ip and 0xFF) - (op and 0xFF)
            }
        }
    }
}
