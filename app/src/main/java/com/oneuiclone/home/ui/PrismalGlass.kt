package com.oneuiclone.home.ui

import android.content.Context
import android.graphics.BlendMode
import android.graphics.Bitmap
import android.graphics.BlurMaskFilter
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.view.View
import android.view.ViewOutlineProvider
import com.oneuiclone.home.settings.Prefs
import kotlin.math.abs
import kotlin.math.min

/*
 * Liquid glass, ported to Views from Prismal AGSL (https://github.com/styropyr0/PrismalAGSL, MIT, © 2026 Saurav Sajeev):
 * the rounded-rectangle refraction with chromatic aberration (rect_refraction_dispersion.agsl), the gradient glass
 * profile (gradient_glass.agsl), the directional / ambient specular edge (default_specular.agsl,
 * ambient_specular.agsl), the depth shadow and depth inset, colour controls and adaptive luminance. Prismal samples a
 * Compose backdrop layer; here the backdrop is the launcher's blurred wallpaper ([WidgetGlass]).
 */

/** The five glass surfaces of the launcher, each with its own [PrismalSpec]. */
enum class PrismalSurface(val key: String, val title: String, val summary: String) {
    APPS("apps", "Apps screen", "The sheet the Apps screen slides up in"),
    SEARCH("search", "App search", "The full-screen backdrop behind search results"),
    BAR("bar", "Search bar", "The bar in the Apps screen and in App search"),
    PILL("pill", "Search pill", "The Search button on the Home screen"),
    DOCK("dock", "Dock plate", "The plate behind the dock icons");
}

/** Every adjustable value of a glass surface, in the order of the settings page. */
enum class PrismalParam(
    val key: String, val title: String, val group: String, val min: Int, val max: Int, val unit: String,
    val toggle: Boolean = false,
) {
    BLUR("blur", "Blur", "Refraction and blur", 0, 100, " %"),
    HOME_BEHIND("homeA", "Home screen showing through", "Refraction and blur", 0, 100, " %"),
    REF_HEIGHT("refH", "Refraction height", "Refraction and blur", 0, 48, " dp"),
    REF_AMOUNT("refA", "Refraction amount", "Refraction and blur", 0, 80, " dp"),
    CHROMA("chroma", "Chromatic aberration", "Refraction and blur", 0, 100, " %"),

    RADIUS("radius", "Corner radius", "Corner radius", 0, 80, " dp"),

    TINT_OPACITY("tintA", "Tint opacity", "Color and luminance", 0, 100, " %"),
    TINT_HUE("tintHue", "Tint hue (0 follows light / dark)", "Color and luminance", 0, 360, "°"),
    TINT_SAT("tintSat", "Tint saturation", "Color and luminance", 0, 100, " %"),
    BRIGHTNESS("bright", "Brightness", "Color and luminance", -50, 50, " %"),
    SATURATION("sat", "Saturation", "Color and luminance", 0, 200, " %"),
    CONTRAST("contrast", "Contrast", "Color and luminance", 50, 150, " %"),
    ADAPTIVE("adaptive", "Adaptive luminance", "Color and luminance", 0, 1, "", toggle = true),

    SPEC_OPACITY("specA", "Specular opacity", "Specular highlight", 0, 100, " %"),
    SPEC_WIDTH("specW", "Specular width (tenths of a dp)", "Specular highlight", 0, 80, ""),
    SPEC_ANGLE("specAngle", "Specular light angle", "Specular highlight", 0, 360, "°"),
    SPEC_FALLOFF("specFall", "Specular falloff (hundredths)", "Specular highlight", 10, 500, ""),
    SPEC_STYLE("specStyle", "Specular style (0 plain, 1 directional, 2 ambient)", "Specular highlight", 0, 2, ""),

    SHADOW_OPACITY("shA", "Depth shadow opacity", "Depth (shadow)", 0, 100, " %"),
    SHADOW_RADIUS("shR", "Depth shadow radius", "Depth (shadow)", 0, 48, " dp"),
    INSET_OPACITY("inA", "Depth inset opacity", "Depth (shadow)", 0, 100, " %"),
    INSET_RADIUS("inR", "Depth inset radius", "Depth (shadow)", 0, 48, " dp"),
    INSET_OFFSET("inO", "Depth inset offset", "Depth (shadow)", -24, 24, " dp"),

    GRADIENT("gOn", "Gradient glass", "Gradient glass", 0, 1, "", toggle = true),
    GRAD_TOP("gTop", "Refraction weight, top", "Gradient glass", 0, 100, " %"),
    GRAD_MIDDLE("gMid", "Refraction weight, middle", "Gradient glass", 0, 100, " %"),
    GRAD_BOTTOM("gBot", "Refraction weight, bottom", "Gradient glass", 0, 100, " %"),
    GRAD_FADE_START("gFrom", "Blur fade start (from the top)", "Gradient glass", 0, 100, " %"),
    GRAD_FADE_END("gTo", "Blur fade end (from the top)", "Gradient glass", 0, 100, " %"),
    GRAD_TINT("gTint", "Gradient tint intensity", "Gradient glass", 0, 100, " %");

    /** Whether this setting means anything for [s] (the Home screen shows through the Apps screen only). */
    fun appliesTo(s: PrismalSurface) = this != HOME_BEHIND || s == PrismalSurface.APPS || s == PrismalSurface.SEARCH

    companion object {
        val groups = values().map { it.group }.distinct()
    }
}

