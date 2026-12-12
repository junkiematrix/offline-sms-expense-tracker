package com.spendsense.offlinetracker

import android.app.Application
import com.spendsense.offlinetracker.ai.LiteRtSlmManager
import com.spendsense.offlinetracker.ai.ModelDownloadManager
import com.spendsense.offlinetracker.data.local.AppDatabase
import com.spendsense.offlinetracker.data.preferences.AppPreferences
import com.spendsense.offlinetracker.data.repository.ExpenseRepository
import com.spendsense.offlinetracker.data.sync.OptionalFirestoreBackupRepository
import com.spendsense.offlinetracker.notifications.NotificationHelper
import com.spendsense.offlinetracker.sms.SmsInboxReader
import com.spendsense.offlinetracker.sms.SmsInboxSyncManager
import com.spendsense.offlinetracker.worker.BackgroundSmsSyncWorker

class SpendSenseApp : Application() {

    lateinit var database: AppDatabase
        private set

    lateinit var preferences: AppPreferences
        private set

    lateinit var modelDownloadManager: ModelDownloadManager
        private set

    lateinit var slmManager: LiteRtSlmManager
        private set

    lateinit var repository: ExpenseRepository
        private set

    lateinit var smsInboxReader: SmsInboxReader
        private set

    lateinit var smsInboxSyncManager: SmsInboxSyncManager
        private set

    override fun onCreate() {
        super.onCreate()
        NotificationHelper.ensureChannels(this)

        database = AppDatabase.getInstance(this)
        preferences = AppPreferences(this)
        modelDownloadManager = ModelDownloadManager(this, preferences)
        slmManager = LiteRtSlmManager(modelDownloadManager, cacheDir)
        smsInboxReader = SmsInboxReader(this)
        smsInboxSyncManager = SmsInboxSyncManager(
            context = this,
            preferences = preferences,
            senderDao = database.trackedSenderDao(),
            transactionDao = database.transactionDao(),
            activityLogDao = database.activityLogDao()
        )

        val backupRepository = OptionalFirestoreBackupRepository(
            context = this,
            transactionDao = database.transactionDao(),
            preferences = preferences
        )

        repository = ExpenseRepository(
            context = this,
            senderDao = database.trackedSenderDao(),
            transactionDao = database.transactionDao(),
            activityLogDao = database.activityLogDao(),
            tagDao = database.expenseTagDao(),
            cloudBackupRepository = backupRepository
        )

        BackgroundSmsSyncWorker.schedule(this)
    }

    override fun onTrimMemory(level: Int) {
        super.onTrimMemory(level)
        if (level >= TRIM_MEMORY_RUNNING_LOW) {
            slmManager.releaseEngineAsync()
        }
    }
}
