package dev.spearhead.pluskey

import android.app.Application
import dev.spearhead.pluskey.backend.shizuku.ShizukuBinderMonitor

class PlusKeyApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        ShizukuBinderMonitor.registerInApplication()
    }
}