/** The look of one glass surface: a value for every [PrismalParam] (see [load]). */
class PrismalSpec(val surface: PrismalSurface, private val values: IntArray) {

    operator fun get(p: PrismalParam) = values[p.ordinal]
    fun on(p: PrismalParam) = values[p.ordinal] != 0
    private fun f(p: PrismalParam) = values[p.ordinal] / 100f

    /** Blur level for [WidgetGlass] (0..100). */
    val blur get() = this[PrismalParam.BLUR]
    /** Tint opacity in per cent, for the text-colour rule. */
    val tintOpacity get() = this[PrismalParam.TINT_OPACITY]
    fun radiusPx(density: Float) = this[PrismalParam.RADIUS] * density

    /** The tint as ARGB: the light / dark colour of [SheetStyle], or the picked hue, at the tint opacity. */
    fun tint(context: Context): Int {
        val hue = this[PrismalParam.TINT_HUE]
        val rgb = if (hue == 0) SheetStyle.of(context).tint
        else Color.HSVToColor(floatArrayOf(hue.toFloat() % 360f, f(PrismalParam.TINT_SAT), if (SheetStyle.night(context)) 0.55f else 1f))
        return (rgb and 0x00FFFFFF) or ((f(PrismalParam.TINT_OPACITY) * 255).toInt().coerceIn(0, 255) shl 24)
    }

    /**
     * A soft drop shadow under [view] (Prismal's depth shadow): the radius lifts it, the opacity fades it. [shape]
     * writes the view's outline.
     */
    fun lift(view: View, shape: (Outline, View) -> Unit) {
        val opacity = f(PrismalParam.SHADOW_OPACITY)
        view.outlineProvider = object : ViewOutlineProvider() {
            override fun getOutline(v: View, outline: Outline) {
                shape(outline, v)
                outline.alpha = opacity
            }
        }
        view.elevation = if (opacity <= 0f) 0f else this[PrismalParam.SHADOW_RADIUS] * 0.5f * view.resources.displayMetrics.density
        view.outlineSpotShadowColor = 0xCC000000.toInt()
        view.outlineAmbientShadowColor = 0x99000000.toInt()
        view.invalidateOutline()
    }

