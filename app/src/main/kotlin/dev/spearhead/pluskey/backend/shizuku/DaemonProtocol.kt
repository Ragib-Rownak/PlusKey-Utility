package dev.spearhead.pluskey.backend.shizuku

import dev.spearhead.pluskey.actions.ActionResult
import dev.spearhead.pluskey.core.model.BackendStatus
import dev.spearhead.pluskey.core.model.GestureMapping
import dev.spearhead.pluskey.core.model.KeyAction
import dev.spearhead.pluskey.core.model.PlusKeySettings
import dev.spearhead.pluskey.data.SettingsCodec
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject

data class DaemonConfig(
    val enabled: Boolean = false,
    val configRevision: Long = 0L,
    val longPressMs: Int = PlusKeySettings.DEFAULT_LONG_PRESS_MS,
    val doubleWindowMs: Int = PlusKeySettings.DEFAULT_DOUBLE_WINDOW_MS,
    val singlePress: GestureMapping = GestureMapping(),
    val doublePress: GestureMapping = GestureMapping(),
    val longPress: GestureMapping = GestureMapping(),
)

data class DiagnosticEvent(
    val timeText: String,
    val edge: String,
    val result: String,
)

data class DaemonStatusSnapshot(
    val status: BackendStatus = BackendStatus.Stopped,
    val appliedConfigRevision: Long = -1L,
    val devicePath: String? = null,
    val errorMessage: String? = null,
    val eventsReceived: Long = 0L,
    val staleDropped: Long = 0L,
    val screenOffIgnored: Long = 0L,
    val recentEvents: List<DiagnosticEvent> = emptyList(),
)

/**
 * Built-in org.json protocol codec between app UI and [ListenerUserService] (AGENTS.md §4, §7).
 * Invalid config JSON returns null so the daemon clears all mappings cleanly.
 */
object DaemonProtocol {

    /**
     * MUST be incremented whenever ListenerUserService or AIDL changes (AGENTS.md §7).
     */
    const val SERVICE_VERSION = 2
    const val PROTOCOL_VERSION = 1
    const val USER_SERVICE_TAG = "pluskey-listener"
    const val PROCESS_NAME_SUFFIX = "listener"
    const val MAX_DIAGNOSTIC_EVENTS = 50

    fun encodeConfig(settings: PlusKeySettings): String {
        val root = JSONObject()
        root.put("enabled", settings.enabled)
        root.put("configRevision", settings.configRevision)
        root.put("longPressMs", SettingsCodec.clampLongPressMs(settings.longPressMs))
        root.put("doubleWindowMs", SettingsCodec.clampDoubleWindowMs(settings.doubleWindowMs))
        root.put("single", encodeMapping(settings.singlePress))
        root.put("double", encodeMapping(settings.doublePress))
        root.put("long", encodeMapping(settings.longPress))
        return root.toString()
    }

    fun decodeConfig(raw: String?): DaemonConfig? {
        if (raw.isNullOrBlank()) return null
        return try {
            val root = JSONObject(raw)
            if (!root.has("configRevision") || !root.has("enabled")) return null
            DaemonConfig(
                enabled = root.getBoolean("enabled"),
                configRevision = root.getLong("configRevision"),
                longPressMs = SettingsCodec.clampLongPressMs(root.optInt("longPressMs", PlusKeySettings.DEFAULT_LONG_PRESS_MS)),
                doubleWindowMs = SettingsCodec.clampDoubleWindowMs(root.optInt("doubleWindowMs", PlusKeySettings.DEFAULT_DOUBLE_WINDOW_MS)),
                singlePress = decodeMapping(root.optJSONObject("single")),
                doublePress = decodeMapping(root.optJSONObject("double")),
                longPress = decodeMapping(root.optJSONObject("long")),
            )
        } catch (_: JSONException) {
            null
        }
    }

    fun encodeAction(action: KeyAction): String =
        encodeMapping(GestureMapping(action = action, allowWhenLocked = false)).toString()

    fun decodeAction(raw: String?): KeyAction? {
        if (raw.isNullOrBlank()) return null
        return try {
            decodeMapping(JSONObject(raw)).action
        } catch (_: JSONException) {
            null
        }
    }

    fun encodeStatus(snapshot: DaemonStatusSnapshot): String {
        val root = JSONObject()
        root.put("status", snapshot.status.name)
        root.put("appliedConfigRevision", snapshot.appliedConfigRevision)
        if (snapshot.devicePath != null) root.put("devicePath", snapshot.devicePath)
        if (snapshot.errorMessage != null) root.put("errorMessage", snapshot.errorMessage)
        root.put("eventsReceived", snapshot.eventsReceived)
        root.put("staleDropped", snapshot.staleDropped)
        root.put("screenOffIgnored", snapshot.screenOffIgnored)
        val events = JSONArray()
        for (ev in snapshot.recentEvents) {
            events.put(encodeDiagnosticEventObj(ev))
        }
        root.put("recentEvents", events)
        return root.toString()
    }

