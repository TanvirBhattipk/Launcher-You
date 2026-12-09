package com.oneuiclone.home

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class UnlockSettleGateTest {

    @Test
    fun unlockStraightToHome_withPin_playsOnceOnTopResumed() {
        val gate = UnlockSettleGate()
        // Screen off on Home: onStop while asleep, then ACTION_SCREEN_OFF.
        gate.onStop(pendingReturnAnim = false, awake = false, changingConfigurations = false)
        gate.onScreenOff(awake = false)
        assertTrue(gate.armed)
        assertFalse(gate.stoppedBehindApp)

        // Keyguard starts going away: Home resumes under keyguard (locked, not top yet).
        assertFalse(gate.onResume(pendingReturnAnim = false, nowMs = 5_000L))
        assertFalse(
            gate.consumeForSettle(
                interactive = true,
                keyguardLocked = true,
                homeTopResumed = false,
                pendingReturnAnim = false,
                nowMs = 5_000L,
            ),
        )
        assertTrue(gate.armed)

        // Home becomes top resumed as keyguard exits -> settles.
        assertTrue(
            gate.consumeForSettle(
                interactive = true,
                keyguardLocked = true,
                homeTopResumed = true,
                pendingReturnAnim = false,
                nowMs = 5_100L,
            ),
        )
        assertFalse(gate.armed)

        // USER_PRESENT arrives ~1s later -> must not replay.
        assertTrue(gate.onUserPresent(nowMs = 6_000L, homeResumed = true))
        assertFalse(
            gate.consumeForSettle(
                interactive = true,
                keyguardLocked = false,
                homeTopResumed = true,
                pendingReturnAnim = false,
                nowMs = 6_000L,
            ),
        )
    }

    @Test
    fun unlockStraightToHome_instantDismissBeforeResume_playsOnResume() {
        val gate = UnlockSettleGate()
        gate.onScreenOff(awake = false)
        gate.onStop(pendingReturnAnim = false, awake = false, changingConfigurations = false)

        // Instant dismiss: USER_PRESENT arrives shortly before Home resumes.
        assertFalse(gate.onUserPresent(nowMs = 10_000L, homeResumed = false))
        assertFalse(gate.onResume(pendingReturnAnim = false, nowMs = 10_300L))
        assertTrue(
            gate.consumeForSettle(
                interactive = true,
                keyguardLocked = false,
                homeTopResumed = true,
                pendingReturnAnim = false,
                nowMs = 10_300L,
            ),
        )
    }

    @Test
    fun unlockStraightToHome_noLockScreen_playsOnResume() {
        val gate = UnlockSettleGate()
        gate.onStop(pendingReturnAnim = false, awake = false, changingConfigurations = false)
        gate.onScreenOff(awake = false)

        // Screen turns back on without USER_PRESENT (lock screen set to None).
        assertFalse(gate.onResume(pendingReturnAnim = false, nowMs = 20_000L))
        assertTrue(
            gate.consumeForSettle(
                interactive = true,
                keyguardLocked = false,
                homeTopResumed = true,
                pendingReturnAnim = false,
                nowMs = 20_000L,
            ),
        )
    }

    @Test
    fun screenSaverOnHome_playsOnUnlock() {
        val gate = UnlockSettleGate()
        gate.onDreamingStarted(nowMs = 1_000L)
        gate.onStop(pendingReturnAnim = false, awake = true, changingConfigurations = false)
        assertTrue(gate.armed)
        assertFalse(gate.stoppedBehindApp)

        // Dream ends under keyguard, then user unlocks.
        assertFalse(gate.onResume(pendingReturnAnim = false, nowMs = 30_000L))
        assertFalse(
            gate.consumeForSettle(
                interactive = true,
                keyguardLocked = true,
                homeTopResumed = false,
                pendingReturnAnim = false,
                nowMs = 30_000L,
            ),
        )
        gate.onDreamingStopped()
        assertTrue(
            gate.consumeForSettle(
                interactive = true,
                keyguardLocked = true,
                homeTopResumed = true,
                pendingReturnAnim = false,
                nowMs = 32_000L,
            ),
        )
    }

    @Test
    fun unlockIntoApp_thenQuickCloseWithGesture_neverSettles() {
        val gate = UnlockSettleGate()
        // User opens an app from Home.
        gate.onStop(pendingReturnAnim = true, awake = true, changingConfigurations = false)
        assertTrue(gate.stoppedBehindApp)

        // Screen turns off while in the app, then unlocks back into the app.
        gate.onScreenOff(awake = false)
        assertFalse(gate.armed)
        gate.onUserPresent(nowMs = 10_000L, homeResumed = false)

        // User closes the app to Home only 400ms after unlock (well within grace window).
        gate.onNewIntent(alreadyOnHome = false, hasGestureContract = true, awake = true, nowMs = 10_400L)
        gate.onReturnAnimation(nowMs = 10_400L)
        // playReturnAnimation cleared pendingReturnAnim before onResume runs.
        assertTrue(gate.onResume(pendingReturnAnim = false, nowMs = 10_420L))
        assertFalse(
            gate.consumeForSettle(
                interactive = true,
                keyguardLocked = false,
                homeTopResumed = true,
                pendingReturnAnim = false,
                nowMs = 10_420L,
            ),
        )
    }

    @Test
    fun unlockIntoApp_thenCloseWithBack_noLockScreen_neverSettles() {
        val gate = UnlockSettleGate()
        // User opened an app (without gesture contract / home intent on return).
        gate.onStop(pendingReturnAnim = true, awake = true, changingConfigurations = false)
        gate.onScreenOff(awake = false)

        // Wakes straight into the app (no USER_PRESENT), then presses Back to Home.
        assertTrue(gate.onResume(pendingReturnAnim = true, nowMs = 50_000L))
        gate.onReturnAnimation(nowMs = 50_000L)
        assertFalse(
            gate.consumeForSettle(
                interactive = true,
                keyguardLocked = false,
                homeTopResumed = true,
                pendingReturnAnim = false,
                nowMs = 50_010L,
            ),
        )
    }

    @Test
    fun unlockIntoApp_frozenBroadcastsDeliveredOnUnfreeze_neverSettles() {
        val gate = UnlockSettleGate()
        // App covers Home; Android freezes Launchii in background.
        gate.onStop(pendingReturnAnim = true, awake = true, changingConfigurations = false)

        // User locks, unlocks into app, uses app for 5 minutes, then closes to Home.
        // Home unfreezes: onNewIntent -> onResume -> deferred SCREEN_OFF & USER_PRESENT arrive!
        gate.onNewIntent(alreadyOnHome = false, hasGestureContract = true, awake = true, nowMs = 300_000L)
        gate.onReturnAnimation(nowMs = 300_000L)
        assertTrue(gate.onResume(pendingReturnAnim = false, nowMs = 300_010L))

        // Stale deferred broadcasts arrive right after Home resumed (phone is already awake & unlocked).
        gate.onScreenOff(awake = true)
        assertFalse(gate.armed)
        gate.onUserPresent(nowMs = 300_015L, homeResumed = true)
        assertFalse(
            gate.consumeForSettle(
                interactive = true,
                keyguardLocked = false,
                homeTopResumed = true,
                pendingReturnAnim = false,
                nowMs = 300_015L,
            ),
        )

        // Deferred dream broadcast right on unfreeze is also ignored.
        gate.onDreamingStarted(nowMs = 300_020L)
        assertFalse(gate.armed)
        gate.onDreamingStopped()
    }

    @Test
    fun lockedOnHome_unlockedIntoNotificationApp_closedWithHomeGesture_neverSettles() {
        val gate = UnlockSettleGate()
        // Locked while on Home (not behind an app).
        gate.onStop(pendingReturnAnim = false, awake = false, changingConfigurations = false)
        gate.onScreenOff(awake = false)
        assertTrue(gate.armed)

        // User taps a lock-screen notification and unlocks directly into that app.
        gate.onUserPresent(nowMs = 20_000L, homeResumed = false)

        // Closes notification app quickly via Home gesture/button (even within grace window).
        gate.onNewIntent(alreadyOnHome = false, hasGestureContract = false, awake = true, nowMs = 20_500L)
        assertFalse(gate.armed)
        assertFalse(gate.onResume(pendingReturnAnim = false, nowMs = 20_520L))
        assertFalse(
            gate.consumeForSettle(
                interactive = true,
                keyguardLocked = false,
                homeTopResumed = true,
                pendingReturnAnim = false,
                nowMs = 20_520L,
            ),
        )
    }

    @Test
    fun lockedOnHome_unlockedIntoNotificationApp_closedWithBackLater_neverSettles() {
        val gate = UnlockSettleGate()
        gate.onStop(pendingReturnAnim = false, awake = false, changingConfigurations = false)
        gate.onScreenOff(awake = false)

        // Unlocked into notification app, spent 5 seconds there, then pressed Back (no onNewIntent).
        gate.onUserPresent(nowMs = 20_000L, homeResumed = false)
        assertFalse(gate.onResume(pendingReturnAnim = false, nowMs = 25_000L))
        assertFalse(
            gate.consumeForSettle(
                interactive = true,
                keyguardLocked = false,
                homeTopResumed = true,
                pendingReturnAnim = false,
                nowMs = 25_000L,
            ),
        )
    }

    @Test
    fun subsequentLockOnHome_afterReturningFromApp_stillSettles() {
        val gate = UnlockSettleGate()
        // Return from an app after unlocking into it.
        gate.onStop(pendingReturnAnim = true, awake = true, changingConfigurations = false)
        gate.onScreenOff(awake = false)
        gate.onUserPresent(nowMs = 10_000L, homeResumed = false)
        gate.onNewIntent(alreadyOnHome = false, hasGestureContract = true, awake = true, nowMs = 15_000L)
        gate.onReturnAnimation(nowMs = 15_000L)
        assertTrue(gate.onResume(pendingReturnAnim = false, nowMs = 15_020L))
        assertFalse(gate.stoppedBehindApp)
        assertFalse(gate.armed)

        // Now user locks the phone while on Home, then unlocks straight to Home.
        gate.onStop(pendingReturnAnim = false, awake = false, changingConfigurations = false)
        gate.onScreenOff(awake = false)
        assertTrue(gate.armed)
        assertFalse(gate.onResume(pendingReturnAnim = false, nowMs = 25_000L))
        assertTrue(
            gate.consumeForSettle(
                interactive = true,
                keyguardLocked = false,
                homeTopResumed = true,
                pendingReturnAnim = false,
                nowMs = 25_000L,
            ),
        )
    }

    @Test
    fun lockedWhileInEditModeApp_withoutPendingReturnAnim_neverSettles() {
        val gate = UnlockSettleGate()
        // Home stopped behind Settings opened from edit mode (pendingReturnAnim was false, awake was true).
        gate.onStop(pendingReturnAnim = false, awake = true, changingConfigurations = false)
        assertTrue(gate.stoppedBehindApp)

        gate.onScreenOff(awake = false)
        assertFalse(gate.armed)
        gate.onUserPresent(nowMs = 40_000L, homeResumed = false)

        // User closes Settings back to Home via Back.
        assertTrue(gate.onResume(pendingReturnAnim = false, nowMs = 40_500L))
        assertFalse(
            gate.consumeForSettle(
                interactive = true,
                keyguardLocked = false,
                homeTopResumed = true,
                pendingReturnAnim = false,
                nowMs = 40_500L,
            ),
        )
    }
}
