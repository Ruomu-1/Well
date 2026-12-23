package com.ruomu.well.ui.theme

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Shader
import android.os.Build
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.semantics.ProgressBarRangeInfo
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.progressBarRangeInfo
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.setProgress
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.ruomu.well.data.GlassBgStore
import com.ruomu.well.data.WellStore
import com.ruomu.well.domain.GLASS_BG_CUSTOM_DEFAULT
import com.ruomu.well.domain.GLASS_BG_DEFAULT
import com.ruomu.well.domain.GLASS_BG_IMAGE_ID
import com.ruomu.well.domain.GLASS_STRENGTH_DEFAULT
import com.ruomu.well.domain.GLASS_STRENGTH_MAX
import com.ruomu.well.domain.GLASS_STRENGTH_MIN
import com.ruomu.well.domain.GlassBgColors
import com.ruomu.well.domain.GlassParams
import com.ruomu.well.domain.GlassSupport
import com.ruomu.well.domain.glassBgOf
import com.ruomu.well.domain.glassBlockedByOs
import com.ruomu.well.domain.glassCover
import com.ruomu.well.domain.glassParamsOf
import com.ruomu.well.domain.glassSupportOf
import com.ruomu.well.domain.normalizeGlassBgId
import com.ruomu.well.domain.normalizeGlassCustom
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

/**
 * 液态玻璃（轻薄冷白版）：界面皮肤。
 *
 * 在「我的 → 头像 / 主题色」下面有一个「液态玻璃」开关，打开后整个 App 换成
 * **轻薄通透的冷白液态玻璃界面**：主调低饱和冷白、深色文字，卡片 / 底栏 / 面板 / 悬浮按钮都是
 * 「冷白玻璃」——透出被柔和化后的整屏背景（[GlassBlur] 预生成的糊版）+ 淡冷白 tint +
 * 极细亮白边 + 左上内高光 + 底部淡冷内阴影 + 浅投影；表现强度 0–100%：0% 不模糊、几乎无 tint，
 * 只留细亮边和微弱高光；100% 也只到「轻微柔化（30dp）+ 淡冷白 tint（0.33）」——
 * 背景线条与色彩细节依旧可辨、始终通透，不做成厚白磨砂；中间随数值线性平滑变化；
 * 背景可换浅色预设、自定义两色、或从相册选图（垫极薄冷白保持画面高清）。
 *
 * **Android 13（API 33）及以上用 AGSL 着色器做连续双档插值模糊、边缘折射 / 色散 / 高光 /
 * 冷白 tint**；Android 12 及以下没有 RuntimeShader，但仍贴同一张糊版（真模糊）+ 冷白 tint +
 * 亮边 + 按压回弹。不引第三方库，不联网，不碰同步 / 账号数据 / 服务政策。
 */

/** 全局玻璃设置（快照状态；改了界面立刻重组）。 */
object GlassState {

    /** 是否开启液态玻璃界面。默认关。 */
    var on by mutableStateOf(false)
        private set

    /** 表现强度 0..100。默认 60。 */
    var strength by mutableIntStateOf(GLASS_STRENGTH_DEFAULT)
        private set

    /** 背景预设 id（见 domain/GlassTheme.kt 的 GLASS_BG_PRESETS）。 */
    var bgId by mutableStateOf(GLASS_BG_DEFAULT)
        private set

    /** 自定义背景两色 "主色,辅色"（浅色）。 */
    var customColors by mutableStateOf(GLASS_BG_CUSTOM_DEFAULT)
        private set

    /** 当前设备能用的档位：FULL = Android 13+ 且着色器可用；BASIC = 简易玻璃。 */
    var support by mutableStateOf(GlassSupport.BASIC)
        private set

    /** 自定义背景图（仅当 bgId == "image" 且本机存过图时非空）。只存在本机，不同步不上传。 */
    var bgBitmap by mutableStateOf<Bitmap?>(null)
        private set

    /** 背景图对应的 BitmapShader（随 [bgBitmap] 一起建，避免每一帧重新分配）。 */
    var bgShader: BitmapShader? = null
        private set

    /** 预生成的 9 档糊版（对应 GLASS_BLUR_STEPS_DP）；空表示还没生成好。 */
    var blurBitmaps by mutableStateOf<List<Bitmap>>(emptyList())
        private set

    /** 每档糊版对应的 BitmapShader（与 [blurBitmaps] 同序）。 */
    var blurShaders: List<BitmapShader?> = emptyList()
        private set

    /** 当前是否真的在用自定义图片背景（选了图片档且图已读出来）。 */
    val imageActive: Boolean get() = bgId == GLASS_BG_IMAGE_ID && bgBitmap != null

    /** 当前强度对应的全部绘制参数。 */
    val params: GlassParams get() = glassParamsOf(strength)

    /**
     * 从本机偏好读入（App 启动、setContent 之前调用，避免先闪一帧普通样式）。
     * 这里只读设备级偏好；不碰账号数据。
     */
    fun loadFrom(context: Context) {
        on = WellStore.glassOn(context)
        strength = WellStore.glassStrength(context)
        bgId = WellStore.glassBg(context)
        customColors = WellStore.glassBgCustom(context)
        refreshSupport()
        // 低于 Android 13 的系统不支持，旧版本开着的（简易效果）一律回关闭状态
        if (glassBlockedByOs(Build.VERSION.SDK_INT)) on = false
        refreshBgImage(context, force = true)
    }

