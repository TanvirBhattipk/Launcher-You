package com.oneuiclone.home.ui

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.view.MotionEvent
import android.view.View
import android.view.animation.AnimationUtils
import android.widget.ScrollView
import androidx.dynamicanimation.animation.FloatValueHolder
import androidx.dynamicanimation.animation.SpringAnimation
import androidx.dynamicanimation.animation.SpringForce
import com.oneuiclone.home.device.DeviceProfile
import kotlin.math.abs
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sqrt
import android.graphics.Rect
import kotlin.math.roundToInt
/**
 * The Apps screen's list, with its own stretch overscroll (drawn here, not by the system's EdgeEffect, so a tap is
 * never swallowed by a stretch that has only just settled): the list stretches when you pull past the bottom, and
 * when a fling arrives at either end. There is no touch stretch at the top: a swipe down that starts with the list at
 * its top drags the whole Apps screen closed under the finger (Launcher). The stretch scales the list away from the
 * edge that is pulled, and springs back when the finger lets go.
 */
@SuppressLint("ViewConstructor")
class DrawerScrollView(context: Context, private val dp: DeviceProfile) : ScrollView(context) {

    private val maxStretch = 0.15f
    private val reach = dp.dp(400f)                             // pull (px) at which most of the stretch has been reached
    private val maxPull = dp.dp(220f)
    private val topFlingPull = dp.dp(80f)                       // fixed top-fling stretch: bigger = stronger (try 50f to 110f)
    private val topSheetShift = 0.20f                           // how much of the top bounce the icons dip (0 = only they stretch)
    private val stiffness = 200f
    private val damping = 2f * 0.8f * sqrt(stiffness)

    /** > 0: pulled down at the top (fling); < 0: pulled up at the bottom (px of finger travel). */
    private var pull = 0f
    private var vel = 0f
    private var touching = false
    private var running = false
    private var last = 0L
    private val tick = Runnable { step() }

    /** Called on every stretch frame with the dip (px) of the icons and the stretch (0…maxStretch), so views sitting on the sheet (the search bar) move with it. */
    var onStretch: ((dip: Float, stretch: Float) -> Unit)? = null
    private var stretchReported = false

    /**
     * The handle and the search bar (views on the sheet above the list, sharing its parent). When this is set, the stretch of a
     * fling arriving at the top is the Pixel launcher's (measured from its recording): the whole sheet scales together, up to
     * the same amount as the bottom's stretch ([TOP_GAIN]), vertically, about the top of the parent, so the handle, the bar and
     * the icons spread apart as one and settle back without a bounce. [onStretch] is not called for it. Empty (the default) keeps the old icons-only dip.
     */
    var sheetViews: List<View> = emptyList()
    /** The top stretch (0 = none) for what is drawn rather than a view: the sheet's handle ([SheetPanel.handleStretch]). */
    var onTopStretch: ((Float) -> Unit)? = null
    private var sheetMoved = false

    // the scrollbar, as in the Pixel launcher: a faint track and a fixed-length rounded thumb, flush with the right edge, always shown
    private val thumbW = dp.dp(8f)
    private val trackW = dp.dp(6f)
    private val thumbH = dp.dp(60f)
    /** Gap (px) between the track's end and the bottom of this view (the navigation bar's inset and a little more). */
    var trackBottomInset = dp.dp(28f)
    private val thumbPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xD9FFFFFF.toInt() }
    private val trackPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x1A000000 }
    private val bar = RectF()
    /** Called while the scrollbar thumb is held: (true, position 0…1), and (false, 0) when it is let go. */
var onBarDrag: ((active: Boolean, fraction: Float) -> Unit)? = null
var draggingBar = false
    private set
private var grabDy = 0f

private fun scrollRange(): Int {
    val c = getChildAt(0) ?: return 0
    return c.height - (height - paddingTop - paddingBottom)
}
private fun trackH() = height - trackBottomInset
private fun thumbTopView(range: Int) = (trackH() - thumbH) * (scrollY.toFloat() / range).coerceIn(0f, 1f)

private fun hitsThumb(ev: MotionEvent): Boolean {
    if (alpha < 0.5f) return false
    val range = scrollRange()
    if (range <= 0 || trackH() <= thumbH) return false
    if (ev.x < width - dp.dp(36f)) return false
    val t = thumbTopView(range)
    val slop = dp.dp(12f)
    return ev.y >= t - slop && ev.y <= t + thumbH + slop
}

private fun reportBar() {
    val range = scrollRange()
    onBarDrag?.invoke(true, if (range > 0) (scrollY.toFloat() / range).coerceIn(0f, 1f) else 0f)
}

/** Keep the back gesture off the thumb: the exclusion follows it as it moves. */
private fun updateExclusion() {
    val range = scrollRange()
    if (range <= 0 || trackH() <= thumbH || width == 0) { systemGestureExclusionRects = emptyList(); return }
    val t = thumbTopView(range)
    val slop = dp.dp(12f)
    systemGestureExclusionRects = listOf(
        Rect((width - dp.dp(36f)).toInt(), (t - slop).toInt().coerceAtLeast(0), width, (t + thumbH + slop).toInt())
    )
}

