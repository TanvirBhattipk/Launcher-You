package com.oneuiclone.home.ui

import android.content.Context
import android.os.SystemClock
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.widget.ScrollView
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import kotlin.math.abs

/**
 * App Search's scrolling column with an overscroll *stretch* at both ends. The content is pulled past the end with
 * rubber-band resistance (it grows a little taller as it goes, like Android's stretch effect, instead of a glow) and a
 * spring brings it back on release. A fling that runs into an end hands its speed to the same spring.
 *
 * Pulled far enough (or flung hard enough) at the top or the bottom it hands over to its owner: [onPullRelease] decides
 * whether that closes search (a pull down at the top) or goes on to the Apps screen (a pull up at the bottom). Only the
 * child is transformed, never the ScrollView, so the owner's own alpha / scale animations don't fight the stretch.
 */
class SearchScrollView(context: Context) : ScrollView(context) {

    /** Furthest the content can be pulled, as a fraction of the view's height. */
    var maxPullFraction = 0.30f
    /** How much taller the content grows at the furthest pull (0.10 = 10 %). */
    var stretchAmount = 0.10f
    var stiffness = 320f
    var dampingRatio = 0.78f
    var flingAbsorb = 0.30f

    /** The owner's own stretch (the landing of the open animation), added to the finger's; >0 stretches downwards. */
    var extraStretch = 0f
        set(v) { if (field != v) { field = v; applyPull() } }

    /** Called with the damped pull in px as it changes: >0 pulled down at the top, <0 pulled up at the bottom. */
    var onPull: ((Float) -> Unit)? = null
    /** The finger let go with [raw] px of pull (same sign) at [velocity] px/s (>0 moving down). True: the owner took over. */
    var onPullRelease: ((raw: Float, velocity: Float) -> Boolean)? = null
    /** The finger began dragging the column (the keyboard should step aside). */
    var onDragStart: (() -> Unit)? = null

    private val holder = FloatValueHolder(0f)
    private val spring = SpringAnimation(holder).apply {
        addUpdateListener { _, v, _ -> pull = v; applyPull() }
        addEndListener { _, canceled, _, _ -> if (!canceled) { pull = 0f; applyPull() } }
    }
    /** Finger distance past the end (signed like the pull). */
    private var raw = 0f
    /** Damped pull in px actually shown. */
    private var pull = 0f

    private var lastY = 0f
    private var downY = 0f
    private var dragging = false
    private var tracker: VelocityTracker? = null
    private var flinging = false
    private var flingV = 0f
    private var lastScrollTime = 0L
    private val slop = ViewConfiguration.get(context).scaledTouchSlop

    private val maxPull get() = (height * maxPullFraction).coerceAtLeast(1f)
    private val content: View? get() = if (childCount > 0) getChildAt(0) else null
    private val range get() = ((content?.height ?: 0) + paddingTop + paddingBottom - height).coerceAtLeast(0)

    init {
        overScrollMode = OVER_SCROLL_NEVER          // no glow and no framework stretch: this view draws its own
        isVerticalScrollBarEnabled = false
        clipToPadding = false
        clipChildren = false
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
        val c = content ?: return
        val share = (abs(pull) / maxPull).coerceIn(0f, 1f)
        c.pivotX = c.width / 2f
        // pulled down at the top the content grows from its top edge; pulled up at the bottom, from its bottom edge
        c.pivotY = if (pull < 0f) c.height.toFloat() else 0f
        c.scaleY = 1f + stretchAmount * share + extraStretch
        c.translationY = pull * 0.55f
        onPull?.invoke(pull)
    }

    private fun springBack(velocity: Float = 0f) {
        spring.cancel()
        raw = 0f
        if (pull == 0f && velocity == 0f) return
        holder.value = pull
        spring.spring = SpringForce(0f).setStiffness(stiffness).setDampingRatio(dampingRatio)
        spring.setStartVelocity(velocity)
        spring.setMinimumVisibleChange(0.5f)
        spring.start()
    }

    /** Drop any pull at once (the list is leaving, or its content is being rebuilt). */
    fun resetPull() {
        spring.cancel()
        raw = 0f; pull = 0f; flinging = false
        applyPull()
    }

    /** True while the finger holds the column stretched past an end. */
    val isPulled get() = raw != 0f

    private fun movePull(dy: Float, pastSlop: Boolean): Boolean {
        if (dy == 0f) return raw != 0f
        if (raw != 0f) {
            val next = raw - dy
            raw = if (next * raw > 0f) next else 0f        // back at the end: the list takes over from the next move
            pull = damp(raw)
            applyPull()
            return raw != 0f
        }
        if (!pastSlop) return false
        val atTop = !canScrollVertically(-1)
        val atBottom = !canScrollVertically(1)
        if ((dy < 0f && atTop) || (dy > 0f && atBottom)) {
            raw = -dy
            pull = damp(raw)
            applyPull()
        }
        return false                                        // this first move still goes to the list (it can't scroll)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        when (ev.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                spring.cancel()
                flinging = false
                lastY = ev.rawY; downY = ev.rawY
                dragging = false
                tracker?.recycle(); tracker = VelocityTracker.obtain()
                raw = if (pull != 0f) undamp(pull) else 0f
            }
            MotionEvent.ACTION_POINTER_DOWN, MotionEvent.ACTION_POINTER_UP -> lastY = ev.rawY
            MotionEvent.ACTION_MOVE -> if (ev.pointerCount == 1) {
                val dy = lastY - ev.rawY
                lastY = ev.rawY
                tracker?.addMovement(ev)
                val past = abs(ev.rawY - downY) > slop
                if (past && !dragging) { dragging = true; onDragStart?.invoke() }
                if (movePull(dy, past)) return true
            }
            MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                tracker?.addMovement(ev)
                tracker?.computeCurrentVelocity(1000)
                val v = tracker?.yVelocity ?: 0f
                tracker?.recycle(); tracker = null
                val handled = super.dispatchTouchEvent(ev)
                val r = raw
                val flickDown = v > FLICK_V && !canScrollVertically(-1)
                val flickUp = v < -FLICK_V && !canScrollVertically(1)
                if (ev.actionMasked == MotionEvent.ACTION_UP && (r != 0f || flickDown || flickUp)) onPullRelease?.invoke(r, v)
                if (raw != 0f || pull != 0f) springBack()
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
        val before = flingV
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

    private companion object {
        /** A flick this fast (px/s) at an end hands over even without a long pull. */
        const val FLICK_V = 1800f
    }
}
