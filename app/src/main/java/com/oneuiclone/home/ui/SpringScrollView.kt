package com.oneuiclone.home.ui

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.View
import android.widget.ScrollView
import androidx.dynamicanimation.animation.DynamicAnimation
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * The Apps screen's list with Pixel Launcher's overscroll: instead of a glow, the content is pulled past the edge
 * with rubber-band resistance and a spring brings it back on release. A fling that runs into an edge hands its
 * speed to the same spring, so the list bounces off the end.
 *
 * Only the child is translated (never the ScrollView itself), so the list's own alpha / translation animations in
 * Launcher (search open and close) don't fight it. Leave [overScrollMode] at NEVER: the framework's glow and its own
 * overscroll stay off and this class does all of it.
 */
class SpringScrollView(context: Context) : ScrollView(context) {

    /** Furthest the content can be pulled, as a fraction of the list's height. */
    var maxPullFraction = 0.22f
    /** Spring stiffness / damping for the return. Damping below 1 gives a small overshoot after a fling. */
    var stiffness = 320f
    var dampingRatio = 0.82f
    /** How much of a fling's speed the edge absorbs into the bounce. */
    var flingAbsorb = 0.18f

    /** Finger distance past the edge, signed like the translation (>0 pulled down at the top, <0 up at the bottom). */
    private var raw = 0f
    private var spring: SpringAnimation? = null
    private var flingBounced = false
    private var flingV = 0f
    private var lastScrollTime = 0L

    private val maxPull get() = (height * maxPullFraction).coerceAtLeast(1f)
    private val content: View? get() = if (childCount > 0) getChildAt(0) else null

    private fun spring(): SpringAnimation? {
        spring?.let { return it }
        val c = content ?: return null
        return SpringAnimation(c, DynamicAnimation.TRANSLATION_Y, 0f).also {
            it.spring = SpringForce(0f)
            spring = it
        }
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

    private fun applyPull() {
        content?.translationY = damp(raw)
    }

    private fun springBack(velocity: Float = 0f) {
        val s = spring() ?: return
        val c = content ?: return
        if (c.translationY == 0f && velocity == 0f) { raw = 0f; return }
        s.spring.stiffness = stiffness
        s.spring.dampingRatio = dampingRatio
        s.setMinValue(-maxPull).setMaxValue(maxPull)
        s.setStartVelocity(velocity)
        s.start()
        raw = 0f
    }

    /** Drop any pull at once (the list is leaving, or its content is being rebuilt). */
    fun resetPull() {
        spring?.cancel()
        raw = 0f
        content?.translationY = 0f
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            spring?.cancel()
            flingBounced = false
            raw = content?.translationY?.let { if (it != 0f) undamp(it) else 0f } ?: 0f
        }
        val handled = super.dispatchTouchEvent(ev)
        if (ev.actionMasked == MotionEvent.ACTION_UP || ev.actionMasked == MotionEvent.ACTION_CANCEL) {
            if (raw != 0f) springBack()
        }
        return handled
    }

    override fun fling(velocityY: Int) {
        flingBounced = false
        super.fling(velocityY)
    }

    override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
        super.onScrollChanged(l, t, oldl, oldt)
        // the list's own speed, frame to frame, to hand to the spring if a fling reaches an end
        val now = SystemClock.uptimeMillis()
        val dt = now - lastScrollTime
        flingV = if (dt in 1..64) (t - oldt) * 1000f / dt else 0f
        lastScrollTime = now
    }

    override fun overScrollBy(
        deltaX: Int, deltaY: Int, scrollX: Int, scrollY: Int,
        scrollRangeX: Int, scrollRangeY: Int, maxOverScrollX: Int, maxOverScrollY: Int, isTouchEvent: Boolean,
    ): Boolean {
        fun plain(dy: Int) = super.overScrollBy(
            deltaX, dy, scrollX, scrollY, scrollRangeX, scrollRangeY, maxOverScrollX, maxOverScrollY, isTouchEvent)

        val range = scrollRangeY
        if (range <= 0 || deltaY == 0) return plain(deltaY)

        if (isTouchEvent) {
            var d = deltaY
            if (raw != 0f) {
                // already pulled: the finger moves the content back first
                val next = raw - d
                if (next * raw > 0f) { raw = next; applyPull(); return true }
                d = (d - raw).roundToInt()          // crossed back through the edge: the rest scrolls the list
                raw = 0f
                applyPull()
            }
            val target = scrollY + d
            val over = when { target < 0 -> target; target > range -> target - range; else -> 0 }
            if (over == 0) return plain(d)
            plain(d - over)                      // scroll what's left up to the edge, the rest is the pull
            raw = -over.toFloat()
            applyPull()
            return true
        }

        // fling: the first frame that runs past an end becomes a bounce
        val target = scrollY + deltaY
        val hitEdge = target < 0 || target > range
        if (hitEdge && !flingBounced && raw == 0f && spring?.isRunning != true) {
            flingBounced = true
            springBack(-flingV * flingAbsorb)
        }
        return plain(deltaY)
    }
}