override fun onScrollChanged(l: Int, t: Int, oldl: Int, oldt: Int) {
    super.onScrollChanged(l, t, oldl, oldt)
    updateExclusion()
}

override fun onLayout(changed: Boolean, l: Int, t: Int, r: Int, b: Int) {
    super.onLayout(changed, l, t, r, b)
    updateExclusion()
}

private fun handleBarTouch(ev: MotionEvent): Boolean {
    when (ev.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            touching = true
            landAnim?.cancel()
            if (pull != 0f) { pull = 0f; vel = 0f; applyStretch() }
            super.onTouchEvent(ev)                       // stops a fling that is still running
            draggingBar = true
            parent?.requestDisallowInterceptTouchEvent(true)
            grabDy = ev.y - thumbTopView(scrollRange())
            reportBar()
        }
        MotionEvent.ACTION_MOVE -> {
            val range = scrollRange()
            val travel = trackH() - thumbH
            if (range > 0 && travel > 0f) {
                val f = ((ev.y - grabDy) / travel).coerceIn(0f, 1f)
                scrollTo(0, (f * range).roundToInt())
            }
            reportBar()
        }
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
            draggingBar = false
            touching = false
            val c = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
            super.onTouchEvent(c); c.recycle()
            parent?.requestDisallowInterceptTouchEvent(false)
            onBarDrag?.invoke(false, 0f)
        }
    }
    return true
}

    init {
        overScrollMode = OVER_SCROLL_NEVER                      // the stretch is drawn below
    }

override fun onInterceptTouchEvent(ev: MotionEvent): Boolean {
    if (ev.actionMasked == MotionEvent.ACTION_DOWN && hitsThumb(ev)) return true
    return super.onInterceptTouchEvent(ev)
}

@SuppressLint("ClickableViewAccessibility")
override fun onTouchEvent(ev: MotionEvent): Boolean {
    if (draggingBar || (ev.actionMasked == MotionEvent.ACTION_DOWN && hitsThumb(ev))) return handleBarTouch(ev)
    when (ev.actionMasked) {
        MotionEvent.ACTION_DOWN -> {
            touching = true
            landAnim?.cancel()
            if (pull > 0f) { pull = 0f; vel = 0f; applyStretch() }
        }
        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> { touching = false; start() }
    }
    return super.onTouchEvent(ev)
}
    override fun overScrollBy(
        deltaX: Int, deltaY: Int, scrollX: Int, scrollY: Int, scrollRangeX: Int, scrollRangeY: Int,
        maxOverScrollX: Int, maxOverScrollY: Int, isTouchEvent: Boolean,
    ): Boolean {
        if (isTouchEvent) {
            // only the bottom stretches under the finger; at the top the list just stops
            if (scrollY >= scrollRangeY && (deltaY > 0 || pull < 0f)) pull = min(0f, pull - deltaY)
            pull = pull.coerceIn(-maxPull, 0f)
            if (pull != 0f) { vel = 0f; applyStretch() }
        } else {
            // a fling arriving at the bottom stretches it
            val over = scrollY + deltaY - scrollRangeY
            if (over > 0 && scrollRangeY > 0) {
                pull = (pull - over * 3.5f).coerceIn(-maxPull, 0f)
                vel = 0f
                applyStretch()
                start()
            }
            // ... and one arriving at the top bounces too (a finger pulling down there still closes the drawer)
            val overTop = scrollY + deltaY
            if (overTop < 0 && scrollRangeY > 0 && pull == 0f) {
                pull = topFlingPull                      // the same stretch for a small flick and a big one
                vel = 0f
                applyStretch()
                start()
            }
        }
        return super.overScrollBy(deltaX, deltaY, scrollX, scrollY, scrollRangeX, scrollRangeY, maxOverScrollX, maxOverScrollY, isTouchEvent)
    }

    private fun start() {
        if (running || touching) return
        running = true
        last = AnimationUtils.currentAnimationTimeMillis()
        postOnAnimation(tick)
    }

    private fun step() {
        if (touching) { running = false; return }
        val now = AnimationUtils.currentAnimationTimeMillis()
        val dt = ((now - last).coerceIn(1L, 32L)) / 1000f
        last = now
        val before = pull
        vel += (-stiffness * pull - damping * vel) * dt
        pull += vel * dt
        if (before != 0f && before * pull < 0f) { pull = 0f; vel = 0f }   // settles without swinging past rest: no bounce
        if (abs(pull) < 0.4f && abs(vel) < 10f) {
            pull = 0f; vel = 0f; running = false
            applyStretch()
            return
        }
        applyStretch()
        postOnAnimation(tick)
    }

    private fun applyStretch() {
        val c = getChildAt(0) ?: return
        if (pull == 0f) {
            c.scaleY = 1f; c.translationY = 0f
            resetSheet()
            if (stretchReported) { stretchReported = false; onStretch?.invoke(0f, 0f) }
            return
        }
        val s = maxStretch * (1f - exp(-abs(pull) / reach))
        if (pull > 0f && sheetViews.isNotEmpty()) {
            val k = s * TOP_GAIN                  // the same subtle stretch as the bottom's
            // the list scales about the parent's top (in the child's own coordinates, which scroll with it)
            c.pivotY = (scrollY - top).toFloat()
            c.scaleY = 1f + k
            c.translationY = 0f
            // the handle and the bar: scaled about their own middle and moved by the same linear map, so it is one stretch
            for (v in sheetViews) {
                v.pivotY = v.height / 2f
                v.scaleY = 1f + k
                v.translationY = k * (v.top + v.height / 2f)
            }
            sheetMoved = true
            onTopStretch?.invoke(k)
            return
        }
        resetSheet()
        c.pivotY = if (pull > 0f) scrollY.toFloat() else (scrollY + height).toFloat()
        c.scaleY = 1f + s
        val dip = if (pull > 0f) pull * topSheetShift else 0f
        c.translationY = dip                  // only the icons dip; the sheet's background stays put
        stretchReported = true
        onStretch?.invoke(dip, if (pull > 0f) s else 0f)   // the search bar follows (see Launcher)
    }

