package com.oneuiclone.home.ui

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.ScrollView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import kotlin.math.abs

/**
 * The Apps screen's list with Pixel Launcher's overscroll: instead of a glow, the content is pulled past the end
 * with rubber-band resistance and a spring brings it back on release. A fling that runs into an end hands its speed
 * to the same spring, so the list bounces off it.
 *
 * It works from the touch stream and the scroll position, not from the framework's own overscroll, so it doesn't
 * depend on [overScrollMode] (leave it NEVER: no glow, no framework stretch). Only the child is translated, never
 * the ScrollView, so the list's own alpha / translation animations in Launcher (search open and close) don't fight it.
 */
class SpringScrollView(context: Context) : ScrollView(context) {

    /** Furthest the content can be pulled, as a fraction of the list's height. */
    var maxPullFraction = 0.28f
    /** Spring stiffness / damping for the return. Damping below 1 gives a small overshoot after a fling. */
    var stiffness = 350f
    var dampingRatio = 0.8f
    /** How much of a fling's speed the end absorbs into the bounce. */
    var flingAbsorb = 0.35f

    /** Finger distance past the end, signed like the translation (>0 pulled down at the top, <0 up at the bottom). */
    private var raw = 0f
    private var spring: SpringAnimation? = null

    private var flinging = false
    private var flingV = 0f
    private var lastScrollTime = 0L

    private var lastY = 0f
    private var downY = 0f
    /** The touch began part way down the list: only then can it pull the top (from the top, a pull down goes Home). */
    private var midListStart = false
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private val maxPull get() = (height * maxPullFraction).coerceAtLeast(1f)
    private val content: View? get() = if (childCount > 0) getChildAt(0) else null
    private val range get() = ((content?.height ?: 0) - height).coerceAtLeast(0)

    private fun spring(): SpringAnimation? {
        spring?.let { return it }
        val c = content ?: return null
        return SpringAnimation(c, DynamicAnimation.TRANSLATION_Y, 0f).also { spring = it }
    }

    /** iOS-style rubber band: the content follows the finger less and less the further it goes. */
    private fun damp(r: Float): Float {
        val d = maxPull
        return Math.signum(r) * d * (1f - 1f / (0.55f * abs(r) / d + 1f))
    }

    /** Inverse of [damp], so a touch that lands on a moving bounce picks up from where the content is. */
    private fun undamp(t: Float): Float {
        val d = maxPull
        val f = (abs(t) / d).coerceAtMost(0.98f)
        return Math.signum(t) * d * (1f / (1f - f) - 1f) / 0.55f
    }

    private fun applyPull() { content?.translationY = damp(raw) }

    private fun springBack(velocity: Float = 0f) {
        val s = spring() ?: return
        val c = content ?: return
        raw = 0f
        if (c.translationY == 0f && velocity == 0f) return
        s.spring.stiffness = stiffness
        s.spring.dampingRatio = dampingRatio
        s.setMinValue(-maxPull).setMaxValue(maxPull)
        s.setStartVelocity(velocity)
        s.start()
    }

    /** Drop any pull at once (the list is leaving, or its content is being rebuilt). */
    fun resetPull() {
        spring?.cancel()
        raw = 0f
        flinging = false
        content?.translationY = 0f
    }

    /**
     * The finger moved [dy] (>0 = up, scrolling the list down). Returns true while the content is being pulled, so the
     * list itself should not also scroll with this move.
     */
    private fun pull(dy: Float, pastSlop: Boolean): Boolean {
        if (dy == 0f) return raw != 0f
        if (raw != 0f) {
            val next = raw - dy
            raw = if (next * raw > 0f) next else 0f     // back at the end: the list takes over from the next move
            applyPull()
            return raw != 0f
        }
        if (!pastSlop || range <= 0) return false
        val atBottom = !canScrollVertically(1)
        val atTop = !canScrollVertically(-1)
        if ((dy > 0f && atBottom) || (dy < 0f && atTop && midListStart)) {
            raw = -dy
            applyPull()
        }
        return false                                    // this first move still goes to the list (it can't scroll)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                spring?.cancel()
                flinging = false
                lastY = ev.rawY; downY = ev.rawY
                midListStart = scrollY > 0
                raw = content?.translationY?.let { if (it != 0f) undamp(it) else 0f } ?: 0f
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> lastY = ev.rawY
            MotionEvent.ACTION_MOVE -> if (ev.pointerCount == 1) {
                val dy = lastY - ev.rawY
                lastY = ev.rawY
                if (pull(dy, abs(ev.rawY - downY) > slop)) return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                val handled = super.dispatchTouchEvent(ev)
                if (raw != 0f) springBack()
                return handled
            }
        }
        return super.dispatchTouchEvent(ev)
    }

    override fun fling(velocityY: Int) {
        flinging = true
        super.fling(velocityY)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        val before = flingV                              // the previous frame's speed: this one is cut short at the end
        val now = SystemClock.uptimeMillis()
        val dt = now - lastScrollTime
        flingV = if (dt in 1..64) (t - oldt) * 1000f / dt else 0f
        lastScrollTime = now
        if (!flinging) return
        if (abs(flingV) < 150f && abs(before) < 150f) { flinging = false; return }
        val r = range
        if ((t <= 0 && oldt > 0) || (r > 0 && t >= r && oldt < r)) {
            flinging = false
            springBack(-maxOf(abs(before), abs(flingV)) * Math.signum(if (t <= 0) -1f else 1f) * flingAbsorb)
        }
    }
}
