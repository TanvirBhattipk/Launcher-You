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

    /**
     * A dark tint over what is really behind the sheet (the Apps screen's blurred wallpaper), the same in light and dark
     * mode. The sheet no longer runs its own liquid glass over the sharp wallpaper: that was a second, brighter and more
     * saturated copy of the wallpaper that didn't match the screen around it.
     */
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        // dark mode: no extra tint (the Apps screen behind is already dark); light mode keeps the dark tint
        val night = (context.resources.configuration.uiMode and android.content.res.Configuration.UI_MODE_NIGHT_MASK) ==
            android.content.res.Configuration.UI_MODE_NIGHT_YES
        color = if (night) 0x00000000 else 0x4D000000
    }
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
    /** Kept so the launcher's wiring still compiles; the sheet no longer draws a backdrop of its own. */
    var backdrop: ((Canvas) -> Unit)? = null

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
        canvas.drawPath(path, fill)
        canvas.drawPath(path, edge)
        val k = handleStretch
        val hw = dp.sheetHandleWidth; val hh = dp.sheetHandleHeight * (1f + k)
        val cy = dp.sheetHandleCenterY + k * (this.top + dp.sheetHandleCenterY)   // the same map as the bar and the icons
        rect.set((width - hw) / 2f, cy - hh / 2f, (width + hw) / 2f, cy + hh / 2f)
        canvas.drawRoundRect(rect, hh / 2f, hh / 2f, handle)
    }
}
