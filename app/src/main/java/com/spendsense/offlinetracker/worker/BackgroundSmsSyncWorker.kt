package com.spendsense.offlinetracker.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.spendsense.offlinetracker.SpendSenseApp
import java.util.concurrent.TimeUnit

/**
 * Periodic background safety-net worker (every 15 min) that scans content://sms/inbox
 * for any new messages from tracked senders in case an OEM restricted the SMS_RECEIVED
 * broadcast while the app was closed.
 */
class BackgroundSmsSyncWorker(
    appContext: Context,
    params: WorkerParameters
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val app = applicationContext as? SpendSenseApp ?: return Result.success()
        app.smsInboxSyncManager.syncRecentInbox()
        return Result.success()
    }

    companion object {
        private const val UNIQUE_WORK_NAME = "spendsense_periodic_sms_sync"

        fun schedule(context: Context) {
            val request = PeriodicWorkRequestBuilder<BackgroundSmsSyncWorker>(
                15, TimeUnit.MINUTES
            ).build()

            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                UNIQUE_WORK_NAME,
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        }
    }
}
