package com.plazamayor.qrview

import android.app.Application
import com.plazamayor.qrview.di.AppContainer

class QrViewApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
