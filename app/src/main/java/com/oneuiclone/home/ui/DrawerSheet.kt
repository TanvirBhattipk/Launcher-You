package com.oneuiclone.home.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Outline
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
    companion object {
        private val LIGHT = SheetStyle(
            tint = 0xA6F2F2F7.toInt(), solid = 0xF5F2F2F7.toInt(), button = 0xF2FFFFFF.toInt(), rim = 0xFFFFFFFF.toInt(),
            ink = 0xFF1C1C1E.toInt(), hint = 0xFF5C5C61.toInt(), card = 0xCCFFFFFF.toInt(),
            divider = 0x2E3C3C43, press = 0x1F000000,
        )
        private val DARK = SheetStyle(
            tint = 0x991C1C1E.toInt(), solid = 0xF51C1C1E.toInt(), button = 0xF23A3A3C.toInt(), rim = 0x4DFFFFFF,
            ink = 0xFFFAFAFA.toInt(), hint = 0xFFB0B0B6.toInt(), card = 0x17FFFFFF,
            divider = 0x38FFFFFF, press = 0x33FFFFFF,
        )

        fun night(context: Context) = (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES

        fun of(context: Context) = if (night(context)) DARK else LIGHT

        /** The sheet button: a capsule with a defined rim. [fill] already has its colour; [rim] is reused. */
        fun button(canvas: Canvas, box: RectF, radius: Float, fill: Paint, rim: Paint, width: Float) {
            canvas.drawRoundRect(box, radius, radius, fill)
            // the rim follows the theme of the fill: bright on light, faint on dark
            val light = android.graphics.Color.red(fill.color) > 128
            rim.style = Paint.Style.STROKE
            rim.strokeWidth = width
            rim.color = if (light) LIGHT.rim else DARK.rim
            val half = width / 2f
            canvas.drawRoundRect(box.left + half, box.top + half, box.right - half, box.bottom - half,
                radius - half, radius - half, rim)
        }

        /** A soft capsule shadow under [view]. */
        fun lift(view: View, elevation: Float) {
            view.outlineProvider = object : ViewOutlineProvider() {
                override fun getOutline(v: View, outline: Outline) {
                    outline.setRoundRect(0, 0, v.width, v.height, v.height / 2f)
                    outline.alpha = 0.6f
                }
            }
            view.elevation = elevation
            view.outlineSpotShadowColor = 0x80000000.toInt()
            view.outlineAmbientShadowColor = 0x66000000
        }
    }
}

/**
 * The drawer's modal sheet: rounded top corners, a shadow above it, and liquid glass (the blurred wallpaper, refracted
 * at the edge) under a light or dark tint. Only the sheet is blurred. Without a wallpaper copy it is nearly solid.
 */
@SuppressLint("ViewConstructor")
class DrawerSheet(context: Context, private val dp: DeviceProfile, private val glass: WidgetGlass?) : View(context) {

    /** A tap on the dimmed strip above the sheet. */
    var onTapOutside: (() -> Unit)? = null

    private val surface = GlassSurface(GlassKind.DRAWER_BAR)
    private val rect = RectF()
    private val radius = dp.dp(36f)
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

    init { isClickable = true }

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
        val s = SheetStyle.of(context)
        at.reset(); transformMatrixToGlobal(at)
        // the bottom corners are pushed off screen
        rect.set(0f, dp.sheetTop.toFloat(), width.toFloat(), height + radius * 2f)
        shadow.color = s.solid
        shadow.setShadowLayer(dp.dp(24f), 0f, -dp.dp(2f), 0x55000000)
        canvas.drawRoundRect(rect, radius, radius, shadow)
        if (surface.paintBase(canvas, this, glass, null, rect, radius, 1f)) {
            paint.style = Paint.Style.FILL
            paint.color = s.tint
            canvas.drawRoundRect(rect, radius, radius, paint)
        }
        surface.paintOverlay(canvas, null, rect, radius, 0.8f)
        // defined top rim
        paint.style = Paint.Style.STROKE
        paint.strokeWidth = dp.dp(1f)
        paint.color = s.rim
        canvas.drawRoundRect(rect, radius, radius, paint)
        // grabber
        paint.style = Paint.Style.FILL
        paint.color = s.divider
        val cx = width / 2f
        val y = dp.sheetTop + dp.dp(8f)
        canvas.drawRoundRect(cx - dp.dp(18f), y, cx + dp.dp(18f), y + dp.dp(5f), dp.dp(2.5f), dp.dp(2.5f), paint)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (event.actionMasked == MotionEvent.ACTION_DOWN) downY = event.y
        if (event.actionMasked == MotionEvent.ACTION_UP && downY < dp.sheetTop && event.y < dp.sheetTop) onTapOutside?.invoke()
        return true
    }
}
