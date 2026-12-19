package com.oneuiclone.home.ui

import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.RuntimeShader
import android.graphics.Shader

/**
 * Liquid glass for the pills and the dock plate: the blurred wallpaper bent at the edges (refraction, with a little
 * colour dispersion), a lit rim, a top reflection and an inner shadow. The shader is ported from the GlassLayer
 * project (LiquidGlassShader, GPL-3.0): [paintBase] draws the refracted wallpaper, [paintOverlay] the rim,
 * reflection and shadow, so a tint can sit between the two.
 *
 * The strengths come from Settings › Customization › Glass ([configure]); blur is the blurred wallpaper's own
 * ([WidgetGlass]), set per surface by the blur sliders.
 */
class LiquidGlass(private val kind: GlassKind) {

    /** This surface's own refraction (0..1); null follows Customization › Glass. */
    var lens: Float? = null
    /** This surface's own reflection and inner shadow (0..1); null follows Customization › Glass. */
    var reflect: Float? = null
    var inner: Float? = null

    private val base = RuntimeShader(SOURCE)
    private val overlay = RuntimeShader(SOURCE)
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clear = android.graphics.BitmapShader(
        android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)

    /** Sets the shader's geometry for a [w]×[h] surface at ([x], [y]) in the canvas; [radius] in px. */
    private fun geometry(s: RuntimeShader, x: Float, y: Float, w: Float, h: Float, radius: Float, rim: Float, isOverlay: Boolean) {
        val edge = (minOf(w, h) * EDGE_RATIO).coerceAtMost(MAX_EDGE_DP * density).coerceAtLeast(1f)
        val r = radius.coerceIn(0f, minOf(w, h) / 2f)
        s.setFloatUniform("origin", x, y)
        s.setFloatUniform("size", w, h)
        s.setFloatUniform("radii", r, r, r, r)
        s.setFloatUniform("edge", edge)
        s.setFloatUniform("lens", lens ?: refraction)
        s.setFloatUniform("dispersion", DISPERSION)
        s.setFloatUniform("rim", rim)
        s.setFloatUniform("rimWidth", (RIM_WIDTH_DP * density).coerceAtLeast(1f))
        s.setFloatUniform("overlay", if (isOverlay) 1f else 0f)
        s.setFloatUniform("reflection", reflect ?: reflection)
        s.setFloatUniform("shadow", inner ?: shadow)
        s.setFloatUniform("saturation", SATURATION)
        s.setFloatUniform("lightDir", LIGHT_X, LIGHT_Y)
    }

    /**
     * The refracted wallpaper: [soft] is the blurred wallpaper and [crisp] its lightly blurred copy, both already placed
     * in the canvas (see [GlassPaint.paint]). The middle shows [soft]; towards the edge the glass bends [crisp]
     * (refraction), so the strength slider is the difference you see. [alpha] 0..1; [path] is the shape (null for a
     * rounded rectangle), [rect] its box and [radius] its corner.
     */
    fun paintBase(canvas: Canvas, soft: Shader, crisp: Shader, path: Path?, rect: RectF, radius: Float, alpha: Float) {
        geometry(base, rect.left, rect.top, rect.width(), rect.height(), radius, 0f, false)
        base.setInputShader("image", soft)
        base.setInputShader("crisp", crisp)
        basePaint.shader = base
        basePaint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
        if (path != null) canvas.drawPath(path, basePaint) else canvas.drawRoundRect(rect, radius, radius, basePaint)
    }

    /** The rim, reflection and shadow over everything else, [alpha] 0..1; [rim] is this surface's strength (0..1). */
    fun paintOverlay(canvas: Canvas, path: Path?, rect: RectF, radius: Float, alpha: Float, rim: Float = rimOf(kind)) {
        if (alpha <= 0f || (rim <= 0f && (reflect ?: reflection) <= 0f && (inner ?: shadow) <= 0f)) return
        geometry(overlay, rect.left, rect.top, rect.width(), rect.height(), radius, rim, true)
        overlay.setInputShader("image", clear)
        overlay.setInputShader("crisp", clear)
        overlayPaint.shader = overlay
        overlayPaint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
        if (path != null) canvas.drawPath(path, overlayPaint) else canvas.drawRoundRect(rect, radius, radius, overlayPaint)
    }

