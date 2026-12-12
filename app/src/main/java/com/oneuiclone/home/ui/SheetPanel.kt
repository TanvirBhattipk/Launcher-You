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

    /** Opacity multiplier of the sheet (1 = as drawn), set by BackgroundController from the transparency sliders. */
    var fade = 1f
        set(v) { if (field != v) { field = v; invalidate() } }

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x14FFFFFF }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp.dp(1f)
        color = 0x2EFFFFFF
    }
    /** The grab handle at the sheet's top centre, as in Pixel Launcher. */
    private val handle = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x80FFFFFF.toInt() }
    private val path = Path()
    private val rect = RectF()
    private val radii = FloatArray(8)

    /**
     * The top stretch of the list (fraction, 0 = none), which the handle follows like the search bar and the icons: scaled
     * and moved by the same map about the top of the screen. The sheet's own edge stays put. Set by [DrawerScrollView].
     */
    var handleStretch = 0f
        set(v) { if (field != v) { field = v; invalidate() } }

    init { isClickable = false }

    override fun onDraw(canvas: Canvas) {
        val h = edge.strokeWidth / 2f
        rect.set(h, h, width - h, height + radiusPx)          // bottom corners fall off-screen, so only the top is round
        radii.fill(0f)
        for (i in 0..3) radii[i] = radiusPx
        path.reset()
        path.addRoundRect(rect, radii, Path.Direction.CW)
        val a = fade.coerceIn(0f, 1f)
        val fa = fill.alpha; val ea = edge.alpha
        fill.alpha = (fa * a).toInt(); edge.alpha = (ea * a).toInt()
        canvas.drawPath(path, fill)
        canvas.drawPath(path, edge)
        fill.alpha = fa; edge.alpha = ea
        val k = handleStretch
        val hw = dp.sheetHandleWidth; val hh = dp.sheetHandleHeight * (1f + k)
        val cy = dp.sheetHandleCenterY + k * (this.top + dp.sheetHandleCenterY)   // the same map as the bar and the icons
        rect.set((width - hw) / 2f, cy - hh / 2f, (width + hw) / 2f, cy + hh / 2f)
        canvas.drawRoundRect(rect, hh / 2f, hh / 2f, handle)
    }
}
