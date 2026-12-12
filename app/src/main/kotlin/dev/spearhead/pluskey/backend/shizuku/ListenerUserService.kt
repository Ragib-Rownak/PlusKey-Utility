package dev.spearhead.pluskey.backend.shizuku

import android.content.Context
import android.net.LocalServerSocket
import android.os.Binder
import android.os.Handler
import android.os.HandlerThread
import android.os.Process
import android.os.SystemClock
import androidx.annotation.Keep
import dev.spearhead.pluskey.actions.ActionResult
import dev.spearhead.pluskey.core.engine.ActionDispatcher
import dev.spearhead.pluskey.core.engine.ActionExecutionHandle
import dev.spearhead.pluskey.core.engine.ActionRequest
import dev.spearhead.pluskey.core.engine.AsyncActionRunner
import dev.spearhead.pluskey.core.engine.Cancellable
import dev.spearhead.pluskey.core.engine.DropReason
import dev.spearhead.pluskey.core.engine.EngineClock
import dev.spearhead.pluskey.core.engine.EngineScheduler
import dev.spearhead.pluskey.core.engine.GestureEngine
import dev.spearhead.pluskey.core.engine.GestureEngineConfig
import dev.spearhead.pluskey.core.engine.GestureObserver
import dev.spearhead.pluskey.core.engine.ScreenLockState
import dev.spearhead.pluskey.core.model.BackendStatus
import dev.spearhead.pluskey.core.model.GestureType
import dev.spearhead.pluskey.core.model.KeyAction
import java.io.File
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.system.exitProcess

/**
 * Shizuku UserService running in the shell process (UID 2000 or 0) (AGENTS.md §7).
 *
 * Security & lifecycle rules:
 * - Instantiated by Shizuku via no-arg or (Context) constructor (@Keep + R8 rules).
 * - Never uses registerReceiver, DataStore, app files, wakelocks, or polling loops.
 * - Verifies Binder.getCallingUid() == our app UID on every AIDL call.
 * - Re-verifies app installation & UID on every key press; self-destroys if changed/uninstalled.
 * - Enforces a single live listener instance via an abstract-namespace LocalServerSocket lock.
 */
@Keep
class ListenerUserService : IListenerService.Stub {

    private val context: Context?

    constructor() {
        this.context = null
        initialize()
    }

    constructor(context: Context) {
        this.context = context
        initialize()
    }

