package com.imessagepx.app.service

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.imessagepx.app.App
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val action = intent.action
        if (action != Intent.ACTION_BOOT_COMPLETED &&
            action != Intent.ACTION_MY_PACKAGE_REPLACED
        ) {
            return
        }

        val pendingResult = goAsync()
        val appContext = context.applicationContext
        val app = appContext as? App
        if (app == null) {
            pendingResult.finish()
            return
        }

        CoroutineScope(Dispatchers.IO).launch {
            try {
                val cfg = app.settings.configFlow.first()
                if (cfg.isConfigured) {
                    runCatching { SyncService.start(appContext) }
                    SyncCheckWorker.schedulePeriodic(appContext)
                }
            } finally {
                pendingResult.finish()
            }
        }
    }
}
