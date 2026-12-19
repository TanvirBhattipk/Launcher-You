package com.oneuiclone.home.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Outline
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.ColorFilter
import android.graphics.drawable.Drawable
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.ViewOutlineProvider
import android.view.ViewTreeObserver
import com.oneuiclone.home.device.DeviceProfile

/** Light and dark colours of the modal sheet, its buttons and its cards. */
class SheetStyle private constructor(
    val tint: Int, val solid: Int, val button: Int, val rim: Int, val ink: Int, val hint: Int,
    val card: Int, val divider: Int, val press: Int,
) {
    /** [color] at [amount] (0..1) opacity. */
    fun alpha(color: Int, amount: Float) = (color and 0x00FFFFFF) or ((amount.coerceIn(0f, 1f) * 255).toInt() shl 24)

    companion object {
        private val LIGHT = SheetStyle(
            tint = 0xFFF2F2F7.toInt(), solid = 0xF5F2F2F7.toInt(), button = 0xFFFFFFFF.toInt(), rim = 0xFFFFFFFF.toInt(),
            ink = 0xFF1C1C1E.toInt(), hint = 0xFF5C5C61.toInt(), card = 0xCCFFFFFF.toInt(),
            divider = 0x2E3C3C43, press = 0x1F000000,
        )
        private val DARK = SheetStyle(
            tint = 0xFF1C1C1E.toInt(), solid = 0xF51C1C1E.toInt(), button = 0xFF3A3A3C.toInt(), rim = 0x80FFFFFF.toInt(),
            ink = 0xFFFAFAFA.toInt(), hint = 0xFFB0B0B6.toInt(), card = 0x17FFFFFF,
            divider = 0x38FFFFFF, press = 0x33FFFFFF,
        )

        fun night(context: Context) = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        /** Below this opacity (%) a surface shows the wallpaper through, so its text turns white. */
        private const val CLEAR_BELOW = 18

        private val CLEAR = SheetStyle(
            tint = DARK.tint, solid = DARK.solid, button = DARK.button, rim = DARK.rim,
            ink = 0xFFFFFFFF.toInt(), hint = 0xFFFFFFFF.toInt(), card = DARK.card, divider = DARK.divider, press = DARK.press,
        )

        /** Whether a surface at [opacity] % takes dark text on a light ground. */
        fun light(context: Context, opacity: Int = 100) = !night(context) && opacity >= CLEAR_BELOW

        /** The colours for a surface at [opacity] %. */
        fun of(context: Context, opacity: Int = 100) = when {
            opacity < CLEAR_BELOW -> CLEAR
            night(context) -> DARK
            else -> LIGHT
        }

        /** A soft capsule shadow under [view]; [strength] 0..1. */
        fun lift(view: View, strength: Float) {
            val s = strength.coerceIn(0f, 1f)
            view.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, outline: Outline) {
                    outline.setRoundRect(0, 0, v.width, v.height, v.height / 2f)
                    outline.alpha = s
                }
            }
            view.elevation = 16f * s * view.resources.displayMetrics.density
            view.outlineSpotShadowColor = 0x99000000.toInt()
            view.outlineAmbientShadowColor = 0x80000000.toInt()
        }
    }
}

/** iOS-style continuous corners: the curve starts earlier than a circle's and eases into the straight edge. */
object SmoothCorners {
    private const val EXTENT = 1.528665f

    fun path(out: Path, box: RectF, radius: Float): Path {
        val r = minOf(radius, minOf(box.width(), box.height()) / 2f / EXTENT)
        val l = box.left; val t = box.top; val rt = box.right; val b = box.bottom
        val e = EXTENT * r
        val c1 = 1.08849f * r; val c2 = 0.86840f * r; val c3 = 0.63149f * r
        val c4 = 0.37282f * r; val c5 = 0.16906f * r; val c6 = 0.07491f * r
        out.reset()
        out.moveTo(l, t + e)
        out.cubicTo(l, t + c1, l, t + c2, l + c6, t + c3)
        out.cubicTo(l + c5, t + c4, l + c4, t + c5, l + c3, t + c6)
        out.cubicTo(l + c2, t, l + c1, t, l + e, t)
        out.lineTo(rt - e, t)
        out.cubicTo(rt - c1, t, rt - c2, t, rt - c3, t + c6)
        out.cubicTo(rt - c4, t + c5, rt - c5, t + c4, rt - c6, t + c3)
        out.cubicTo(rt, t + c2, rt, t + c1, rt, t + e)
        out.lineTo(rt, b - e)
        out.cubicTo(rt, b - c1, rt, b - c2, rt - c6, b - c3)
        out.cubicTo(rt - c5, b - c4, rt - c4, b - c5, rt - c3, b - c6)
        out.cubicTo(rt - c2, b, rt - c1, b, rt - e, b)
        out.lineTo(l + e, b)
        out.cubicTo(l + c1, b, l + c2, b, l + c3, b - c6)
        out.cubicTo(l + c4, b - c5, l + c5, b - c4, l + c6, b - c3)
        out.cubicTo(l, b - c2, l, b - c1, l, b - e)
        out.close()
        return out
    }
}

