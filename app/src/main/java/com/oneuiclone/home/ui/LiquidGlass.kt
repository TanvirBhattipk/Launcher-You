package com.oneuiclone.home.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import android.graphics.RenderEffect
import android.graphics.RenderNode
import android.graphics.RuntimeShader
import android.graphics.Shader
import android.os.Build
import android.view.View
import androidx.annotation.RequiresApi
import kotlin.math.ceil
import kotlin.math.min

/**
 * BitChord's liquid glass (its floating tab bar), ported from Compose to Views. The recipe, in BitChord's order:
 *
 *  1. the backdrop is recorded at a third of its resolution (the blur hides the upscale);
 *  2. saturation x1.5 ("vibrancy"), then the blur, then the lens: an AGSL refraction that bends the picture inward
 *     along the rim, with depth and chromatic dispersion;
 *  3. a flat tint over it: that is the whole transparency;
 *  4. a 0.85 dp rim, white, lit along a 45 degree axis (bright top-left and bottom-right), added on top;
 *  5. optionally a soft shadow outside.
 *
 * The numbers are the shared [Look] (Settings › Layout › Liquid glass), scaled per [Level] as in the Moonlight glass theme.
 *
 * Needs Android 12 (RenderEffect) for the frosted glass and Android 13 (AGSL) for the lens and the exact rim; below
 * that [draw] returns false and the caller keeps painting what it painted before.
 *
 * The refraction, rim shaders and the recipe follow Kyant0/backdrop (Apache-2.0), as vendored in BitChord.
 */
class LiquidGlass(private val context: Context) {

    /** Which kind of surface this is: it sets how much blur, refraction and tint the glass gets (as in the Moonlight glass theme). */
    enum class Level { CARD, CHROME, ACCENT, SHEET }

    /**
     * The glass look, shared by every surface and set from Settings › Layout › Liquid glass. The defaults are BitChord's.
     * Per level (as in Moonlight's theme): chrome and accent blur +2 dp and refract 1.15x deep / 1.2x strong, sheets blur +4 dp.
     */
    object Look {
        const val TINT_AUTO = 0      // light glass by day, dark glass at night
        const val TINT_DARK = 1      // dark glass always
        const val TINT_TINTED = 2    // the accent colour
        @Volatile var blurDp = 8f
        @Volatile var refractionHeightDp = 24f
        @Volatile var refractionAmountDp = 24f
        /** The tint's opacity in % (5..75). */
        @Volatile var surfaceOpacity = 40
        /** The rim's strength in % (0 = no rim). */
        @Volatile var highlight = 50
        @Volatile var chromatic = true
        @Volatile var depth = true
        @Volatile var vibrancy = true
        @Volatile var tint = TINT_AUTO
        /** Accent colour for the tinted style (opaque ARGB); 0 = a deep indigo. */
        @Volatile var accent = 0
    }

    var level = Level.CHROME
    /** False = frost only (blur and tint, no refraction): for surfaces too big for a lens. */
    var lens = true
    /** Replaces the whole tint (colour and alpha) when set, e.g. a folder's own colour. */
    var tintOverride: Int? = null
    /** Replaces the tint's opacity (0..1) when set; the colour still follows the theme. */
    var tintAlphaOverride: Float? = null
    /** Dark glass in light mode too. */
    var forceDark = false
    /** 0 = no shadow. The shadow is drawn outside the rect, so the view needs that much room around it. */
    var shadowAlpha = 0f
    var shadowRadiusDp = 24f

    private val highlightWidthDp = 0.85f
    private val resolution = 0.33f
    private val frostResolution = 0.25f

    private val d = context.resources.displayMetrics.density
    private val night get() =
        (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES

    /** Icon/label colour for content on the glass: black on a light glass, white on a dark one. */
    fun contentColor(): Int = if (darkGlass()) Color.WHITE else Color.BLACK

    private fun darkGlass() = forceDark || Look.tint == Look.TINT_DARK || Look.tint == Look.TINT_TINTED || (Look.tint == Look.TINT_AUTO && night)

    private var node: RenderNode? = null
    private var effect: RenderEffect? = null
    private var effectKey = ""
    private var rimShader: RuntimeShader? = null
    private var rimKey = ""
    private val loc = IntArray(2)
    private val local = Path()
    private val tint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        xfermode = PorterDuffXfermode(PorterDuff.Mode.ADD)           // BlendMode.Plus
    }

