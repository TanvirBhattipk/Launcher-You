package com.oneuiclone.home.leftpage

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.app.Activity
import android.view.View
import android.widget.FrameLayout
import com.oneuiclone.home.motion.Easing
import com.oneuiclone.home.settings.Prefs
import com.oneuiclone.home.ui.BackgroundController
import com.oneuiclone.home.ui.PagedView
import kotlin.math.abs

/**
 * Coordinates Launchii's minus-one ("Left") page:
 * - [Prefs.LEFT_OFF]: disabled (page 0 keeps One UI's standard overscroll bounce)
 * - [Prefs.LEFT_DISCOVER]: Google Discover via [DiscoverOverlayClient], or [DiscoverSetupView] until the companion is installed
 * - [Prefs.LEFT_SKIPII]: native [SkipiiFeedView] backed by Skipii's `com.skipii.homefeed` IPC provider
 */
class LeftPageController(
    private val activity: Activity,
    private val leftLayer: FrameLayout,
    private val homeLayer: FrameLayout,
    private val background: BackgroundController,
    private val canOpenNow: () -> Boolean,
) : PagedView.LeftPageDelegate {

    private var mode = Prefs.LEFT_OFF
    private var topInset = 0
    private var bottomInset = 0

    // In-process left page state (Skipii or Discover setup card)
    private var skipiiView: SkipiiFeedView? = null
    private var discoverSetupView: DiscoverSetupView? = null
    private var inProcessProgress = 0f
    private var settleAnim: ValueAnimator? = null
    private var draggingDiscoverOverlay = false

    val discover: DiscoverOverlayClient = DiscoverOverlayClient(
        activity = activity,
        onScrollChanged = { p ->
            if (mode == Prefs.LEFT_DISCOVER) {
                applyDiscoverHomeShift(p)
            }
        },
        onStatusChanged = { ready ->
            if (mode == Prefs.LEFT_DISCOVER) {
                if (ready && inProcessProgress > 0f) {
                    // Companion just connected while user had the setup card open — close setup and show Discover!
                    setInProcessProgress(0f)
                    discover.openOverlay(animate = true)
                }
                discoverSetupView?.syncState()
            }
        },
    )

    val isOpen: Boolean
        get() = inProcessProgress > 0.01f || (mode == Prefs.LEFT_DISCOVER && discover.isOverlayOpen)

    val isActive: Boolean
        get() = isOpen || settleAnim?.isRunning == true || draggingDiscoverOverlay

    override val hasLeftPage: Boolean
        get() = mode != Prefs.LEFT_OFF && canOpenNow()

    fun setMode(newMode: String) {
        if (mode == newMode) {
            if (mode == Prefs.LEFT_DISCOVER) discover.setEnabled(true)
            return
        }
        close(animate = false)
        mode = newMode
        leftLayer.removeAllViews()
        leftLayer.visibility = View.GONE
        discover.setEnabled(mode == Prefs.LEFT_DISCOVER)
        if (mode == Prefs.LEFT_SKIPII) {
            ensureSkipiiView()
        } else if (mode == Prefs.LEFT_DISCOVER) {
            ensureDiscoverSetupView()
        }
    }

    fun applyInsets(top: Int, bottom: Int) {
        topInset = top
        bottomInset = bottom
        skipiiView?.applyInsets(top, bottom)
    }

    fun close(animate: Boolean = true) {
        if (mode == Prefs.LEFT_DISCOVER && discover.isOverlayOpen) {
            discover.closeOverlay(animate = animate)
        }
        if (inProcessProgress > 0f || settleAnim?.isRunning == true) {
            if (animate) animateInProcess(0f) else {
                settleAnim?.cancel()
                setInProcessProgress(0f)
            }
        }
    }

    fun onBack(): Boolean {
        if (!isOpen) return false
        close(animate = true)
        return true
    }

    // ---------------- PagedView.LeftPageDelegate ----------------

    override fun onLeftDragStart() {
        settleAnim?.cancel()
        if (mode == Prefs.LEFT_DISCOVER && discover.isReady) {
            draggingDiscoverOverlay = true
            discover.startScroll()
        } else {
            draggingDiscoverOverlay = false
            prepareActiveInProcessView()
        }
    }

    override fun onLeftDrag(progress: Float) {
        val p = progress.coerceIn(0f, 1f)
        if (draggingDiscoverOverlay) {
            discover.onScroll(p)
        } else {
            setInProcessProgress(p)
        }
    }

    override fun onLeftDragEnd(progress: Float, velocityPxPerSec: Float) {
        val p = progress.coerceIn(0f, 1f)
        if (draggingDiscoverOverlay) {
            draggingDiscoverOverlay = false
            discover.onScroll(p)
            discover.endScroll()
            val flingPx = 250f * activity.resources.displayMetrics.density
            if (velocityPxPerSec > flingPx && p < 0.5f) {
                discover.openOverlay(animate = true)
            }
            return
        }
        val flingPx = 250f * activity.resources.displayMetrics.density
        val open = when {
            velocityPxPerSec > flingPx -> true
            velocityPxPerSec < -flingPx -> false
            else -> p > 0.25f
        }
        animateInProcess(if (open) 1f else 0f)
    }

    override fun onLeftDragCancel() {
        if (draggingDiscoverOverlay) {
            draggingDiscoverOverlay = false
            discover.endScroll()
        } else {
            animateInProcess(0f)
        }
    }

    // ---------------- Lifecycle forwarding ----------------

    fun onStart() = discover.onStart()
    fun onResume() {
        CompanionInstaller.onResumed(activity)
        discover.onResume()
        discoverSetupView?.syncState()
        if (mode == Prefs.LEFT_SKIPII && inProcessProgress >= 0.99f) {
            skipiiView?.onPageShown()
        }
    }
    fun onPause() = discover.onPause()
    fun onStop() = discover.onStop()
    fun onAttachedToWindow() = discover.onAttachedToWindow()
    fun onDetachedFromWindow() = discover.onDetachedFromWindow()
    fun onConfigurationChanged() = discover.onConfigurationChanged()
    fun onUiModeChanged() {
        skipiiView?.onUiModeChanged()
        discoverSetupView?.syncState()
    }
    fun destroy() {
        settleAnim?.cancel()
        discover.destroy()
    }

    // ---------------- In-process slide plumbing ----------------

    private fun ensureSkipiiView(): SkipiiFeedView {
        val existing = skipiiView
        if (existing != null) {
            if (existing.parent !== leftLayer) {
                leftLayer.removeAllViews()
                leftLayer.addView(existing, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
            return existing
        }
        return SkipiiFeedView(
            context = activity,
            onSwipeBackStart = { settleAnim?.cancel() },
            onSwipeBackMove = { p -> setInProcessProgress(p) },
            onSwipeBackEnd = { p, vx ->
                val flingPx = 250f * activity.resources.displayMetrics.density
                val stayOpen = when {
                    vx < -flingPx -> false
                    vx > flingPx -> true
                    else -> p > 0.80f
                }
                animateInProcess(if (stayOpen) 1f else 0f)
            },
            onSwipeBackCancel = { animateInProcess(1f) },
        ).also { v ->
            v.applyInsets(topInset, bottomInset)
            skipiiView = v
            leftLayer.removeAllViews()
            leftLayer.addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
    }

    private fun ensureDiscoverSetupView(): DiscoverSetupView {
        val existing = discoverSetupView
        if (existing != null) {
            if (existing.parent !== leftLayer) {
                leftLayer.removeAllViews()
                leftLayer.addView(existing, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
            }
            existing.syncState()
            return existing
        }
        return DiscoverSetupView(
            context = activity,
            onRetryConnect = { discover.reconnect() },
            onSwipeBackStart = { settleAnim?.cancel() },
            onSwipeBackMove = { p -> setInProcessProgress(p) },
            onSwipeBackEnd = { p, vx ->
                val flingPx = 250f * activity.resources.displayMetrics.density
                val stayOpen = when {
                    vx < -flingPx -> false
                    vx > flingPx -> true
                    else -> p > 0.80f
                }
                animateInProcess(if (stayOpen) 1f else 0f)
            },
            onSwipeBackCancel = { animateInProcess(1f) },
        ).also { v ->
            discoverSetupView = v
            leftLayer.removeAllViews()
            leftLayer.addView(v, FrameLayout.LayoutParams(FrameLayout.LayoutParams.MATCH_PARENT, FrameLayout.LayoutParams.MATCH_PARENT))
        }
    }

    private fun prepareActiveInProcessView() {
        when (mode) {
            Prefs.LEFT_SKIPII -> {
                ensureSkipiiView().onPageShown()
            }
            Prefs.LEFT_DISCOVER -> {
                ensureDiscoverSetupView().syncState()
            }
        }
        leftLayer.visibility = View.VISIBLE
    }

    private fun setInProcessProgress(p: Float) {
        val clamped = p.coerceIn(0f, 1f)
        inProcessProgress = clamped
        val w = homeLayer.width.toFloat().coerceAtLeast(1f)
        if (clamped > 0f) {
            if (leftLayer.visibility != View.VISIBLE) leftLayer.visibility = View.VISIBLE
            leftLayer.translationX = (clamped - 1f) * w
            homeLayer.translationX = clamped * w
            homeLayer.alpha = (1f - clamped * 0.25f).coerceIn(0f, 1f)
            background.set(BackgroundController.Kind.LEFT_PAGE, clamped)
        } else {
            leftLayer.translationX = -w
            leftLayer.visibility = View.GONE
            homeLayer.translationX = 0f
            homeLayer.alpha = 1f
            if (background.current == BackgroundController.Kind.LEFT_PAGE) {
                background.set(BackgroundController.Kind.NONE, 0f)
            }
        }
    }

    private fun applyDiscoverHomeShift(p: Float) {
        val clamped = p.coerceIn(0f, 1f)
        val w = homeLayer.width.toFloat().coerceAtLeast(1f)
        homeLayer.translationX = clamped * w * 0.35f
        homeLayer.alpha = (1f - clamped * 0.65f).coerceIn(0f, 1f)
    }

    private fun animateInProcess(target: Float) {
        settleAnim?.cancel()
        val start = inProcessProgress
        if (abs(start - target) < 0.001f) {
            setInProcessProgress(target)
            if (target >= 1f && mode == Prefs.LEFT_SKIPII) skipiiView?.onPageShown()
            return
        }
        val duration = (220 + (abs(target - start) * 180)).toLong()
        settleAnim = ValueAnimator.ofFloat(start, target).apply {
            this.duration = duration
            interpolator = Easing.QUINT_OUT
            addUpdateListener { setInProcessProgress(it.animatedValue as Float) }
            addListener(object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animation: Animator) {
                    if (settleAnim === animation) settleAnim = null
                    setInProcessProgress(target)
                    if (target >= 1f && mode == Prefs.LEFT_SKIPII) skipiiView?.onPageShown()
                }
            })
            start()
        }
    }
}
