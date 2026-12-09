package dev.spearhead.pluskey

import android.app.Application
import dev.spearhead.pluskey.actions.TorchController
import dev.spearhead.pluskey.backend.shizuku.ShizukuBinderMonitor

class PlusKeyApplication : Application() {

    val torchController: TorchController by lazy {
        TorchController(applicationContext)
    }

    override fun onCreate() {
        super.onCreate()
        ShizukuBinderMonitor.registerInApplication()
    }
}
