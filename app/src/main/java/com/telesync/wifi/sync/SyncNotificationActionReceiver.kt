package com.telesync.wifi.sync

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Handles inline notification actions (e.g. "Pause sync") directly from the Android notification shade.
 */
class SyncNotificationActionReceiver : BroadcastReceiver() {
    companion object {
        const val ACTION_PAUSE_SYNC = "com.telesync.wifi.action.PAUSE_SYNC"
    }

    override fun onReceive(context: Context, intent: Intent?) {
        if (intent?.action == ACTION_PAUSE_SYNC) {
            SyncWorkScheduler.stopImmediateSync(context.applicationContext)
        }
    }
}