    companion object {
        private const val EDGE_RATIO = 0.30f
        private const val MAX_EDGE_DP = 22f
        private const val DISPERSION = 0.08f
        private const val SATURATION = 1.15f
        private const val RIM_WIDTH_DP = 1.5f
        private const val LIGHT_X = -0.5f
        private const val LIGHT_Y = -0.85f

        @Volatile private var density = 1f
        /** Strengths, 0..1 (Customization › Glass). */
        @Volatile private var refraction = 0.5f
        @Volatile private var reflection = 0.5f
        @Volatile private var shadow = 0.4f
        private val rims = FloatArray(GlassKind.entries.size) { 0.6f }

        /** [rims] are in [GlassKind] order. */
        fun configure(density: Float, refraction: Float, reflection: Float, shadow: Float, vararg rims: Float) {
            this.density = density
            this.refraction = refraction.coerceIn(0f, 1f)
            this.reflection = reflection.coerceIn(0f, 1f)
            this.shadow = shadow.coerceIn(0f, 1f)
            rims.forEachIndexed { i, v -> if (i < this.rims.size) this.rims[i] = v.coerceIn(0f, 1f) }
        }

        /** The rim strength (0..1) set for [kind] in Customization › Glass. */
        fun rimOf(kind: GlassKind): Float = rims[kind.ordinal]

        const val SOURCE = """
        uniform shader image;
        uniform shader crisp;
        uniform float2 origin;
        uniform float2 size;
        uniform float4 radii;
        uniform float edge;
        uniform float lens;
        uniform float dispersion;
        uniform float rim;
        uniform float rimWidth;
        uniform float overlay;
        uniform float reflection;
        uniform float shadow;
        uniform float saturation;
        uniform float2 lightDir;

        float corner(float2 a, float r) {
            float2 q = r - a;
            float k = max(min(edge * 0.5, r), 1.0);
            float h = clamp(0.5 + 0.5 * (q.y - q.x) / k, 0.0, 1.0);
            float inside = mix(q.x, q.y, h) + k * h * (1.0 - h);
            return length(max(q, 0.0)) + min(inside, 0.0) - r;
        }

        float roundedBox(float2 p, float2 boxSize, float4 corners) {
            float2 far = boxSize - p;
            float d = corner(p, corners.x);
            d = max(d, corner(float2(far.x, p.y), corners.y));
            d = max(d, corner(far, corners.z));
            return max(d, corner(float2(p.x, far.y), corners.w));
        }

        float shape(float2 coord) {
            return roundedBox(coord - origin, size, radii);
        }

        half4 main(float2 coord) {
            float2 e = float2(1.0, 0.0);
            float d = shape(coord);
            float2 normal = float2(
                shape(coord + e.xy) - shape(coord - e.xy),
                shape(coord + e.yx) - shape(coord - e.yx)
            );
            normal = normal / max(length(normal), 0.0001);

            float band = clamp(1.0 + d / max(edge, 1.0), 0.0, 1.0);
            float bend = band * band;
            float light = clamp(dot(normal, lightDir), 0.0, 1.0);
            float shade = clamp(dot(normal, -lightDir), 0.0, 1.0);

            if (overlay > 0.5) {
                float rimBand = smoothstep(-rimWidth, 0.0, d);
                float top = 1.0 - clamp((coord.y - origin.y) / max(size.y, 1.0), 0.0, 1.0);
                float lit = rim * rimBand * (0.30 + 0.70 * light)
                    + reflection * (0.55 * light * light * bend + 0.16 * top * top);
                float dark = shadow * (0.55 * shade * bend + 0.12 * (1.0 - top));
                lit = clamp(lit, 0.0, 1.0);
                dark = clamp(dark, 0.0, 0.85);
                return half4(half3(lit), half(clamp(lit + dark * (1.0 - lit), 0.0, 1.0)));
            }

            // refraction: towards the edge the glass bends the lightly blurred wallpaper (pulled in from further
            // inside, a little differently per colour) over the soft one
            float2 offset = -normal * edge * (0.25 + 1.35 * lens) * bend;
            float amount = clamp(lens * 1.6, 0.0, 1.0) * clamp(bend * 1.5, 0.0, 1.0);
            half4 soft = image.eval(coord);
            half4 bent;
            bent.r = crisp.eval(coord + offset * (1.0 + dispersion)).r;
            bent.g = crisp.eval(coord + offset).g;
            bent.b = crisp.eval(coord + offset * (1.0 - dispersion)).b;
            bent.a = crisp.eval(coord + offset).a;
            half4 color = mix(soft, bent, half(amount));
            half luma = dot(color.rgb, half3(0.2126, 0.7152, 0.0722));
            color.rgb = clamp(mix(half3(luma), color.rgb, half(saturation)), 0.0, 1.0);
            return color;
        }
    """
    }
}

/** The glass surfaces with their own rim strength (Customization › Glass). */
enum class GlassKind { DRAWER_BAR, SEARCH_BAR, HOME_BUTTON, DOCK }

/**
 * A pill's or plate's glass: [GlassPaint]'s wallpapers aimed at the view, drawn through [LiquidGlass]. Software
 * canvases (a capture) fall back to the plain blurred wallpaper.
 */
class GlassSurface(val kind: GlassKind) {
    private val soft = GlassPaint()
    private val crisp = GlassPaint()
    private val liquid = LiquidGlass(kind)
    private val toWindow = android.graphics.Matrix()

    /** Refraction for this surface only (0..1). */
    var lens: Float?
        get() = liquid.lens
        set(v) { liquid.lens = v }

    /** Reflection for this surface only (0..1). */
    var reflect: Float?
        get() = liquid.reflect
        set(v) { liquid.reflect = v }

    /** Inner shadow for this surface only (0..1). */
    var inner: Float?
        get() = liquid.inner
        set(v) { liquid.inner = v }

    /** The refracted wallpaper at [alpha] (0..1); false when there is no glass to draw. [view] gives the window mapping. */
    fun paintBase(canvas: Canvas, view: android.view.View, glass: WidgetGlass?, path: Path?, rect: RectF, radius: Float, alpha: Float): Boolean {
        toWindow.reset(); view.transformMatrixToGlobal(toWindow)
        if (!soft.aim(glass, toWindow)) return false
        val blurred = soft.paint.shader ?: return false
        if (canvas.isHardwareAccelerated) {
            val sharp = if (crisp.aimCrystal(glass, toWindow)) crisp.paint.shader ?: blurred else blurred
            liquid.paintBase(canvas, blurred, sharp, path, rect, radius, alpha)
        } else {
            soft.paint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
            if (path != null) canvas.drawPath(path, soft.paint) else canvas.drawRoundRect(rect, radius, radius, soft.paint)
        }
        return true
    }

    /** The rim, reflection and shadow, to go over the tint; [rim] 0..1 overrides this surface's own strength. */
    fun paintOverlay(canvas: Canvas, path: Path?, rect: RectF, radius: Float, alpha: Float, rim: Float = LiquidGlass.rimOf(kind)) {
        if (canvas.isHardwareAccelerated) liquid.paintOverlay(canvas, path, rect, radius, alpha, rim)
    }
}
