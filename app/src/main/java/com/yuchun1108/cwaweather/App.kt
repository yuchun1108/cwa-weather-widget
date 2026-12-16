package com.yuchun1108.cwaweather

import android.app.Application
import com.yuchun1108.cwaweather.data.RefreshWorker
import com.yuchun1108.cwaweather.data.Store

class App : Application() {
    override fun onCreate() {
        super.onCreate()
        Store.init(this)
        RefreshWorker.schedule(this)
    }
}