    private fun assignBgBitmap(bmp: Bitmap?) {
        bgBitmap = bmp
        bgShader = bmp?.let {
            runCatching { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }.getOrNull()
        }
    }

    /**
     * 按当前 bgId 从本机文件读 / 清背景图。
     * @param force true = 已加载也重读（换图 / 移除后调用）；false = 已加载就复用。
     */
    fun refreshBgImage(context: Context, force: Boolean = false) {
        val ctx = context.applicationContext
        if (bgId != GLASS_BG_IMAGE_ID || !GlassBgStore.has(ctx)) {
            assignBgBitmap(null)
            return
        }
        val cur = bgBitmap
        if (!force && cur != null && !cur.isRecycled) return
        assignBgBitmap(GlassBgStore.load(ctx))
    }

    fun enable(v: Boolean) {
        // 低于 Android 13 视为不支持；界面会先弹提示，这里再兜一道，任何调用点都开不起来
        on = v && !glassBlockedByOs(Build.VERSION.SDK_INT)
    }

    fun changeStrength(v: Int) {
        strength = v.coerceIn(GLASS_STRENGTH_MIN, GLASS_STRENGTH_MAX)
    }

    fun changeBg(id: String, custom: String = customColors) {
        bgId = normalizeGlassBgId(id)
        customColors = normalizeGlassCustom(custom)
    }

    /** 探测当前系统是否能用 AGSL 着色器（Android 13+ 且着色器能编译）。 */
    fun refreshSupport() {
        support = detectGlassSupport()
    }

