package com.blinkcare.app

import android.app.Application
import com.blinkcare.app.data.BlinkRepository
import com.blinkcare.app.service.BlinkNotificationHelper

class BlinkCareApp : Application() {

    lateinit var repository: BlinkRepository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = BlinkRepository(this)
        BlinkNotificationHelper.ensureChannels(this)
    }
}
