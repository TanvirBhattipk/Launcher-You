package com.oneuiclone.home.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import android.view.ViewTreeObserver
import com.oneuiclone.home.device.DeviceProfile
import kotlin.math.cos
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tan

/**
 * The Home dock's background: an iOS-style continuous-corner (smooth, not circular) plate in the Apps screen
 * search bar's frosted glass: blurred wallpaper, tint, 1 dp stroke and a top-lit rim.
 */
class DockPlate(context: Context, private val dp: DeviceProfile, private val glass: WidgetGlass?) : View(context) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE; strokeWidth = dp.dp(1f); color = 0x14FFFFFF
    }
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = dp.dp(1f) }
    private val rimMatrix = Matrix()
    private val glassPaint = GlassPaint()
    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }
    private val body = Path()
    private val rimPath = Path()
    private val at = Matrix()
    private val now = Matrix()
        /** Corner radius in px; the Launcher sets it for the strict grid. */
    var cornerPx = dp.dp(CORNER_DP)
    var backdrop: ((Canvas) -> Unit)? = null
    private val liquid = LiquidGlass(context).apply { level = LiquidGlass.Level.CARD; tintAlphaOverride = 0.10f }   // as the widgets' glass: clear, no milky white tint
    private val liquidRect = RectF()
    private val outer = Path()
    /** Strength (0..100) of the 45° light edge. */
    var contour = 60
        set(v) { field = v; buildRim(); invalidate() }
    private val moveWatch = ViewTreeObserver.OnPreDrawListener {
        now.reset(); transformMatrixToGlobal(now)
        if (now != at) invalidate()
        true
    }

    init {
        // no offscreen layer: the liquid glass draws a RenderEffect node and a PorterDuff.ADD rim straight into the window,
        // as the search pill does (the pill has no hardware layer either)
        val c = SearchColors.of(context)
        rim.shader = LinearGradient(0f, 0f, 0f, 1f, intArrayOf(c.frostStroke, 0x0DFFFFFF, 0x1AFFFFFF),
            floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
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
        val radius = cornerPx
        val s = border.strokeWidth
        squircle(body, s / 2f, s / 2f, w - s / 2f, h - s / 2f, radius)
        squircle(rimPath, s, s, w - s, h - s, radius - s / 2f)
        squircle(outer, 0f, 0f, w.toFloat(), h.toFloat(), radius)
        buildRim()
    }

    /** The light edge runs at 45°: bright at the top-left and bottom-right corners, fading out between them. */
    private fun buildRim() {
        val w = width.toFloat(); val h = height.toFloat()
        if (w <= 0f) return
        val k = (w + h) / 4f
        val cx = w / 2f; val cy = h / 2f
        val a = contour / 100f
        fun white(al: Float) = ((255 * al.coerceIn(0f, 1f)).toInt() shl 24) or 0xFFFFFF
        rim.shader = LinearGradient(cx - k, cy - k, cx + k, cy + k,
            intArrayOf(white(0.85f * a), white(0.10f * a), white(0.06f * a), white(0.60f * a)),
            floatArrayOf(0f, 0.30f, 0.70f, 1f), Shader.TileMode.CLAMP)
    }

    override fun onDraw(canvas: Canvas) {
        val b = backdrop
        if (b != null) {
            liquidRect.set(0f, 0f, width.toFloat(), height.toFloat())
            if (liquid.draw(canvas, this, liquidRect, outer, cornerPx, b)) {
                at.reset(); transformMatrixToGlobal(at)      // so moveWatch only redraws when the plate really moves
                return
            }
        }
        val c = SearchColors.of(context)
        fill.color = if (glass?.bitmap != null) c.frost else c.frostBare
        at.reset(); transformMatrixToGlobal(at)
        val g = glass
        if (g != null && glassPaint.aim(g, at)) {
            glassPaint.paint.alpha = 255
            canvas.drawPath(body, glassPaint.paint)
            if (DOCK_DIM > 0f) {
                dimPaint.alpha = (DOCK_DIM * 255).toInt()
                canvas.drawPath(body, dimPaint)
            }
        }
        canvas.drawPath(body, fill)
        canvas.drawPath(body, border)
        canvas.drawPath(rimPath, rim)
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
        /** The Apps screen's dim over the glass: 0 matches Home's own glass pills; AppsSearch.FROST_DIM matches the drawer exactly. */
        const val DOCK_DIM = 0f
    }
}
