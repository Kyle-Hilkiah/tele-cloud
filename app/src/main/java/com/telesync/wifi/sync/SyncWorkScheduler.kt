package com.telesync.wifi.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.OutOfQuotaPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

object SyncWorkScheduler {
    private const val PERIODIC_WORK_NAME = "telesync_periodic_school_wifi_sync"
    private const val IMMEDIATE_WORK_NAME = "telesync_immediate_school_wifi_sync"

    // Use CONNECTED so trusted Wi-Fi networks/hotspots marked "metered" by XOS aren't silently blocked.
    // SyncWorker strictly enforces TRANSPORT_WIFI + trusted SSID itself before every single file.
    private val connectedConstraints = Constraints.Builder()
        .setRequiredNetworkType(NetworkType.CONNECTED)
        .build()

    fun schedulePeriodicSync(context: Context, intervalMinutes: Int = 15) {
        val clamped = intervalMinutes.coerceAtLeast(15).toLong()
        val request = PeriodicWorkRequestBuilder<SyncWorker>(clamped, TimeUnit.MINUTES)
            .setConstraints(connectedConstraints)
            .build()

        WorkManager.getInstance(context).enqueueUniquePeriodicWork(
            PERIODIC_WORK_NAME,
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun cancelPeriodicSync(context: Context) {
        WorkManager.getInstance(context).cancelUniqueWork(PERIODIC_WORK_NAME)
    }

    fun enqueueImmediateSync(
        context: Context,
        bypassAutoToggle: Boolean = false,
        replaceExisting: Boolean = false,
        allowAnyWifiThisSession: Boolean = false
    ) {
        val request = OneTimeWorkRequestBuilder<SyncWorker>()
            .setConstraints(connectedConstraints)
            .setExpedited(OutOfQuotaPolicy.RUN_AS_NON_EXPEDITED_WORK_REQUEST)
            .setInputData(
                workDataOf(
                    SyncWorker.KEY_BYPASS_AUTO_TOGGLE to bypassAutoToggle,
                    SyncWorker.KEY_ALLOW_ANY_WIFI_SESSION to allowAnyWifiThisSession
                )
            )
            .build()

        WorkManager.getInstance(context).enqueueUniqueWork(
            IMMEDIATE_WORK_NAME,
            if (replaceExisting) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.KEEP,
            request
        )
    }

    fun stopImmediateSync(context: Context) {
        SyncWorker.cancelActiveRun()
        WorkManager.getInstance(context).cancelUniqueWork(IMMEDIATE_WORK_NAME)
    }
}