override fun onDrawForeground(canvas: Canvas) {
    super.onDrawForeground(canvas)
    val range = scrollRange()
    if (range <= 0) return
    val trackTop = scrollY.toFloat()
    val trackH = trackH().toFloat()
    if (trackH <= thumbH) return
    val right = width.toFloat()
    val mid = right - thumbW / 2f
    bar.set(mid - trackW / 2f, trackTop, mid + trackW / 2f, trackTop + trackH)
    canvas.drawRoundRect(bar, trackW / 2f, trackW / 2f, trackPaint)
    val top = trackTop + (trackH - thumbH) * (scrollY.toFloat() / range).coerceIn(0f, 1f)
    bar.set(right - thumbW, top, right, top + thumbH)
    thumbPaint.color = if (SheetStyle.night(context)) 0xD9FFFFFF.toInt() else 0x8C3C3C43.toInt()
    canvas.drawRoundRect(bar, thumbW / 2f, thumbW / 2f, thumbPaint)
}

    private fun resetSheet() {
        if (!sheetMoved) return
        sheetMoved = false
        onTopStretch?.invoke(0f)
        for (v in sheetViews) { v.scaleY = 1f; v.translationY = 0f }
    }

    /** Drop any stretch at once (the list is leaving, or its content is being rebuilt). */
    fun resetPull() {
        landAnim?.cancel()
        removeCallbacks(tick); running = false
        pull = 0f; vel = 0f
        applyStretch()
    }

    private var landAnim: SpringAnimation? = null

    /** The drawer landed: the icons and the search bar are kicked up by the finger's release speed, then spring back. The sheet stays put. */
    fun playLandStretch(releaseVelPxPerSec: Float) {
        if (touching || pull != 0f) return
        val c = getChildAt(0) ?: return
        landAnim?.cancel()
        val kick = releaseVelPxPerSec.coerceIn(dp.dp(LAND_MIN_KICK_DP), dp.dp(LAND_MAX_KICK_DP)) * LAND_VEL_GAIN
        landAnim = SpringAnimation(FloatValueHolder(0f)).apply {
            spring = SpringForce(0f).apply {
                stiffness = LAND_STIFFNESS
                dampingRatio = LAND_DAMPING
            }
            setStartVelocity(-kick)                          // negative = up
            setMinimumVisibleChange(1f)
            addUpdateListener { _, value, _ ->
                val v = value.coerceAtMost(0f)               // only ever up, never dips below the resting place
                c.translationY = v
                stretchReported = true
                onStretch?.invoke(v * LAND_BAR_RATIO, 0f)    // the search bar rises with the icons
            }
            addEndListener { _, _, _, _ ->
                if (pull == 0f) {
                    c.translationY = 0f
                    if (stretchReported) { stretchReported = false; onStretch?.invoke(0f, 0f) }
                }
            }
            start()
        }
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(tick); running = false
        landAnim?.cancel()
        resetSheet()
        super.onDetachedFromWindow()
    }

    private companion object {
        const val TOP_GAIN = 1f             // 1 = exactly the bottom's stretch (about 2.7 % at the top fling); raise for more
        const val LAND_BAR_RATIO = 1.1f     // the search bar rises this much more than the icons
        const val LAND_STIFFNESS = 900f     // higher = faster stretch
        const val LAND_DAMPING = 1f         // lower = more bounce, higher = settles quicker
        const val LAND_VEL_GAIN = 1.56f     // how strongly the release speed becomes the stretch
        const val LAND_MIN_KICK_DP = 300f   // the smallest kick (slow release or tap), in dp/s
        const val LAND_MAX_KICK_DP = 900f   // the biggest kick (hard flick), in dp/s
    }
}
