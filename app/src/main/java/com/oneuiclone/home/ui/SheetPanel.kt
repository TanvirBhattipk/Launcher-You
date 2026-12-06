package com.oneuiclone.home.ui

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import com.oneuiclone.home.device.DeviceProfile

/**
 * The Apps screen's sheet (Pixel Launcher, Android 17): a lightly lifted glass surface with rounded top corners and a
 * soft highlight along the top edge, over the blurred wallpaper. It fills its own box, so the caller places its top
 * (just under the status bar) and the corners show while the sheet slides up from the bottom.
 */
class SheetPanel(context: Context, private val dp: DeviceProfile) : View(context) {

    /** Top corner radius. */
    var radiusPx = dp.sheetRadius

    /** Without liquid glass the sheet is the iOS menu's slab: charcoal #1C1C1E in dark mode, frost #F6F6F7 in light mode. */
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp.dp(1f)
    }
    /** The grab handle at the sheet's top centre, as in Pixel Launcher. */
    private val handle = Paint(Paint.ANTI_ALIAS_FLAG)
    private val night get() =
        (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
    private val path = Path()
    private val rect = RectF()
    private val radii = FloatArray(8)
    var backdrop: ((Canvas) -> Unit)? = null
    /** A sheet-level glass (blurred a little more, tinted a little more) without a lens, and dark in light mode too. */
    private val liquid = LiquidGlass(context).apply { level = LiquidGlass.Level.SHEET; lens = false; forceDark = true }
    private val at = android.graphics.Matrix()
    private val now = android.graphics.Matrix()
    /** The glass is fixed to the window, so while the sheet slides it has to redraw. */
    private val moveWatch = android.view.ViewTreeObserver.OnPreDrawListener {
        if (backdrop != null) { now.reset(); transformMatrixToGlobal(now); if (now != at) invalidate() }
        true
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        viewTreeObserver.addOnPreDrawListener(moveWatch)
    }

    override fun onDetachedFromWindow() {
        viewTreeObserver.removeOnPreDrawListener(moveWatch)
        super.onDetachedFromWindow()
    }

    /**
     * The top stretch of the list (fraction, 0 = none), which the handle follows like the search bar and the icons: scaled
     * and moved by the same map about the top of the screen. The sheet's own edge stays put. Set by [DrawerScrollView].
     */
    var handleStretch = 0f
        set(v) { if (field != v) { field = v; invalidate() } }

    init { isClickable = false }

    override fun onDraw(canvas: Canvas) {
        at.reset(); transformMatrixToGlobal(at)
        val h = edge.strokeWidth / 2f
        rect.set(h, h, width - h, height + radiusPx)          // bottom corners fall off-screen, so only the top is round
        radii.fill(0f)
        for (i in 0..3) radii[i] = radiusPx
        path.reset()
        path.addRoundRect(rect, radii, Path.Direction.CW)
        val b = backdrop
        val liquidOn = b != null && liquid.draw(canvas, this, rect, path, radiusPx, b)
        val dark = night
        // the handle follows the mode in both cases: the liquid glass is dark in light mode too, so it stays light there
        handle.color = if (liquidOn || dark) 0x80FFFFFF.toInt() else 0x66000000
        if (!liquidOn) {
            fill.color = if (dark) 0xFF1C1C1E.toInt() else 0xFFF6F6F7.toInt()
            edge.color = if (dark) 0x1AFFFFFF else 0x0F000000          // the menu's rim: white 10% / black 6%
            canvas.drawPath(path, fill)
            canvas.drawPath(path, edge)
        }
        val k = handleStretch
        val hw = dp.sheetHandleWidth; val hh = dp.sheetHandleHeight * (1f + k)
        val cy = dp.sheetHandleCenterY + k * (this.top + dp.sheetHandleCenterY)   // the same map as the bar and the icons
        rect.set((width - hw) / 2f, cy - hh / 2f, (width + hw) / 2f, cy + hh / 2f)
        canvas.drawRoundRect(rect, hh / 2f, hh / 2f, handle)
    }
}
