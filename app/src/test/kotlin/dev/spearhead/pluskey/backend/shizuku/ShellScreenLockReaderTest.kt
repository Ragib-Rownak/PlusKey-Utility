package dev.spearhead.pluskey.backend.shizuku

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ShellScreenLockReaderTest {

    @Test
    fun aospIsKeyguardShowing() {
        assertEquals(true, ShellScreenLockReader.parseKeyguardLocked("  isKeyguardShowing=true\n"))
        assertEquals(false, ShellScreenLockReader.parseKeyguardLocked("  isKeyguardShowing=false\n"))
    }

    @Test
    fun legacyShowingLockscreen() {
        assertEquals(true, ShellScreenLockReader.parseKeyguardLocked("mShowingLockscreen=true mShowingDream=false"))
    }

    @Test
    fun colorOsKeyguardServiceDelegate() {
        // Captured from a OnePlus Ace 6 (ColorOS 17.0.1), `dumpsys window policy`.
        val unlocked = """
            |    mKeyguardOccluded=false mPendingKeyguardOccluded=false
            |    KeyguardServiceDelegate
            |      showing=false
            |      deviceHasKeyguard=true
        """.trimMargin()
        assertEquals(false, ShellScreenLockReader.parseKeyguardLocked(unlocked))
        assertEquals(true, ShellScreenLockReader.parseKeyguardLocked(unlocked.replace("showing=false", "showing=true")))
    }

    @Test
    fun unrelatedShowingLineIsIgnored() {
        assertNull(ShellScreenLockReader.parseKeyguardLocked("  SomethingElse\n    showing=true\n"))
    }

    @Test
    fun missingIsNull() {
        assertNull(ShellScreenLockReader.parseKeyguardLocked("nothing here"))
    }
}
