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
    }
}

/** iOS-style continuous corners: the curve starts earlier than a circle's and eases into the straight edge. */
object SmoothCorners {
    private const val EXTENT = 1.528665f

    /** [box] as a capsule / circle when [radius] reaches half its short side, else with continuous corners. */
    fun shape(out: Path, box: RectF, radius: Float): Path {
        if (radius >= minOf(box.width(), box.height()) / 2f - 0.5f) {
            out.reset(); out.addRoundRect(box, radius, radius, Path.Direction.CW)
            return out
        }
        if (radius <= 0.5f) { out.reset(); out.addRect(box, Path.Direction.CW); return out }
        return path(out, box, radius)
    }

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

/** A search bar: [PrismalPainter] glass in a capsule (or whatever corner radius the Search bar's spec asks for). */
class BarPainter {
    private val painter = PrismalPainter()
    private val path = Path()

    /** [tint] is the bar's tint colour with its opacity (a morphing bar passes the mix). */
    fun draw(canvas: Canvas, view: View, glass: WidgetGlass?, box: RectF, spec: PrismalSpec, tint: Int) {
        val r = minOf(spec.radiusPx(view.resources.displayMetrics.density), box.height() / 2f)
        SmoothCorners.shape(path, box, r)
        painter.paint(canvas, view, glass, path, box, r, spec, tint)
    }

    /** Outline for the drop shadow of a bar that [spec] describes. */
    fun outline(spec: PrismalSpec, v: View, outline: Outline) {
        val r = minOf(spec.radiusPx(v.resources.displayMetrics.density), v.height / 2f)
        outline.setRoundRect(0, 0, v.width, v.height, r)
    }
}

/**
 * The drawer's modal sheet: continuous top corners, a depth shadow above it and [PrismalPainter] glass. [fullScreen] is
 * App search's backdrop instead. Without a wallpaper copy it is nearly solid.
 */
@SuppressLint("ViewConstructor")
class DrawerSheet(
    context: Context, private val dp: DeviceProfile, private val glass: WidgetGlass?,
    private val spec: PrismalSpec, private val fullScreen: Boolean = false,
    /** The Home screen, blurred, over the wallpaper glass (the Apps screen); null for none. */
    private val homeBackdrop: HomeBackdrop? = null,
    /** Home drawn at this fixed scale (search recedes it to 93 %), else at its live scale. */
    private val homeScale: Float? = null,
) : View(context) {

    /** A tap on the dimmed strip above the sheet. */
    var onTapOutside: (() -> Unit)? = null

    /**
     * Search over the live Home screen: only the translucent tint is drawn. Home itself (moved and blurred by
     * [StateController.searchLook]) shows through, so no wallpaper copy may cover it.
     */
    var liveHome = false
        set(v) { if (field != v) { field = v; invalidate() } }

    private val painter = PrismalPainter()
    private val rect = RectF()
    private val path = Path()
    private val shadow = Paint(Paint.ANTI_ALIAS_FLAG)
    private val grab = Paint(Paint.ANTI_ALIAS_FLAG)
    private val tintWash = Paint(Paint.ANTI_ALIAS_FLAG)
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
        if (liveHome) { canvas.drawColor(spec.tint(context)); return }
        val s = SheetStyle.of(context, spec.tintOpacity)
        at.reset(); transformMatrixToGlobal(at)
        val radius = spec.radiusPx(resources.displayMetrics.density)
        val r: Float
        if (fullScreen) {
            rect.set(0f, 0f, width.toFloat(), height.toFloat())
            r = minOf(radius, minOf(rect.width(), rect.height()) / 2f)
        } else {
            // the bottom corners are pushed off screen
            r = radius
            rect.set(0f, dp.sheetTop.toFloat(), width.toFloat(), height + r * 2f + 1f)
        }
        SmoothCorners.shape(path, rect, r)
        val shadowAlpha = spec[PrismalParam.SHADOW_OPACITY] / 100f
        val shadowRadius = spec[PrismalParam.SHADOW_RADIUS] * resources.displayMetrics.density
        if (!fullScreen && shadowAlpha > 0f && shadowRadius > 0f) {
            shadow.color = s.solid
            shadow.setShadowLayer(shadowRadius, 0f, -shadowRadius / 6f, (shadowAlpha * 255).toInt().coerceIn(0, 255) shl 24)
            canvas.drawPath(path, shadow)
        }
        val tint = spec.tint(context)
        val behind = homeBackdrop != null && spec[PrismalParam.HOME_BEHIND] > 0
        if (!behind) {
            painter.paint(canvas, this, glass, path, rect, r, spec, tint, fallback = s.solid)
        } else {
            // the wallpaper glass untinted, the Home screen blurred over it, then the tint over both
            val blur = spec[PrismalParam.BLUR] / 100f * 28f * resources.displayMetrics.density
            painter.paint(canvas, this, glass, path, rect, r, spec, tint and 0x00FFFFFF, fallback = s.solid) { c ->
                homeBackdrop?.draw(c, this, path, spec[PrismalParam.HOME_BEHIND] / 100f, blur, homeScale)
                tintWash.style = Paint.Style.FILL
                tintWash.color = tint
                c.drawPath(path, tintWash)
            }
        }
        if (fullScreen) return
        // grabber
        grab.color = s.divider
        val cx = width / 2f
        val y = dp.sheetTop + dp.dp(8f)
        canvas.drawRoundRect(cx - dp.dp(18f), y, cx + dp.dp(18f), y + dp.dp(5f), dp.dp(2.5f), dp.dp(2.5f), grab)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (fullScreen) return false
        if (event.actionMasked == MotionEvent.ACTION_DOWN) downY = event.y
        if (event.actionMasked == MotionEvent.ACTION_UP && downY < dp.sheetTop && event.y < dp.sheetTop) onTapOutside?.invoke()
        return true
    }
}
