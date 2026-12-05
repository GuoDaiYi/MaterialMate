package com.materialmate.app

import android.app.Application
import com.materialmate.app.di.AppContainer

class MaterialMateApplication : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}
