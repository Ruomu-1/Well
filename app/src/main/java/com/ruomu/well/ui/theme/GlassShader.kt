package com.ruomu.well.ui.theme

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.RuntimeShader
import android.graphics.Shader
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import com.ruomu.well.domain.GlassBgColors
import com.ruomu.well.domain.GlassParams
import com.ruomu.well.domain.glassCover
import com.ruomu.well.domain.rgbOf

/**
 * 液态玻璃里「AGSL 着色器」那一路（从 Glass.kt 拆出来）。
 *
 * 为什么必须单独放：`android.graphics.RuntimeShader` 是 Android 13（API 33）才有的类。
 * 只要它出现在 Glass.kt（界面主类）的方法签名里，低版本系统一调用到那里就抛
 * NoClassDefFoundError 闪退——在 Android 10 真机上实测：GlassRoot 一上来就崩
 * （`Failed resolution of: Landroid/graphics/RuntimeShader;`）。
 * 拆出来之后 Glass.kt 只拿 `Any?` 当句柄；真正 new RuntimeShader / 设 uniform 的代码
 * 只在这些函数里，而调用方先判了 `Build.VERSION.SDK_INT >= 33` 且句柄非空，旧系统碰不到。
 */

/** 没选图片时给着色器输入的一张 1×1 透明占位（uImgOn=0 时不会被采样）。 */
private val dummyImageShader: BitmapShader by lazy {
    val b = Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888)
    BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)
}

private fun colorFloats(hex: String): FloatArray {
    val (r, g, b) = rgbOf(hex) ?: Triple(255, 255, 255)
    return floatArrayOf(r / 255f, g / 255f, b / 255f)
}

/** 编译一段 AGSL 着色器；编译失败返回 null。调用方必须先判 SDK_INT >= 33。 */
@SuppressLint("NewApi")
internal fun newRuntimeShader(src: String): Any? = runCatching { RuntimeShader(src) }.getOrNull()

/** 给整屏背景着色器设参数并画满整屏；成功 true（失败由调用方走简易回退）。 */
@SuppressLint("NewApi")
internal fun DrawScope.glassShaderBackdrop(
    handle: Any,
    bg: GlassBgColors,
    w: Float,
    h: Float,
    image: Bitmap?,
    imageShader: BitmapShader?,
): Boolean {
    val shader = handle as? RuntimeShader ?: return false
    return runCatching {
        shader.setFloatUniform("uScreen", w, h)
        shader.setFloatUniform("uAspect", if (h > 0f) w / h else 1f)
        val c1 = colorFloats(bg.c1)
        val c2 = colorFloats(bg.c2)
        val c3 = colorFloats(bg.c3)
        val g1 = colorFloats(bg.glow1)
        val g2 = colorFloats(bg.glow2)
        shader.setFloatUniform("uC1", c1[0], c1[1], c1[2], 1f)
        shader.setFloatUniform("uC2", c2[0], c2[1], c2[2], 1f)
        shader.setFloatUniform("uC3", c3[0], c3[1], c3[2], 1f)
        shader.setFloatUniform("uG1", g1[0], g1[1], g1[2], bg.glow1Alpha)
        shader.setFloatUniform("uG2", g2[0], g2[1], g2[2], bg.glow2Alpha)
        val useImg = image != null && imageShader != null && !image.isRecycled
        runCatching { shader.setInputShader("uImg", if (useImg) imageShader!! else dummyImageShader) }
        shader.setFloatUniform("uImgOn", if (useImg) 1f else 0f)
        val rect = if (useImg) glassCover(image!!.width.toFloat(), image.height.toFloat(), w, h) else floatArrayOf(0f, 0f, 1f)
        shader.setFloatUniform("uImgRect", rect[0], rect[1], rect[2], 0f)
        shader.setFloatUniform("uImgVeil", GlassBlur.IMAGE_VEIL)
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.shader = shader
        drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, w, h, paint) }
        true
    }.getOrDefault(false)
}

/** 给一块玻璃面（圆角矩形）设参数并画出来；成功 true（失败由调用方走简易回退）。 */
@SuppressLint("NewApi")
internal fun DrawScope.glassShaderSurface(
    handle: Any,
    params: GlassParams,
    sw: Float,
    sh: Float,
    w: Float,
    h: Float,
    rt: Float,
    rb: Float,
    dscale: Float,
    fog: Float,
    tint: Color,
    ta: Float,
    topEdgeOn: Boolean,
    bottomEdgeOn: Boolean,
    originX: Float,
    originY: Float,
    loBmp: Bitmap?,
    hiBmp: Bitmap?,
    loSh: BitmapShader,
    hiSh: BitmapShader,
): Boolean {
    val shader = handle as? RuntimeShader ?: return false
    return runCatching {
        shader.setFloatUniform("uScreen", sw, sh)
        shader.setInputShader("uBlurImg", loSh)
        shader.setInputShader("uBlurImgB", hiSh)
        shader.setFloatUniform(
            "uBlurSize",
            (loBmp?.width ?: 1).toFloat(),
            (loBmp?.height ?: 1).toFloat(),
        )
        shader.setFloatUniform("uBlurMix", params.blurMix)
        shader.setFloatUniform("uSize", w, h)
        shader.setFloatUniform("uOrigin", originX, originY)
        shader.setFloatUniform("uR", rt, rt, rb, rb)
        shader.setFloatUniform("uBezel", params.bezelDp * dscale)
        shader.setFloatUniform("uBend", params.bendDp * dscale)
        shader.setFloatUniform("uDisp", params.dispersion)
        // 1px 极细亮边带（1dp ≈ 器件 3px；渐变带外沿全亮、向内 1dp 淡出）
        shader.setFloatUniform("uRimW", 1.0f * dscale)
        shader.setFloatUniform("uRim", params.rimAlpha)
        shader.setFloatUniform("uFog", fog)
        shader.setFloatUniform("uTintColor", tint.red, tint.green, tint.blue, ta)
        shader.setFloatUniform(
            "uEdgeOn",
            1f,
            if (topEdgeOn) 1f else 0f,
            1f,
            if (bottomEdgeOn) 1f else 0f,
        )
        val paint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG)
        paint.shader = shader
        drawIntoCanvas { it.nativeCanvas.drawRect(0f, 0f, w, h, paint) }
        true
    }.getOrDefault(false)
}
