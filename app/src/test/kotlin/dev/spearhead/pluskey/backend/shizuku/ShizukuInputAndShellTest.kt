package dev.spearhead.pluskey.backend.shizuku

import dev.spearhead.pluskey.actions.ActionResult
import dev.spearhead.pluskey.core.model.KeyAction
import java.nio.ByteBuffer
import java.nio.ByteOrder
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ShizukuInputAndShellTest {

    @Test
    fun discoveryPicksOnlyGpioKeysWith02dfIgnoringOtherGpioKeys() {
        val sample = """
            add device 1: /dev/input/event1
              name:     "gpio-keys"
              events:
                KEY (0001): 0072  0073
              input props:
                <none>
            add device 2: /dev/input/event0
              name:     "gpio-keys"
              events:
                KEY (0001): 0074  02df
              input props:
                <none>
            add device 3: /dev/input/event2
              name:     "other-device"
              events:
                KEY (0001): 02df
        """.trimIndent()

        assertEquals(
            DeviceDiscoveryResult.Found("/dev/input/event0"),
            InputDeviceDiscovery.parseGeteventOutput(sample),
        )
    }

    @Test
    fun discoveryHandlesMultilineKeyListAndDepressedAsterisk() {
        val sample = """
            add device 1: /dev/input/event4
              name:     "gpio-keys"
              events:
                KEY (0001): 0072  0073  0074
                            02df* 02e0
                SYN (0000): 0000
              input props:
                <none>
        """.trimIndent()

        assertEquals(
            DeviceDiscoveryResult.Found("/dev/input/event4"),
            InputDeviceDiscovery.parseGeteventOutput(sample),
        )
    }

    @Test
    fun discoveryReturnsErrorOnZeroOrMultipleMatches() {
        val none = """
            add device 1: /dev/input/event1
              name:     "gpio-keys"
              events:
                KEY (0001): 0072
        """.trimIndent()
        assertEquals(DeviceDiscoveryResult.NotFound, InputDeviceDiscovery.parseGeteventOutput(none))

        val multiple = """
            add device 1: /dev/input/event0
              name:     "gpio-keys"
              events:
                KEY (0001): 02df
            add device 2: /dev/input/event5
              name:     "gpio-keys"
              events:
                KEY (0001): 02df
        """.trimIndent()
        assertEquals(
            DeviceDiscoveryResult.MultipleMatches(listOf("/dev/input/event0", "/dev/input/event5")),
            InputDeviceDiscovery.parseGeteventOutput(multiple),
        )
    }

    @Test
    fun inputEventParserParses64BitDownUpRepeatSynDroppedAndStale() {
        val nowMs = 1_765_000_000_500L
        val sec = nowMs / 1_000L
        val usec = (nowMs % 1_000L) * 1_000L

        val downBytes = buildEvent64(sec, usec, InputEventParser.EV_KEY, InputEventParser.PLUS_KEY_CODE, 1)
        assertEquals(
            ParsedRawInput.KeyDown(nowMs),
            InputEventParser.parse(downBytes, 0, is64Bit = true, nowWallClockMs = nowMs, byteOrder = ByteOrder.LITTLE_ENDIAN),
        )

        val upBytes = buildEvent64(sec, usec, InputEventParser.EV_KEY, InputEventParser.PLUS_KEY_CODE, 0)
        assertEquals(
            ParsedRawInput.KeyUp(nowMs),
            InputEventParser.parse(upBytes, 0, is64Bit = true, nowWallClockMs = nowMs, byteOrder = ByteOrder.LITTLE_ENDIAN),
        )

        val repeatBytes = buildEvent64(sec, usec, InputEventParser.EV_KEY, InputEventParser.PLUS_KEY_CODE, 2)
        assertEquals(
            ParsedRawInput.Ignored,
            InputEventParser.parse(repeatBytes, 0, is64Bit = true, nowWallClockMs = nowMs, byteOrder = ByteOrder.LITTLE_ENDIAN),
        )

        val wrongCodeBytes = buildEvent64(sec, usec, InputEventParser.EV_KEY, 0x0072, 1)
        assertEquals(
            ParsedRawInput.Ignored,
            InputEventParser.parse(wrongCodeBytes, 0, is64Bit = true, nowWallClockMs = nowMs, byteOrder = ByteOrder.LITTLE_ENDIAN),
        )

        val synDroppedBytes = buildEvent64(sec, usec, InputEventParser.EV_SYN, InputEventParser.SYN_DROPPED, 0)
        assertEquals(
            ParsedRawInput.SynDropped,
            InputEventParser.parse(synDroppedBytes, 0, is64Bit = true, nowWallClockMs = nowMs, byteOrder = ByteOrder.LITTLE_ENDIAN),
        )

        // Wall-clock timestamp 2_001 ms old -> stale
        val staleMs = nowMs - 2_001L
        val staleBytes = buildEvent64(staleMs / 1_000L, (staleMs % 1_000L) * 1_000L, InputEventParser.EV_KEY, InputEventParser.PLUS_KEY_CODE, 1)
        val staleResult = InputEventParser.parse(staleBytes, 0, is64Bit = true, nowWallClockMs = nowMs, byteOrder = ByteOrder.LITTLE_ENDIAN)
        assertTrue(staleResult is ParsedRawInput.Stale)
    }

    @Test
    fun shellCommandErrorDetectsAmErrorsEvenWithExitCodeZero() {
        assertNull(
            ShellActionExecutor.detectCommandError(
                stdout = "Starting: Intent { act=android.intent.action.MAIN cmp=com.example/.Main }",
                stderr = "",
            ),
        )
        assertNotNull(
            ShellActionExecutor.detectCommandError(
                stdout = "Error: Activity not started, unable to resolve Intent { ... }",
                stderr = "",
            ),
        )
        assertNotNull(
            ShellActionExecutor.detectCommandError(
                stdout = "",
                stderr = "SecurityException: Permission Denial",
            ),
        )
    }

    @Test
    fun torchBroadcastResultParsesSuccessFailureAndUnhandled() {
        assertTrue(ShellActionExecutor.SHIZUKU_SUPPORTED_ACTIONS.isSupported(KeyAction.ToggleTorch))

        val ok = ShellActionExecutor.parseTorchBroadcastResult(
            """
            Broadcasting: Intent { act=dev.spearhead.pluskey.ACTION_TOGGLE_TORCH cmp=dev.spearhead.pluskey/.actions.TorchActionReceiver }
            Broadcast completed: result=1, data="Flashlight turned on."
            """.trimIndent(),
        )
        assertEquals(ActionResult.Success("Flashlight turned on."), ok)

        val rejected = ShellActionExecutor.parseTorchBroadcastResult(
            """
            Broadcasting: Intent { act=dev.spearhead.pluskey.ACTION_TOGGLE_TORCH }
            Broadcast completed: result=2, data="Screen is off."
            """.trimIndent(),
        )
        assertTrue(rejected is ActionResult.Failure)
        assertEquals("Screen is off.", (rejected as ActionResult.Failure).why)

        val unhandled = ShellActionExecutor.parseTorchBroadcastResult(
            """
            Broadcasting: Intent { act=dev.spearhead.pluskey.ACTION_TOGGLE_TORCH }
            Broadcast completed: result=0
            """.trimIndent(),
        )
        assertTrue(unhandled is ActionResult.Failure)
        assertTrue((unhandled as ActionResult.Failure).why.contains("result=0"))
    }

    private fun buildEvent64(
        tvSec: Long,
        tvUsec: Long,
        type: Int,
        code: Int,
        value: Int,
    ): ByteArray = ByteBuffer.allocate(InputEventParser.EVENT_SIZE_64)
        .order(ByteOrder.LITTLE_ENDIAN)
        .putLong(tvSec)
        .putLong(tvUsec)
        .putShort(type.toShort())
        .putShort(code.toShort())
        .putInt(value)
        .array()
}
