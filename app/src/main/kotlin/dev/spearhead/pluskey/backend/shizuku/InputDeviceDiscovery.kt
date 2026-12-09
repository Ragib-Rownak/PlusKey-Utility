package dev.spearhead.pluskey.backend.shizuku

import java.util.Locale
import java.util.concurrent.TimeUnit

sealed interface DeviceDiscoveryResult {
    data class Found(val devicePath: String) : DeviceDiscoveryResult
    data object NotFound : DeviceDiscoveryResult
    data class MultipleMatches(val paths: List<String>) : DeviceDiscoveryResult
    data class CommandError(val reason: String) : DeviceDiscoveryResult
}

/**
 * Discovers the Plus Key input node dynamically from one-shot `getevent -p` output (AGENTS.md §7).
 * Never hardcodes `/dev/input/eventN`: selects ONLY a device named `gpio-keys` whose KEY list
 * contains scan code `02df` (735). Zero or multiple matches are errors.
 */
object InputDeviceDiscovery {

    const val TARGET_DEVICE_NAME = "gpio-keys"
    const val TARGET_KEY_HEX = "02df"

    private val ADD_DEVICE_REGEX = Regex("^add device\\s+\\d+:\\s+(\\S+)\\s*$")
    private val NAME_REGEX = Regex("^\\s*name:\\s*\"(.*)\"\\s*$")
    private val KEY_LINE_REGEX = Regex("^\\s*KEY\\s*\\(0001\\):(.*)$")
    private val OTHER_SECTION_REGEX = Regex("^\\s*[A-Z]{2,}\\s*\\([0-9a-fA-F]{4}\\):.*$")
    private val HEX_TOKEN_REGEX = Regex("^(?:0x)?([0-9a-fA-F]+)\\*?$")

    fun discoverViaGetevent(): DeviceDiscoveryResult {
        return try {
            val process = ProcessBuilder(listOf("getevent", "-p"))
                .redirectErrorStream(false)
                .start()
            val stdout = process.inputStream.bufferedReader().use { it.readText() }
            val stderr = process.errorStream.bufferedReader().use { it.readText() }
            val finished = process.waitFor(3, TimeUnit.SECONDS)
            if (!finished) {
                process.destroyForcibly()
                return DeviceDiscoveryResult.CommandError("getevent -p timed out.")
            }
            if (process.exitValue() != 0 && stdout.isBlank()) {
                val err = stderr.trim().ifBlank { "exit code ${process.exitValue()}" }
                return DeviceDiscoveryResult.CommandError("getevent -p failed: $err")
            }
            parseGeteventOutput(stdout)
        } catch (e: Exception) {
            DeviceDiscoveryResult.CommandError(
                e.message?.takeIf { it.isNotBlank() } ?: "Could not run getevent -p.",
            )
        }
    }

    fun parseGeteventOutput(output: String): DeviceDiscoveryResult {
        val matches = ArrayList<String>()

        var currentPath: String? = null
        var currentName: String? = null
        var hasTargetKey = false
        var inKeySection = false

        fun finalizeBlock() {
            val path = currentPath ?: return
            if (currentName == TARGET_DEVICE_NAME && hasTargetKey) {
                matches.add(path)
            }
        }

        for (line in output.lineSequence()) {
            val deviceMatch = ADD_DEVICE_REGEX.matchEntire(line)
            if (deviceMatch != null) {
                finalizeBlock()
                currentPath = deviceMatch.groupValues[1]
                currentName = null
                hasTargetKey = false
                inKeySection = false
                continue
            }

            if (currentPath == null) continue

            val nameMatch = NAME_REGEX.matchEntire(line)
            if (nameMatch != null) {
                currentName = nameMatch.groupValues[1]
                inKeySection = false
                continue
            }

            val keyMatch = KEY_LINE_REGEX.matchEntire(line)
            if (keyMatch != null) {
                inKeySection = true
                if (lineContainsTargetKey(keyMatch.groupValues[1])) {
                    hasTargetKey = true
                }
                continue
            }

            if (inKeySection) {
                val trimmed = line.trim()
                if (trimmed.isEmpty() ||
                    trimmed.startsWith("input props:") ||
                    trimmed.startsWith("events:") ||
                    OTHER_SECTION_REGEX.matches(line)
                ) {
                    inKeySection = false
                } else if (lineContainsTargetKey(trimmed)) {
                    hasTargetKey = true
                }
            }
        }
        finalizeBlock()

        return when (matches.size) {
            0 -> DeviceDiscoveryResult.NotFound
            1 -> DeviceDiscoveryResult.Found(matches[0])
            else -> DeviceDiscoveryResult.MultipleMatches(matches)
        }
    }

    private fun lineContainsTargetKey(tokensText: String): Boolean {
        for (rawToken in tokensText.trim().split(Regex("\\s+"))) {
            if (rawToken.isEmpty()) continue
            val m = HEX_TOKEN_REGEX.matchEntire(rawToken) ?: continue
            val normalized = m.groupValues[1].lowercase(Locale.ROOT).trimStart('0').ifEmpty { "0" }
            if (normalized == "2df") {
                return true
            }
        }
        return false
    }
}