    /** 糊版在后台生成好之后换上（主线程调用）。旧的位图不手动回收，交给 GC。 */
    fun setBlurLayers(list: List<Bitmap>) {
        blurBitmaps = list
        blurShaders = list.map {
            runCatching { BitmapShader(it, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }.getOrNull()
        }
    }

    fun clearBlurLayers() {
        blurBitmaps = emptyList()
        blurShaders = emptyList()
    }
}

/**
 * 拿一个着色器句柄（Android 13 以下直接返回 null）。
 * 真正的 RuntimeShader 代码在 GlassShader.kt：旧系统没有这个类，签名里带它会让
 * 整个界面类一加载/调用就闪退。
 */
private fun newGlassShader(src: String): Any? =
    if (Build.VERSION.SDK_INT >= 33) newRuntimeShader(src) else null

private fun detectGlassSupport(): GlassSupport {
    if (glassSupportOf(Build.VERSION.SDK_INT) != GlassSupport.FULL) return GlassSupport.BASIC
    val bg = newGlassShader(BACKDROP_AGSL) != null
    val surface = newGlassShader(SURFACE_AGSL) != null
    return if (bg && surface) GlassSupport.FULL else GlassSupport.BASIC
}

// ------------------------------------------------------------------ 着色器源码

/**
 * 整屏背景（清晰层）的着色器：对角三色浅渐变 + 两团柔光，或 cover 铺满的自定义图片
 * （图片只垫一层极薄冷白 [GlassBlur.IMAGE_VEIL]，保持高清背景细节，跟糊版保持一致）。
 * uv 是 0..1 屏幕坐标；aspect = 屏幕宽 / 高（让柔光团在像素上是圆的）。
 */
private const val BG_AGSL = """
uniform float2 uScreen;
uniform shader uImg;
uniform float4 uImgRect;
uniform float uImgOn;
uniform float uImgVeil;

float3 wellBg(float2 uv, float aspect, float4 c1, float4 c2, float4 c3, float4 g1, float4 g2) {
    float d = clamp(0.60 * uv.x + 0.40 * uv.y, 0.0, 1.0);
    float3 c;
    if (d < 0.5) {
        c = mix(c1.rgb, c2.rgb, d * 2.0);
    } else {
        c = mix(c2.rgb, c3.rgb, (d - 0.5) * 2.0);
    }
    float2 q1 = float2((uv.x - 0.80) * aspect, uv.y - 0.10);
    float a1 = clamp(1.0 - length(q1) / 0.85, 0.0, 1.0);
    c = mix(c, g1.rgb, g1.a * pow(a1, 2.2));
    float2 q2 = float2((uv.x - 0.10) * aspect, uv.y - 0.88);
    float a2 = clamp(1.0 - length(q2) / 0.95, 0.0, 1.0);
    c = mix(c, g2.rgb, g2.a * pow(a2, 2.2));
    if (uImgOn > 0.5) {
        float2 screen = max(uScreen, float2(1.0, 1.0));
        float s = max(uImgRect.z, 1.0);
        float2 ic = (uv * screen - uImgRect.xy) / s;
        half4 im = uImg.eval(ic);
        float3 pic = clamp(float3(im.r, im.g, im.b), 0.0, 1.0);
        c = mix(pic, float3(1.0, 1.0, 1.0), clamp(uImgVeil, 0.0, 1.0));
    }
    return clamp(c, 0.0, 1.0);
}
"""

/** 背景自身的着色器：整屏画一层渐变 / 图片（Android 13+）。 */
private val BACKDROP_AGSL = (BG_AGSL + """
uniform float uAspect;
uniform float4 uC1;
uniform float4 uC2;
uniform float4 uC3;
uniform float4 uG1;
uniform float4 uG2;

half4 main(float2 coord) {
    float2 screen = max(uScreen, float2(1.0, 1.0));
    float2 uv = coord / screen;
    float3 c = wellBg(uv, uAspect, uC1, uC2, uC3, uG1, uG2);
    return half4(half3(c.x, c.y, c.z), half(1.0));
}
""").trim()

/**
 * 液态玻璃表面着色器（轻薄冷白版）：
 * 1. 圆角矩形 SDF 定形状，0.5px 抗锯齿；
 * 2. 整块玻璃采样**两档**糊开的背景（uBlurImg / uBlurImgB）并按 uBlurMix 线性混合：
 *    拖强度条时模糊半径随数值连续变化、不跳档（最高 30dp，保留背景线条与色彩）；
 * 3. 离边缘越近（bezel 带内），采样点往形状内部拉（透镜折射；中间曲线为 0 不动），
 *    R / B 通道拉的量略不同 → 边缘轻微红蓝色散；
 * 4. 叠**淡冷白 tint**（uFog，最高 0.33）：通透不覆盖底色，前景深字保持锐利；
 * 5. 1px 极细渐变亮白描边（左上亮、右下几乎无）→ 左上细腻内高光 → 底部极淡冷色内阴影 →
 *    微弱对角镜面反光 + 左上柔光 → 可选主题色叠加（uTintColor）。
 */
private val SURFACE_AGSL = """
uniform float2 uScreen;
uniform shader uBlurImg;
uniform shader uBlurImgB;
uniform float2 uBlurSize;
uniform float uBlurMix;
uniform float2 uSize;
uniform float2 uOrigin;
uniform float4 uR;
uniform float uBezel;
uniform float uBend;
uniform float uDisp;
uniform float uRimW;
uniform float uRim;
uniform float uFog;
uniform float4 uTintColor;
uniform float4 uEdgeOn;

float wellSdf(float2 p, float2 hs, float4 r) {
    float rad = p.y < 0.0 ? (p.x < 0.0 ? r.x : r.y) : (p.x < 0.0 ? r.w : r.z);
    rad = min(rad, min(hs.x, hs.y));
    float2 q = abs(p) - (hs - float2(rad, rad));
    return length(max(q, float2(0.0, 0.0))) + min(max(q.x, q.y), 0.0) - rad;
}

half4 main(float2 coord) {
    float2 hs = uSize * 0.5;
    float2 p = coord - hs;
    float d = wellSdf(p, hs, uR);
    float aa = clamp(0.5 - d, 0.0, 1.0);
    float e = 1.0;
    float gx = wellSdf(p + float2(e, 0.0), hs, uR) - wellSdf(p - float2(e, 0.0), hs, uR);
    float gy = wellSdf(p + float2(0.0, e), hs, uR) - wellSdf(p - float2(0.0, e), hs, uR);
    float2 n = normalize(float2(gx, gy) + float2(0.00001, 0.00001));
    float depth = clamp(-d, 0.0, 100000.0);
    // 哪几条边是这张玻璃的「外轮廓」（1=外轮廓，0=拼卡内部接缝：不画亮边 / 内高光 / 内阴影）
    float nUp = max(-n.y, 0.0) * uEdgeOn.y;
    float nDown = max(n.y, 0.0) * uEdgeOn.w;
    float nLeft = max(-n.x, 0.0) * uEdgeOn.x;
    float nRight = max(n.x, 0.0) * uEdgeOn.z;
    float em = clamp(nUp + nDown + nLeft + nRight, 0.0, 1.0);
    float bezel = max(uBezel, 1.0);
    float t = clamp(depth / bezel, 0.0, 1.0);
    float edge = 1.0 - t;
    float curve = edge * edge * (0.6 + 0.4 * edge);
    float2 screen = max(uScreen, float2(1.0, 1.0));
    float2 bs = max(uBlurSize, float2(1.0, 1.0));
    float2 uv = (coord + uOrigin) / screen;
    float2 bpos = uv * bs;
    float2 pull = (-n) * (uBend * curve) * bs / screen;
    float3 ca;
    ca.r = uBlurImg.eval(bpos + pull * (1.0 + uDisp)).r;
    ca.g = uBlurImg.eval(bpos + pull).g;
    ca.b = uBlurImg.eval(bpos + pull * (1.0 - uDisp)).b;
    float3 cb;
    cb.r = uBlurImgB.eval(bpos + pull * (1.0 + uDisp)).r;
    cb.g = uBlurImgB.eval(bpos + pull).g;
    cb.b = uBlurImgB.eval(bpos + pull * (1.0 - uDisp)).b;
    float mixB = clamp(uBlurMix, 0.0, 1.0);
    float3 col = clamp(mix(ca, cb, mixB), 0.0, 1.0);
    // 淡冷白 tint（不是纯白）：保持干净冷柔通透，不覆盖底色
    col = mix(col, float3(0.941, 0.965, 1.0), clamp(uFog, 0.0, 1.0));
    col = mix(col, uTintColor.rgb, clamp(uTintColor.a, 0.0, 1.0));
    float2 ldir = normalize(float2(-0.70710678, -0.70710678));
    float lit = max(dot(n, ldir), 0.0);
    // 1px 极细渐变亮白描边（左上亮、右下几乎无）
    float rim = smoothstep(-max(uRimW, 0.5), 0.0, d) * em;
    float topRim = rim * (0.30 + 0.70 * lit) * uRim;
    float lowRim = rim * (0.10 + 0.20 * (1.0 - lit)) * uRim;
    float add = 0.85 * topRim + 0.25 * lowRim;
    col = col + float3(add, add, add);
    // 左上细腻内高光：靠左上边缘向内渐隐
    float innerW = max(uRimW * 9.0, 6.0);
    float inner = (1.0 - clamp(depth / innerW, 0.0, 1.0));
    float hi = lit * inner * inner * 0.10 * uRim * em;
    col = col + float3(hi, hi, hi);
    // 底部极淡冷色内阴影（压一点红、更冷）
    float botW = max(uRimW * 8.0, 5.0);
    float bot = clamp(n.y, 0.0, 1.0) * uEdgeOn.w * (1.0 - clamp(depth / botW, 0.0, 1.0));
    col = col * (float3(1.0, 1.0, 1.0) - bot * float3(0.13, 0.10, 0.06) * uRim);
    // 微弱对角镜面反光 + 左上柔光：按整屏坐标算，分行的卡片拼起来也像一整片玻璃（不会每行重复亮带）
    float2 gp = (uOrigin + coord) / screen;
    float diag = gp.x + gp.y;
    float bd = (diag - 0.52) / 0.17;
    float spec = exp(-bd * bd) * 0.045 * uRim;
    float sheen = clamp(1.0 - diag, 0.0, 1.0);
    float sh = pow(sheen, 3.0) * 0.10 * uRim + spec;
    col = col + float3(sh, sh, sh);
    col = clamp(col, 0.0, 1.0);
    float a = aa;
    return half4(half3(col.x * a, col.y * a, col.z * a), half(a));
}
""".trim()

// ------------------------------------------------------------------ 背景

/** 当前主题色 + 背景选择 → 一套深色渐变颜色。主题色或背景变了会自动重算。 */
@Composable
fun rememberGlassBg(): GlassBgColors {
    val theme = Palette.hex
    val id = GlassState.bgId
    val cc = GlassState.customColors
    return remember(theme, id, cc) { glassBgOf(theme, id, cc) }
}

/** 背景三色渐变画刷（面板里的背景色块预览用）。 */
fun glassBgBrush(bg: GlassBgColors): Brush = Brush.linearGradient(
    listOf(hexToColor(bg.c1), hexToColor(bg.c2), hexToColor(bg.c3)),
)

/**
 * 根背景：玻璃关着画原来的浅灰底；开着画整屏深色背景（垫在所有页面 / 面板下面）。
 * 整个 App 只这一层背景；同时在后台生成 6 档糊版（[GlassBlur]），玻璃面采样糊版。
 */
@Composable
fun GlassRoot(content: @Composable () -> Unit) {
    val glass = GlassState.on
    val bg = rememberGlassBg()
    val support = GlassState.support
    val imgBitmap = GlassState.bgBitmap
    val imgShader = GlassState.bgShader
    val bgId = GlassState.bgId
    val image = if (bgId == GLASS_BG_IMAGE_ID && imgBitmap != null && !imgBitmap.isRecycled) imgBitmap else null
    val shader = remember(support) {
        if (support == GlassSupport.FULL) newGlassShader(BACKDROP_AGSL) else null
    }
    val windowSize = LocalWindowInfo.current.containerSize
    val view = LocalView.current
    val sw = if (windowSize.width > 0) windowSize.width else view.width
    val sh = if (windowSize.height > 0) windowSize.height else view.height
    val density = LocalDensity.current.density
    // 糊版重建：换背景 / 换主题 / 换图 / 整屏尺寸变了才重算（后台线程算完回主线程换上）
    LaunchedEffect(glass, bg, image, sw, sh) {
        if (!glass || sw <= 0 || sh <= 0) {
            GlassState.clearBlurLayers()
            return@LaunchedEffect
        }
        val res = withContext(Dispatchers.Default) {
            runCatching { GlassBlur.build(bg, image, sw, sh, density) }.getOrNull()
        }
        if (res != null) GlassState.setBlurLayers(res)
    }
    Box(
        Modifier
            .fillMaxSize()
            .drawBehind {
                val w = size.width
                val h = size.height
                if (!glass) {
                    drawRect(Bg)
                    return@drawBehind
                }
                drawGlassBackdrop(bg, shader, w, h, image, imgShader)
            },
    ) { content() }
}

private fun DrawScope.drawGlassBackdrop(
    bg: GlassBgColors,
    shader: Any?,
    w: Float,
    h: Float,
    image: Bitmap?,
    imageShader: BitmapShader?,
) {
    if (shader != null && w > 0f && h > 0f) {
        if (glassShaderBackdrop(shader, bg, w, h, image, imageShader)) return
    }
    // 自定义图片背景（简易回退 / 着色器不可用）：按 cover 居中裁切直接画图 + 压暗黑纱
    if (image != null) {
        val rect = glassCover(image.width.toFloat(), image.height.toFloat(), w, h)
        drawIntoCanvas { canvas ->
            val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
            val dst = android.graphics.RectF(
                rect[0],
                rect[1],
                rect[0] + image.width * rect[2],
                rect[1] + image.height * rect[2],
            )
            canvas.nativeCanvas.drawBitmap(image, null, dst, paint)
        }
        drawRect(Color.White.copy(alpha = GlassBlur.IMAGE_VEIL))
        return
    }
    // 简易回退（Android 12 及以下或着色器不可用）：线性渐变 + 两团径向柔光
    val c1 = hexToColor(bg.c1)
    val c2 = hexToColor(bg.c2)
    val c3 = hexToColor(bg.c3)
    drawRect(Brush.linearGradient(listOf(c1, c2, c3), start = Offset(0f, 0f), end = Offset(w, h)))
    val g1 = hexToColor(bg.glow1)
    val g2 = hexToColor(bg.glow2)
    val center1 = Offset(0.80f * w, 0.10f * h)
    val r1 = 0.85f * h
    drawCircle(
        brush = Brush.radialGradient(
            listOf(g1.copy(alpha = bg.glow1Alpha), g1.copy(alpha = 0f)),
            center = center1,
            radius = r1,
        ),
        radius = r1,
        center = center1,
    )
    val center2 = Offset(0.10f * w, 0.88f * h)
    val r2 = 0.95f * h
    drawCircle(
        brush = Brush.radialGradient(
            listOf(g2.copy(alpha = bg.glow2Alpha), g2.copy(alpha = 0f)),
            center = center2,
            radius = r2,
        ),
        radius = r2,
        center = center2,
    )
}

// ------------------------------------------------------------------ 玻璃表面

/**
 * 给任意元素（圆角矩形 / 药丸 / 圆）加一层轻薄冷白玻璃底 + 柔和浅投影。
 * 玻璃关着时什么都不做（这里也兜底返回 this）。
 *
 * 只负责「画底 / 浅投影」：内容画在它上面（drawBehind），不裁剪内容。
 *
 * @param corner 圆角半径（超过短边一半时按短边一半算，药丸传 [Dp] 大值即可）
 * @param tint 额外强调色（默认透明 = 只叠白色柔雾）；按钮 / 悬浮钮传品牌色
 * @param tintAlpha 强调色不透明度（0..1）
 * @param fogAlpha 白色柔雾不透明度（不传就用强度映射值；面板可略微加厚保证可读）
 * @param topCorner / bottomCorner 上下圆角不同（列表首行 / 末行拼成一张整卡用）
 * @param shadowElevation 浅投影高度（0dp = 不要投影，列表拼卡时用）
 * @param topEdgeOn / bottomEdgeOn 上 / 下边是不是整张卡的外轮廓：
 *   拼卡的中间行传 false —— 内部接缝不画亮边 / 内高光 / 内阴影，只留一条细分隔线，
 *   视觉上多行拼成一整片玻璃（参考卡内细线分隔），首行 / 末行传 true。
 */
@Composable
fun Modifier.glassSurface(
    corner: Dp,
    tint: Color = Color.Transparent,
    tintAlpha: Float = 0f,
    fogAlpha: Float? = null,
    topCorner: Dp = corner,
    bottomCorner: Dp = corner,
    shadowElevation: Dp = 6.dp,
    topEdgeOn: Boolean = true,
    bottomEdgeOn: Boolean = true,
): Modifier {
    if (!GlassState.on) return this
    val support = GlassState.support
    val params = GlassState.params
    val blurs = GlassState.blurBitmaps
    val blurShaders = GlassState.blurShaders
    val loBmp = blurs.getOrNull(params.blurLo)
    val hiBmp = blurs.getOrNull(params.blurHi)
    val loSh = blurShaders.getOrNull(params.blurLo)
    val hiSh = blurShaders.getOrNull(params.blurHi)
    val density = LocalDensity.current
    val dscale = density.density.coerceIn(1f, 3f)
    val topPx = with(density) { topCorner.toPx() }
    val bottomPx = with(density) { bottomCorner.toPx() }
    val windowSize = LocalWindowInfo.current.containerSize
    val view = LocalView.current
    val sw = if (windowSize.width > 0) windowSize.width.toFloat() else view.width.toFloat()
    val sh = if (windowSize.height > 0) windowSize.height.toFloat() else view.height.toFloat()
    val shader = remember(support) {
        if (support == GlassSupport.FULL) newGlassShader(SURFACE_AGSL) else null
    }
    val origin = remember { mutableStateOf(IntOffset.Zero) }
    val fog = (fogAlpha ?: params.fogAlpha).coerceIn(0f, 1f)
    val ta = tintAlpha.coerceIn(0f, 1f)
    val shape = RoundedCornerShape(
        topStart = topCorner,
        topEnd = topCorner,
        bottomStart = bottomCorner,
        bottomEnd = bottomCorner,
    )

    return this
        .then(
            if (shadowElevation > 0.dp) {
                Modifier.shadow(
                    elevation = shadowElevation,
                    shape = shape,
                    clip = false,
                    ambientColor = Color.Black.copy(alpha = 0.07f),
                    spotColor = Color.Black.copy(alpha = 0.10f),
                )
            } else {
                Modifier
            },
        )
        .onGloballyPositioned { coords ->
            val p = coords.positionInRoot()
            val next = IntOffset(p.x.roundToInt(), p.y.roundToInt())
            if (origin.value != next) origin.value = next
        }
        .drawBehind {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@drawBehind
            val halfMin = minOf(w, h) / 2f
            val rt = topPx.coerceIn(0f, halfMin)
            val rb = bottomPx.coerceIn(0f, halfMin)
            if (shader != null && loSh != null && hiSh != null && sw > 0f && sh > 0f) {
                val ok = glassShaderSurface(
                    handle = shader,
                    params = params,
                    sw = sw,
                    sh = sh,
                    w = w,
                    h = h,
                    rt = rt,
                    rb = rb,
                    dscale = dscale,
                    fog = fog,
                    tint = tint,
                    ta = ta,
                    topEdgeOn = topEdgeOn,
                    bottomEdgeOn = bottomEdgeOn,
                    originX = origin.value.x.toFloat(),
                    originY = origin.value.y.toFloat(),
                    loBmp = loBmp,
                    hiBmp = hiBmp,
                    loSh = loSh,
                    hiSh = hiSh,
                )
                if (ok) return@drawBehind
            }
            // 简易玻璃（Android 12 及以下 / 着色器失败 / 糊版还没好）：贴糊版 + 淡冷白 tint + 可选强调色 + 高光边
            val path = tmpGlassPath(w, h, rt, rb, 0f)
            val bmp = if (params.blurMix >= 0.5f) (hiBmp ?: loBmp) else (loBmp ?: hiBmp)
            if (bmp != null && sw > 0f && sh > 0f) {
                val ox = origin.value.x.toFloat()
                val oy = origin.value.y.toFloat()
                clipPath(path) {
                    val dst = android.graphics.RectF(-ox, -oy, sw - ox, sh - oy)
                    val paint = android.graphics.Paint(android.graphics.Paint.FILTER_BITMAP_FLAG)
                    drawIntoCanvas { it.nativeCanvas.drawBitmap(bmp, null, dst, paint) }
                    drawRect(CoolWhite.copy(alpha = fog))
                    if (ta > 0f) drawRect(tint.copy(alpha = ta))
                }
            } else {
                drawPath(path, CoolWhite.copy(alpha = fog))
                if (ta > 0f) drawPath(path, tint.copy(alpha = ta))
            }
            // 左上柔光
            drawPath(
                path = path,
                brush = Brush.linearGradient(
                    listOf(Color.White.copy(alpha = 0.28f * params.rimAlpha), Color.Transparent),
                    start = Offset(0f, 0f),
                    end = Offset(w * 0.78f, h * 0.78f),
                ),
            )
            // 极细白色高光描边（左上亮、右下淡）
            val strokePx = 1.0f * dscale
            if (w > strokePx && h > strokePx) {
                drawPath(
                    path = tmpGlassPath(w, h, rt, rb, strokePx / 2f),
                    brush = Brush.linearGradient(
                        listOf(
                            Color.White.copy(alpha = (0.92f * params.rimAlpha).coerceIn(0f, 1f)),
                            Color.White.copy(alpha = (0.22f * params.rimAlpha).coerceIn(0f, 1f)),
                        ),
                        start = Offset(0f, 0f),
                        end = Offset(w, h),
                    ),
                    style = Stroke(strokePx),
                )
            }
        }
}

/** 着色器同款淡冷白（简易回退 / 糊版统一用色）。 */
private val CoolWhite = Color(0xFFF0F6FF)

/** 圆角矩形路径：上下圆角可不同（列表首行 / 末行拼成一张整卡用）；[inset] 用于内缩描边。 */
private fun tmpGlassPath(w: Float, h: Float, topR: Float, bottomR: Float, inset: Float): Path {
    val rt = (topR - inset).coerceAtLeast(0f)
    val rb = (bottomR - inset).coerceAtLeast(0f)
    return Path().apply {
        addRoundRect(
            RoundRect(
                left = inset,
                top = inset,
                right = w - inset,
                bottom = h - inset,
                topLeftCornerRadius = CornerRadius(rt, rt),
                topRightCornerRadius = CornerRadius(rt, rt),
                bottomRightCornerRadius = CornerRadius(rb, rb),
                bottomLeftCornerRadius = CornerRadius(rb, rb),
            ),
        )
    }
}

/**
 * 长列表里「小行 / 小卡片」用的轻量半透明白底：玻璃关着是纯白 [Card]，
 * 开着是半透明白（强度越高略实，不带糊版，保证长列表滚动不卡、深字清楚）。
 */
@Composable
fun wellCard(): Color {
    if (!GlassState.on) return Card
    val p = GlassState.params
    return Color.White.copy(alpha = (0.30f + 0.26f * p.strength).coerceIn(0f, 0.60f))
}

/** 卡片阴影：玻璃模式下改成柔和浅投影（黑色低不透明度）；关着时保持原样。 */
@Composable
fun Modifier.wellShadow(elevation: Dp, shape: Shape): Modifier =
    if (GlassState.on) {
        this.shadow(
            elevation = elevation.coerceAtMost(6.dp),
            shape = shape,
            clip = false,
            ambientColor = Color.Black.copy(alpha = 0.08f),
            spotColor = Color.Black.copy(alpha = 0.10f),
        )
    } else {
        this.shadow(elevation = elevation, shape = shape)
    }

/** 面板里的一行说明：当前设备能显示到哪一档玻璃。 */
@Composable
fun glassSupportNote(): String {
    if (glassBlockedByOs(Build.VERSION.SDK_INT)) {
        return "需要 Android 13 及以上（这台手机低于 Android 13，开启不了）"
    }
    return if (GlassState.support == GlassSupport.FULL) {
        "Android 13+"
    } else {
        "简易效果（Android 13+ 完整）"
    }
}

// ------------------------------------------------------------------ 开关

/**
 * 全局开关：玻璃关着时是原来的 M3 Switch（同样配色）；开着时画成玻璃开关：
 * 轨道是一小块液态玻璃；滑块默认白色，按下变半透明玻璃珠。
 * 横向移动弹簧阻尼 0.6、纵向压扁弹簧阻尼 0.7，两个方向不同步，带真实弹簧感。
 */
@Composable
fun WellSwitch(
    checked: Boolean,
    onCheckedChange: (Boolean) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    if (!GlassState.on) {
        Switch(
            checked = checked,
            onCheckedChange = onCheckedChange,
            modifier = modifier,
            enabled = enabled,
            colors = SwitchDefaults.colors(
                checkedThumbColor = Color.White,
                checkedTrackColor = Brand,
                uncheckedThumbColor = Color.White,
                uncheckedTrackColor = Color(0xFFD8DBE3),
                uncheckedBorderColor = Color(0xFFD8DBE3),
            ),
        )
        return
    }
    val src = remember { MutableInteractionSource() }
    val pressed by src.collectIsPressedAsState()
    val knob by animateFloatAsState(
        targetValue = if (checked) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 380f),
        label = "glassSwitchKnob",
    )
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.7f, stiffness = 520f),
        label = "glassSwitchPress",
    )
    Box(
        modifier
            .size(width = 52.dp, height = 32.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .toggleable(
                value = checked,
                onValueChange = onCheckedChange,
                enabled = enabled,
                role = Role.Switch,
                interactionSource = src,
                indication = null,
            )
            .glassSurface(
                corner = 16.dp,
                tint = if (checked) Brand else Color(0xFF8E97A6),
                tintAlpha = if (checked) 0.74f else 0.34f,
                fogAlpha = GlassState.params.fogAlpha * 0.5f,
                shadowElevation = 2.dp,
            )
            .drawBehind {
                val w = size.width
                val h = size.height
                val pad = 4.dp.toPx()
                val r = (h - pad * 2f) / 2f
                val cx = pad + r + (w - pad * 2f - r * 2f) * knob
                val cy = h / 2f
                // 按下：横向略胀、纵向压扁（阻尼不同，回弹不同步）
                val sx = 1f + 0.10f * press
                val sy = 1f - 0.16f * press
                val topLeft = Offset(cx - r * sx, cy - r * sy)
                val ovalSize = Size(2f * r * sx, 2f * r * sy)
                // 默认白色实心；按下后变成半透明玻璃珠（透出一点轨道颜色）
                drawOval(
                    color = Color.White.copy(alpha = (1f - 0.42f * press).coerceIn(0f, 1f)),
                    topLeft = topLeft,
                    size = ovalSize,
                )
                drawOval(
                    brush = Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.9f), Color.White.copy(alpha = 0.25f)),
                        start = topLeft,
                        end = Offset(cx + r * sx, cy + r * sy),
                    ),
                    topLeft = topLeft,
                    size = ovalSize,
                    style = Stroke(1.dp.toPx()),
                )
                if (press > 0.05f) {
                    drawOval(
                        color = Color.White.copy(alpha = 0.5f * press),
                        topLeft = Offset(cx - r * sx * 0.52f, cy - r * sy * 0.66f),
                        size = Size(r * sx * 0.72f, r * sy * 0.46f),
                    )
                }
            },
    )
}

