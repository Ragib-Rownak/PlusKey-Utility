package dev.spearhead.pluskey.backend.logcat

import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock
import dev.spearhead.pluskey.PlusKeyApplication
import dev.spearhead.pluskey.actions.ActionResult
import dev.spearhead.pluskey.actions.AppActionExecutor
import dev.spearhead.pluskey.backend.shizuku.DiagnosticEvent
import dev.spearhead.pluskey.core.engine.ActionDispatcher
import dev.spearhead.pluskey.core.engine.ActionExecutionHandle
import dev.spearhead.pluskey.core.engine.ActionRequest
import dev.spearhead.pluskey.core.engine.AsyncActionRunner
import dev.spearhead.pluskey.core.engine.Cancellable
import dev.spearhead.pluskey.core.engine.DropReason
import dev.spearhead.pluskey.core.engine.EngineClock
import dev.spearhead.pluskey.core.engine.EngineScheduler
import dev.spearhead.pluskey.core.engine.EventDeduplicator
import dev.spearhead.pluskey.core.engine.GestureEngine
import dev.spearhead.pluskey.core.engine.GestureEngineConfig
import dev.spearhead.pluskey.core.engine.GestureObserver
import dev.spearhead.pluskey.core.engine.ScreenLockProvider
import dev.spearhead.pluskey.core.engine.ScreenLockState
import dev.spearhead.pluskey.core.model.GestureType
import dev.spearhead.pluskey.core.model.KeyAction
import dev.spearhead.pluskey.core.model.PlusKeySettings
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Foreground service (`specialUse`, `START_NOT_STICKY`) owning the Backend B Logcat reader,
 * shared [GestureEngine] (Down/Up mode, approved 2026-12-10), [ActionDispatcher],
 * [AppActionExecutor], and runtime screen/lock broadcast receivers (AGENTS.md §8.4, §10).
 */
class LogcatListenerService : Service() {

    private lateinit var app: PlusKeyApplication
    private lateinit var logcatBackend: LogcatBackend
    private lateinit var engineThread: HandlerThread
    private lateinit var engineHandler: Handler
    private lateinit var screenLockTracker: LogcatScreenLockTracker
    private lateinit var appActionExecutor: AppActionExecutor
    private lateinit var actionDispatcher: ActionDispatcher
    private lateinit var gestureEngine: GestureEngine

    private val deduplicator = EventDeduplicator()
    private val actionWorker = Executors.newSingleThreadExecutor { r ->
        Thread(r, "pluskey-logcat-action").apply { isDaemon = true }
    }

    private val timeFormat = ThreadLocal.withInitial {
        SimpleDateFormat("HH:mm:ss.SSS", Locale.US)
    }

    // Engine-thread-only state
    @Volatile
    private var activeReader: LogcatReader? = null
    private var hasSeenRealKeyEvent: Boolean = false
    private var currentEventScreenState: ScreenLockState? = null
    private var eventsReceived: Long = 0L
    private var staleDropped: Long = 0L
    private var screenOffIgnored: Long = 0L

    val isReaderRunning: Boolean
        get() = activeReader?.isRunning == true

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        app = application as PlusKeyApplication
        logcatBackend = app.logcatBackend

        engineThread = HandlerThread("pluskey-logcat-engine").apply { start() }
        engineHandler = Handler(engineThread.looper)

        screenLockTracker = LogcatScreenLockTracker(applicationContext)
        appActionExecutor = AppActionExecutor(
            context = applicationContext,
            sharedTorchController = app.torchController,
        ).apply { startTracking() }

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

        val screenLockProvider = ScreenLockProvider {
            currentEventScreenState ?: screenLockTracker.liveState()
        }

        val observer = object : GestureObserver {
            override fun onGestureFired(gesture: GestureType, action: KeyAction) {
                val label = when (gesture) {
                    GestureType.SINGLE -> "short"
                    GestureType.DOUBLE -> "double"
                    GestureType.LONG -> "hold"
                }
                reportDiagnostic("ACTION", label)
            }

            override fun onDropped(reason: DropReason) {
                when (reason) {
                    DropReason.STALE_EVENT,
                    DropReason.STALE_TIMER,
                    DropReason.STALE_QUEUED_ACTION,
                    -> {
                        staleDropped++
                        reportDiagnostic("DROP", "stale")
                    }
                    DropReason.SCREEN_OFF -> {
                        screenOffIgnored++
                        reportDiagnostic("DROP", "ignored")
                    }
                    DropReason.LOCKED_BLOCKED -> {
                        reportDiagnostic("DROP", "locked")
                    }
                    DropReason.DUPLICATE_LOG_EVENT -> {
                        reportDiagnostic("DROP", "dup")
                    }
                    else -> Unit
                }
            }
        }

