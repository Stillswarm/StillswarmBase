package com.stillswarm.starter

import android.app.Application
import com.stillswarm.starter.di.AppContainer
import com.stillswarm.starter.di.DefaultAppContainer

open class StarterApplication : Application() {
    open val container: AppContainer by lazy { DefaultAppContainer(context = this) }

    override fun onCreate() {
        super.onCreate()
        container.start()
    }
}
