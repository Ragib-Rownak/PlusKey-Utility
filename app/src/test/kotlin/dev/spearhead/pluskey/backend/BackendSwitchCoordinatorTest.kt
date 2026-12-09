package dev.spearhead.pluskey.backend

import dev.spearhead.pluskey.core.model.BackendType
import dev.spearhead.pluskey.core.model.PlusKeySettings
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackendSwitchCoordinatorTest {

    private class FakePorts(
        initial: PlusKeySettings,
        var shizukuStopSucceeds: Boolean = true,
        var shizukuBlocking: Boolean = false,
    ) {
        val log = mutableListOf<String>()
        var settings: PlusKeySettings = initial

        val settingsPort = object : BackendSettingsPort {
            override suspend fun currentSettings(): PlusKeySettings = settings

            override suspend fun setActiveBackend(backend: BackendType) {
                log += "settings:setBackend:${backend.name}"
                settings = settings.copy(activeBackend = backend)
            }

            override suspend fun setEnabled(enabled: Boolean) {
                log += "settings:setEnabled:$enabled"
                settings = settings.copy(enabled = enabled)
            }
        }

        val shizukuPort = object : ShizukuBackendPort {
            override suspend fun reconcile(settings: PlusKeySettings) {
                log += "shizuku:reconcile:${settings.activeBackend.name}:${settings.enabled}"
            }

            override suspend fun stopAndConfirm(settings: PlusKeySettings): Boolean {
                log += "shizuku:stopAndConfirm"
                if (shizukuStopSucceeds) {
                    shizukuBlocking = false
                } else {
                    shizukuBlocking = true
                }
                return shizukuStopSucceeds
            }

            override suspend fun restart(settings: PlusKeySettings) {
                log += "shizuku:restart"
            }

            override fun isBlockingLogcat(): Boolean = shizukuBlocking
        }

        val logcatPort = object : LogcatBackendPort {
            override suspend fun reconcile(settings: PlusKeySettings) {
                log += "logcat:reconcile:${settings.activeBackend.name}:${settings.enabled}"
            }

            override suspend fun stopAndConfirm(): Boolean {
                log += "logcat:stopAndConfirm"
                return true
            }
        }
    }

    @Test
    fun switchShizukuToLogcatStopsShizukuBeforePersistingLogcat() = runTest {
        val fake = FakePorts(
            initial = PlusKeySettings(activeBackend = BackendType.SHIZUKU, enabled = true),
            shizukuStopSucceeds = true,
        )
        val coordinator = BackendSwitchCoordinator(fake.settingsPort, fake.shizukuPort, fake.logcatPort)

        val outcome = coordinator.switchBackend(BackendType.LOGCAT)
        assertEquals(SwitchOutcome.Completed, outcome)
        assertEquals(BackendType.LOGCAT, fake.settings.activeBackend)
        assertFalse(coordinator.isSwitching.value)

        val stopIdx = fake.log.indexOf("shizuku:stopAndConfirm")
        val setIdx = fake.log.indexOf("settings:setBackend:LOGCAT")
        val logcatReconcileIdx = fake.log.indexOf("logcat:reconcile:LOGCAT:true")
        assertTrue("shizuku must stop before setting LOGCAT", stopIdx in 0 until setIdx)
        assertTrue("setting LOGCAT must precede logcat reconcile", setIdx in 0 until logcatReconcileIdx)
    }

    @Test
    fun switchShizukuToLogcatAbortsWhenStopUnconfirmed() = runTest {
        val fake = FakePorts(
            initial = PlusKeySettings(activeBackend = BackendType.SHIZUKU, enabled = true),
            shizukuStopSucceeds = false,
            shizukuBlocking = true,
        )
        val coordinator = BackendSwitchCoordinator(fake.settingsPort, fake.shizukuPort, fake.logcatPort)

        val outcome = coordinator.switchBackend(BackendType.LOGCAT)
        assertTrue(outcome is SwitchOutcome.BlockedByStopUnconfirmed)
        assertEquals(BackendType.SHIZUKU, fake.settings.activeBackend)
        assertFalse(fake.log.any { it.startsWith("settings:setBackend:LOGCAT") })
        assertFalse(fake.log.any { it.startsWith("logcat:") })
        assertFalse(coordinator.isSwitching.value)
    }

    @Test
    fun switchLogcatToShizukuStopsLogcatBeforeStartingShizuku() = runTest {
        val fake = FakePorts(
            initial = PlusKeySettings(activeBackend = BackendType.LOGCAT, enabled = true),
        )
        val coordinator = BackendSwitchCoordinator(fake.settingsPort, fake.shizukuPort, fake.logcatPort)

        val outcome = coordinator.switchBackend(BackendType.SHIZUKU)
        assertEquals(SwitchOutcome.Completed, outcome)
        assertEquals(BackendType.SHIZUKU, fake.settings.activeBackend)

        val stopLogcatIdx = fake.log.indexOf("logcat:stopAndConfirm")
        val setShizukuIdx = fake.log.indexOf("settings:setBackend:SHIZUKU")
        val shizukuReconcileIdx = fake.log.indexOf("shizuku:reconcile:SHIZUKU:true")
        assertTrue("logcat must stop before setting SHIZUKU", stopLogcatIdx in 0 until setShizukuIdx)
        assertTrue("setting SHIZUKU must precede shizuku reconcile", setShizukuIdx in 0 until shizukuReconcileIdx)
    }

    @Test
    fun disableReportsStopUnconfirmedIfShizukuCannotConfirm() = runTest {
        val fake = FakePorts(
            initial = PlusKeySettings(activeBackend = BackendType.SHIZUKU, enabled = true),
            shizukuStopSucceeds = false,
            shizukuBlocking = true,
        )
        val coordinator = BackendSwitchCoordinator(fake.settingsPort, fake.shizukuPort, fake.logcatPort)

        val outcome = coordinator.setEnabled(false)
        assertTrue(outcome is SwitchOutcome.BlockedByStopUnconfirmed)
        assertFalse(fake.settings.enabled)
        assertTrue(fake.shizukuPort.isBlockingLogcat())
    }

    @Test
    fun recheckClearsStopUnconfirmedOnceNightzukuRestoredAndUnblocksLogcatSwitch() = runTest {
        val fake = FakePorts(
            initial = PlusKeySettings(activeBackend = BackendType.SHIZUKU, enabled = false),
            shizukuStopSucceeds = false,
            shizukuBlocking = true,
        )
        val coordinator = BackendSwitchCoordinator(fake.settingsPort, fake.shizukuPort, fake.logcatPort)

        // Still blocked while Nightzuku unavailable.
        assertTrue(coordinator.recheckOrRestartShizuku() is SwitchOutcome.BlockedByStopUnconfirmed)
        assertTrue(coordinator.switchBackend(BackendType.LOGCAT) is SwitchOutcome.BlockedByStopUnconfirmed)

        // Nightzuku restored: recheck succeeds and switching to Logcat now completes.
        fake.shizukuStopSucceeds = true
        assertEquals(SwitchOutcome.Completed, coordinator.recheckOrRestartShizuku())
        assertFalse(fake.shizukuPort.isBlockingLogcat())
        assertEquals(SwitchOutcome.Completed, coordinator.switchBackend(BackendType.LOGCAT))
        assertEquals(BackendType.LOGCAT, fake.settings.activeBackend)
    }

    @Test
    fun enableLogcatBlockedWhileShizukuStopUnconfirmed() = runTest {
        val fake = FakePorts(
            initial = PlusKeySettings(activeBackend = BackendType.LOGCAT, enabled = false),
            shizukuStopSucceeds = false,
            shizukuBlocking = true,
        )
        val coordinator = BackendSwitchCoordinator(fake.settingsPort, fake.shizukuPort, fake.logcatPort)

        val outcome = coordinator.setEnabled(true)
        assertTrue(outcome is SwitchOutcome.BlockedByStopUnconfirmed)
        assertFalse(fake.settings.enabled)
    }

    @Test
    fun restartShizukuStopsLogcatAndRestartsShizuku() = runTest {
        val fake = FakePorts(
            initial = PlusKeySettings(activeBackend = BackendType.SHIZUKU, enabled = true),
        )
        val coordinator = BackendSwitchCoordinator(fake.settingsPort, fake.shizukuPort, fake.logcatPort)

        assertEquals(SwitchOutcome.Completed, coordinator.recheckOrRestartShizuku())
        val stopLogcatIdx = fake.log.indexOf("logcat:stopAndConfirm")
        val restartIdx = fake.log.indexOf("shizuku:restart")
        assertTrue(stopLogcatIdx in 0 until restartIdx)
    }
}