// ------------------------------------------------------------------ 滑条

/**
 * 玻璃滑条（只给「液态玻璃」面板的强度调节用）：
 * 轨道是玻璃药丸；按住 / 拖动时滑块放大成「放大镜」，轨道高亮段用品牌色半透明。
 *
 * 自己接手势（awaitEachGesture + drag），值范围 0..1，改值即时回调。
 */
@Composable
fun GlassSlider(
    value: Float,
    onValueChange: (Float) -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
) {
    var pressed by remember { mutableStateOf(false) }
    val press by animateFloatAsState(
        targetValue = if (pressed) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.6f, stiffness = 420f),
        label = "glassSliderPress",
    )
    val params = GlassState.params
    val dscale = LocalDensity.current.density.coerceIn(1f, 3f)
    Box(
        modifier
            .fillMaxWidth()
            .height(46.dp)
            .graphicsLayer { alpha = if (enabled) 1f else 0.45f }
            .semantics {
                progressBarRangeInfo = ProgressBarRangeInfo(value.coerceIn(0f, 1f), 0f..1f)
                setProgress {
                    if (enabled) onValueChange(it.coerceIn(0f, 1f))
                    true
                }
            }
            .pointerInput(enabled) {
                if (!enabled) return@pointerInput
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false)
                    down.consume()
                    pressed = true
                    val inset = 14.dp.toPx()
                    val usable = (size.width - inset * 2f).coerceAtLeast(1f)
                    onValueChange(((down.position.x - inset) / usable).coerceIn(0f, 1f))
                    drag(down.id) { change ->
                        change.consume()
                        onValueChange(((change.position.x - inset) / usable).coerceIn(0f, 1f))
                    }
                    pressed = false
                }
            }
            .drawBehind {
                val w = size.width
                val h = size.height
                val cy = h / 2f
                val inset = 14.dp.toPx()
                val usable = (w - inset * 2f).coerceAtLeast(1f)
                val cx = inset + usable * value.coerceIn(0f, 1f)
                val trackH = 10.dp.toPx()
                val trackTop = cy - trackH / 2f
                val trackR = CornerRadius(trackH / 2f, trackH / 2f)
                // 玻璃轨道
                drawRoundRect(
                    color = Color.White.copy(alpha = 0.22f),
                    topLeft = Offset(0f, trackTop),
                    size = Size(w, trackH),
                    cornerRadius = trackR,
                )
                drawRoundRect(
                    brush = Brush.verticalGradient(
                        listOf(Color.White.copy(alpha = 0.85f * params.rimAlpha), Color.White.copy(alpha = 0.25f)),
                        startY = trackTop,
                        endY = trackTop + trackH,
                    ),
                    topLeft = Offset(0.75f * dscale, trackTop + 0.75f * dscale),
                    size = Size((w - 1.5f * dscale).coerceAtLeast(0f), (trackH - 1.5f * dscale).coerceAtLeast(0f)),
                    cornerRadius = trackR,
                    style = Stroke(1.3f * dscale),
                )
                // 已选段
                drawRoundRect(
                    color = Brand.copy(alpha = 0.80f),
                    topLeft = Offset(0f, trackTop),
                    size = Size(cx.coerceAtLeast(trackH), trackH),
                    cornerRadius = trackR,
                )
                // 滑块：按住时放大成放大镜
                val r = 11.dp.toPx() * (1f + 0.38f * press)
                val thumbTopLeft = Offset(cx - r, cy - r)
                val thumbSize = Size(2f * r, 2f * r)
                drawOval(
                    color = Color.White.copy(alpha = 0.96f - 0.34f * press),
                    topLeft = thumbTopLeft,
                    size = thumbSize,
                )
                drawOval(
                    brush = Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.95f), Brand.copy(alpha = 0.35f * press + 0.12f)),
                        start = thumbTopLeft,
                        end = Offset(cx + r, cy + r),
                    ),
                    topLeft = thumbTopLeft,
                    size = thumbSize,
                    style = Stroke((1.4f + 0.6f * press) * dscale),
                )
                if (press > 0.05f) {
                    // 放大镜里的一点高光
                    drawOval(
                        color = Color.White.copy(alpha = 0.65f * press),
                        topLeft = Offset(cx - r * 0.55f, cy - r * 0.62f),
                        size = Size(r * 0.72f, r * 0.44f),
                    )
                }
            },
    )
}

/**
 * 背景预览色块 / 缩略图：普通背景画三色浅渐变；选了自定义图片且本机有图时直接画那张图
 * （居中裁切 + 垫极薄冷白，和真实背景一致）。
 * 面板里的背景选项、我的页「液态玻璃」左侧小图标都用它。
 */
@Composable
fun GlassBgPreview(
    bg: GlassBgColors,
    modifier: Modifier = Modifier,
    showImage: Boolean = GlassState.bgId == GLASS_BG_IMAGE_ID,
) {
    val bmp = GlassState.bgBitmap
    val showImg = showImage && bmp != null && !bmp.isRecycled
    if (showImg) {
        Box(modifier) {
            Image(
                bitmap = bmp!!.asImageBitmap(),
                contentDescription = "背景图片",
                modifier = Modifier.matchParentSize(),
                contentScale = ContentScale.Crop,
            )
            Box(Modifier.matchParentSize().background(Color.White.copy(alpha = GlassBlur.IMAGE_VEIL)))
        }
    } else {
        Box(modifier.background(glassBgBrush(bg)))
    }
}