        val runner = AsyncActionRunner { request: ActionRequest, onComplete: () -> Unit ->
            val future = actionWorker.submit {
                try {
                    when (val result = appActionExecutor.execute(request.mapping.action)) {
                        is ActionResult.Success -> {
                            engineHandler.post {
                                logcatBackend.onActionSuccess()
                            }
                        }

                        is ActionResult.Failure -> {
                            engineHandler.post {
                                logcatBackend.onActionFailure(result)
                                reportDiagnostic("ERR", "${result.whatHappened} ${result.why}")
                            }
                        }
                    }
                } finally {
                    engineHandler.post { onComplete() }
                }
            }
            ActionExecutionHandle {
                future.cancel(true)
            }
        }

        actionDispatcher = ActionDispatcher(
            clock = clock,
            scheduler = scheduler,
            screenLockProvider = screenLockProvider,
            runner = runner,
            observer = observer,
        )

        gestureEngine = GestureEngine(
            clock = clock,
            scheduler = scheduler,
            screenLockProvider = screenLockProvider,
            actionDispatcher = actionDispatcher,
            observer = observer,
        )

        logcatBackend.attachService(this)
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP_FROM_NOTIFICATION -> {
                stopReaderBlockingAndStopSelf()
                logcatBackend.onStoppedFromNotification()
                return START_NOT_STICKY
            }

            ACTION_START_OR_RESTART -> {
                if (!logcatBackend.areNotificationsAllowed()) {
                    logcatBackend.onReaderFailedToStart(
                        getString(dev.spearhead.pluskey.R.string.logcat_hint_missing_notifications),
                    )
                    stopSelf()
                    return START_NOT_STICKY
                }
                if (!logcatBackend.isReadLogsGranted()) {
                    logcatBackend.onReaderFailedToStart(
                        getString(dev.spearhead.pluskey.R.string.logcat_hint_missing_read_logs),
                    )
                    stopSelf()
                    return START_NOT_STICKY
                }

                // Enter foreground immediately so Android does not kill the service or miss consent.
                val notification = LogcatNotifications.buildListenerNotification(
                    context = applicationContext,
                    isConfirmedListening = false,
                )
                startForeground(
                    LogcatNotifications.NOTIFICATION_ID_LISTENER,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE,
                )

                val currentSettings = logcatBackend.currentLatestSettings()
                engineHandler.post {
                    startOrRestartReaderOnEngineThread(currentSettings)
                }
                return START_NOT_STICKY
            }

