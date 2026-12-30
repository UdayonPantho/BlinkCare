package com.blinkcare.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.blinkcare.app.BlinkCareApp

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent?) {
        val action = intent?.action ?: return
        if (action != Intent.ACTION_BOOT_COMPLETED && action != Intent.ACTION_LOCKED_BOOT_COMPLETED) {
            return
        }

        val app = context.applicationContext as? BlinkCareApp ?: return
        val settings = app.repository.settings.value
        if (settings.autoStartOnBoot && app.repository.isMonitoringPreferred()) {
            runCatching {
                BlinkMonitorService.start(context)
            }
        }
    }
}
