package com.oneuiclone.home.ui

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.graphics.RenderEffect
import android.graphics.Shader
import android.view.View
import android.view.ViewGroup
import com.oneuiclone.home.motion.Easing
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow

/**
 * HOME ⇄ APPS screen transition, ported from One UI Home (spec §3):
 *  - the screen being shown:  scale 0.94→1, alpha = ENTER(f), translationY ±86dp → 0
 *  - the screen being hidden: scale 1→0.94, alpha = 1−EXIT(f), translationY 0 → ∓86dp·f
 *  - release: fling if |v| > 1 px/ms, commit if fling or f > 0.4, reverse fling cancels,
 *    duration = max(100, 1200 / max(2, |v|·0.5) · max(0.2, remaining)), cubic / quintic (|v| > 10).
 *
 * Search from Home is not a state change: [searchLook] moves and blurs the live Home layer while [state] stays HOME,
 * so the Apps sheet never appears behind search.
 */
class StateController(
    private val home: View,
    private val apps: View,
    private val background: BackgroundController,
    private val transitionY: () -> Float,
) {
    enum class State { HOME, APPS }

    var state = State.HOME; private set
    var onStateChanged: ((State) -> Unit)? = null
    var onTransitionStart: ((toApps: Boolean) -> Unit)? = null

    private var anim: ValueAnimator? = null
    /** Progress of the current transition toward [target]. */
    private var f = 0f
    private var toApps = true
    val isTransitioning get() = anim?.isRunning == true || dragging
    private var dragging = false

    /** The drawer is nearly open (not for search crossfades): the list plays its landing lift, kicked by the swipe's speed (px/s). */
    var onDrawerLanded: ((releaseVelPxPerSec: Float) -> Unit)? = null
    private var landArmed = false
    private var landVel = 0f

    /**
     * A view held outside Home that still takes Home's growth and blur (not its fade) while the lift runs, so it goes
     * back with Home's content (Home's Search pill, pinned under the search).
     */
    var liftCompanion: View? = null

    /** Blur for [liftLook] (single views only); none on low-RAM phones. */
    private val liftBlur = if (home.context.getSystemService(android.app.ActivityManager::class.java).isLowRamDevice) 0f
        else home.resources.displayMetrics.density * 28f

    fun begin(towardApps: Boolean) {
        anim?.cancel()
        toApps = towardApps
        dragging = true
        apps.visibility = View.VISIBLE
        home.visibility = View.VISIBLE
        // composite cached layers while scaling/fading (no per-frame redraw of every icon)
        home.setLayerType(View.LAYER_TYPE_HARDWARE, null)
        onTransitionStart?.invoke(towardApps)
    }

    /** Raw finger progress (no interpolation while dragging, like gotoScreenWithAnimation(ongoing=false)). */
    fun drag(progress: Float) {
        apply(progress.coerceIn(0f, 1f))
    }

    /**
     * @param velocity Samsung-px/ms, positive toward the target screen.
     */
    fun release(velocity: Float) {
        dragging = false
        val isFling = abs(velocity) > 1f
        val reverseFling = isFling && velocity < 0f
        val commit = (isFling || f > 0.4f) && !reverseFling
        val remaining = if (commit) 1f - f else f
        val duration = max(100L, ((1200f / max(2f, abs(velocity) * 0.5f)) * max(0.2f, remaining)).toLong())
        val interp = if (abs(velocity) > 10f) Easing.QUINT_OUT else Easing.CUBIC_OUT
        landArmed = commit && toApps
        landVel = if (landArmed) maxOf(velocity, 0f) * 1000f else 0f     // the finger's real speed, for the landing lift
        animateTo(if (commit) 1f else 0f, duration, interp)
    }

    fun goTo(target: State, duration: Long = if (target == State.APPS) APPS_OPEN_MS else 380L) {
        if (target == state && anim?.isRunning != true && !dragging) return
        if (anim?.isRunning == true && (target == State.APPS) == toApps) return
        if (anim?.isRunning == true) {
            // turned around mid-way: run the same transition back from where it is (no restart, no blink)
            animateTo(0f, max(100L, (duration * f).toLong()), Easing.CUBIC_OUT)
            return
        }
        begin(target == State.APPS)
        dragging = false
        f = 0f
        landArmed = target == State.APPS && duration == APPS_OPEN_MS   // a button / tap open
        landVel = 0f
        animateTo(1f, duration, Easing.CUBIC_OUT)
    }

    /** Ends a driven transition where it is: [committed] = reached the screen it was heading for. */
    fun settle(committed: Boolean) {
        anim?.cancel()
        dragging = false
        apply(if (committed) 1f else 0f)
        finish(committed)
    }

    /**
     * The Lift-Off look on a single view at [g] (0 = as it is, 1 = gone): it grows toward the viewer, blurs and is
     * faded out by [goneBy]. Undo it with [clearLiftLook].
     */
    fun liftLook(v: View, g: Float, goneBy: Float) {
        val e = 1f - (1f - g).pow(2.2f)
        v.scaleX = 1f + LIFT_SCALE * e; v.scaleY = v.scaleX
        v.alpha = 1f - (g / goneBy).coerceIn(0f, 1f)
        val r = liftBlur * e
        v.setRenderEffect(if (r < 0.5f) null else RenderEffect.createBlurEffect(r, r, Shader.TileMode.CLAMP))
    }

    fun clearLiftLook(v: View) {
        v.scaleX = 1f; v.scaleY = 1f; v.alpha = 1f
        v.setRenderEffect(null)
    }

    fun setImmediate(target: State) {
        anim?.cancel()
        toApps = target == State.APPS
        apply(1f)
        finish(true)
    }

    private fun animateTo(end: Float, duration: Long, interp: android.view.animation.Interpolator) {
        anim?.cancel()
        val start = f
        anim = ValueAnimator.ofFloat(start, end).apply {
            this.duration = duration
            interpolator = interp
            addUpdateListener {
                val v = it.animatedValue as Float
                apply(v)
                if (landArmed && end >= 1f && v >= LAND_TRIGGER) { landArmed = false; onDrawerLanded?.invoke(landVel) }
            }
            addListener(object : AnimatorListenerAdapter() {
                var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) { if (!cancelled) finish(end >= 1f) }
            })
            start()
        }
    }

    private fun finish(committed: Boolean) {
        val newState = if (committed) (if (toApps) State.APPS else State.HOME) else (if (toApps) State.HOME else State.APPS)
        val showApps = newState == State.APPS
        home.setLayerType(View.LAYER_TYPE_NONE, null)
        apps.setLayerType(View.LAYER_TYPE_NONE, null)
        home.setRenderEffect(null)
        liftCompanion?.setRenderEffect(null)
        // settle exactly
        setScreen(apps, showApps)
        setHomeBehind(showApps)
        background.set(BackgroundController.Kind.APPS, if (showApps) 1f else 0f)
        f = 0f
        if (newState != state) {
            state = newState
        }
        onStateChanged?.invoke(state)
    }

    private fun setScreen(v: View, shown: Boolean) {
        v.scaleX = 1f; v.scaleY = 1f; v.translationY = 0f
        v.alpha = if (shown) 1f else 0f
        v.visibility = if (shown) View.VISIBLE else View.INVISIBLE
    }

    /** Home stays on screen, sharp and slightly sunk, behind the open sheet. */
    private fun setHomeBehind(covered: Boolean) {
        setScreen(home, true)
        val s = if (covered) 1f - SINK_SCALE else 1f
        home.scaleX = s; home.scaleY = s
        liftCompanion?.let { it.scaleX = s; it.scaleY = s }
    }

    private fun apply(progress: Float) {
        f = progress
        // iOS-style modal sheet: it rides up from the bottom; Home stays sharp, sinks a little and dims behind it
        val g = if (toApps) f else 1f - f
        apps.scaleX = 1f; apps.scaleY = 1f; apps.alpha = 1f
        apps.translationY = apps.height * (1f - g)
        sinkHome(g)
        background.set(BackgroundController.Kind.APPS, g)
    }

    /** Home behind the sheet at [g] (0 = full size, 1 = sunk); never blurred or faded. */
    private fun sinkHome(g: Float) {
        val s = 1f - SINK_SCALE * g
        home.scaleX = s; home.scaleY = s
        home.translationY = 0f
        home.alpha = 1f
        home.setRenderEffect(null)
        liftCompanion?.let { it.scaleX = s; it.scaleY = s; it.setRenderEffect(null) }
    }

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

    /**
     * Search opened from the app drawer: the drawer (sheet and all) slides down and fades out early, and the Home
     * screen waiting behind it comes forward from its sunk size into the same [searchLook] as from Home.
     */
    fun drawerSearchLook(g: Float, dock: View, blurPx: Float, endAlpha: Float) {
        val e = g.coerceIn(0f, 1f)
        sinkHome(1f - e)
        searchLook(g, dock, blurPx, endAlpha)
        apps.translationY = home.translationY
        apps.transitionAlpha = 1f - (e / DRAWER_GONE_BY).coerceAtMost(1f)
        background.blend(BackgroundController.Kind.APPS, BackgroundController.Kind.HOME_SEARCH, e * e * (3f - 2f * e))
    }

    /** Ends [drawerSearchLook]: back to the drawer as it was, or (if Home is now the state) just undone. */
    fun clearDrawerSearchLook(dock: View) {
        apps.transitionAlpha = 1f
        dock.translationY = 0f
        if (state != State.APPS) return
        apps.translationY = 0f
        sinkHome(1f)
        background.set(BackgroundController.Kind.APPS, 1f)
    }

    fun clearSearchLook(dock: View) {
        home.translationY = 0f; home.alpha = 1f
        dock.translationY = 0f
        home.setRenderEffect(null)
        background.set(BackgroundController.Kind.NONE, 0f)
    }

    companion object {
        const val APPS_OPEN_MS = 320L
        /** The landing lift starts when the sheet is this far open (0..1). */
        const val LAND_TRIGGER = 0.97f
        /** How far Home sinks behind the sheet: not at all, Home stays full size. */
        const val SINK_SCALE = 0f
        /** How far Home recedes behind a search lift (share of its size). */
        const val LIFT_SINK = 0.07f
        const val LIFT_SCALE = 0.1f
        /** How far Home slides down under search (measured from iOS). */
        private const val SEARCH_TRAVEL_DP = 56f
        /** The drawer has faded out by this share of its opening into search. */
        private const val DRAWER_GONE_BY = 0.6f
    }
}
