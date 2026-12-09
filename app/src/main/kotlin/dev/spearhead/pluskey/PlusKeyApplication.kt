package dev.spearhead.pluskey

import android.app.Application
import dev.spearhead.pluskey.actions.TorchController
import dev.spearhead.pluskey.backend.BackendController
import dev.spearhead.pluskey.backend.logcat.LogcatBackend
import dev.spearhead.pluskey.backend.shizuku.ShizukuBinderMonitor
import dev.spearhead.pluskey.data.SettingsRepository
import dev.spearhead.pluskey.data.plusKeyDataStore

class PlusKeyApplication : Application() {

    val settingsRepository: SettingsRepository by lazy {
        SettingsRepository(applicationContext.plusKeyDataStore)
    }

    val torchController: TorchController by lazy {
        TorchController(applicationContext)
    }

    val backendController: BackendController by lazy {
        BackendController(applicationContext, settingsRepository)
    }

    val logcatBackend: LogcatBackend
        get() = backendController.logcatBackend

    override fun onCreate() {
        super.onCreate()
        ShizukuBinderMonitor.registerInApplication()
        backendController.startObserving()
    }
}
