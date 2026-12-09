package dev.spearhead.pluskey.backend.shizuku

import android.content.ComponentName
import android.content.Context
import android.content.ServiceConnection
import android.os.IBinder
import android.provider.Settings
import dev.spearhead.pluskey.BuildConfig
import dev.spearhead.pluskey.actions.ActionResult
import dev.spearhead.pluskey.core.model.BackendStatus
import dev.spearhead.pluskey.core.model.BackendType
import dev.spearhead.pluskey.core.model.KeyAction
import dev.spearhead.pluskey.core.model.PlusKeySettings
import dev.spearhead.pluskey.data.SettingsRepository
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import rikka.shizuku.Shizuku

data class ShizukuBackendState(
    val env: ShizukuEnvironmentState = ShizukuEnvironmentState(),
    val status: BackendStatus = BackendStatus.Disabled,
    val daemonConnected: Boolean = false,
    val daemonMayBeAlive: Boolean = false,
    val appliedConfigRevision: Long = -1L,
    val expectedConfigRevision: Long = 0L,
    val devicePath: String? = null,
    val errorMessage: String? = null,
    val eventsReceived: Long = 0L,
    val staleDropped: Long = 0L,
    val screenOffIgnored: Long = 0L,
    val recentEvents: List<DiagnosticEvent> = emptyList(),
) {
    val configNotApplied: Boolean
        get() = daemonConnected && appliedConfigRevision != expectedConfigRevision
}

/**
 * Manages Backend A (Shizuku/Nightzuku UserService) lifecycle, config push, diagnostics,
 * and confirmed-stop tracking (AGENTS.md §3, §5, §7).
 */