    companion object {
        private fun base(p: PrismalParam) = when (p) {
            PrismalParam.BLUR -> 60
            PrismalParam.HOME_BEHIND -> 0
            PrismalParam.REF_HEIGHT -> 12
            PrismalParam.REF_AMOUNT -> 24
            PrismalParam.CHROMA -> 0
            PrismalParam.RADIUS -> 38
            PrismalParam.TINT_OPACITY -> 60
            PrismalParam.TINT_HUE -> 0
            PrismalParam.TINT_SAT -> 60
            PrismalParam.BRIGHTNESS -> 0
            PrismalParam.SATURATION -> 130
            PrismalParam.CONTRAST -> 100
            PrismalParam.ADAPTIVE -> 0
            PrismalParam.SPEC_OPACITY -> 70
            PrismalParam.SPEC_WIDTH -> 10
            PrismalParam.SPEC_ANGLE -> 45
            PrismalParam.SPEC_FALLOFF -> 100
            PrismalParam.SPEC_STYLE -> 1
            PrismalParam.SHADOW_OPACITY -> 30
            PrismalParam.SHADOW_RADIUS -> 20
            PrismalParam.INSET_OPACITY -> 0
            PrismalParam.INSET_RADIUS -> 8
            PrismalParam.INSET_OFFSET -> 8
            PrismalParam.GRADIENT -> 0
            PrismalParam.GRAD_TOP -> 100
            PrismalParam.GRAD_MIDDLE -> 100
            PrismalParam.GRAD_BOTTOM -> 100
            PrismalParam.GRAD_FADE_START -> 0
            PrismalParam.GRAD_FADE_END -> 75
            PrismalParam.GRAD_TINT -> 50
        }

        /** The factory look of [s]. */
        fun default(s: PrismalSurface, p: PrismalParam): Int = when (s) {
            PrismalSurface.APPS -> when (p) {
                PrismalParam.HOME_BEHIND -> 70
                PrismalParam.TINT_OPACITY -> 65
                PrismalParam.SHADOW_OPACITY -> 35
                PrismalParam.SHADOW_RADIUS -> 24
                else -> base(p)
            }
            PrismalSurface.SEARCH -> when (p) {
                PrismalParam.HOME_BEHIND -> 100
                PrismalParam.BLUR -> 80
                PrismalParam.RADIUS -> 0
                PrismalParam.TINT_OPACITY -> 55
                PrismalParam.SPEC_OPACITY -> 0
                PrismalParam.SHADOW_OPACITY -> 0
                else -> base(p)
            }
            PrismalSurface.BAR -> when (p) {
                PrismalParam.REF_HEIGHT -> 8
                PrismalParam.REF_AMOUNT -> 16
                PrismalParam.RADIUS -> 80
                PrismalParam.TINT_OPACITY -> 75
                PrismalParam.SPEC_OPACITY -> 80
                PrismalParam.SHADOW_RADIUS -> 16
                PrismalParam.INSET_OPACITY -> 8
                else -> base(p)
            }
            PrismalSurface.PILL -> when (p) {
                PrismalParam.BLUR -> 100
                PrismalParam.REF_HEIGHT -> 8
                PrismalParam.REF_AMOUNT -> 16
                PrismalParam.RADIUS -> 80
                PrismalParam.TINT_OPACITY -> 30
                PrismalParam.SPEC_OPACITY -> 80
                PrismalParam.SHADOW_OPACITY -> 25
                PrismalParam.INSET_OPACITY -> 8
                else -> base(p)
            }
            PrismalSurface.DOCK -> when (p) {
                PrismalParam.RADIUS -> 30
                PrismalParam.TINT_OPACITY -> 25
                PrismalParam.SPEC_OPACITY -> 60
                PrismalParam.SHADOW_OPACITY -> 20
                PrismalParam.INSET_OPACITY -> 8
                else -> base(p)
            }
        }

        fun key(s: PrismalSurface, p: PrismalParam) = "g_${s.key}_${p.key}"

        fun load(prefs: Prefs, s: PrismalSurface) =
            PrismalSpec(s, IntArray(PrismalParam.values().size) { prefs.glassValue(key(s, PrismalParam.values()[it]), default(s, PrismalParam.values()[it])) })
    }
}

/** Where the glass settings live: one [PrismalSpec] per surface. */
class PrismalSpecs(prefs: Prefs) {
    val apps = PrismalSpec.load(prefs, PrismalSurface.APPS)
    val search = PrismalSpec.load(prefs, PrismalSurface.SEARCH)
    val bar = PrismalSpec.load(prefs, PrismalSurface.BAR)
    val pill = PrismalSpec.load(prefs, PrismalSurface.PILL)
    val dock = PrismalSpec.load(prefs, PrismalSurface.DOCK)
    val blurLevels get() = setOf(apps.blur, search.blur, bar.blur, pill.blur, dock.blur)
}

/**
 * Draws a [PrismalSpec] onto a view: the refracted wallpaper (blur, edge lens, optional chromatic aberration and
 * gradient glass, colour controls, tint, depth inset), then the specular edge. The wallpaper is fixed to the window,
 * so the owner redraws when its view moves. Hardware canvases only get the shaders; a software canvas (a capture)
 * gets the plain blurred wallpaper under the tint.
 */