            else -> {
                // Unexpected restart without explicit user tap: never spawn logcat in background (AGENTS.md §8.2).
                stopSelf()
                return START_NOT_STICKY
            }
        }
    }

    fun applySettings(settings: PlusKeySettings) {
        engineHandler.post {
            gestureEngine.updateConfig(settings.toLogcatEngineConfig())
        }
    }

    fun stopReaderBlockingAndStopSelf() {
        val latch = CountDownLatch(1)
        val posted = engineHandler.post {
            try {
                stopReaderOnEngineThread()
            } finally {
                latch.countDown()
            }
        }
        if (posted) {
            runCatching { latch.await(2_500L, TimeUnit.MILLISECONDS) }
        } else {
            activeReader?.stop()
            activeReader = null
        }
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    override fun onDestroy() {
        stopReaderBlockingSync()
        logcatBackend.detachService(this)
        actionWorker.shutdownNow()
        appActionExecutor.close()
        engineThread.quitSafely()
        super.onDestroy()
    }

    private fun startOrRestartReaderOnEngineThread(settings: PlusKeySettings) {
        // Destroy any existing reader and wait for exit before starting a new one (AGENTS.md §8.2).
        stopReaderOnEngineThread()

        hasSeenRealKeyEvent = false
        deduplicator.clear()
        gestureEngine.updateConfig(settings.toLogcatEngineConfig())
        screenLockTracker.register()

        val reader = LogcatReader(
            onLine = { line, startEpochMs, startUptimeMs ->
                engineHandler.post {
                    handleLogcatLineOnEngineThread(line, startEpochMs, startUptimeMs)
                }
            },
            onUnexpectedExit = { reason ->
                engineHandler.post {
                    handleUnexpectedExitOnEngineThread(reason)
                }
            },
        )

        activeReader = reader
        if (reader.start()) {
            logcatBackend.onReaderStartedUnconfirmed()
        } else {
            activeReader = null
            screenLockTracker.unregister()
            gestureEngine.stop()
            logcatBackend.onReaderFailedToStart("Could not start logcat process.")
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun stopReaderOnEngineThread() {
        val existing = activeReader
        activeReader = null
        existing?.stop()
        gestureEngine.stop()
        deduplicator.clear()
        screenLockTracker.unregister()
        hasSeenRealKeyEvent = false
    }

    private fun stopReaderBlockingSync() {
        val existing = activeReader
        activeReader = null
        existing?.stop()
        engineHandler.post {
            gestureEngine.stop()
            deduplicator.clear()
        }
        runCatching { screenLockTracker.unregister() }
    }

    private fun handleLogcatLineOnEngineThread(
        line: String,
        startEpochMs: Long,
        startUptimeMs: Long,
    ) {
        if (activeReader == null) return

        when (val outcome = LogcatLineParser.parseLine(line)) {
            LogcatParseOutcome.Irrelevant -> return

            LogcatParseOutcome.UnrecognizedFormat -> {
                logcatBackend.onUnrecognizedFormatLine()
                reportDiagnostic("ERR", "format")
                return
            }

            is LogcatParseOutcome.ValidEvent -> {
                val event = outcome.event
                val nowEpoch = System.currentTimeMillis()
                val nowUptime = SystemClock.uptimeMillis()

                if (LogcatLineParser.isStaleOrPreStart(
                        event = event,
                        readerStartEpochMs = startEpochMs,
                        readerStartUptimeMs = startUptimeMs,
                        nowEpochMs = nowEpoch,
                        nowUptimeMs = nowUptime,
                    )
                ) {
                    gestureEngine.onStaleEvent()
                    return
                }

                if (event.repeatCount > 0) {
                    return
                }

                if (event.canceled) {
                    gestureEngine.onReaderError()
                    reportDiagnostic("DROP", "canceled")
                    return
                }

                if (deduplicator.isDuplicateAndRecord(event.action.code, event.downTimeMs)) {
                    reportDiagnostic("DROP", "dup")
                    return
                }

                if (!hasSeenRealKeyEvent) {
                    hasSeenRealKeyEvent = true
                    logcatBackend.onConfirmedListening()
                    LogcatNotifications.updateListenerNotification(
                        context = applicationContext,
                        isConfirmedListening = true,
                    )
                }

                eventsReceived++
                val edgeLabel = if (event.action == LogcatKeyAction.DOWN) "DOWN" else "UP"
                reportDiagnostic(edgeLabel, "key735")

                val evaluatedScreenState = screenLockTracker.evaluateAtEvent(event)
                if (event.action == LogcatKeyAction.DOWN) {
                    currentEventScreenState = evaluatedScreenState
                    try {
                        gestureEngine.onKeyDown()
                    } finally {
                        currentEventScreenState = null
                    }
                } else {
                    if (evaluatedScreenState == ScreenLockState.SCREEN_OFF) {
                        // Screen toggled off before release: reset and ignore so nothing fires.
                        gestureEngine.onReaderError()
                        screenOffIgnored++
                        reportDiagnostic("DROP", "ignored")
                    } else {
                        gestureEngine.onKeyUp()
                    }
                }
            }
        }
    }

    private fun handleUnexpectedExitOnEngineThread(reason: String) {
        if (activeReader == null) return
        activeReader = null
        gestureEngine.stop()
        deduplicator.clear()
        screenLockTracker.unregister()
        hasSeenRealKeyEvent = false

        logcatBackend.onReaderExitedUnexpectedly(reason)
        stopForeground(STOP_FOREGROUND_REMOVE)
        LogcatNotifications.postResumeNotification(applicationContext)
        stopSelf()
    }

    private fun reportDiagnostic(edge: String, result: String) {
        val ts = timeFormat.get()?.format(Date()) ?: "00:00:00.000"
        logcatBackend.onDiagnosticsUpdate(
            eventsReceived = eventsReceived,
            staleDropped = staleDropped,
            screenOffIgnored = screenOffIgnored,
            newEvent = DiagnosticEvent(timeText = ts, edge = edge, result = result),
        )
    }

    private fun PlusKeySettings.toLogcatEngineConfig(): GestureEngineConfig = GestureEngineConfig(
        enabled = enabled,
        singlePress = singlePress,
        doublePress = doublePress,
        longPress = longPress,
        longPressMs = longPressMs,
        doubleWindowMs = doubleWindowMs,
        actionSupport = AppActionExecutor.APP_SUPPORTED_ACTIONS,
    )

    companion object {
        const val ACTION_START_OR_RESTART = "dev.spearhead.pluskey.logcat.START_OR_RESTART"
        const val ACTION_STOP_FROM_NOTIFICATION = "dev.spearhead.pluskey.logcat.STOP_FROM_NOTIFICATION"
    }
}
