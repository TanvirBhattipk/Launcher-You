package com.oneuiclone.home.ui

import android.graphics.RenderEffect
import android.graphics.Shader
import android.view.View
import kotlin.math.max
import kotlin.math.pow

/**
 * Spotlight's effect on the live Home screen: [searchLook] moves, blurs and fades it as search opens, and
 * [clearSearchLook] puts it back.
 */
class StateController(private val home: View, private val background: BackgroundController) {

    /** None on low-RAM phones. */
    private val liftBlur = if (home.context.getSystemService(android.app.ActivityManager::class.java).isLowRamDevice) 0f
        else home.resources.displayMetrics.density * 28f

    /**
     * Spotlight's effect on the live Home screen at [g] (0 = Home, 1 = search; a little over 1 on an over-pull).
     * Everything on Home slides down, [dock] slides on past the bottom edge, and Home blurs up to [blurPx] and fades
     * to [endAlpha]. The wallpaper is a separate layer and does not move.
     */
    fun searchLook(g: Float, dock: View, blurPx: Float, endAlpha: Float) {
        val e = g.coerceIn(0f, 1f)
        if (g <= 0f) { clearSearchLook(dock); return }
        val travel = home.resources.displayMetrics.density * SEARCH_TRAVEL_DP
        // follows the finger, stiffening as it nears the end; the over-pull gives half as much
        val shift = travel * ((1f - (1f - e).pow(1.6f)) + max(0f, g - 1f) * 0.5f)
        home.translationY = shift
        dock.translationY = max(0f, home.height - dock.top - travel) * e * e
        home.alpha = 1f - (1f - endAlpha) * e
        val r = if (liftBlur > 0f) blurPx * e * e * (3f - 2f * e) else 0f
        home.setRenderEffect(if (r < 0.5f) null else RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP))
        // the wallpaper blurs on the same curve as Home, without the Apps screen's dark dim
        background.set(BackgroundController.Kind.HOME_SEARCH, e * e * (3f - 2f * e))
    }

    fun clearSearchLook(dock: View) {
        home.translationY = 0f; home.alpha = 1f
        dock.translationY = 0f
        home.setRenderEffect(null)
        background.set(BackgroundController.Kind.NONE, 0f)
    }

    companion object {
        /** How far Home sits back in search's own backdrop (drawer-opened search's scale, still read by [AppsSearch]). */
        const val LIFT_SINK = 0.07f
        /** How far Home slides down under search (measured from iOS). */
        private const val SEARCH_TRAVEL_DP = 56f
    }
}
