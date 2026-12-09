package dev.spearhead.pluskey.backend.logcat

import dev.spearhead.pluskey.core.engine.ScreenLockState
import org.junit.Assert.assertEquals
import org.junit.Test

class LogcatScreenLockPolicyTest {

    @Test
    fun unlockedWhenAllSignalsUnlockedAndBroadcastsPrecededDownTime() {
        val policy = LogcatScreenLockPolicy()
        policy.recordScreenToggle(1_000L)
        policy.recordUserPresent(1_200L)

        val state = policy.evaluateAtEvent(
            downTimeMs = 2_000L,
            lineScreenOn = true,
            lineKeyguardOn = false,
            liveState = ScreenLockState.SCREEN_ON_UNLOCKED,
        )
        assertEquals(ScreenLockState.SCREEN_ON_UNLOCKED, state)
    }

    @Test
    fun screenToggleAfterDownTimeDropsPress() {
        val policy = LogcatScreenLockPolicy()
        policy.recordScreenToggle(2_050L)

        val state = policy.evaluateAtEvent(
            downTimeMs = 2_000L,
            lineScreenOn = true,
            lineKeyguardOn = false,
            liveState = ScreenLockState.SCREEN_ON_UNLOCKED,
        )
        assertEquals(ScreenLockState.SCREEN_OFF, state)
    }

    @Test
    fun userPresentAfterDownTimeTreatsPressAsLocked() {
        val policy = LogcatScreenLockPolicy()
        policy.recordUserPresent(2_100L)

        val state = policy.evaluateAtEvent(
            downTimeMs = 2_000L,
            lineScreenOn = true,
            lineKeyguardOn = false,
            liveState = ScreenLockState.SCREEN_ON_UNLOCKED,
        )
        assertEquals(ScreenLockState.SCREEN_ON_LOCKED, state)
    }

    @Test
    fun lineFlagsAndLiveStateTakeStrictestResult() {
        val policy = LogcatScreenLockPolicy()

        assertEquals(
            ScreenLockState.SCREEN_OFF,
            policy.evaluateAtEvent(
                downTimeMs = 2_000L,
                lineScreenOn = false,
                lineKeyguardOn = false,
                liveState = ScreenLockState.SCREEN_ON_UNLOCKED,
            ),
        )

        assertEquals(
            ScreenLockState.SCREEN_ON_LOCKED,
            policy.evaluateAtEvent(
                downTimeMs = 2_000L,
                lineScreenOn = true,
                lineKeyguardOn = true,
                liveState = ScreenLockState.SCREEN_ON_UNLOCKED,
            ),
        )

        assertEquals(
            ScreenLockState.SCREEN_OFF,
            policy.evaluateAtEvent(
                downTimeMs = 2_000L,
                lineScreenOn = true,
                lineKeyguardOn = true,
                liveState = ScreenLockState.SCREEN_OFF,
            ),
        )
    }
}