class ShizukuBackend(
    context: Context,
    private val settingsRepository: SettingsRepository,
) {
    private val appContext = context.applicationContext
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val mutex = Mutex()

    private val _state = MutableStateFlow(ShizukuBackendState())
    val state: StateFlow<ShizukuBackendState> = _state.asStateFlow()

    private val serviceArgs: Shizuku.UserServiceArgs = Shizuku.UserServiceArgs(
        ComponentName(appContext.packageName, ListenerUserService::class.java.name),
    )
        .daemon(true)
        .processNameSuffix(DaemonProtocol.PROCESS_NAME_SUFFIX)
        .debuggable(BuildConfig.DEBUG)
        .version(DaemonProtocol.SERVICE_VERSION)
        .tag(DaemonProtocol.USER_SERVICE_TAG)

    @Volatile
    private var boundService: IListenerService? = null

    @Volatile
    private var boundBinder: IBinder? = null

    @Volatile
    private var bindingInProgress: Boolean = false

    @Volatile
    private var latestSettings: PlusKeySettings = PlusKeySettings()

    @Volatile
    private var pendingDeathLatch: CountDownLatch? = null

    private val deathRecipient = IBinder.DeathRecipient {
        pendingDeathLatch?.countDown()
        boundService = null
        boundBinder = null
        bindingInProgress = false
        scope.launch {
            reconcile(latestSettings)
        }
    }

    private val eventCallback = object : IListenerEventCallback.Stub() {
        override fun onStatusChanged(statusJson: String?) {
            val snap = DaemonProtocol.decodeStatus(statusJson) ?: return
            applyDaemonSnapshot(snap)
        }

        override fun onDiagnosticEvent(eventJson: String?) {
            val event = DaemonProtocol.decodeDiagnosticEvent(eventJson) ?: return
            val current = _state.value
            val updated = (listOf(event) + current.recentEvents)
                .take(DaemonProtocol.MAX_DIAGNOSTIC_EVENTS)
            _state.value = current.copy(recentEvents = updated)
        }
    }

    private val serviceConnection = object : ServiceConnection {
        override fun onServiceConnected(name: ComponentName?, binder: IBinder?) {
            bindingInProgress = false
            if (binder == null || !binder.pingBinder()) {
                boundService = null
                boundBinder = null
                scope.launch { reconcile(latestSettings) }
                return
            }
            val service = IListenerService.Stub.asInterface(binder)
            boundBinder = binder
            boundService = service
            runCatching { binder.linkToDeath(deathRecipient, 0) }
            scope.launch {
                onConnectedSync(service)
            }
        }

        override fun onServiceDisconnected(name: ComponentName?) {
            bindingInProgress = false
            boundService = null
            boundBinder = null
            pendingDeathLatch?.countDown()
            scope.launch { reconcile(latestSettings) }
        }
    }

    fun updateEnvironment(env: ShizukuEnvironmentState) {
        _state.value = _state.value.copy(env = env)
    }

    fun isBlockingLogcat(): Boolean {
        val current = _state.value
        return current.status == BackendStatus.StopUnconfirmed || current.daemonMayBeAlive
    }

    fun onAppForegrounded() {
        ShizukuBinderMonitor.refresh()
        scope.launch {
            val settings = settingsRepository.settings.first()
            reconcile(settings)
        }
    }

    fun requestPermissionFromUserTap(): Boolean =
        ShizukuBinderMonitor.requestPermissionFromUserTap()

    suspend fun reconcile(settings: PlusKeySettings): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            reconcileLocked(settings)
        }
    }

    suspend fun stopAndConfirm(settings: PlusKeySettings): Boolean = withContext(Dispatchers.IO) {
        mutex.withLock {
            latestSettings = settings
            ShizukuBinderMonitor.refresh()
            val env = ShizukuBinderMonitor.state.value
            val currentBootCount = readBootCount()
            var persistence = settingsRepository.daemonPersistence.first()
            if (persistence.daemonMayBeAlive &&
                persistence.bootCount >= 0 &&
                currentBootCount >= 0 &&
                persistence.bootCount != currentBootCount
            ) {
                settingsRepository.setDaemonMayBeAlive(false, currentBootCount)
                persistence = persistence.copy(daemonMayBeAlive = false)
            }
            ensureStoppedLocked(env, persistence.daemonMayBeAlive, currentBootCount, settings)
            val updated = _state.value
            !updated.daemonMayBeAlive && updated.status != BackendStatus.StopUnconfirmed
        }
    }

    suspend fun restartDaemon(settings: PlusKeySettings): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            latestSettings = settings
            ShizukuBinderMonitor.refresh()
            val env = ShizukuBinderMonitor.state.value
            val currentBootCount = readBootCount()
            val persistence = settingsRepository.daemonPersistence.first()
            ensureStoppedLocked(env, persistence.daemonMayBeAlive, currentBootCount, settings)
            if (!_state.value.daemonMayBeAlive) {
                reconcileLocked(settings)
            }
        }
    }

    private suspend fun reconcileLocked(settings: PlusKeySettings) {
        latestSettings = settings
        ShizukuBinderMonitor.refresh()
        val env = ShizukuBinderMonitor.state.value

        // Check boot count: if device rebooted since daemonMayBeAlive was saved, daemon is gone.
        var persistence = settingsRepository.daemonPersistence.first()
        val currentBootCount = readBootCount()
        if (persistence.daemonMayBeAlive &&
            persistence.bootCount >= 0 &&
            currentBootCount >= 0 &&
            persistence.bootCount != currentBootCount
        ) {
            settingsRepository.setDaemonMayBeAlive(false, currentBootCount)
            persistence = persistence.copy(daemonMayBeAlive = false)
        }

        val shouldRun = settings.enabled && settings.activeBackend == BackendType.SHIZUKU
        if (!shouldRun) {
            ensureStoppedLocked(env, persistence.daemonMayBeAlive, currentBootCount, settings)
            return
        }

        // Should run Backend A
        if (!env.binderAlive) {
            detachLocalReferenceOnly()
            _state.value = _state.value.copy(
                env = env,
                status = BackendStatus.NeedsSetup,
                daemonConnected = false,
                daemonMayBeAlive = persistence.daemonMayBeAlive,
                expectedConfigRevision = settings.configRevision,
                errorMessage = "Shizuku is not running. Nightzuku or Shizuku is stopped or its legacy wire is off. Open Nightzuku and start the service.",
            )
            return
        }

        if (env.isPreV11) {
            _state.value = _state.value.copy(
                env = env,
                status = BackendStatus.Error,
                daemonConnected = false,
                daemonMayBeAlive = persistence.daemonMayBeAlive,
                expectedConfigRevision = settings.configRevision,
                errorMessage = "Shizuku version is unsupported. PlusKey Utility requires Shizuku v11 or newer. Update Nightzuku or Shizuku.",
            )
            return
        }

        if (!env.permissionGranted) {
            _state.value = _state.value.copy(
                env = env,
                status = BackendStatus.NeedsSetup,
                daemonConnected = false,
                daemonMayBeAlive = persistence.daemonMayBeAlive,
                expectedConfigRevision = settings.configRevision,
                errorMessage = if (env.permanentlyDenied) {
                    "Shizuku permission was denied. Access is blocked for PlusKey Utility. Open Nightzuku, find PlusKey Utility in allowed apps, and enable it."
                } else {
                    "Shizuku permission is missing. PlusKey Utility cannot start its listener without permission. Open Set up and tap Grant permission."
                },
            )
            return
        }

        if (!env.hasValidUid) {
            _state.value = _state.value.copy(
                env = env,
                status = BackendStatus.Error,
                daemonConnected = false,
                daemonMayBeAlive = persistence.daemonMayBeAlive,
                expectedConfigRevision = settings.configRevision,
                errorMessage = "Unsupported Shizuku privilege (UID ${env.uid ?: "unknown"}). The listener requires UID 2000 (shell) or 0. Restart Nightzuku in shell mode.",
            )
            return
        }

        val service = boundService
        if (service != null && boundBinder?.pingBinder() == true) {
            pushConfigAndStartLocked(service, settings)
            return
        }

        // Not bound yet: persist daemonMayBeAlive=true BEFORE first bind (AGENTS.md §7).
        if (!persistence.daemonMayBeAlive || persistence.bootCount != currentBootCount) {
            settingsRepository.setDaemonMayBeAlive(true, currentBootCount)
        }

        _state.value = _state.value.copy(
            env = env,
            status = BackendStatus.Starting,
            daemonConnected = false,
            daemonMayBeAlive = true,
            expectedConfigRevision = settings.configRevision,
            errorMessage = null,
        )

        if (!bindingInProgress) {
            bindingInProgress = true
            runCatching {
                Shizuku.bindUserService(serviceArgs, serviceConnection)
            }.onFailure { err ->
                bindingInProgress = false
                _state.value = _state.value.copy(
                    status = BackendStatus.Error,
                    errorMessage = "Could not start Shizuku listener. ${err.message ?: "UserService binding failed."} Check Nightzuku UserService permission and tap Restart listener.",
                )
            }
        }
    }

    suspend fun testAction(action: KeyAction): ActionResult = withContext(Dispatchers.IO) {
        val service = boundService
        val binder = boundBinder
        if (service == null || binder == null || !binder.pingBinder()) {
            return@withContext ActionResult.Failure(
                whatHappened = "Shizuku listener is not connected.",
                why = "Backend A must be connected to test shell actions.",
                fix = "Enable Remapping with Shizuku selected and complete setup first.",
            )
        }
        return@withContext try {
            val raw = service.testAction(DaemonProtocol.encodeAction(action))
            DaemonProtocol.decodeActionResult(raw)
        } catch (e: Exception) {
            ActionResult.Failure(
                whatHappened = "Could not run shell test action.",
                why = e.message?.takeIf { it.isNotBlank() } ?: "Lost connection to Shizuku UserService.",
                fix = "Check Backend status and try again.",
            )
        }
    }

    private suspend fun onConnectedSync(service: IListenerService): Unit = withContext(Dispatchers.IO) {
        mutex.withLock {
            val settings = latestSettings
            val shouldRun = settings.enabled && settings.activeBackend == BackendType.SHIZUKU
            if (!shouldRun) {
                ensureStoppedLocked(
                    env = ShizukuBinderMonitor.state.value,
                    daemonMayBeAlive = true,
                    currentBootCount = readBootCount(),
                    settings = settings,
                )
                return@withLock
            }

            val proto = runCatching { service.protocolVersion() }.getOrDefault(-1)
            if (proto != DaemonProtocol.PROTOCOL_VERSION) {
                _state.value = _state.value.copy(
                    status = BackendStatus.Error,
                    daemonConnected = false,
                    errorMessage = "Shizuku listener is out of date (protocol $proto vs ${DaemonProtocol.PROTOCOL_VERSION}). An older daemon is still running after an update. Tap Restart listener to replace it.",
                )
                return@withLock
            }

            runCatching { service.setEventListener(eventCallback) }
            pushConfigAndStartLocked(service, settings)
        }
    }

    private fun pushConfigAndStartLocked(
        service: IListenerService,
        settings: PlusKeySettings,
    ) {
        val configJson = DaemonProtocol.encodeConfig(settings)
        val configOk = runCatching { service.applyConfig(configJson) }.getOrDefault(false)
        if (!configOk) {
            _state.value = _state.value.copy(
                daemonConnected = true,
                status = BackendStatus.Error,
                expectedConfigRevision = settings.configRevision,
                errorMessage = "Settings could not be applied. The Shizuku listener rejected the configuration. Tap Restart listener or re-save your actions.",
            )
            return
        }
        runCatching { service.start() }
        val statusRaw = runCatching { service.getStatus() }.getOrNull()
        val snap = DaemonProtocol.decodeStatus(statusRaw)
        if (snap != null) {
            applyDaemonSnapshot(snap, expectedRevision = settings.configRevision)
        } else {
            _state.value = _state.value.copy(
                daemonConnected = true,
                expectedConfigRevision = settings.configRevision,
            )
        }
    }

    /**
     * Proves the daemon is stopped and destroyed before clearing [daemonMayBeAlive] (AGENTS.md §7).
     * Also peeks on every foreground/binder arrival to stop any stray daemon.
     */
    private suspend fun ensureStoppedLocked(
        env: ShizukuEnvironmentState,
        daemonMayBeAlive: Boolean,
        currentBootCount: Int,
        settings: PlusKeySettings,
    ) {
        var confirmedGone = false
        val heldService = boundService
        val heldBinder = boundBinder

        if (heldService != null && heldBinder != null && heldBinder.pingBinder()) {
            confirmedGone = stopAndConfirmBinderDeath(heldService, heldBinder, serviceConnection)
            detachLocalReferenceOnly()
        } else if (env.binderAlive && !env.isPreV11 && env.permissionGranted) {
            // Peek for a stray daemon even if we don't hold a local reference (AGENTS.md §7).
            val peekResult = peekAndStopStrayDaemon()
            confirmedGone = peekResult
        } else if (!daemonMayBeAlive) {
            confirmedGone = true
        }

        if (confirmedGone) {
            if (daemonMayBeAlive) {
                settingsRepository.setDaemonMayBeAlive(false, currentBootCount)
            }
            val nextStatus = when {
                !settings.enabled -> BackendStatus.Disabled
                settings.activeBackend == BackendType.NONE -> BackendStatus.NeedsSetup
                else -> BackendStatus.Stopped
            }
            _state.value = _state.value.copy(
                env = env,
                status = nextStatus,
                daemonConnected = false,
                daemonMayBeAlive = false,
                appliedConfigRevision = -1L,
                expectedConfigRevision = settings.configRevision,
                devicePath = null,
                errorMessage = null,
            )
        } else {
            // Flag remains set: NEVER show Disabled and NEVER start Backend B (AGENTS.md §7).
            _state.value = _state.value.copy(
                env = env,
                status = BackendStatus.StopUnconfirmed,
                daemonConnected = false,
                daemonMayBeAlive = true,
                expectedConfigRevision = settings.configRevision,
                errorMessage = "Could not confirm the Shizuku listener stopped. Nightzuku is unavailable so PlusKey Utility cannot verify the daemon exited. Restore Nightzuku access and tap Check again, or reboot your phone.",
            )
        }
    }

    private fun stopAndConfirmBinderDeath(
        service: IListenerService,
        binder: IBinder,
        connection: ServiceConnection,
    ): Boolean {
        val deathLatch = CountDownLatch(1)
        pendingDeathLatch = deathLatch
        val localDeath = IBinder.DeathRecipient { deathLatch.countDown() }
        runCatching { binder.linkToDeath(localDeath, 0) }
        runCatching { service.setEventListener(null) }
        runCatching { service.stopListening() }
        runCatching { Shizuku.unbindUserService(serviceArgs, connection, true) }

        if (!binder.pingBinder()) {
            pendingDeathLatch = null
            return true
        }
        val died = runCatching { deathLatch.await(STOP_DEATH_TIMEOUT_MS, TimeUnit.MILLISECONDS) }
            .getOrDefault(false)
        pendingDeathLatch = null
        return died || !binder.pingBinder()
    }

    private fun peekAndStopStrayDaemon(): Boolean {
        val peekLatch = CountDownLatch(1)
        var peekedBinder: IBinder? = null
        val peekConn = object : ServiceConnection {
            override fun onServiceConnected(name: ComponentName?, service: IBinder?) {
                peekedBinder = service
                peekLatch.countDown()
            }

            override fun onServiceDisconnected(name: ComponentName?) {
                peekLatch.countDown()
            }
        }

        val version = runCatching { Shizuku.peekUserService(serviceArgs, peekConn) }.getOrDefault(-1)
        if (version < 0) {
            // Shizuku confirmed no running daemon for this tag.
            return true
        }

        runCatching { peekLatch.await(2, TimeUnit.SECONDS) }
        val binder = peekedBinder ?: return false
        val svc = IListenerService.Stub.asInterface(binder)
        return stopAndConfirmBinderDeath(svc, binder, peekConn)
    }

    private fun detachLocalReferenceOnly() {
        val binder = boundBinder
        if (binder != null) {
            runCatching { binder.unlinkToDeath(deathRecipient, 0) }
        }
        boundService = null
        boundBinder = null
        bindingInProgress = false
    }

    private fun applyDaemonSnapshot(
        snap: DaemonStatusSnapshot,
        expectedRevision: Long = latestSettings.configRevision,
    ) {
        val current = _state.value
        _state.value = current.copy(
            status = snap.status,
            daemonConnected = true,
            appliedConfigRevision = snap.appliedConfigRevision,
            expectedConfigRevision = expectedRevision,
            devicePath = snap.devicePath,
            errorMessage = snap.errorMessage,
            eventsReceived = snap.eventsReceived,
            staleDropped = snap.staleDropped,
            screenOffIgnored = snap.screenOffIgnored,
            recentEvents = snap.recentEvents,
        )
    }

    private fun readBootCount(): Int = runCatching {
        Settings.Global.getInt(appContext.contentResolver, Settings.Global.BOOT_COUNT, -1)
    }.getOrDefault(-1)

    companion object {
        private const val STOP_DEATH_TIMEOUT_MS = 5_000L
    }
}
