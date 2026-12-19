package com.semicalm.yalin

import android.app.Application

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Prefs.init(this)
        AdBlocker.init(this)
    }
}
