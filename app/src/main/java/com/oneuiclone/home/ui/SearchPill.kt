package com.oneuiclone.home.ui

import android.content.Context
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Matrix
import android.graphics.Shader
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.view.View
import android.view.ViewTreeObserver
import com.oneuiclone.home.device.DeviceProfile
import kotlin.math.roundToInt

/**
 * The Apps screen's search bar. It wears the open search bar's frosted glass ([SearchColors.frostBare] fill, the
 * faint 1dp stroke, the top-lit rim, white ink), so tapping it grows the same bar rather than swapping looks.
 * 24dp magnifier, 16dp text start padding, 15sp hint (search_bar_* dimens).
 */
class SearchPill(context: Context, private val dp: DeviceProfile, private val hint: String, private val circle: Boolean = false,
    /** The blurred wallpaper the open search bar is frosted with (the same one [AppsSearch] gets); null for a plain pill. */
    private val glass: WidgetGlass? = null,
    /** Liquid glass: what it looks through (the sharp wallpaper, window coordinates); null keeps the old frost. */
    private val backdrop: ((Canvas) -> Unit)? = null,
) : View(context) {

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val border = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp.dp(1f)
    }
    /** The open bar's rim, lit from above: a unit-tall gradient stretched to the pill in [onDraw]. */
    private val rim = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = dp.dp(1f)
    }
    private val rimMatrix = Matrix()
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
    private val path = Path()
    private val liquid = LiquidGlass(context)
    private val liquidRect = RectF()
    private val liquidPath = Path()

    // the open bar's frosted glass: the blurred wallpaper (fixed to the window) under the fill, then the Apps screen's dim
    private val glassPaint = GlassPaint()
    private val dimPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF000000.toInt() }
    private val at = Matrix()
    private val now = Matrix()
    /** The glass is fixed to the window, so when the pill moves its layer has to be redrawn. */
    private val moveWatch = ViewTreeObserver.OnPreDrawListener {
        now.reset(); transformMatrixToGlobal(now)
        if (now != at) invalidate()
        true
    }

    /** The open bar's tint (AppsSearch's own rule): lighter over the glass, milkier without it. */
    private fun frostTint(): Int {
        val c = SearchColors.of(context)
        return if (glass?.bitmap != null) c.frost else c.frostBare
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
    val c = SearchColors.of(context)
    fill.color = frostTint()            // same tint the open search bar uses
    border.color = FROST_STROKE
    text.color = FROST_HINT
    glyph.color = FROST_HINT
    rim.shader = LinearGradient(0f, 0f, 0f, 1f, intArrayOf(c.frostStroke, 0x0DFFFFFF, 0x1AFFFFFF),
        floatArrayOf(0f, 0.55f, 1f), Shader.TileMode.CLAMP)
}

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        applyColors()
        invalidate()
    }

    /** The drawn pill (1dp inside the view) as the search bar's start / end state; [left]/[top] in root coordinates. */
fun origin(left: Float, top: Float): AppsSearch.Origin {
    fill.color = frostTint()
    return AppsSearch.Origin(
        RectF(left, top, left + (if (width > 0) width else dp.searchBarWidth), top + dp.searchBarHeight),
        fill.color, border.color, 0f,
        dp.dp(16f), dp.dp(24f), dp.dp(16f + 24f + 6f), text.textSize,
        glass = glass,                                   // carried into the bar as it grows, so nothing pops
        dim = if (glass != null) 1f else 0f,             // the pill already wears the Apps screen's dim
    )
}

override fun onDraw(canvas: Canvas) {
    at.reset(); transformMatrixToGlobal(at)           // keeps the move watch quiet
    var liquidOn = false
    val b = backdrop
    if (b != null) {
        liquidRect.set(0f, 0f, width.toFloat(), height.toFloat())
        liquidPath.reset()
        liquidPath.addRoundRect(liquidRect, height / 2f, height / 2f, Path.Direction.CW)
        liquidOn = liquid.draw(canvas, this, liquidRect, liquidPath, height / 2f, b)
    }
    val ink = if (liquidOn) (liquid.contentColor() and 0x00FFFFFF) or 0xD9000000.toInt() else FROST_HINT
    text.color = ink; glyph.color = ink
    if (!liquidOn) {
        val inset = border.strokeWidth / 2f
        rect.set(inset, inset, width - inset, height - inset)
        val r = rect.height() / 2f                      // a full pill, like the open bar
        fill.color = frostTint()
        val g = glass
        if (g != null && glassPaint.aim(g, at)) {
            glassPaint.paint.alpha = 255
            canvas.drawRoundRect(rect, r, r, glassPaint.paint)
            dimPaint.alpha = (AppsSearch.FROST_DIM * 255).roundToInt()
            canvas.drawRoundRect(rect, r, r, dimPaint)
        }
        canvas.drawRoundRect(rect, r, r, fill)
        canvas.drawRoundRect(rect, r, r, border)
        val half = rim.strokeWidth / 2f
        rect.inset(half, half)
        rimMatrix.setScale(1f, rect.height()); rimMatrix.postTranslate(0f, rect.top)
        rim.shader.setLocalMatrix(rimMatrix)
        canvas.drawRoundRect(rect, r - half, r - half, rim)
        rect.inset(-half, -half)
    }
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

private const val FROST_HINT = 0xD9FFFFFF.toInt()    // the open bar's hint and glyph ink
private const val FROST_STROKE = 0x14FFFFFF          // its 1dp stroke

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
