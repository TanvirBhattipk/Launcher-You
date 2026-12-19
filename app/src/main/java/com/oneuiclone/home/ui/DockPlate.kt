package com.oneuiclone.home.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.view.ViewTreeObserver
import com.oneuiclone.home.device.DeviceProfile
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * The Home dock's background: an iOS-style continuous-corner (smooth, not circular) plate of liquid glass
 * ([LiquidGlass]): the blurred wallpaper bent at the edge, a tint, then the rim, reflection and shadow.
 */
class DockPlate(context: Context, private val dp: DeviceProfile, private val glass: WidgetGlass?) : View(context) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val surface = GlassSurface(GlassKind.DOCK)
    private val body = Path()
    private val at = Matrix()
    private val now = Matrix()
        /** Corner radius in px; the Launcher sets it for the strict grid. */
    var cornerPx = dp.dp(CORNER_DP)
    /** Tint opacity, 0..100 %. */
    var tint = 25
        set(v) { if (field != v) { field = v; invalidate() } }
    /** 0..1; null follows the shared glass setting. */
    var refraction: Float?
        get() = surface.lens
        set(v) { surface.lens = v; invalidate() }
    /** 0..1; null follows the shared glass setting. */
    var reflection: Float?
        get() = surface.reflect
        set(v) { surface.reflect = v; invalidate() }
    /** Drop shadow strength, 0..1. The Launcher lifts the dock icons above the plate. */
    var shadow = 0f
        set(v) { field = v; elevation = 12f * v * resources.displayMetrics.density; invalidateOutline() }
    private val moveWatch = ViewTreeObserver.OnPreDrawListener {
        now.reset(); transformMatrixToGlobal(now)
        if (now != at) invalidate()
        true
    }

    init {
        setLayerType(LAYER_TYPE_HARDWARE, null)
        outlineProvider = object : android.view.ViewOutlineProvider() {
            override fun getOutline(view: View, outline: android.graphics.Outline) {
                if (body.isEmpty) return
                outline.setPath(body)
                outline.alpha = shadow
            }
        }
        outlineSpotShadowColor = 0x99000000.toInt()
        outlineAmbientShadowColor = 0x80000000.toInt()
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        glass?.views?.add(this)
        viewTreeObserver.addOnPreDrawListener(moveWatch)
    }

    override fun onDetachedFromWindow() {
        glass?.views?.remove(this)
        viewTreeObserver.removeOnPreDrawListener(moveWatch)
        super.onDetachedFromWindow()
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        squircle(body, 0f, 0f, w.toFloat(), h.toFloat(), cornerPx)
        bounds.set(0f, 0f, w.toFloat(), h.toFloat())
        invalidateOutline()
    }

    private val bounds = RectF()

    override fun onDraw(canvas: Canvas) {
        val c = SearchColors.of(context)
        val base = if (glass?.bitmap != null) c.frost else c.frostBare
        fill.color = (base and 0xFFFFFF) or ((tint.coerceIn(0, 100) * 255 / 100) shl 24)
        at.reset(); transformMatrixToGlobal(at)
        surface.paintBase(canvas, this, glass, body, bounds, cornerPx, 1f)
        canvas.drawPath(body, fill)
        surface.paintOverlay(canvas, body, bounds, cornerPx, 1f)
    }

    /** A rounded rectangle with iOS continuous corners (the Figma "corner smoothing 60 %" construction). */
    private fun squircle(path: Path, l: Float, t: Float, r: Float, bottom: Float, radius: Float) {
        path.reset()
        val w = r - l; val h = bottom - t
        val rad = min(radius, min(w, h) / 2f / (1f + SMOOTHING)).coerceAtLeast(1f)
        val p = (1f + SMOOTHING) * rad
        val arcMeasure = 90f * (1f - SMOOTHING)
        val arcLen = (sin(Math.toRadians(arcMeasure / 2.0)) * rad * sqrt(2.0)).toFloat()
        val alpha = (90f - arcMeasure) / 2f
        val p3p4 = (rad * tan(Math.toRadians(alpha / 2.0))).toFloat()
        val beta = Math.toRadians(45.0 * SMOOTHING)
        val c = (p3p4 * cos(beta)).toFloat()
        val d = (c * tan(beta)).toFloat()
        val bb = (p - arcLen - c - d) / 3f
        val a = 2f * bb

        fun corner(ox: Float, oy: Float, ux: Float, uy: Float, vx: Float, vy: Float, rot: Float, first: Boolean) {
            fun x(px: Float, py: Float) = ox + px * ux + py * vx
            fun y(px: Float, py: Float) = oy + px * uy + py * vy
            if (first) path.moveTo(x(-p, 0f), y(-p, 0f)) else path.lineTo(x(-p, 0f), y(-p, 0f))
            path.cubicTo(x(-p + a, 0f), y(-p + a, 0f), x(-p + a + bb, 0f), y(-p + a + bb, 0f),
                x(-p + a + bb + c, d), y(-p + a + bb + c, d))
            val cx = ox - rad * ux + rad * vx
            val cy = oy - rad * uy + rad * vy
            path.arcTo(RectF(cx - rad, cy - rad, cx + rad, cy + rad), -90f + alpha + rot, arcMeasure)
            val x0 = -p + a + bb + c + arcLen
            val y0 = d + arcLen
            path.cubicTo(x(x0 + d, y0 + c), y(x0 + d, y0 + c), x(x0 + d, y0 + bb + c), y(x0 + d, y0 + bb + c),
                x(x0 + d, y0 + a + bb + c), y(x0 + d, y0 + a + bb + c))
        }
        corner(r, t, 1f, 0f, 0f, 1f, 0f, true)               // top right
        corner(r, bottom, 0f, 1f, -1f, 0f, 90f, false)       // bottom right
        corner(l, bottom, -1f, 0f, 0f, -1f, 180f, false)     // bottom left
        corner(l, t, 0f, -1f, 1f, 0f, 270f, false)           // top left
        path.close()
    }

    companion object {
        const val CORNER_DP = 28f       // the plate's corner radius
        const val SMOOTHING = 0.6f      // 0.6 = iOS
    }
}