class PrismalPainter {
    private val soft = GlassPaint()
    private val glassPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val specPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
    private val refract by lazy { RuntimeShader(REFRACT) }
    private val specShader by lazy { RuntimeShader(SPECULAR) }
    private val toWindow = Matrix()
    private val pts = FloatArray(2)

    /**
     * Paints [spec] into [path] ([rect] is its box, [radiusPx] its corner). [tint] is the tint colour with its
     * opacity (a morphing bar passes its own); [fallback] fills when there is no wallpaper copy. [alpha] 0..1.
     */
    fun paint(
        canvas: Canvas, view: View, glass: WidgetGlass?, path: Path, rect: RectF, radiusPx: Float, spec: PrismalSpec,
        tint: Int, fallback: Int = tint, alpha: Float = 1f, overlay: ((Canvas) -> Unit)? = null,
    ) {
        val d = view.resources.displayMetrics.density
        toWindow.reset(); view.transformMatrixToGlobal(toWindow)
        val a = (alpha.coerceIn(0f, 1f) * 255).toInt()
        if (!soft.aim(glass, toWindow)) {
            fillPaint.color = fallback; fillPaint.alpha = fillPaint.alpha * a / 255
            canvas.drawPath(path, fillPaint)
            return
        }
        if (!canvas.isHardwareAccelerated) {
            soft.paint.alpha = a
            canvas.drawPath(path, soft.paint)
            fillPaint.color = tint; fillPaint.alpha = fillPaint.alpha * a / 255
            canvas.drawPath(path, fillPaint)
            return
        }
        val content = soft.paint.shader ?: return
        val s = refract
        s.setInputShader("content", content)
        s.setFloatUniform("origin", rect.left, rect.top)
        s.setFloatUniform("size", rect.width(), rect.height())
        s.setFloatUniform("radius", radiusPx)
        s.setFloatUniform("refH", spec[PrismalParam.REF_HEIGHT] * d)
        s.setFloatUniform("refA", spec[PrismalParam.REF_AMOUNT] * d)
        s.setFloatUniform("chroma", spec[PrismalParam.CHROMA] / 100f)
        var bright = spec[PrismalParam.BRIGHTNESS] / 100f
        var contrast = spec[PrismalParam.CONTRAST] / 100f
        if (spec.on(PrismalParam.ADAPTIVE)) {
            // Prismal's adaptive luminance: bright scenes are toned down, dark ones lifted
            val l = luminance(glass, rect).let { (it * 2f - 1f) * abs(it * 2f - 1f) }
            bright += (if (l > 0f) lerp(0.08f, 0.22f, l) else lerp(0.08f, -0.12f, -l)) - 0.08f
            if (l > 0f) contrast *= lerp(1f, 0.75f, l)
        }
        s.setFloatUniform("bright", bright)
        s.setFloatUniform("contrast", contrast)
        s.setFloatUniform("sat", spec[PrismalParam.SATURATION] / 100f)
        s.setFloatUniform("tintRgb", Color.red(tint) / 255f, Color.green(tint) / 255f, Color.blue(tint) / 255f)
        s.setFloatUniform("tintA", Color.alpha(tint) / 255f)
        val grad = spec.on(PrismalParam.GRADIENT)
        s.setFloatUniform("grad", if (grad) 1f else 0f)
        s.setFloatUniform("gWeights", spec[PrismalParam.GRAD_TOP] / 100f, spec[PrismalParam.GRAD_MIDDLE] / 100f, spec[PrismalParam.GRAD_BOTTOM] / 100f)
        s.setFloatUniform("gFade", spec[PrismalParam.GRAD_FADE_START] / 100f, maxOf(spec[PrismalParam.GRAD_FADE_END], spec[PrismalParam.GRAD_FADE_START] + 1) / 100f)
        s.setFloatUniform("gTint", spec[PrismalParam.GRAD_TINT] / 100f)
        s.setFloatUniform("insetR", spec[PrismalParam.INSET_RADIUS] * d)
        s.setFloatUniform("insetA", spec[PrismalParam.INSET_OPACITY] / 100f)
        s.setFloatUniform("insetOff", 0f, spec[PrismalParam.INSET_OFFSET] * d)
        glassPaint.shader = s
        glassPaint.alpha = a
        canvas.drawPath(path, glassPaint)
        overlay?.invoke(canvas)

        specular(canvas, path, rect, radiusPx, spec, d)
    }