    private lateinit var engineThread: HandlerThread
    private lateinit var engineHandler: Handler
    private val actionWorker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "pluskey-shell-action").apply { isDaemon = true }
    }

    private lateinit var screenLockReader: ShellScreenLockReader
    private lateinit var shellExecutor: ShellActionExecutor
    private lateinit var actionDispatcher: ActionDispatcher
    private lateinit var gestureEngine: GestureEngine

    private val destroyed = AtomicBoolean(false)
    private val eventListener = AtomicReference<IListenerEventCallback?>(null)

    private var expectedAppUid: Int = -1
    private var instanceLockSocket: LocalServerSocket? = null
    private var singleInstanceError: String? = null

    // Engine-thread-only state
    private var currentStatus: BackendStatus = BackendStatus.Stopped
    private var appliedConfigRevision: Long = -1L
    private var activeDevicePath: String? = null
    private var lastErrorMessage: String? = null
    private var inputReader: InputReader? = null
    private var retryAttempt: Int = 0
    private var pendingRetryRunnable: Runnable? = null
    private var hasSeenRealKeyEvent: Boolean = false

    private var eventsReceived: Long = 0L
    private var staleDropped: Long = 0L
    private var screenOffIgnored: Long = 0L
    private val recentEvents = ArrayDeque<DiagnosticEvent>(DaemonProtocol.MAX_DIAGNOSTIC_EVENTS)

    private val timeFormat = ThreadLocal.withInitial {
        SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    }

    private fun initialize() {
        expectedAppUid = resolveAppPackageUid() ?: -1

        instanceLockSocket = acquireInstanceLock()
        if (instanceLockSocket == null) {
            singleInstanceError = "Another PlusKey listener instance is already running."
            currentStatus = BackendStatus.Error
            lastErrorMessage = singleInstanceError
        }

        engineThread = HandlerThread("pluskey-engine").apply { start() }
        engineHandler = Handler(engineThread.looper)
        screenLockReader = ShellScreenLockReader(context)
        shellExecutor = ShellActionExecutor(APP_PACKAGE)

        val clock = object : EngineClock {
            override fun uptimeMillis(): Long = SystemClock.uptimeMillis()
            override fun elapsedRealtimeMillis(): Long = SystemClock.elapsedRealtime()
        }

        val scheduler = object : EngineScheduler {
            override fun schedule(delayMs: Long, task: Runnable): Cancellable {
                engineHandler.postDelayed(task, delayMs.coerceAtLeast(0L))
                return Cancellable { engineHandler.removeCallbacks(task) }
            }
        }

        val observer = object : GestureObserver {
            override fun onGestureFired(gesture: GestureType, action: KeyAction) {
                val label = when (gesture) {
                    GestureType.SINGLE -> "short"
                    GestureType.DOUBLE -> "double"
                    GestureType.LONG -> "hold"
                }
                recordDiagnosticEvent("ACTION", label)
            }

            override fun onDropped(reason: DropReason) {
                when (reason) {
                    DropReason.STALE_EVENT,
                    DropReason.STALE_TIMER,
                    DropReason.STALE_QUEUED_ACTION,
                    -> {
                        staleDropped++
                        recordDiagnosticEvent("DROP", "stale")
                        notifyStatusChanged()
                    }
                    DropReason.SCREEN_OFF -> {
                        screenOffIgnored++
                        recordDiagnosticEvent("DROP", "ignored")
                        notifyStatusChanged()
                    }
                    DropReason.LOCKED_BLOCKED -> {
                        recordDiagnosticEvent("DROP", "locked")
                    }
                    else -> Unit
                }
            }
        }

        val runner = AsyncActionRunner { request: ActionRequest, onComplete: () -> Unit ->
            val future = actionWorker.submit {
                try {
                    val result = shellExecutor.execute(request.mapping.action)
                    if (result is ActionResult.Failure) {
                        engineHandler.post {
                            recordDiagnosticEvent("ERR", result.whatHappened)
                        }
                    }
                } finally {
                    engineHandler.post { onComplete() }
                }
            }
            ActionExecutionHandle {
                shellExecutor.cancelRunning()
                future.cancel(true)
            }
        }

        val safeScreenLockProvider = {
            val state = screenLockReader.readStateOrNull()
            if (state == null) {
                // AGENTS.md §7: If screen or lock state cannot be read, do not execute and show Error.
                lastErrorMessage = "Could not read screen or lock state in shell daemon."
                currentStatus = BackendStatus.Error
                notifyStatusChanged()
                ScreenLockState.SCREEN_OFF
            } else {
                state
            }
        }

        actionDispatcher = ActionDispatcher(
            clock = clock,
            scheduler = scheduler,
            screenLockProvider = safeScreenLockProvider,
            runner = runner,
            observer = observer,
        )

        gestureEngine = GestureEngine(
            clock = clock,
            scheduler = scheduler,
            screenLockProvider = safeScreenLockProvider,
            actionDispatcher = actionDispatcher,
            observer = observer,
        )
    }

    // =========================================================================
    // AIDL methods (explicit IDs in IListenerService.aidl)
    // =========================================================================

    override fun destroy() {
        enforceCallerIsApp()
        performDestroy()
    }

    override fun protocolVersion(): Int {
        enforceCallerIsApp()
        return DaemonProtocol.PROTOCOL_VERSION
    }

    override fun applyConfig(json: String?): Boolean {
        enforceCallerIsApp()
        var applied = false
        runOnEngineThreadSync {
            val parsed = DaemonProtocol.decodeConfig(json)
            if (parsed == null) {
                // Invalid config clears all mappings (AGENTS.md §7).
                appliedConfigRevision = -1L
                gestureEngine.updateConfig(
                    GestureEngineConfig(
                        enabled = false,
                        actionSupport = ShellActionExecutor.SHIZUKU_SUPPORTED_ACTIONS,
                    ),
                )
                applied = false
            } else {
                appliedConfigRevision = parsed.configRevision
                gestureEngine.updateConfig(
                    GestureEngineConfig(
                        enabled = parsed.enabled,
                        singlePress = parsed.singlePress,
                        doublePress = parsed.doublePress,
                        longPress = parsed.longPress,
                        longPressMs = parsed.longPressMs,
                        doubleWindowMs = parsed.doubleWindowMs,
                        actionSupport = ShellActionExecutor.SHIZUKU_SUPPORTED_ACTIONS,
                    ),
                )
                applied = true
            }
            notifyStatusChanged()
        }
        return applied
    }

    override fun start(): Boolean {
        enforceCallerIsApp()
        var started = false
        runOnEngineThreadSync {
            if (singleInstanceError != null) {
                currentStatus = BackendStatus.Error
                lastErrorMessage = singleInstanceError
                notifyStatusChanged()
                started = false
                return@runOnEngineThreadSync
            }
            // start() with a live reader does nothing (AGENTS.md §7).
            if (inputReader?.isRunning == true) {
                started = true
                return@runOnEngineThreadSync
            }
            cancelPendingRetry()
            retryAttempt = 0
            started = discoverAndStartReader()
        }
        return started
    }

    override fun stopListening() {
        enforceCallerIsApp()
        runOnEngineThreadSync {
            cancelPendingRetry()
            val reader = inputReader
            inputReader = null
            reader?.stop() // returns only after the reader thread has ended
            gestureEngine.stop()
            hasSeenRealKeyEvent = false
            activeDevicePath = null
            if (singleInstanceError == null) {
                currentStatus = BackendStatus.Stopped
                lastErrorMessage = null
            }
            notifyStatusChanged()
        }
    }

    override fun getStatus(): String {
        enforceCallerIsApp()
        var encoded = ""
        runOnEngineThreadSync {
            encoded = DaemonProtocol.encodeStatus(buildStatusSnapshot())
        }
        return encoded
    }

    override fun setEventListener(listener: IListenerEventCallback?) {
        enforceCallerIsApp()
        eventListener.set(listener)
        engineHandler.post { notifyStatusChanged() }
    }

    override fun testAction(json: String?): String {
        enforceCallerIsApp()
        if (!verifyAppInstalledWithSameUid()) {
            performDestroy()
            return DaemonProtocol.encodeActionResult(
                ActionResult.Failure(
                    whatHappened = "Daemon stopped.",
                    why = "App package verification failed.",
                    fix = "Reinstall and restart Backend A.",
                ),
            )
        }
        val action = DaemonProtocol.decodeAction(json)
            ?: return DaemonProtocol.encodeActionResult(
                ActionResult.Failure(
                    whatHappened = "Invalid test action.",
                    why = "Action payload could not be parsed.",
                    fix = "Try selecting the action again.",
                ),
            )

        // Apply the same screen/lock rules as a real press (AGENTS.md §7).
        val screenState = screenLockReader.readStateOrNull()
            ?: return DaemonProtocol.encodeActionResult(
                ActionResult.Failure(
                    whatHappened = "Could not run test action.",
                    why = "Could not read screen or lock state from the shell daemon.",
                    fix = "Check Shizuku status and try again.",
                ),
            )
        if (screenState == ScreenLockState.SCREEN_OFF) {
            return DaemonProtocol.encodeActionResult(
                ActionResult.Failure(
                    whatHappened = "Action ignored.",
                    why = "Screen is reported as off.",
                    fix = "Keep the screen on while testing.",
                ),
            )
        }
        val result = shellExecutor.execute(action)
        return DaemonProtocol.encodeActionResult(result)
    }

    // =========================================================================
    // Reader lifecycle & error recovery (engine thread)
    // =========================================================================

    private fun discoverAndStartReader(): Boolean {
        currentStatus = BackendStatus.Starting
        lastErrorMessage = null
        notifyStatusChanged()

        when (val discovery = InputDeviceDiscovery.discoverViaGetevent()) {
            is DeviceDiscoveryResult.Found -> {
                val path = discovery.devicePath
                val reader = InputReader(
                    devicePath = path,
                    callback = object : InputReaderCallback {
                        override fun onKeyDown() {
                            engineHandler.post { handleRawKeyEvent(isDown = true) }
                        }

                        override fun onKeyUp() {
                            engineHandler.post { handleRawKeyEvent(isDown = false) }
                        }

                        override fun onSynDropped() {
                            engineHandler.post {
                                gestureEngine.onReaderError()
                                recordDiagnosticEvent("SYNC", "dropped")
                            }
                        }

                        override fun onStaleEvent() {
                            engineHandler.post {
                                gestureEngine.onStaleEvent()
                            }
                        }

                        override fun onReadError(reason: String) {
                            engineHandler.post { handleReaderError(reason) }
                        }
                    },
                )
                val openResult = reader.start()
                if (openResult.isFailure) {
                    activeDevicePath = null
                    lastErrorMessage = openResult.exceptionOrNull()?.message
                        ?: "Could not open $path."
                    currentStatus = BackendStatus.Error
                    notifyStatusChanged()
                    return false
                }
                inputReader = reader
                activeDevicePath = path
                // Honest status: Unconfirmed until a real key press arrives (AGENTS.md §5).
                currentStatus = if (hasSeenRealKeyEvent) {
                    BackendStatus.Listening
                } else {
                    BackendStatus.Unconfirmed
                }
                lastErrorMessage = null
                notifyStatusChanged()
                return true
            }

            DeviceDiscoveryResult.NotFound -> {
                activeDevicePath = null
                lastErrorMessage = "Plus Key input device (gpio-keys with key 02df) was not found."
                currentStatus = BackendStatus.Error
                notifyStatusChanged()
                return false
            }

            is DeviceDiscoveryResult.MultipleMatches -> {
                activeDevicePath = null
                lastErrorMessage = "Multiple matching Plus Key devices found: ${discovery.paths.joinToString()}."
                currentStatus = BackendStatus.Error
                notifyStatusChanged()
                return false
            }

            is DeviceDiscoveryResult.CommandError -> {
                activeDevicePath = null
                lastErrorMessage = discovery.reason
                currentStatus = BackendStatus.Error
                notifyStatusChanged()
                return false
            }
        }
    }

    private fun handleRawKeyEvent(isDown: Boolean) {
        if (destroyed.get()) return
        // AGENTS.md §7: On each press verify package is still installed with the same UID.
        if (!verifyAppInstalledWithSameUid()) {
            performDestroy()
            return
        }

        eventsReceived++
        val becameConfirmed = !hasSeenRealKeyEvent
        hasSeenRealKeyEvent = true
        if (becameConfirmed || currentStatus == BackendStatus.Unconfirmed) {
            currentStatus = BackendStatus.Listening
            lastErrorMessage = null
        }
        recordDiagnosticEvent(if (isDown) "DOWN" else "UP", "key735")
        notifyStatusChanged()

        if (isDown) {
            gestureEngine.onKeyDown()
        } else {
            gestureEngine.onKeyUp()
        }
    }

    private fun handleReaderError(reason: String) {
        if (destroyed.get()) return
        val oldReader = inputReader
        inputReader = null
        oldReader?.stop()
        gestureEngine.onReaderError()
        recordDiagnosticEvent("ERR", reason.take(40))

        // Rediscover at most 3 times: 1 s, 2 s, 4 s (uptime-based Handler, AGENTS.md §7).
        if (retryAttempt < RETRY_DELAYS_MS.size) {
            val delayMs = RETRY_DELAYS_MS[retryAttempt++]
            currentStatus = BackendStatus.Starting
            lastErrorMessage = "$reason Retrying..."
            notifyStatusChanged()
            val retryTask = Runnable {
                pendingRetryRunnable = null
                if (!destroyed.get()) {
                    discoverAndStartReader()
                }
            }
            pendingRetryRunnable = retryTask
            engineHandler.postDelayed(retryTask, delayMs)
        } else {
            activeDevicePath = null
            currentStatus = BackendStatus.Error
            lastErrorMessage = "$reason Stopped after 3 retries."
            notifyStatusChanged()
        }
    }

    private fun cancelPendingRetry() {
        val pending = pendingRetryRunnable
        pendingRetryRunnable = null
        if (pending != null) {
            engineHandler.removeCallbacks(pending)
        }
    }

    // =========================================================================
    // Diagnostics & security helpers
    // =========================================================================

    private fun recordDiagnosticEvent(edge: String, result: String) {
        val nowText = timeFormat.get()?.format(Date()) ?: ""
        val event = DiagnosticEvent(timeText = nowText, edge = edge, result = result)
        if (recentEvents.size >= DaemonProtocol.MAX_DIAGNOSTIC_EVENTS) {
            recentEvents.removeFirst()
        }
        recentEvents.addLast(event)
        val listener = eventListener.get() ?: return
        runCatching { listener.onDiagnosticEvent(DaemonProtocol.encodeDiagnosticEvent(event)) }
            .onFailure { eventListener.compareAndSet(listener, null) }
    }

    private fun buildStatusSnapshot(): DaemonStatusSnapshot = DaemonStatusSnapshot(
        status = currentStatus,
        appliedConfigRevision = appliedConfigRevision,
        devicePath = activeDevicePath,
        errorMessage = lastErrorMessage,
        eventsReceived = eventsReceived,
        staleDropped = staleDropped,
        screenOffIgnored = screenOffIgnored,
        recentEvents = recentEvents.toList().asReversed(),
    )

    private fun notifyStatusChanged() {
        val listener = eventListener.get() ?: return
        val payload = DaemonProtocol.encodeStatus(buildStatusSnapshot())
        runCatching { listener.onStatusChanged(payload) }
            .onFailure { eventListener.compareAndSet(listener, null) }
    }

    private fun enforceCallerIsApp() {
        val callerUid = Binder.getCallingUid()
        if (expectedAppUid <= 0) {
            expectedAppUid = resolveAppPackageUid() ?: -1
        }
        if (expectedAppUid <= 0 || callerUid != expectedAppUid) {
            throw SecurityException("Unauthorized caller UID $callerUid (expected $expectedAppUid).")
        }
    }

    private fun verifyAppInstalledWithSameUid(): Boolean {
        val currentUid = resolveAppPackageUid() ?: return false
        return expectedAppUid > 0 && currentUid == expectedAppUid
    }

    private fun resolveAppPackageUid(): Int? {
        val pm = runCatching { context?.packageManager }.getOrNull()
        if (pm != null) {
            val uid = runCatching { pm.getPackageUid(APP_PACKAGE, 0) }.getOrNull()
            if (uid != null && uid > 0) return uid
        }
        return try {
            val process = ProcessBuilder(listOf("pm", "list", "packages", "-U", APP_PACKAGE))
                .redirectErrorStream(true)
                .start()
            val out = process.inputStream.bufferedReader().use { it.readText() }
            if (!process.waitFor(2, TimeUnit.SECONDS)) {
                process.destroyForcibly()
                return null
            }
            for (line in out.lineSequence()) {
                val match = PM_UID_REGEX.matchEntire(line.trim()) ?: continue
                if (match.groupValues[1] == APP_PACKAGE) {
                    return match.groupValues[2].toIntOrNull()
                }
            }
            null
        } catch (_: Exception) {
            null
        }
    }

    private fun runOnEngineThreadSync(block: () -> Unit) {
        if (Thread.currentThread() === engineThread) {
            block()
            return
        }
        val latch = CountDownLatch(1)
        val posted = engineHandler.post {
            try {
                block()
            } finally {
                latch.countDown()
            }
        }
        if (posted) {
            try {
                latch.await(5, TimeUnit.SECONDS)
            } catch (_: InterruptedException) {
                Thread.currentThread().interrupt()
            }
        }
    }

    /**
     * Takes the single-instance lock. When an orphaned older listener (same process name,
     * same UID) still holds it, stops that copy and retries. Shizuku only starts a new
     * listener after it lost track of the old one, so the newest copy always wins.
     */
    private fun acquireInstanceLock(): LocalServerSocket? {
        tryBindLock()?.let { return it }
        val stale = StaleListenerReaper.findStalePids(
            procRoot = File("/proc"),
            processName = "$APP_PACKAGE:${DaemonProtocol.PROCESS_NAME_SUFFIX}",
            selfPid = Process.myPid(),
            selfUid = Process.myUid(),
        )
        if (stale.isEmpty()) return null
        stale.forEach { Process.killProcess(it) }
        repeat(LOCK_RETRY_ATTEMPTS) {
            SystemClock.sleep(LOCK_RETRY_DELAY_MS)
            tryBindLock()?.let { return it }
        }
        return null
    }

    private fun tryBindLock(): LocalServerSocket? = try {
        LocalServerSocket(SINGLE_INSTANCE_SOCKET_NAME)
    } catch (_: IOException) {
        null
    }

    private fun performDestroy() {
        if (!destroyed.compareAndSet(false, true)) return
        runOnEngineThreadSync {
            cancelPendingRetry()
            val reader = inputReader
            inputReader = null
            reader?.stop()
            gestureEngine.stop()
        }
        shellExecutor.cancelRunning()
        actionWorker.shutdownNow()
        runCatching { instanceLockSocket?.close() }
        instanceLockSocket = null
        engineThread.quitSafely()
        exitProcess(0)
    }

    companion object {
        private const val APP_PACKAGE = "dev.spearhead.pluskey"
        private const val SINGLE_INSTANCE_SOCKET_NAME = "dev.spearhead.pluskey.listener.lock"
        private val RETRY_DELAYS_MS = longArrayOf(1_000L, 2_000L, 4_000L)
        private const val LOCK_RETRY_ATTEMPTS = 10
        private const val LOCK_RETRY_DELAY_MS = 200L
        private val PM_UID_REGEX = Regex("^package:([^\\s]+)\\s+uid:(\\d+)$")
    }
}