    /** The glass's tint: colour from the style and level, opacity from the surface opacity setting. */
    private fun tintColor(): Int {
        tintOverride?.let { return it }
        val dark = darkGlass()
        val base = when {
            Look.tint == Look.TINT_TINTED -> if (Look.accent != 0) Look.accent else 0xFF303E90.toInt()
            level == Level.SHEET -> if (dark) 0xFF1D1F28.toInt() else 0xFFF2F2F7.toInt()
            dark -> 0xFF282A33.toInt()
            else -> 0xFFFAFAFA.toInt()
        }
        val s = (Look.surfaceOpacity / 100f).coerceIn(0.05f, 0.75f)
        val a = tintAlphaOverride ?: when (level) {
            Level.CARD -> s
            Level.CHROME -> min(s + 0.04f, 0.78f)
            Level.ACCENT -> min(s + 0.12f, 0.80f)
            Level.SHEET -> min(s + 0.08f, 0.80f)
        }
        return (base and 0x00FFFFFF) or ((255 * a).toInt() shl 24)
    }

    /**
     * Paints the glass for [view] over [rect] (view coordinates), cut to [outline] (also view coordinates; [radius] is its
     * corner radius, for the lens and the rim). [backdrop] draws what the glass looks through, in WINDOW coordinates
     * (for the launcher: the sharp wallpaper, e.g. `{ c -> wallpaper.drawSnapshot(c) }`). [originX]/[originY] say where the
     * canvas's origin sits inside the view when the caller has already translated it (a folder icon's container). Returns false when this device or
     * canvas can't, so the caller can paint its old look instead.
     */
    fun draw(canvas: Canvas, view: View, rect: RectF, outline: Path, radius: Float, backdrop: (Canvas) -> Unit,
             originX: Float = 0f, originY: Float = 0f): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || !canvas.isHardwareAccelerated) return false
        val w = rect.width(); val h = rect.height()
        if (w <= 0f || h <= 0f) return false

        // the numbers for this level
        val b = Look.blurDp; val rh = Look.refractionHeightDp; val ra = Look.refractionAmountDp
        val blurDp = when (level) {
            Level.CARD -> b
            Level.CHROME, Level.ACCENT -> if (b <= 0.1f) 0f else min(b + 2f, 36f)
            Level.SHEET -> if (b <= 0.1f) 0f else min(b + 4f, 38f)
        }
        val lensHeightDp = if (level == Level.CARD) rh else if (rh <= 0.1f) 0f else min(rh * 1.15f, 44f)
        val lensAmountDp = when (level) {
            Level.CARD, Level.SHEET -> ra
            Level.CHROME, Level.ACCENT -> if (ra <= 0.1f) 0f else min(ra * 1.2f, 84f)
        }
        val useLens = lens && lensHeightDp > 0.1f && lensAmountDp > 0.1f && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU
        val saturation = if (Look.vibrancy && blurDp > 0f) 1.5f else 1f
        val s = if (useLens) resolution else frostResolution
        val blurPx = blurDp * d * s
        val wS = w * s; val hS = h * s
        val nw = ceil(wS).toInt().coerceAtLeast(1)
        val nh = ceil(hS).toInt().coerceAtLeast(1)

        // 1. record what is behind the glass, small
        val n = node ?: RenderNode("liquidGlass").also { node = it }
        n.setPosition(0, 0, nw, nh)
        view.getLocationInWindow(loc)
        val rc = n.beginRecording(nw, nh)
        try {
            rc.scale(s, s)
            rc.translate(-(loc[0] + originX + rect.left), -(loc[1] + originY + rect.top))
            backdrop(rc)
        } finally {
            n.endRecording()
        }

        // 2. saturation -> blur -> lens, as one effect on that recording
        val key = "$nw,$nh,$radius,$useLens,$blurPx,$saturation,$lensHeightDp,$lensAmountDp,${Look.chromatic},${Look.depth}"
        if (key != effectKey || effect == null) {
            effect = buildEffect(useLens, blurPx, saturation, wS, hS, radius * s, lensHeightDp * d * s, lensAmountDp * d * s)
            effectKey = key
        }
        n.setRenderEffect(effect)

        outline.offset(-rect.left, -rect.top, local)
        canvas.save()
        canvas.translate(rect.left, rect.top)

        // 5. shadow, outside the glass only
        if (shadowAlpha > 0f) {
            canvas.save()
            canvas.clipOutPath(local)
            shadow.color = Color.argb((255 * shadowAlpha).toInt(), 0, 0, 0)
            shadow.maskFilter = BlurMaskFilter(shadowRadiusDp * d, BlurMaskFilter.Blur.NORMAL)
            canvas.translate(0f, shadowRadiusDp / 6f * d)
            canvas.drawPath(local, shadow)
            canvas.restore()
        }

        canvas.save()
        canvas.clipPath(local)
        canvas.save()
        canvas.scale(1f / s, 1f / s)
        canvas.drawRenderNode(n)
        canvas.restore()
        // 3. the tint: this is the glass's transparency
        tint.color = tintColor()
        canvas.drawPath(local, tint)
        canvas.restore()

        // 4. the rim, lit at 45 degrees
        val hl = Look.highlight / 100f
        if (hl > 0.01f) {
            val hw = ceil(highlightWidthDp * d).coerceAtMost(min(w, h) / 2f)
            rim.strokeWidth = hw * 2f                                // half of it is clipped away, inside stays
            rim.maskFilter = BlurMaskFilter(highlightWidthDp * d / 2f, BlurMaskFilter.Blur.NORMAL)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                rim.shader = rimShader(w, h, radius)
                rim.alpha = (255 * hl).toInt()
            } else {
                val k = (w + h) / 4f
                fun white(x: Float) = Color.argb((255 * x * hl).toInt().coerceIn(0, 255), 255, 255, 255)
                rim.shader = LinearGradient(w / 2f - k, h / 2f - k, w / 2f + k, h / 2f + k,
                    intArrayOf(white(1f), white(0.14f), white(0.14f), white(1f)), floatArrayOf(0f, 0.35f, 0.65f, 1f), Shader.TileMode.CLAMP)
                rim.alpha = 255
            }
            canvas.save()
            canvas.clipPath(local)
            canvas.drawPath(local, rim)
            canvas.restore()
        }

        canvas.restore()
        return true
    }

    @RequiresApi(Build.VERSION_CODES.S)
    private fun buildEffect(useLens: Boolean, blurPx: Float, saturation: Float, wS: Float, hS: Float, rS: Float, lensH: Float, lensA: Float): RenderEffect {
        val sat = ColorMatrix().apply { setSaturation(saturation) }
        var e = RenderEffect.createColorFilterEffect(ColorMatrixColorFilter(sat))
        if (blurPx > 0f) e = RenderEffect.createBlurEffect(blurPx, blurPx, e, Shader.TileMode.CLAMP)
        if (useLens && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            e = RenderEffect.createChainEffect(lensEffect(wS, hS, rS, lensH, lensA), e)
        }
        return e
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun lensEffect(wS: Float, hS: Float, rS: Float, lensH: Float, lensA: Float): RenderEffect {
        val sh = RuntimeShader(REFRACTION_AGSL)
        val r = min(rS, min(wS, hS) / 2f)
        sh.setFloatUniform("size", wS, hS)
        sh.setFloatUniform("offset", 0f, 0f)
        sh.setFloatUniform("cornerRadii", r, r, r, r)
        sh.setFloatUniform("refractionHeight", lensH)
        sh.setFloatUniform("refractionAmount", -lensA)               // negative: the picture is pulled in along the rim
        sh.setFloatUniform("depthEffect", if (Look.depth) 1f else 0f)
        sh.setFloatUniform("chromaticAberration", if (Look.chromatic) 1f else 0f)
        return RenderEffect.createRuntimeShaderEffect(sh, "content")
    }

    @RequiresApi(Build.VERSION_CODES.TIRAMISU)
    private fun rimShader(w: Float, h: Float, radius: Float): RuntimeShader {
        val key = "$w,$h,$radius"
        val cached = rimShader
        if (cached != null && key == rimKey) return cached
        val sh = RuntimeShader(RIM_AGSL)
        val r = min(radius, min(w, h) / 2f)
        sh.setFloatUniform("size", w, h)
        sh.setFloatUniform("cornerRadii", r, r, r, r)
        sh.setColorUniform("color", Color.WHITE)
        sh.setFloatUniform("angle", Math.toRadians(45.0).toFloat())
        sh.setFloatUniform("falloff", 1f)
        rimShader = sh; rimKey = key
        return sh
    }

    private companion object {
        const val SDF = """
float radiusAt(float2 coord, float4 radii) {
    if (coord.x >= 0.0) {
        if (coord.y <= 0.0) return radii.y;
        else return radii.z;
    } else {
        if (coord.y <= 0.0) return radii.x;
        else return radii.w;
    }
}

float sdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    float outside = length(max(cornerCoord, 0.0)) - radius;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}

float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
        return sign(coord) * normalize(max(cornerCoord, 0.0));
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}"""

        /** The lens: refraction along the rim with chromatic dispersion (Kyant0/backdrop, RefractionWithDispersion). */
        const val REFRACTION_AGSL = """
uniform shader content;

uniform float2 size;
uniform float2 offset;
uniform float4 cornerRadii;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float depthEffect;
uniform float chromaticAberration;

$SDF

float circleMap(float x) {
    return 1.0 - sqrt(1.0 - x * x);
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = (coord + offset) - halfSize;
    float radius = radiusAt(coord, cornerRadii);

    float sd = sdRoundedRect(centeredCoord, halfSize, radius);
    if (-sd >= refractionHeight) {
        return content.eval(coord);
    }
    sd = min(sd, 0.0);

    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = normalize(gradSdRoundedRect(centeredCoord, halfSize, gradRadius) + depthEffect * normalize(centeredCoord));

    float2 refractedCoord = coord + d * grad;
    float dispersionIntensity = chromaticAberration * ((centeredCoord.x * centeredCoord.y) / (halfSize.x * halfSize.y));
    float2 dispersedCoord = d * grad * dispersionIntensity;

    half4 color = half4(0.0);

    half4 red = content.eval(refractedCoord + dispersedCoord);
    color.r += red.r / 3.5;
    color.a += red.a / 7.0;

    half4 orange = content.eval(refractedCoord + dispersedCoord * (2.0 / 3.0));
    color.r += orange.r / 3.5;
    color.g += orange.g / 7.0;
    color.a += orange.a / 7.0;

    half4 yellow = content.eval(refractedCoord + dispersedCoord * (1.0 / 3.0));
    color.r += yellow.r / 3.5;
    color.g += yellow.g / 3.5;
    color.a += yellow.a / 7.0;

    half4 green = content.eval(refractedCoord);
    color.g += green.g / 3.5;
    color.a += green.a / 7.0;

    half4 cyan = content.eval(refractedCoord - dispersedCoord * (1.0 / 3.0));
    color.g += cyan.g / 3.5;
    color.b += cyan.b / 3.0;
    color.a += cyan.a / 7.0;

    half4 blue = content.eval(refractedCoord - dispersedCoord * (2.0 / 3.0));
    color.b += blue.b / 3.0;
    color.a += blue.a / 7.0;

    half4 purple = content.eval(refractedCoord - dispersedCoord);
    color.r += purple.r / 7.0;
    color.b += purple.b / 3.0;
    color.a += purple.a / 7.0;

    return color;
}"""

        /** The rim's light: strongest where the edge faces 45 degrees (top-left, bottom-right), nothing at the other two corners. */
        const val RIM_AGSL = """
uniform float2 size;
uniform float4 cornerRadii;
layout(color) uniform half4 color;
uniform float angle;
uniform float falloff;

$SDF

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = coord - halfSize;
    float radius = radiusAt(coord, cornerRadii);

    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = gradSdRoundedRect(centeredCoord, halfSize, gradRadius);
    float2 normal = float2(cos(angle), sin(angle));
    float d = dot(grad, normal);
    float intensity = pow(abs(d), falloff);
    return color * intensity;
}"""
    }
}
