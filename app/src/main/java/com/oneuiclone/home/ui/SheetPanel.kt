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
    var radiusPx = dp.dp(28f)

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x14FFFFFF }
    private val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp.dp(1f)
        color = 0x2EFFFFFF
    }
    private val path = Path()
    private val rect = RectF()
    private val radii = FloatArray(8)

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
    }
}
