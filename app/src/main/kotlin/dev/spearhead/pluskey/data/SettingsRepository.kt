package dev.spearhead.pluskey.data

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import dev.spearhead.pluskey.core.model.BackendType
import dev.spearhead.pluskey.core.model.GestureMapping
import dev.spearhead.pluskey.core.model.GestureType
import dev.spearhead.pluskey.core.model.KeyAction
import dev.spearhead.pluskey.core.model.PlusKeySettings
import dev.spearhead.pluskey.core.model.ThemeMode
import java.io.IOException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.map

private const val SETTINGS_DATASTORE_NAME = "pluskey_settings"

val Context.plusKeyDataStore: DataStore<Preferences> by preferencesDataStore(
    name = SETTINGS_DATASTORE_NAME,
)

data class DaemonPersistenceState(
    val daemonMayBeAlive: Boolean = false,
    val bootCount: Int = -1,
)

data class SetupChecklistState(
    val stockPlusKeyNoneConfirmed: Boolean = false,
    val logcatBgActivityConfirmed: Boolean = false,
    val logcatAutoLaunchConfirmed: Boolean = false,
)

class SettingsRepository(
    private val dataStore: DataStore<Preferences>,
) {

    val settings: Flow<PlusKeySettings> = dataStore.data
        .catch { error ->
            if (error is IOException) {
                emit(emptyPreferences())
            } else {
                throw error
            }
        }
        .map { prefs ->
            PlusKeySettings(
                activeBackend = SettingsCodec.parseBackendType(prefs[KEY_ACTIVE_BACKEND]),
                enabled = prefs[KEY_ENABLED] ?: false,
                singlePress = readMapping(prefs, SINGLE_KEYS),
                doublePress = readMapping(prefs, DOUBLE_KEYS),
                longPress = readMapping(prefs, LONG_KEYS),
                longPressMs = SettingsCodec.clampLongPressMs(prefs[KEY_LONG_PRESS_MS]),
                doubleWindowMs = SettingsCodec.clampDoubleWindowMs(prefs[KEY_DOUBLE_WINDOW_MS]),
                configRevision = prefs[KEY_CONFIG_REVISION] ?: 0L,
                themeMode = SettingsCodec.parseThemeMode(prefs[KEY_THEME_MODE]),
            )
        }

    val daemonPersistence: Flow<DaemonPersistenceState> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs ->
            DaemonPersistenceState(
                daemonMayBeAlive = prefs[KEY_DAEMON_MAY_BE_ALIVE] ?: false,
                bootCount = prefs[KEY_DAEMON_BOOT_COUNT] ?: -1,
            )
        }

    val setupChecklist: Flow<SetupChecklistState> = dataStore.data
        .catch { error ->
            if (error is IOException) emit(emptyPreferences()) else throw error
        }
        .map { prefs ->
            SetupChecklistState(
                stockPlusKeyNoneConfirmed = prefs[KEY_STOCK_PLUS_KEY_NONE_CONFIRMED] ?: false,
                logcatBgActivityConfirmed = prefs[KEY_LOGCAT_BG_ACTIVITY_CONFIRMED] ?: false,
                logcatAutoLaunchConfirmed = prefs[KEY_LOGCAT_AUTO_LAUNCH_CONFIRMED] ?: false,
            )
        }

    suspend fun setEnabled(enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_ENABLED] = enabled
            bumpRevision(prefs)
        }
    }

    suspend fun setActiveBackend(backend: BackendType) {
        dataStore.edit { prefs ->
            prefs[KEY_ACTIVE_BACKEND] = backend.name
            bumpRevision(prefs)
        }
    }

    suspend fun setActiveBackendAndEnabled(backend: BackendType, enabled: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_ACTIVE_BACKEND] = backend.name
            prefs[KEY_ENABLED] = enabled
            bumpRevision(prefs)
        }
    }

    suspend fun setDaemonMayBeAlive(mayBeAlive: Boolean, bootCount: Int) {
        dataStore.edit { prefs ->
            prefs[KEY_DAEMON_MAY_BE_ALIVE] = mayBeAlive
            if (mayBeAlive) {
                prefs[KEY_DAEMON_BOOT_COUNT] = bootCount
            } else {
                prefs.remove(KEY_DAEMON_BOOT_COUNT)
            }
        }
    }

    suspend fun setStockPlusKeyNoneConfirmed(confirmed: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_STOCK_PLUS_KEY_NONE_CONFIRMED] = confirmed
        }
    }

    suspend fun setLogcatBgActivityConfirmed(confirmed: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_LOGCAT_BG_ACTIVITY_CONFIRMED] = confirmed
        }
    }

    suspend fun setLogcatAutoLaunchConfirmed(confirmed: Boolean) {
        dataStore.edit { prefs ->
            prefs[KEY_LOGCAT_AUTO_LAUNCH_CONFIRMED] = confirmed
        }
    }

    suspend fun setGestureMapping(gesture: GestureType, mapping: GestureMapping) {
        val keys = keysFor(gesture)
        dataStore.edit { prefs ->
            val action = mapping.action
            prefs[keys.type] = SettingsCodec.actionTypeCode(action)
            prefs[keys.allowWhenLocked] = mapping.allowWhenLocked && action.supportsAllowWhenLocked

            prefs.remove(keys.packageName)
            prefs.remove(keys.activityName)
            prefs.remove(keys.label)
            prefs.remove(keys.uri)

            when (action) {
                is KeyAction.LaunchApp -> {
                    prefs[keys.packageName] = action.packageName
                    prefs[keys.activityName] = action.activityName
                    prefs[keys.label] = action.label
                }
                is KeyAction.OpenUri -> {
                    prefs[keys.uri] = action.uri
                }
                else -> Unit
            }
            bumpRevision(prefs)
        }
    }

    suspend fun setLongPressMs(longPressMs: Int) {
        val clamped = SettingsCodec.clampLongPressMs(longPressMs)
        dataStore.edit { prefs ->
            prefs[KEY_LONG_PRESS_MS] = clamped
            bumpRevision(prefs)
        }
    }

    suspend fun setDoubleWindowMs(doubleWindowMs: Int) {
        val clamped = SettingsCodec.clampDoubleWindowMs(doubleWindowMs)
        dataStore.edit { prefs ->
            prefs[KEY_DOUBLE_WINDOW_MS] = clamped
            bumpRevision(prefs)
        }
    }

    suspend fun resetTiming() {
        dataStore.edit { prefs ->
            prefs[KEY_LONG_PRESS_MS] = PlusKeySettings.DEFAULT_LONG_PRESS_MS
            prefs[KEY_DOUBLE_WINDOW_MS] = PlusKeySettings.DEFAULT_DOUBLE_WINDOW_MS
            bumpRevision(prefs)
        }
    }

    suspend fun setThemeMode(mode: ThemeMode) {
        dataStore.edit { prefs ->
            if (mode == ThemeMode.SYSTEM) {
                prefs.remove(KEY_THEME_MODE)
            } else {
                prefs[KEY_THEME_MODE] = mode.name
            }
        }
    }

    suspend fun clearThemeOverride() {
        setThemeMode(ThemeMode.SYSTEM)
    }

    private fun bumpRevision(prefs: MutablePreferences) {
        prefs[KEY_CONFIG_REVISION] = (prefs[KEY_CONFIG_REVISION] ?: 0L) + 1L
    }

    private fun keysFor(gesture: GestureType): GesturePrefKeys = when (gesture) {
        GestureType.SINGLE -> SINGLE_KEYS
        GestureType.DOUBLE -> DOUBLE_KEYS
        GestureType.LONG -> LONG_KEYS
    }

    private fun readMapping(prefs: Preferences, keys: GesturePrefKeys): GestureMapping =
        SettingsCodec.decodeGestureMapping(
            type = prefs[keys.type],
            packageName = prefs[keys.packageName],
            activityName = prefs[keys.activityName],
            label = prefs[keys.label],
            uri = prefs[keys.uri],
            allowWhenLocked = prefs[keys.allowWhenLocked],
        )

    private class GesturePrefKeys(prefix: String) {
        val type = stringPreferencesKey("${prefix}_type")
        val packageName = stringPreferencesKey("${prefix}_pkg")
        val activityName = stringPreferencesKey("${prefix}_activity")
        val label = stringPreferencesKey("${prefix}_label")
        val uri = stringPreferencesKey("${prefix}_uri")
        val allowWhenLocked = booleanPreferencesKey("${prefix}_allow_locked")
    }

    private companion object {
        val KEY_ACTIVE_BACKEND = stringPreferencesKey("active_backend")
        val KEY_ENABLED = booleanPreferencesKey("enabled")
        val SINGLE_KEYS = GesturePrefKeys("single")
        val DOUBLE_KEYS = GesturePrefKeys("double")
        val LONG_KEYS = GesturePrefKeys("long")
        val KEY_LONG_PRESS_MS = intPreferencesKey("long_press_ms")
        val KEY_DOUBLE_WINDOW_MS = intPreferencesKey("double_window_ms")
        val KEY_CONFIG_REVISION = longPreferencesKey("config_revision")
        val KEY_THEME_MODE = stringPreferencesKey("theme_mode")
        val KEY_DAEMON_MAY_BE_ALIVE = booleanPreferencesKey("daemon_may_be_alive")
        val KEY_DAEMON_BOOT_COUNT = intPreferencesKey("daemon_boot_count")
        val KEY_STOCK_PLUS_KEY_NONE_CONFIRMED = booleanPreferencesKey("stock_plus_key_none_confirmed")
        val KEY_LOGCAT_BG_ACTIVITY_CONFIRMED = booleanPreferencesKey("logcat_bg_activity_confirmed")
        val KEY_LOGCAT_AUTO_LAUNCH_CONFIRMED = booleanPreferencesKey("logcat_auto_launch_confirmed")
    }
}
