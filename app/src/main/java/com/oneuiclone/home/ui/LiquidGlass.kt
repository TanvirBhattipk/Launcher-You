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
class LiquidGlass {

    private val base = RuntimeShader(SOURCE)
    private val overlay = RuntimeShader(SOURCE)
    private val basePaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val overlayPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val clear = android.graphics.BitmapShader(
        android.graphics.Bitmap.createBitmap(1, 1, android.graphics.Bitmap.Config.ARGB_8888), Shader.TileMode.CLAMP, Shader.TileMode.CLAMP)

    /** Sets the shader's geometry for a [w]×[h] surface at ([x], [y]) in the canvas; [radius] in px. */
    private fun geometry(s: RuntimeShader, x: Float, y: Float, w: Float, h: Float, radius: Float, isOverlay: Boolean) {
        val edge = (minOf(w, h) * REFRACTION_RATIO).coerceAtMost(MAX_EDGE_DP * density).coerceAtLeast(1f)
        val r = radius.coerceIn(0f, minOf(w, h) / 2f)
        s.setFloatUniform("origin", x, y)
        s.setFloatUniform("size", w, h)
        s.setFloatUniform("radii", r, r, r, r)
        s.setFloatUniform("refraction", edge * refraction)
        s.setFloatUniform("edge", edge)
        s.setFloatUniform("dispersion", DISPERSION)
        s.setFloatUniform("rim", rim)
        s.setFloatUniform("rimWidth", (RIM_WIDTH_DP * density).coerceAtLeast(1f))
        s.setFloatUniform("overlay", if (isOverlay) 1f else 0f)
        s.setFloatUniform("reflection", reflection)
        s.setFloatUniform("shadow", shadow)
        s.setFloatUniform("saturation", SATURATION)
        s.setFloatUniform("lightDir", LIGHT_X, LIGHT_Y)
    }

    /**
     * The refracted wallpaper: [wallpaper] is the blurred wallpaper as a shader already placed in the canvas (see
     * [GlassPaint.shader]). [alpha] 0..1; [path] is the shape, [x], [y], [w], [h] its box and [radius] its corner.
     */
    fun paintBase(canvas: Canvas, wallpaper: Shader, path: Path?, rect: RectF, radius: Float, alpha: Float) {
        geometry(base, rect.left, rect.top, rect.width(), rect.height(), radius, false)
        base.setInputShader("image", wallpaper)
        basePaint.shader = base
        basePaint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
        if (path != null) canvas.drawPath(path, basePaint) else canvas.drawRoundRect(rect, radius, radius, basePaint)
    }

    /** The rim, reflection and shadow over everything else, [alpha] 0..1. */
    fun paintOverlay(canvas: Canvas, path: Path?, rect: RectF, radius: Float, alpha: Float) {
        if (alpha <= 0f || (rim <= 0f && reflection <= 0f && shadow <= 0f)) return
        geometry(overlay, rect.left, rect.top, rect.width(), rect.height(), radius, true)
        overlay.setInputShader("image", clear)
        overlayPaint.shader = overlay
        overlayPaint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
        if (path != null) canvas.drawPath(path, overlayPaint) else canvas.drawRoundRect(rect, radius, radius, overlayPaint)
    }

    companion object {
        private const val REFRACTION_RATIO = 0.18f
        private const val MAX_EDGE_DP = 20f
        private const val DISPERSION = 0.06f
        private const val SATURATION = 1.15f
        private const val RIM_WIDTH_DP = 1.5f
        private const val LIGHT_X = -0.5f
        private const val LIGHT_Y = -0.85f

        @Volatile private var density = 1f
        /** Strengths, 0..1 (Customization › Glass); 1 is the reference project's full strength. */
        @Volatile private var refraction = 0.5f
        @Volatile private var reflection = 0.5f
        @Volatile private var rim = 0.6f
        @Volatile private var shadow = 0.4f

        fun configure(density: Float, refraction: Float, reflection: Float, rim: Float, shadow: Float) {
            this.density = density
            this.refraction = refraction.coerceIn(0f, 1f)
            // the shader's scale: its defaults are about 1.0 reflection, 2.0 rim, 3.0 shadow at full strength
            this.reflection = reflection.coerceIn(0f, 1f) * 2f
            this.rim = rim.coerceIn(0f, 1f) * 2f
            this.shadow = shadow.coerceIn(0f, 1f) * 4f
        }

        private const val SOURCE = """
        uniform shader image;
        uniform float2 origin;
        uniform float2 size;
        uniform float4 radii;
        uniform float refraction;
        uniform float edge;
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
            float bend = band * band * band;
            float2 offset = -normal * refraction * bend;
            float rimBand = smoothstep(-rimWidth, 0.0, d);
            float light = clamp(dot(normal, lightDir), 0.0, 1.0);
            float shade = clamp(dot(normal, normalize(float2(0.5, 0.85))), 0.0, 1.0);

            half lit = half(clamp(rim * rimBand * (0.18 + 0.5 * light) + reflection * bend * 0.12 * light, 0.0, 1.0));
            half dark = half(clamp(shadow * bend * 0.06 * shade, 0.0, 1.0));

            if (overlay > 0.5) {
                return half4(lit, lit, lit, clamp(lit + dark, 0.0, 1.0));
            }

            half4 color;
            color.r = image.eval(coord + offset * (1.0 + dispersion)).r;
            color.g = image.eval(coord + offset).g;
            color.b = image.eval(coord + offset * (1.0 - dispersion)).b;
            color.a = image.eval(coord + offset).a;
            half luma = dot(color.rgb, half3(0.2126, 0.7152, 0.0722));
            color.rgb = clamp(mix(half3(luma), color.rgb, half(saturation)), 0.0, 1.0);
            return color;
        }
    """
    }
}

/**
 * A pill's or plate's glass: [GlassPaint]'s wallpaper aimed at the view, drawn through [LiquidGlass]. Software
 * canvases (a capture) fall back to the plain blurred wallpaper.
 */
class GlassSurface {
    private val aimed = GlassPaint()
    private val liquid = LiquidGlass()
    private val toWindow = android.graphics.Matrix()

    /** The refracted wallpaper at [alpha] (0..1); false when there is no glass to draw. [view] gives the window mapping. */
    fun paintBase(canvas: Canvas, view: android.view.View, glass: WidgetGlass?, path: Path?, rect: RectF, radius: Float, alpha: Float): Boolean {
        toWindow.reset(); view.transformMatrixToGlobal(toWindow)
        if (!aimed.aim(glass, toWindow)) return false
        val wallpaper = aimed.paint.shader ?: return false
        if (canvas.isHardwareAccelerated) {
            liquid.paintBase(canvas, wallpaper, path, rect, radius, alpha)
        } else {
            aimed.paint.alpha = (alpha.coerceIn(0f, 1f) * 255).toInt()
            if (path != null) canvas.drawPath(path, aimed.paint) else canvas.drawRoundRect(rect, radius, radius, aimed.paint)
        }
        return true
    }

    /** The rim, reflection and shadow, to go over the tint. */
    fun paintOverlay(canvas: Canvas, path: Path?, rect: RectF, radius: Float, alpha: Float) {
        if (canvas.isHardwareAccelerated) liquid.paintOverlay(canvas, path, rect, radius, alpha)
    }
}
