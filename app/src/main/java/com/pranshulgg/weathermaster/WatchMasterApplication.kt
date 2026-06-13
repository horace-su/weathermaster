package com.pranshulgg.weathermaster

import android.app.Application
import com.pranshulgg.weathermaster.core.di.appModule
import org.koin.android.ext.koin.androidContext
import org.koin.core.context.startKoin

class WeatherMasterApplication : Application() {
    override fun onCreate() {
        super.onCreate()
        startKoin {
            androidContext(this@WeatherMasterApplication)
            modules(appModule)
        }
    }
}
