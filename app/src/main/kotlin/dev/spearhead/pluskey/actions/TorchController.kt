package dev.spearhead.pluskey.actions

import android.content.Context
import android.hardware.camera2.CameraAccessException
import android.hardware.camera2.CameraCharacteristics
import android.hardware.camera2.CameraManager
import java.io.Closeable
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Toggles the device flashlight using [CameraManager.setTorchMode] while tracking live state
 * via [CameraManager.TorchCallback] (AGENTS.md §9). Holds no wakelock and does no polling.
 */
class TorchController(
    context: Context,
) : Closeable {

    private val cameraManager = context.getSystemService(CameraManager::class.java)
    private val torchStates = ConcurrentHashMap<String, Boolean>()
    private val registered = AtomicBoolean(false)
    private val initialStateLatch = CountDownLatch(1)
    private val callbackExecutor = Executors.newSingleThreadExecutor { runnable ->
        Thread(runnable, "pluskey-torch-cb").apply { isDaemon = true }
    }

    private val callback = object : CameraManager.TorchCallback() {
        override fun onTorchModeChanged(cameraId: String, enabled: Boolean) {
            torchStates[cameraId] = enabled
            initialStateLatch.countDown()
        }

        override fun onTorchModeUnavailable(cameraId: String) {
            torchStates.remove(cameraId)
            initialStateLatch.countDown()
        }
    }

    fun startTracking() {
        val manager = cameraManager ?: return
        if (registered.compareAndSet(false, true)) {
            manager.registerTorchCallback(callbackExecutor, callback)
        }
    }

    override fun close() {
        val manager = cameraManager ?: return
        if (registered.compareAndSet(true, false)) {
            manager.unregisterTorchCallback(callback)
        }
    }

    @Synchronized
    fun toggle(): ActionResult {
        val manager = cameraManager ?: return ActionResult.Failure(
            whatHappened = "Could not access flashlight.",
            why = "Camera service is not available on this device.",
            fix = "Try another action.",
        )

        startTracking()

        val cameraId = findFlashCameraId(manager) ?: return ActionResult.Failure(
            whatHappened = "Could not toggle flashlight.",
            why = "No camera with a flash unit was found.",
            fix = "Try another action.",
        )

        // On cold start (e.g. TorchActionReceiver), wait briefly for the initial TorchCallback
        // delivery so we invert the real current torch state rather than assuming off.
        if (!torchStates.containsKey(cameraId)) {
            runCatching {
                initialStateLatch.await(INITIAL_CALLBACK_WAIT_MS, TimeUnit.MILLISECONDS)
            }
        }

        val currentlyEnabled = torchStates[cameraId] ?: false
        val nextEnabled = !currentlyEnabled
        return try {
            manager.setTorchMode(cameraId, nextEnabled)
            torchStates[cameraId] = nextEnabled
            ActionResult.Success(
                if (nextEnabled) "Flashlight turned on." else "Flashlight turned off.",
            )
        } catch (e: CameraAccessException) {
            ActionResult.Failure(
                whatHappened = "Could not toggle flashlight.",
                why = e.message?.takeIf { it.isNotBlank() } ?: "The camera flash is currently in use.",
                fix = "Close any camera app and try again.",
            )
        } catch (e: SecurityException) {
            ActionResult.Failure(
                whatHappened = "Could not toggle flashlight.",
                why = e.message?.takeIf { it.isNotBlank() } ?: "Flashlight access was denied by the system.",
                fix = "Check system camera restrictions and try again.",
            )
        }
    }

    private fun findFlashCameraId(manager: CameraManager): String? {
        return try {
            var fallbackId: String? = null
            for (id in manager.cameraIdList) {
                val chars = manager.getCameraCharacteristics(id)
                val hasFlash = chars.get(CameraCharacteristics.FLASH_INFO_AVAILABLE) == true
                if (!hasFlash) continue
                val facing = chars.get(CameraCharacteristics.LENS_FACING)
                if (facing == CameraCharacteristics.LENS_FACING_BACK) {
                    return id
                }
                if (fallbackId == null) {
                    fallbackId = id
                }
            }
            fallbackId
        } catch (_: CameraAccessException) {
            null
        }
    }

    private companion object {
        const val INITIAL_CALLBACK_WAIT_MS = 400L
    }
}
