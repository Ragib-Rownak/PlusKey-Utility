package dev.spearhead.pluskey.backend.shizuku

import dev.spearhead.pluskey.actions.ActionResult
import dev.spearhead.pluskey.actions.AppActionExecutor
import dev.spearhead.pluskey.actions.UriValidationResult
import dev.spearhead.pluskey.actions.UriValidator
import dev.spearhead.pluskey.core.engine.ActionSupportChecker
import dev.spearhead.pluskey.core.model.KeyAction
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Executes the closed set of typed [KeyAction]s from the shell UserService using explicit
 * argument lists (never `sh -c`) and checking both exit code and stdout/stderr error text
 * (AGENTS.md §3, §9).
 */
class ShellActionExecutor(
    private val ownPackageName: String,
) {
    private val activeProcess = AtomicReference<Process?>(null)

    fun cancelRunning() {
        activeProcess.getAndSet(null)?.destroyForcibly()
    }

    fun execute(action: KeyAction): ActionResult = when (action) {
        KeyAction.None -> ActionResult.Failure(
            whatHappened = "No action selected.",
            why = "This gesture is set to None.",
            fix = "Choose an action before testing.",
        )

        is KeyAction.LaunchApp -> executeLaunchApp(action)
        is KeyAction.OpenUri -> executeOpenUri(action)
        KeyAction.MediaPlayPause -> runInputKeyevent(85, "Play / pause")
        KeyAction.MediaNext -> runInputKeyevent(87, "Next track")
        KeyAction.MediaPrevious -> runInputKeyevent(88, "Previous track")
        KeyAction.ToggleDnd -> executeToggleDnd()
        KeyAction.ToggleTorch -> ActionResult.Failure(
            whatHappened = "Flashlight is not available with Shizuku yet.",
            why = "Shell flashlight control is unverified on this device (S10).",
            fix = "Use another action or wait until S10 verifies a shell path.",
        )

        KeyAction.LockScreen -> runInputKeyevent(223, "Lock screen")
        KeyAction.Screenshot -> runInputKeyevent(120, "Screenshot")
    }

    private fun executeLaunchApp(action: KeyAction.LaunchApp): ActionResult {
        if (!UriValidator.isValidComponent(action.packageName, action.activityName)) {
            return ActionResult.Failure(
                whatHappened = "Could not open app.",
                why = "Saved package or activity name is invalid.",
                fix = "Choose the app again.",
            )
        }
        val component = "${action.packageName}/${action.activityName}"
        val res = runCommand(
            listOf(
                "am",
                "start",
                "--user",
                "current",
                "-a",
                "android.intent.action.MAIN",
                "-c",
                "android.intent.category.LAUNCHER",
                "-n",
                component,
            ),
        )
        return if (res.succeeded) {
            val name = action.label.ifBlank { action.packageName }
            ActionResult.Success("Opened $name.")
        } else {
            ActionResult.Failure(
                whatHappened = "Could not open app.",
                why = res.errorSummary,
                fix = "Confirm the app is installed and try again.",
            )
        }
    }

    private fun executeOpenUri(action: KeyAction.OpenUri): ActionResult {
        val validation = UriValidator.validate(action.uri, ownPackageName)
        return when (validation) {
            is UriValidationResult.Invalid -> ActionResult.Failure(
                whatHappened = "Could not open link.",
                why = AppActionExecutor.uriValidationReason(validation.error),
                fix = AppActionExecutor.uriValidationFix(validation.error),
            )

            is UriValidationResult.ValidLink -> {
                val res = runCommand(
                    listOf(
                        "am",
                        "start",
                        "--user",
                        "current",
                        "-a",
                        "android.intent.action.VIEW",
                        "-d",
                        validation.rawUri,
                    ),
                )
                if (res.succeeded) {
                    ActionResult.Success("Opened link.")
                } else {
                    ActionResult.Failure(
                        whatHappened = "Could not open link.",
                        why = res.errorSummary,
                        fix = "Check that an installed app handles this link.",
                    )
                }
            }

            is UriValidationResult.ValidIntent -> {
                // Pass the whole intent: URI as a single argument list element, never via sh -c (AGENTS.md §9, S12).
                val res = runCommand(
                    listOf(
                        "am",
                        "start",
                        "--user",
                        "current",
                        validation.rawUri,
                    ),
                )
                if (res.succeeded) {
                    ActionResult.Success("Opened intent URI.")
                } else {
                    ActionResult.Failure(
                        whatHappened = "Could not open intent URI.",
                        why = res.errorSummary,
                        fix = "Check the intent URI target and extras, then try again.",
                    )
                }
            }
        }
    }

    private fun runInputKeyevent(keyCode: Int, label: String): ActionResult {
        val res = runCommand(listOf("input", "keyevent", keyCode.toString()))
        return if (res.succeeded) {
            ActionResult.Success("Ran $label.")
        } else {
            ActionResult.Failure(
                whatHappened = "Could not run $label.",
                why = res.errorSummary,
                fix = "Check that Shizuku is running with shell privileges.",
            )
        }
    }

    private fun executeToggleDnd(): ActionResult {
        val query = runCommand(listOf("settings", "get", "global", "zen_mode"))
        if (!query.succeeded) {
            return ActionResult.Failure(
                whatHappened = "Could not read Do not disturb state.",
                why = query.errorSummary,
                fix = "Check Shizuku status and try again.",
            )
        }
        val currentMode = query.stdout.trim()
        // Never use "on" (total silence); toggle between "priority" and "off" (AGENTS.md §9).
        val targetArg = if (currentMode == "0" || currentMode == "null") "priority" else "off"
        val toggle = runCommand(listOf("cmd", "notification", "set_dnd", targetArg))
        return if (toggle.succeeded) {
            val stateLabel = if (targetArg == "priority") "on (priority)" else "off"
            ActionResult.Success("Do not disturb turned $stateLabel.")
        } else {
            ActionResult.Failure(
                whatHappened = "Could not toggle Do not disturb.",
                why = toggle.errorSummary,
                fix = "Verify shell notification permissions on ColorOS.",
            )
        }
    }

    private data class CommandOutput(
        val exitCode: Int,
        val stdout: String,
        val stderr: String,
        val timedOut: Boolean = false,
    ) {
        val hasErrorOutput: Boolean
            get() = detectCommandError(stdout, stderr) != null

        val succeeded: Boolean
            get() = !timedOut && exitCode == 0 && !hasErrorOutput

        val errorSummary: String
            get() = when {
                timedOut -> "Command timed out after 5 s."
                else -> detectCommandError(stdout, stderr)
                    ?: stderr.trim().takeIf { it.isNotEmpty() }
                    ?: stdout.trim().takeIf { it.isNotEmpty() }
                    ?: "Exited with code $exitCode."
            }
    }

    private fun runCommand(args: List<String>): CommandOutput {
        val process = try {
            ProcessBuilder(args)
                .redirectErrorStream(false)
                .start()
        } catch (e: Exception) {
            return CommandOutput(
                exitCode = -1,
                stdout = "",
                stderr = e.message ?: "Failed to start command.",
            )
        }

        activeProcess.set(process)
        return try {
            val stdoutRef = AtomicReference("")
            val stderrRef = AtomicReference("")
            val outThread = Thread {
                stdoutRef.set(runCatching { process.inputStream.bufferedReader().use { it.readText() } }.getOrDefault(""))
            }
            val errThread = Thread {
                stderrRef.set(runCatching { process.errorStream.bufferedReader().use { it.readText() } }.getOrDefault(""))
            }
            outThread.start()
            errThread.start()

            val finished = process.waitFor(COMMAND_TIMEOUT_MS, TimeUnit.MILLISECONDS)
            if (!finished) {
                process.destroyForcibly()
            }
            outThread.join(500L)
            errThread.join(500L)

            CommandOutput(
                exitCode = if (finished) process.exitValue() else -1,
                stdout = stdoutRef.get(),
                stderr = stderrRef.get(),
                timedOut = !finished,
            )
        } catch (_: InterruptedException) {
            process.destroyForcibly()
            Thread.currentThread().interrupt()
            CommandOutput(exitCode = -1, stdout = "", stderr = "Command cancelled.")
        } finally {
            activeProcess.compareAndSet(process, null)
        }
    }

    companion object {
        private const val COMMAND_TIMEOUT_MS = 5_000L

        /**
         * Actions supported by Backend A (Shizuku).
         * ToggleTorch stays hidden/disabled until S10 proves a working shell path (AGENTS.md §9).
         */
        val SHIZUKU_SUPPORTED_ACTIONS = ActionSupportChecker { action ->
            when (action) {
                KeyAction.None,
                KeyAction.ToggleTorch,
                -> false
                else -> true
            }
        }

        private val AM_ERROR_MARKERS = listOf(
            "Error:",
            "Error type",
            "Exception",
            "Permission Denial",
            "Unable to resolve",
            "does not exist",
            "Activity not started",
            "Unknown command",
            "Failure",
        )

        /**
         * `am start` and `cmd` can exit with code 0 while printing an error message (AGENTS.md §9).
         */
        fun detectCommandError(stdout: String, stderr: String): String? {
            val errText = stderr.trim()
            if (errText.isNotEmpty()) {
                return errText.lineSequence().firstOrNull { it.isNotBlank() }?.take(200)
            }
            for (line in stdout.lineSequence()) {
                val trimmed = line.trim()
                if (trimmed.isEmpty()) continue
                if (AM_ERROR_MARKERS.any { trimmed.contains(it, ignoreCase = true) }) {
                    return trimmed.take(200)
                }
            }
            return null
        }
    }
}
