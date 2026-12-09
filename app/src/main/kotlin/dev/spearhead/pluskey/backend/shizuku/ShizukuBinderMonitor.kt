package dev.spearhead.pluskey.backend.shizuku

import android.content.pm.PackageManager
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import rikka.shizuku.Shizuku

data class ShizukuEnvironmentState(
    val binderAlive: Boolean = false,
    val isPreV11: Boolean = false,
    val permissionGranted: Boolean = false,
    val permanentlyDenied: Boolean = false,
    val uid: Int? = null,
    val shizukuVersion: Int? = null,
) {
    val hasValidUid: Boolean
        get() = uid == 2000 || uid == 0
}

/**
 * Process-wide Shizuku binder and permission listener registered once in [PlusKeyApplication]
 * before any other Shizuku API is invoked (AGENTS.md §7).
 */
object ShizukuBinderMonitor {

    const val PERMISSION_REQUEST_CODE = 7350

    private val _state = MutableStateFlow(ShizukuEnvironmentState())
    val state: StateFlow<ShizukuEnvironmentState> = _state.asStateFlow()

    @Volatile
    private var registered = false

    @Volatile
    private var permissionRequestedOnce = false

    private val binderReceivedListener = Shizuku.OnBinderReceivedListener {
        refresh()
    }

    private val binderDeadListener = Shizuku.OnBinderDeadListener {
        _state.value = ShizukuEnvironmentState(binderAlive = false)
    }

    private val permissionResultListener =
        Shizuku.OnRequestPermissionResultListener { requestCode, grantResult ->
            if (requestCode == PERMISSION_REQUEST_CODE) {
                val granted = grantResult == PackageManager.PERMISSION_GRANTED
                refresh(lastExplicitDenial = !granted)
            }
        }

    fun registerInApplication() {
        if (registered) return
        synchronized(this) {
            if (registered) return
            registered = true
            Shizuku.addBinderReceivedListenerSticky(binderReceivedListener)
            Shizuku.addBinderDeadListener(binderDeadListener)
            Shizuku.addRequestPermissionResultListener(permissionResultListener)
        }
    }

    fun refresh(lastExplicitDenial: Boolean = false) {
        val alive = runCatching { Shizuku.pingBinder() }.getOrDefault(false)
        if (!alive) {
            _state.value = ShizukuEnvironmentState(binderAlive = false)
            return
        }
        val preV11 = runCatching { Shizuku.isPreV11() }.getOrDefault(true)
        if (preV11) {
            _state.value = ShizukuEnvironmentState(
                binderAlive = true,
                isPreV11 = true,
            )
            return
        }
        val granted = runCatching {
            Shizuku.checkSelfPermission() == PackageManager.PERMISSION_GRANTED
        }.getOrDefault(false)
        val shouldShowRationale = if (granted) {
            false
        } else {
            runCatching { Shizuku.shouldShowRequestPermissionRationale() }.getOrDefault(false)
        }
        // Per AGENTS.md §7: when "deny and don't ask again" is chosen,
        // shouldShowRequestPermissionRationale() is true (Shizuku API semantics:
        // returns true when user selected "Deny and don't ask again").
        val permanentlyDenied = !granted && (shouldShowRationale || (lastExplicitDenial && permissionRequestedOnce))
        val uid = runCatching { Shizuku.getUid() }.getOrNull()
        val version = runCatching { Shizuku.getVersion() }.getOrNull()

        _state.value = ShizukuEnvironmentState(
            binderAlive = true,
            isPreV11 = false,
            permissionGranted = granted,
            permanentlyDenied = permanentlyDenied,
            uid = uid,
            shizukuVersion = version,
        )
    }

    /**
     * Must be called ONLY from an explicit user tap (AGENTS.md §7).
     */
    fun requestPermissionFromUserTap(): Boolean {
        refresh()
        val current = _state.value
        if (!current.binderAlive || current.isPreV11 || current.permissionGranted) {
            return false
        }
        if (current.permanentlyDenied) {
            return false
        }
        permissionRequestedOnce = true
        return runCatching {
            Shizuku.requestPermission(PERMISSION_REQUEST_CODE)
            true
        }.getOrDefault(false)
    }
}