    /** Prismal's specular: a blurred stroke along the edge, shaded by the light angle, clipped to the shape. */
    private fun specular(canvas: Canvas, path: Path, rect: RectF, radiusPx: Float, spec: PrismalSpec, d: Float) {
        val opacity = spec[PrismalParam.SPEC_OPACITY]
        val width = spec[PrismalParam.SPEC_WIDTH] / 10f * d
        if (opacity <= 0 || width <= 0f) return
        val s = specShader
        s.setFloatUniform("origin", rect.left, rect.top)
        s.setFloatUniform("size", rect.width(), rect.height())
        s.setFloatUniform("radius", radiusPx)
        s.setFloatUniform("angle", Math.toRadians(spec[PrismalParam.SPEC_ANGLE].toDouble()).toFloat())
        s.setFloatUniform("falloff", spec[PrismalParam.SPEC_FALLOFF] / 100f)
        val style = spec[PrismalParam.SPEC_STYLE]
        s.setFloatUniform("mode", style.toFloat())
        specPaint.shader = s
        specPaint.strokeWidth = width * 2f
        specPaint.maskFilter = if (width > 0.4f) BlurMaskFilter(width / 2f, BlurMaskFilter.Blur.NORMAL) else null
        specPaint.alpha = (opacity * 255 / 100).coerceIn(0, 255)
        specPaint.blendMode = if (style == 2) BlendMode.SRC_OVER else BlendMode.PLUS
        canvas.save()
        canvas.clipPath(path)
        canvas.drawPath(path, specPaint)
        canvas.restore()
    }

    /** Average brightness (0..1) of the wallpaper behind [rect], from a few samples. */
    private fun luminance(glass: WidgetGlass?, rect: RectF): Float {
        val b: Bitmap = glass?.bitmap ?: return 0.5f
        if (b.isRecycled) return 0.5f
        var sum = 0f; var n = 0
        try {
            for (iy in 0..2) for (ix in 0..2) {
                pts[0] = rect.left + rect.width() * (0.1f + 0.4f * ix)
                pts[1] = rect.top + rect.height() * (0.1f + 0.4f * iy)
                toWindow.mapPoints(pts)
                val x = (pts[0] / glass.scale).toInt().coerceIn(0, b.width - 1)
                val y = (pts[1] / glass.scale).toInt().coerceIn(0, b.height - 1)
                val c = b.getPixel(x, y)
                sum += (0.2126f * Color.red(c) + 0.7152f * Color.green(c) + 0.0722f * Color.blue(c)) / 255f
                n++
            }
        } catch (_: Exception) { return 0.5f }
        return if (n == 0) 0.5f else sum / n
    }

    private fun lerp(a: Float, b: Float, t: Float) = a + (b - a) * t

