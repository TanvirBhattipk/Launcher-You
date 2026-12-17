package com.oneuiclone.home.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.RectF
import android.view.View
import android.view.ViewTreeObserver
import com.oneuiclone.home.device.DeviceProfile

/**
 * The Apps screen's search bar. It wears the open search bar's frosted liquid glass ([LiquidGlass]: the blurred
 * wallpaper bent at the edge, with a rim, a reflection and a shadow, under the [SearchColors.frostBare] tint, white
 * ink), so tapping it grows the same bar rather than swapping looks.
 * 24dp magnifier, 16dp text start padding, 15sp hint (search_bar_* dimens).
 */
class SearchPill(context: Context, private val dp: DeviceProfile, private val hint: String, private val circle: Boolean = false,
    /** The blurred wallpaper the open search bar is frosted with (the same one [AppsSearch] gets); null for a plain pill. */
    private val glass: WidgetGlass? = null,
    /** 0..100 see-through tint; -1 keeps the theme's own. */
    private val transparency: Int = -1,
) : View(context) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = 15f * resources.displayMetrics.scaledDensity
        typeface = Fonts.ui(context, 400)
    }
    private val glyph = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp.dp(2f)
        strokeCap = Paint.Cap.ROUND
    }
    private val rect = RectF()

    // the glass is fixed to the window: wherever the pill moves, its layer is redrawn there
    private val surface = GlassSurface(GlassKind.DRAWER_BAR)
    private val at = Matrix()
    private val now = Matrix()
    private val moveWatch = ViewTreeObserver.OnPreDrawListener {
        now.reset(); transformMatrixToGlobal(now)
        if (now != at) invalidate()
        true
    }

    /** The open bar's tint (AppsSearch's own rule): lighter over the glass, milkier without it. */
    private fun frostTint(): Int {
        val c = SearchColors.of(context)
        return seeThrough(if (glass?.bitmap != null) c.frost else c.frostBare, transparency)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        glass?.views?.add(this)           // the glass redraws this view when it's rebuilt (a new wallpaper)
        viewTreeObserver.addOnPreDrawListener(moveWatch)
    }

    override fun onDetachedFromWindow() {
        glass?.views?.remove(this)
        viewTreeObserver.removeOnPreDrawListener(moveWatch)
        super.onDetachedFromWindow()
    }

    init {
        isClickable = true
        setLayerType(LAYER_TYPE_HARDWARE, null)
        applyColors()
    }

    private fun applyColors() {
        fill.color = frostTint()            // same tint the open search bar uses
        text.color = FROST_HINT
        glyph.color = FROST_HINT
    }

    /** The bar this pill grows into when tapped, from where its top-left sits at ([x], [y]) in root coordinates. */
    fun origin(x: Float, y: Float, fade: Boolean = false) = AppsSearch.Origin(
        rect = RectF(x, y, x + width, y + height),
        fill = frostTint(),
        glyphLeft = dp.dp(16f), glyphBox = dp.dp(24f), textStart = dp.dp(16f) + dp.dp(24f) + dp.dp(6f),
        textSizePx = text.textSize,
        glass = glass, ink = FROST_HINT, fade = fade, glassOpacity = glassShare(transparency),
    )

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyColors()
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        rect.set(0f, 0f, width.toFloat(), height.toFloat())
        val r = rect.height() / 2f                              // a full pill, like the open bar
        fill.color = frostTint()
        at.reset(); transformMatrixToGlobal(at)
        surface.paintBase(canvas, this, glass, null, rect, r, glassShare(transparency))
        canvas.drawRoundRect(rect, r, r, fill)
        surface.paintOverlay(canvas, null, rect, r, if (glass != null) glassShare(transparency) else 1f)
        if (circle) {
            // ⋮ more button (SupportFloatingMoreMenu)
            val cx = width / 2f; val cy = height / 2f
            glyph.style = Paint.Style.FILL
            for (i in -1..1) canvas.drawCircle(cx, cy + i * dp.dp(6f), dp.dp(2.2f), glyph)
            glyph.style = Paint.Style.STROKE
            return
        }
        // magnifier glyph (24dp box)
        val box = dp.dp(24f)
        val gx = dp.dp(16f)
        val gy = (height - box) / 2f
        val cr = box * 0.30f
        val cx = gx + box * 0.42f
        val cy = gy + box * 0.42f
        canvas.drawCircle(cx, cy, cr, glyph)
        canvas.drawLine(cx + cr * 0.72f, cy + cr * 0.72f, gx + box * 0.86f, gy + box * 0.86f, glyph)
        val fm = text.fontMetrics
        val baseline = height / 2f - (fm.ascent + fm.descent) / 2f
        canvas.drawText(hint, gx + box + dp.dp(6f), baseline, text)
    }
}

/** How much of a pill's glass shows (0..1) for its [transparency] (0..100 %); all of it below 0. */
internal fun glassShare(transparency: Int): Float = if (transparency < 0) 1f else (1f - transparency.coerceAtMost(100) / 100f)

/** [color] with its alpha set from [transparency], as [seeThrough]; the open bar's tint for a faded pill. */
internal fun faded(color: Int, transparency: Int): Int = seeThrough(color, transparency)

/** [color] with its alpha set from [transparency] (0..100 %); unchanged below 0. */
internal fun seeThrough(color: Int, transparency: Int): Int =
    if (transparency < 0) color else (color and 0x00FFFFFF) or (((100 - transparency.coerceAtMost(100)) * 255 / 100) shl 24)

private const val FROST_HINT = 0xD9FFFFFF.toInt()    // the open bar's hint and glyph ink

/**
 * Search bar palette: light glass with grey ink by day, dark glass with light ink in dark mode. The open bar is
 * frosted: [frost] over the blurred wallpaper ([frostBare] when there's no wallpaper copy to blur, so it's a little
 * milkier over the window blur instead), edged by [frostStroke].
 */
class SearchColors private constructor(
    val pill: Int, val homePill: Int, val frost: Int, val frostBare: Int, val frostStroke: Int,
    val stroke: Int, val hint: Int, val text: Int,
) {
    companion object {
        private val DAY = SearchColors(0xD9FFFFFF.toInt(), 0x99FFFFFF.toInt(), 0x3DFFFFFF, 0x52FFFFFF, 0x59FFFFFF,
            0x33FFFFFF, 0xFF5C5C61.toInt(), 0xFF1C1C1E.toInt())
        private val NIGHT = SearchColors(0xD92A2A2E.toInt(), 0x992A2A2E.toInt(), 0x6B1C1C1E, 0x8C1C1C1E.toInt(), 0x29FFFFFF,
            0x1FFFFFFF, 0xFFA9A9AE.toInt(), 0xFFFAFAFA.toInt())

        fun of(context: Context) = if ((context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
            Configuration.UI_MODE_NIGHT_YES) NIGHT else DAY
    }
}