    fun decodeStatus(raw: String?): DaemonStatusSnapshot? {
        if (raw.isNullOrBlank()) return null
        return try {
            val root = JSONObject(raw)
            val statusName = root.optString("status", BackendStatus.Error.name)
            val status = BackendStatus.entries.firstOrNull { it.name == statusName }
                ?: BackendStatus.Error
            val eventsArray = root.optJSONArray("recentEvents")
            val events = ArrayList<DiagnosticEvent>(eventsArray?.length() ?: 0)
            if (eventsArray != null) {
                for (i in 0 until eventsArray.length()) {
                    val obj = eventsArray.optJSONObject(i) ?: continue
                    events.add(
                        DiagnosticEvent(
                            timeText = obj.optString("timeText", ""),
                            edge = obj.optString("edge", ""),
                            result = obj.optString("result", ""),
                        ),
                    )
                }
            }
            DaemonStatusSnapshot(
                status = status,
                appliedConfigRevision = root.optLong("appliedConfigRevision", -1L),
                devicePath = root.optString("devicePath", "").takeIf { it.isNotEmpty() },
                errorMessage = root.optString("errorMessage", "").takeIf { it.isNotEmpty() },
                eventsReceived = root.optLong("eventsReceived", 0L),
                staleDropped = root.optLong("staleDropped", 0L),
                screenOffIgnored = root.optLong("screenOffIgnored", 0L),
                recentEvents = events,
            )
        } catch (_: JSONException) {
            null
        }
    }

    fun encodeDiagnosticEvent(event: DiagnosticEvent): String =
        encodeDiagnosticEventObj(event).toString()

    fun decodeDiagnosticEvent(raw: String?): DiagnosticEvent? {
        if (raw.isNullOrBlank()) return null
        return try {
            val obj = JSONObject(raw)
            DiagnosticEvent(
                timeText = obj.optString("timeText", ""),
                edge = obj.optString("edge", ""),
                result = obj.optString("result", ""),
            )
        } catch (_: JSONException) {
            null
        }
    }

    fun encodeActionResult(result: ActionResult): String {
        val root = JSONObject()
        when (result) {
            is ActionResult.Success -> {
                root.put("success", true)
                root.put("message", result.message)
            }
            is ActionResult.Failure -> {
                root.put("success", false)
                root.put("whatHappened", result.whatHappened)
                root.put("why", result.why)
                root.put("fix", result.fix)
            }
        }
        return root.toString()
    }

    fun decodeActionResult(raw: String?): ActionResult {
        if (raw.isNullOrBlank()) {
            return ActionResult.Failure(
                whatHappened = "Test action returned no response.",
                why = "The Shizuku listener did not return a result.",
                fix = "Check Backend status and try again.",
            )
        }
        return try {
            val root = JSONObject(raw)
            if (root.optBoolean("success", false)) {
                ActionResult.Success(root.optString("message", "Action ran."))
            } else {
                ActionResult.Failure(
                    whatHappened = root.optString("whatHappened", "Action failed."),
                    why = root.optString("why", "The shell command returned an error."),
                    fix = root.optString("fix", "Check the action settings and try again."),
                )
            }
        } catch (_: JSONException) {
            ActionResult.Failure(
                whatHappened = "Could not read test result.",
                why = "The daemon response was malformed.",
                fix = "Restart the Shizuku backend and try again.",
            )
        }
    }

    private fun encodeDiagnosticEventObj(event: DiagnosticEvent): JSONObject = JSONObject().apply {
        put("timeText", event.timeText)
        put("edge", event.edge)
        put("result", event.result)
    }

    private fun encodeMapping(mapping: GestureMapping): JSONObject {
        val obj = JSONObject()
        val action = mapping.action
        obj.put("type", SettingsCodec.actionTypeCode(action))
        obj.put("allowWhenLocked", mapping.allowWhenLocked && action.supportsAllowWhenLocked)
        when (action) {
            is KeyAction.LaunchApp -> {
                obj.put("packageName", action.packageName)
                obj.put("activityName", action.activityName)
                obj.put("label", action.label)
            }
            is KeyAction.OpenUri -> {
                obj.put("uri", action.uri)
            }
            else -> Unit
        }
        return obj
    }

    private fun decodeMapping(obj: JSONObject?): GestureMapping {
        if (obj == null) return GestureMapping()
        return SettingsCodec.decodeGestureMapping(
            type = obj.optString("type", SettingsCodec.ACTION_NONE),
            packageName = obj.optString("packageName", ""),
            activityName = obj.optString("activityName", ""),
            label = obj.optString("label", ""),
            uri = obj.optString("uri", ""),
            allowWhenLocked = obj.optBoolean("allowWhenLocked", false),
        )
    }
}