    private companion object {
        const val SDF = """
            float sdRR(float2 c, float2 hs, float r) {
                float2 q = abs(c) - (hs - float2(r));
                return length(max(q, 0.0)) - r + min(max(q.x, q.y), 0.0);
            }
            float2 gradRR(float2 c, float2 hs, float r) {
                float2 q = abs(c) - (hs - float2(r));
                if (q.x >= 0.0 || q.y >= 0.0) {
                    return sign(c) * normalize(max(q, 0.0) + 0.00001);
                }
                float gx = step(q.y, q.x);
                return sign(c) * float2(gx, 1.0 - gx);
            }
        """

        val REFRACT = """
            uniform shader content;
            uniform float2 origin;
            uniform float2 size;
            uniform float radius;
            uniform float refH;
            uniform float refA;
            uniform float chroma;
            uniform float bright;
            uniform float contrast;
            uniform float sat;
            uniform float3 tintRgb;
            uniform float tintA;
            uniform float grad;
            uniform float3 gWeights;
            uniform float2 gFade;
            uniform float gTint;
            uniform float insetR;
            uniform float insetA;
            uniform float2 insetOff;
        $SDF
            float arcLift(float x) { return 1.0 - sqrt(max(0.0, 1.0 - x * x)); }

            float profile(float y) {
                float yn = clamp(y / max(size.y, 1.0), 0.0, 1.0);
                float top = gWeights.x * (1.0 - smoothstep(0.0, 0.5, yn));
                float bottom = gWeights.z * smoothstep(0.5, 1.0, yn);
                float middle = max(gWeights.y * (1.0 - abs(yn - 0.5) / 0.5), 0.0);
                float sum = gWeights.x + gWeights.y + gWeights.z;
                if (sum <= 0.0001) return 0.0;
                return clamp((top + bottom + middle) / sum, 0.0, 1.0);
            }

            half4 main(float2 coord) {
                float2 local = coord - origin;
                float2 hs = size * 0.5;
                float2 c = local - hs;
                float r = min(radius, min(hs.x, hs.y));
                float sd = sdRR(c, hs, r);
                float h = refH;
                float a = refA;
                float mask = 1.0;
                float shiftY = 0.0;
                if (grad > 0.5) {
                    float prof = profile(local.y);
                    mask = smoothstep(gFade.x * size.y, gFade.y * size.y, local.y);
                    h = refH * prof;
                    a = refA * prof;
                    shiftY = (profile(local.y + 1.0) - profile(local.y - 1.0)) * 0.5 * a * 0.35;
                }
                float2 p = coord + float2(0.0, shiftY);
                half4 col;
                if (h > 0.001 && a > 0.001 && -sd < h) {
                    float s = min(sd, 0.0);
                    float d = arcLift(1.0 - (-s) / h) * a;
                    float gr = min(r * 1.5, min(hs.x, hs.y));
                    float2 g = normalize(gradRR(c, hs, gr));
                    float2 rc = p + d * g;
                    if (chroma > 0.001) {
                        float di = chroma * ((c.x * c.y) / max(hs.x * hs.y, 1.0));
                        float2 ds = d * g * di;
                        half4 red = content.eval(rc + ds);
                        half4 orange = content.eval(rc + ds * (2.0 / 3.0));
                        half4 yellow = content.eval(rc + ds * (1.0 / 3.0));
                        half4 green = content.eval(rc);
                        half4 cyan = content.eval(rc - ds * (1.0 / 3.0));
                        half4 blue = content.eval(rc - ds * (2.0 / 3.0));
                        half4 purple = content.eval(rc - ds);
                        col = half4(0.0);
                        col.r = red.r / 3.5 + orange.r / 3.5 + yellow.r / 3.5 + purple.r / 7.0;
                        col.g = orange.g / 7.0 + yellow.g / 3.5 + green.g / 3.5 + cyan.g / 3.5;
                        col.b = cyan.b / 3.0 + blue.b / 3.0 + purple.b / 3.0;
                        col.a = 1.0;
                    } else {
                        col = content.eval(rc);
                    }
                } else {
                    col = content.eval(p);
                }
                half3 rgb = (col.rgb - 0.5) * half(contrast) + 0.5 + half(bright);
                half luma = dot(rgb, half3(0.213, 0.715, 0.072));
                rgb = clamp(mix(half3(luma), rgb, half(sat)), 0.0, 1.0);
                rgb = mix(rgb, half3(tintRgb), half(tintA));
                if (insetA > 0.001 && insetR > 0.5) {
                    float k = smoothstep(-insetR, 0.0, sdRR(c - insetOff, hs, r)) * insetA;
                    rgb *= half(1.0 - k);
                }
                half4 outColor = half4(rgb * half(mask), half(mask));
                if (grad > 0.5) {
                    outColor = mix(outColor, half4(half3(tintRgb) * half(tintA), half(tintA)), half(gTint * (1.0 - mask) * 0.35));
                }
                return outColor;
            }
        """

        val SPECULAR = """
            uniform float2 origin;
            uniform float2 size;
            uniform float radius;
            uniform float angle;
            uniform float falloff;
            uniform float mode;
        $SDF
            half4 main(float2 coord) {
                float2 hs = size * 0.5;
                float2 c = coord - origin - hs;
                float r = min(radius, min(hs.x, hs.y));
                float gr = min(r * 1.5, min(hs.x, hs.y));
                float2 g = gradRR(c, hs, gr);
                float d = dot(g, float2(cos(angle), sin(angle)));
                float intensity = pow(abs(d), falloff);
                if (mode < 0.5) return half4(1.0);
                if (mode < 1.5) return half4(half(intensity));
                float t = step(0.0, d);
                return half4(half(t), half(t), half(t), 1.0) * half(intensity);
            }
        """
    }
}
