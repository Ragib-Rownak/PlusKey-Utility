package dev.spearhead.pluskey.backend.shizuku

import android.app.KeyguardManager
import android.content.Context
import android.os.PowerManager
import dev.spearhead.pluskey.core.engine.ScreenLockState
import java.util.concurrent.TimeUnit

/**
 * Reads interactive (screen on vs off/AOD) and keyguard locked state from inside the
 * Shizuku shell UserService (AGENTS.md §7, §10, S5).
 *
 * Returns null if either value cannot be reliably determined; the caller MUST refuse to
 * execute any action and surface an Error state.
 */
class ShellScreenLockReader(
    private val context: Context?,
) {
    fun readStateOrNull(): ScreenLockState? {
        val interactive = readInteractive() ?: return null
        if (!interactive) {
            return ScreenLockState.SCREEN_OFF
        }
        val locked = readKeyguardLocked() ?: return null
        return if (locked) {
            ScreenLockState.SCREEN_ON_LOCKED
        } else {
            ScreenLockState.SCREEN_ON_UNLOCKED
        }
    }

    private fun readInteractive(): Boolean? {
        val pm = runCatching { context?.getSystemService(PowerManager::class.java) }.getOrNull()
        if (pm != null) {
            val fromService = runCatching { pm.isInteractive }.getOrNull()
            if (fromService != null) return fromService
        }
        return readInteractiveFromDumpsys()
    }

    private fun readKeyguardLocked(): Boolean? {
        val km = runCatching { context?.getSystemService(KeyguardManager::class.java) }.getOrNull()
        if (km != null) {
            val fromService = runCatching { km.isKeyguardLocked }.getOrNull()
            if (fromService != null) return fromService
        }
        return readKeyguardLockedFromDumpsys()
    }

    private fun readInteractiveFromDumpsys(): Boolean? {
        val out = runShortCommand(listOf("dumpsys", "power")) ?: return null
        val match = WAKEFULNESS_REGEX.find(out) ?: return null
        return when (match.groupValues[1]) {
            "Awake" -> true
            "Asleep", "Dozing", "Dreaming" -> false
            else -> null
        }
    }

    private fun readKeyguardLockedFromDumpsys(): Boolean? {
        val out = runShortCommand(listOf("dumpsys", "window", "policy")) ?: return null
        return parseKeyguardLocked(out)
    }

    private fun runShortCommand(args: List<String>): String? = try {
        val process = ProcessBuilder(args).redirectErrorStream(true).start()
        val output = process.inputStream.bufferedReader().use { it.readText() }
        if (!process.waitFor(2, TimeUnit.SECONDS)) {
            process.destroyForcibly()
            null
        } else if (process.exitValue() == 0) {
            output
        } else {
            null
        }
    } catch (_: Exception) {
        null
    }

    companion object {
        private val WAKEFULNESS_REGEX = Regex("mWakefulness=(\\w+)")
        private val KEYGUARD_SHOWING_REGEX = Regex("isKeyguardShowing=(true|false)")
        private val KEYGUARD_LOCKED_REGEX = Regex("mShowingLockscreen=(true|false)")

        // ColorOS 16/17 prints neither field above; its policy dump has
        // "KeyguardServiceDelegate" followed by an indented "showing=<bool>" line.
        private val KEYGUARD_DELEGATE_SHOWING_REGEX =
            Regex("KeyguardServiceDelegate\\s*\\n\\s*showing=(true|false)")

        /** Keyguard state from `dumpsys window policy` output, or null when not found. */
        fun parseKeyguardLocked(out: String): Boolean? {
            val value = KEYGUARD_SHOWING_REGEX.find(out)?.groupValues?.get(1)
                ?: KEYGUARD_LOCKED_REGEX.find(out)?.groupValues?.get(1)
                ?: KEYGUARD_DELEGATE_SHOWING_REGEX.find(out)?.groupValues?.get(1)
                ?: return null
            return value == "true"
        }
    }
}
