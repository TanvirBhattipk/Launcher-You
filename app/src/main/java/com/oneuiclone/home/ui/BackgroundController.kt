package com.oneuiclone.home.ui

import android.app.Activity
import android.content.Context
import android.graphics.Canvas
import android.view.View
import android.view.WindowManager
import java.util.function.Consumer
import kotlin.math.roundToInt

/**
 * Wallpaper blur + Samsung tone curve + dim for each HoneyState (spec §5).
 *
 * One UI applies blur(radius = progress × 250) then a colour curve
 * (minX 15, maxX 255 → minY 53.5, maxY 232) and finally a #A6000000 dim × dimFactor.
 * The linear curve is equivalent to blending a 165-grey at 25.6 % over the blurred wallpaper, which a
 * plain overlay can reproduce exactly on top of the window's cross-window blur.
 */
class BackgroundController(
    private val activity: Activity,
    private val scrim: ScrimView,
    private val wallpaper: WallpaperLayer,
) {

    enum class Kind(val blurFactor: Float, val dim: Float) {
        NONE(0f, 0f),
        APPS(1f, 0.25f),          // config_appsBgDarken 25
        FOLDER(1f, 0.20f),        // config_homeFolderBgDarken 20
        APPS_FOLDER(1f, 0.25f),   // config_appsFolderBgDarken 25
        EDIT(1f, 0.25f),          // config_PageEditBgDarken 25
        DRAG(0.5f, 0f),           // HomeScreen.Drag blur factor 0.5
        WIDGETS(1f, 0.25f),
        QUICK_OPEN(1f, 0.20f),    // the Bubble & Split panel, Home faded out behind it
        SEARCH(1f, 0.25f),        // App search: the same glass as the Apps screen, with its own blur and transparency
    }

    private val wm = activity.getSystemService(WindowManager::class.java)
    private var blurEnabled = wm.isCrossWindowBlurEnabled
    private val listener = Consumer<Boolean> { blurEnabled = it; apply() }

    /** Full-strength blur radius in px (tuned against One UI screenshots). */
    var maxRadiusPx = (activity.resources.displayMetrics.widthPixels * 0.16f)

    private var kind = Kind.NONE
    private var progress = 0f
    private var lastRadius = -1

    /**
     * Android 17 Pixel Launcher look for the Apps screen: a lighter blur with the wallpaper still readable through it,
     * under a translucent Dynamic Color surface, instead of One UI's heavy blur + tone curve + dim.
     */
    var pixelDrawer = true
        set(v) { if (field != v) { field = v; apply() } }

    /** Blur behind the Apps screen, as a share of [maxRadiusPx] (Settings › Layout › Apps screen). */
    var appsBlur = 0.6f
        set(v) { if (field != v) { field = v; apply() } }

    /** Blur behind App search, as a share of [maxRadiusPx]. */
    var searchBlur = 0.6f
        set(v) { if (field != v) { field = v; apply() } }

    /** Opacity (0..1) of the glass over the Apps screen / over App search (1 − the transparency sliders). */
    var appsTint = 1f
        set(v) { if (field != v) { field = v; apply() } }
    var searchTint = 1f
        set(v) { if (field != v) { field = v; apply() } }

    /** Told the sheet's opacity (0..1) whenever it changes. */
    var onFade: ((Float) -> Unit)? = null
        set(v) { field = v; v?.invoke(opacity()) }

    private fun opacityOf(k: Kind) = when (k) {
        Kind.APPS -> appsTint
        Kind.SEARCH -> searchTint
        else -> 1f
    }

    private fun opacity() = (if (from != Kind.NONE) progress * opacityOf(kind) + (1f - progress) * opacityOf(from) else opacityOf(kind))
        .coerceIn(0f, 1f)

    private fun glass(k: Kind) = pixelDrawer && (k == Kind.APPS || k == Kind.SEARCH)
    private fun blurOf(k: Kind) = when {
        !glass(k) -> k.blurFactor
        k == Kind.SEARCH -> searchBlur
        else -> appsBlur
    }
    private fun dimOf(k: Kind) = if (glass(k)) 0f else k.dim
    private fun curveOf(k: Kind) = if (glass(k)) 0f else k.blurFactor.coerceAtMost(1f)
    private fun tintOf(k: Kind) = if (glass(k)) GLASS_TINT * opacityOf(k) else 0f

    /** The system's darkest neutral (Material You), so the glass takes the wallpaper's palette. */
    private val glassColor: Int = (try { activity.getColor(android.R.color.system_neutral1_900) } catch (_: Exception) { 0x121316 }) and 0xFFFFFF

    fun attach() {
        wm.addCrossWindowBlurEnabledListener(listener)
        android.util.Log.i("OneUiHome", "cross-window blur enabled=" + wm.isCrossWindowBlurEnabled)
    }
    fun detach() { wm.removeCrossWindowBlurEnabledListener(listener) }

    /** The state [kind]'s background blends in from (at 1 − progress), e.g. a drag leaving an open folder. */
    private var from = Kind.NONE

    fun set(kind: Kind, progress: Float) {
        this.kind = kind
        this.progress = progress.coerceIn(0f, 1f)
        from = Kind.NONE
        apply()
    }

    /** Part way from [from]'s full background to [to]'s: [f] 0 is all [from], 1 all [to]. */
    fun blend(from: Kind, to: Kind, f: Float) {
        kind = to
        progress = f.coerceIn(0f, 1f)
        this.from = from
        apply()
    }

    /** Ends a lift between two backgrounds where it is going: [kind] fully in, nothing blending out. */
    fun settle(kind: Kind) = set(kind, 1f)

    val current get() = kind
    val currentProgress get() = progress

    private fun apply() {
        onFade?.invoke(opacity())
        val p = progress
        val q = 1f - p
        val blur = p * blurOf(kind) + q * blurOf(from)
        val dim = p * dimOf(kind) + q * dimOf(from)
        val tint = p * tintOf(kind) + q * tintOf(from)
        scrim.tintColor = glassColor
        if (wallpaper.available) {
            // launcher-drawn wallpaper: exact One UI pipeline (blur + colour curve), dim on top
            if (lastRadius != 0) { activity.window.setBackgroundBlurRadius(0); lastRadius = 0 }
            wallpaper.maxBlurRadiusPx = maxRadiusPx
            wallpaper.setBlur(blur)
            scrim.curveAlpha = 0f
            scrim.tintAlpha = tint
            scrim.dimAlpha = dim * 0xA6 / 255f
            scrim.invalidate()
            return
        }
        val radius = if (blurEnabled) (blur * maxRadiusPx).roundToInt() else 0
        if (radius != lastRadius) {
            activity.window.setBackgroundBlurRadius(radius)
            lastRadius = radius
        }
        // tone curve only where One UI applies the wallpaper blur view
        scrim.curveAlpha = (p * curveOf(kind) + q * curveOf(from)) * 0.256f
        val fallbackExtra = if (!blurEnabled) 0.2f else 0f
        val shown = p + (if (from != Kind.NONE) q else 0f)
        // no window blur to frost the wallpaper: the glass gets more opaque so rows stay readable
        scrim.tintAlpha = if (blurEnabled) tint else (tint * 1.3f).coerceAtMost(1f)
        scrim.dimAlpha = dim * 0xA6 / 255f + shown * fallbackExtra
        scrim.invalidate()
    }

    private companion object {
        /** Opacity of the Dynamic Color surface over the blurred wallpaper. */
        const val GLASS_TINT = 0.62f
    }
}

/** Full-screen layer drawing the glass tint, the tone-curve grey and the dim. */
class ScrimView(context: Context) : View(context) {
    var curveAlpha = 0f
    var dimAlpha = 0f
    var tintAlpha = 0f
    var tintColor = 0

    override fun onDraw(canvas: Canvas) {
        if (tintAlpha > 0f) canvas.drawColor(((tintAlpha.coerceAtMost(1f) * 255).roundToInt() shl 24) or (tintColor and 0xFFFFFF))
        if (curveAlpha > 0f) canvas.drawColor(((curveAlpha * 255).roundToInt() shl 24) or 0xA5A5A5)
        if (dimAlpha > 0f) canvas.drawColor(((dimAlpha.coerceAtMost(1f) * 255).roundToInt() shl 24))
    }
}
