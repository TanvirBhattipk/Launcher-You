package com.oneuiclone.home

/**
 * Decides whether Home appearing on screen is a fresh unlock straight to Home (so the unlock settle
 * animation should play) rather than returning from an app.
 *
 * Why this needs explicit state instead of a single boolean:
 * - Locking while an app covers Home still broadcasts ACTION_SCREEN_OFF (and later ACTION_USER_PRESENT).
 * - On Android 14+, a cached/frozen launcher behind an app can receive deferred ACTION_SCREEN_OFF and
 *   ACTION_USER_PRESENT broadcasts right as it unfreezes when the user closes the app back to Home.
 * - Closing an app via gesture or Home button runs playReturnAnimation() (clearing pendingReturnAnim)
 *   before onResume() checks settleOnUnlock().
 * - Locking on Home and unlocking directly into an app (e.g. a lock-screen notification or camera)
 *   leaves Home stopped without a return animation until the user closes that app via a home intent
 *   (or after the keyguard-dismiss grace window).
 */
internal class UnlockSettleGate(
    private val presentGraceMs: Long = DEFAULT_PRESENT_GRACE_MS,
    private val deferredDreamGraceMs: Long = DEFAULT_DEFERRED_DREAM_GRACE_MS,
) {
    companion object {
        /** A keyguard gone this long before Home shows was an unlock into something else (an app), not to Home. */
        const val DEFAULT_PRESENT_GRACE_MS = 2000L
        /** Ignore a deferred DREAMING_STARTED delivered right as Home unfreezes from behind an app. */
        const val DEFAULT_DEFERRED_DREAM_GRACE_MS = 1000L
    }

    /** True when the next Home appearance should play the unlock settle (once). */
    var armed: Boolean = false
        private set

    /**
     * A screen saver (dream) is up. It starts with the screen still on (a timeout while charging: in the car, on a
     * dock), so there's no SCREEN_OFF, and Home stops looking as if an app covered it. DREAMING_STARTED comes first.
     */
    var dreaming: Boolean = false
        private set

    /** True while Home is stopped because another app/activity covered it (not screen off, dream, or recreate). */
    var stoppedBehindApp: Boolean = false
        private set

    /** When the keyguard last went (USER_PRESENT, uptime); 0 since arming. */
    private var presentAt: Long = 0L

    /** When Home last returned from an app (guards against deferred DREAMING_STARTED on unfreeze). */
    private var returnedFromAppAt: Long = Long.MIN_VALUE

    /** Made while the screen is off or locked (recreated overnight): the unlock still settles in. */
    fun onInit(awake: Boolean) {
        if (!awake) {
            armed = true
            presentAt = 0L
        }
    }

    /** ACTION_SCREEN_OFF: arm only if Home wasn't already covered by an app and isn't already awake (deferred broadcast). */
    fun onScreenOff(awake: Boolean) {
        if (stoppedBehindApp || awake) return
        armed = true
        presentAt = 0L
    }

    /** ACTION_DREAMING_STARTED: arm only if Home wasn't behind an app (and not a deferred broadcast right on return). */
    fun onDreamingStarted(nowMs: Long) {
        dreaming = true
        if (stoppedBehindApp) return
        if (returnedFromAppAt != Long.MIN_VALUE && nowMs - returnedFromAppAt < deferredDreamGraceMs) return
        armed = true
        presentAt = 0L
    }

    /** ACTION_DREAMING_STOPPED. */
    fun onDreamingStopped() {
        dreaming = false
    }

    /** ACTION_USER_PRESENT: records unlock time and returns true if Home is currently resumed and should check settle. */
    fun onUserPresent(nowMs: Long, homeResumed: Boolean): Boolean {
        presentAt = nowMs
        return homeResumed
    }

    /** Launcher.onStop(): remember if Home was covered by an app (as opposed to screen off, dream, or recreate). */
    fun onStop(pendingReturnAnim: Boolean, awake: Boolean, changingConfigurations: Boolean) {
        if (pendingReturnAnim || (awake && !dreaming && !changingConfigurations)) {
            stoppedBehindApp = true
        }
    }

    /** Launcher.onNewIntent(): a home intent bringing Home back from another app is never a fresh unlock. */
    fun onNewIntent(alreadyOnHome: Boolean, hasGestureContract: Boolean, awake: Boolean, nowMs: Long) {
        if (hasGestureContract || (!alreadyOnHome && awake)) {
            armed = false
            returnedFromAppAt = nowMs
        }
    }

    /** Launcher.playReturnAnimation(): returning from an app cancels any armed unlock settle. */
    fun onReturnAnimation(nowMs: Long) {
        armed = false
        returnedFromAppAt = nowMs
    }

    /**
     * Launcher.onResume(), called BEFORE playReturnAnimation() clears [pendingReturnAnim].
     * Returns true if Home is returning from an app (so settleOnUnlock must not run).
     */
    fun onResume(pendingReturnAnim: Boolean, nowMs: Long): Boolean {
        val returningFromApp = pendingReturnAnim || stoppedBehindApp
        stoppedBehindApp = false
        if (returningFromApp) {
            armed = false
            returnedFromAppAt = nowMs
        }
        return returningFromApp
    }

    /**
     * Evaluates whether the unlock settle should play right now; consumes [armed] once Home is
     * interactive and no longer hidden underneath the keyguard.
     */
    fun consumeForSettle(
        interactive: Boolean,
        keyguardLocked: Boolean,
        homeTopResumed: Boolean,
        pendingReturnAnim: Boolean,
        nowMs: Long,
    ): Boolean {
        if (!armed || !interactive) return false
        if (keyguardLocked && !homeTopResumed) return false   // under the keyguard, not yet in front: the unlock will come
        armed = false
        if (pendingReturnAnim || stoppedBehindApp) return false
        // the keyguard went a while before Home showed: unlocked into an app (or a notification) and came back later
        if (!keyguardLocked && presentAt != 0L && nowMs - presentAt > presentGraceMs) return false
        return true
    }
}
