package ru.vdl.catalog

import android.app.Application

class App : Application() {
    companion object { lateinit var instance: App; private set }
    override fun onCreate() {
        super.onCreate()
        instance = this
        Prefs(this).applyTheme()
        ArchiveWorker.reschedule(this)
    }
}
