package com.omdkirana.app

import android.app.Application
import com.omdkirana.app.core.data.AppContainer

class KiranaApplication : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.syncCoordinator.schedulePeriodicSync()
    }
}