/** A card with [SmoothCorners]. */
class SmoothDrawable(color: Int, private val radius: Float) : Drawable() {
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color }
    private val path = Path()

    override fun onBoundsChange(bounds: android.graphics.Rect) {
        SmoothCorners.path(path, RectF(bounds), radius)
    }

    override fun draw(canvas: Canvas) = canvas.drawPath(path, paint)
    override fun getOutline(outline: Outline) = outline.setRoundRect(bounds, radius)
    override fun setAlpha(alpha: Int) { paint.alpha = alpha }
    override fun setColorFilter(colorFilter: ColorFilter?) { paint.colorFilter = colorFilter }
    @Deprecated("Deprecated in Java")
    override fun getOpacity() = PixelFormat.TRANSLUCENT
}

/** A search bar: refracting glass, a fill over it and a rim. No reflection. */
class BarPainter {
    private val surface = GlassSurface(GlassKind.DRAWER_BAR)
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val rimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }

    /** [fill] carries the bar's opacity; [refraction] and [rim] are 0..1. */
    fun draw(canvas: Canvas, view: View, glass: WidgetGlass?, box: RectF, fill: Int, refraction: Float, rim: Float, reflection: Float) {
        val radius = box.height() / 2f
        surface.lens = refraction
        surface.paintBase(canvas, view, glass, null, box, radius, 1f)
        fillPaint.color = fill
        canvas.drawRoundRect(box, radius, radius, fillPaint)
        surface.reflect = reflection; surface.inner = 0f
        surface.paintOverlay(canvas, null, box, radius, 1f, 0f)
        val s = SheetStyle.of(view.context)
        val width = view.resources.displayMetrics.density
        rimPaint.strokeWidth = width
        rimPaint.color = s.alpha(s.rim, (s.rim ushr 24) / 255f * rim)
        val half = width / 2f
        canvas.drawRoundRect(box.left + half, box.top + half, box.right - half, box.bottom - half,
            radius - half, radius - half, rimPaint)
    }
}

/**
 * Liquid glass (the blurred wallpaper, refracted at the edge) under a light or dark tint, without reflections.
 * As the drawer it is a modal sheet with continuous top corners and a shadow; [fullScreen] is App search's backdrop.
 * [tint], [rim] and [refraction] are 0..1. Without a wallpaper copy it is nearly solid.
 */
@SuppressLint("ViewConstructor")
class DrawerSheet(
    context: Context, private val dp: DeviceProfile, private val glass: WidgetGlass?,
    private val tint: Float, private val rim: Float, refraction: Float, private val shadowLevel: Float = 0.5f, reflection: Float = 0f,
    private val fullScreen: Boolean = false,
) : View(context) {

    /** A tap on the dimmed strip above the sheet. */
    var onTapOutside: (() -> Unit)? = null

    private val surface = GlassSurface(GlassKind.DRAWER_BAR).also { it.lens = refraction; it.reflect = reflection; it.inner = 0f }
    private val rect = RectF()
    private val path = Path()
    private val radius = dp.dp(38f)
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val at = Matrix()
    private val now = Matrix()
    private var downY = 0f

    // the glass is fixed to the window, so it is redrawn whenever the sheet moves
    private val moveWatch = ViewTreeObserver.OnPreDrawListener {
        now.reset(); transformMatrixToGlobal(now)
        if (now != at) invalidate()
        true
    }

    init { isClickable = !fullScreen }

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

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val s = SheetStyle.of(context, Math.round(tint * 100f))
        at.reset(); transformMatrixToGlobal(at)
        if (fullScreen) {
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            path.reset(); path.addRect(rect, Path.Direction.CW)
        } else {
            // the bottom corners are pushed off screen
            rect.set(0f, dp.sheetTop.toFloat(), width.toFloat(), height + radius * 2f)
            SmoothCorners.path(path, rect, radius)
            if (shadowLevel > 0f) {
                shadow.color = s.solid
                shadow.setShadowLayer(dp.dp(24f), 0f, -dp.dp(2f), (shadowLevel * 170).toInt().coerceIn(0, 255) shl 24)
                canvas.drawPath(path, shadow)
            }
        }
        paint.style = Paint.Style.FILL
        if (surface.paintBase(canvas, this, glass, path, rect, if (fullScreen) 0f else radius, 1f)) {
            paint.color = s.alpha(s.tint, tint)
            canvas.drawPath(path, paint)
        } else if (fullScreen) {
            paint.color = s.solid
            canvas.drawPath(path, paint)
        }
        surface.paintOverlay(canvas, path, rect, if (fullScreen) 0f else radius, 1f, 0f)    // the reflection only
        if (fullScreen) return
        // the rim
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp.dp(1f)
        paint.color = s.alpha(s.rim, (s.rim ushr 24) / 255f * rim)
        canvas.drawPath(path, paint)
        // grabber
        paint.style = Paint.Style.FILL
        paint.color = s.divider
        val cx = width / 2f
        val y = dp.sheetTop + dp.dp(8f)
        canvas.drawRoundRect(cx - dp.dp(18f), y, cx + dp.dp(18f), y + dp.dp(5f), dp.dp(2.5f), dp.dp(2.5f), paint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (fullScreen) return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) downY = event.y
        if (event.actionMasked == MotionEvent.ACTION_UP && downY < dp.sheetTop && event.y < dp.sheetTop) onTapOutside?.invoke()
        return true
    }
}
