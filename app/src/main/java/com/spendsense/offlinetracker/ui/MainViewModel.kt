package com.spendsense.offlinetracker.ui

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.work.WorkInfo
import androidx.work.WorkManager
import com.spendsense.offlinetracker.SpendSenseApp
import com.spendsense.offlinetracker.ai.ModelCatalog
import com.spendsense.offlinetracker.ai.ModelDownloadState
import com.spendsense.offlinetracker.ai.SlmModelSpec
import com.spendsense.offlinetracker.data.local.ActivityLogEntry
import com.spendsense.offlinetracker.data.local.MatchMode
import com.spendsense.offlinetracker.data.local.TrackedSender
import com.spendsense.offlinetracker.data.local.TransactionCategory
import com.spendsense.offlinetracker.data.local.TransactionRecord
import com.spendsense.offlinetracker.data.preferences.SettingsState
import com.spendsense.offlinetracker.data.sync.SyncResult
import com.spendsense.offlinetracker.domain.MerchantScopeFilter
import com.spendsense.offlinetracker.domain.SpendingAnalytics
import com.spendsense.offlinetracker.domain.SpendingSummary
import com.spendsense.offlinetracker.domain.TimeframeFilter
import com.spendsense.offlinetracker.sms.InboxSenderPreview
import com.spendsense.offlinetracker.worker.SmsExtractionWorker
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class DashboardFilterState(
    val timeframe: TimeframeFilter = TimeframeFilter.THIS_MONTH,
    val customStartMillis: Long? = null,
    val customEndMillis: Long? = null,
    val merchantScope: MerchantScopeFilter = MerchantScopeFilter.ALL,
    val searchQuery: String = ""
)

data class TestParserUiState(
    val isRunning: Boolean = false,
    val statusMessage: String? = null,
    val lastTransactionId: Long? = null
)

class MainViewModel(application: Application) : AndroidViewModel(application) {

    private val app = application as SpendSenseApp
    private val repository = app.repository
    private val preferences = app.preferences
    private val modelDownloadManager = app.modelDownloadManager
    private val smsInboxReader = app.smsInboxReader

    private val _filterState = MutableStateFlow(DashboardFilterState())
    val filterState: StateFlow<DashboardFilterState> = _filterState.asStateFlow()

    val confirmedTransactions: StateFlow<List<TransactionRecord>> =
        repository.observeConfirmedTransactions()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val pendingTransactions: StateFlow<List<TransactionRecord>> =
        repository.observePendingTransactions()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val trackedSenders: StateFlow<List<TrackedSender>> =
        repository.observeTrackedSenders()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val activityLogs: StateFlow<List<ActivityLogEntry>> =
        repository.observeActivityLogs()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    private val _isSyncingInbox = MutableStateFlow(false)
    val isSyncingInbox: StateFlow<Boolean> = _isSyncingInbox.asStateFlow()

    val modelDownloadState: StateFlow<ModelDownloadState> = modelDownloadManager.state
    val settingsState: StateFlow<SettingsState> = preferences.state

    val spendingSummary: StateFlow<SpendingSummary> = combine(
        confirmedTransactions,
        _filterState
    ) { records, filter ->
        val (start, end) = SpendingAnalytics.computeDateRange(
            filter = filter.timeframe,
            customStartMillis = filter.customStartMillis,
            customEndMillis = filter.customEndMillis
        )
        SpendingAnalytics.summarize(
            allRecords = records,
            startMillis = start,
            endMillis = end,
            merchantScope = filter.merchantScope,
            searchQuery = filter.searchQuery
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        SpendingSummary(
            totalSpend = 0.0,
            homeTotal = 0.0,
            meTotal = 0.0,
            homePercent = 0f,
            mePercent = 0f,
            transactionCount = 0,
            dailySeries = emptyList(),
            topMerchants = emptyList(),
            filteredTransactions = emptyList()
        )
    )

    private val _activeConfirmationRecord = MutableStateFlow<TransactionRecord?>(null)
    val activeConfirmationRecord: StateFlow<TransactionRecord?> = _activeConfirmationRecord.asStateFlow()

    private val _inboxSenders = MutableStateFlow<List<InboxSenderPreview>>(emptyList())
    val inboxSenders: StateFlow<List<InboxSenderPreview>> = _inboxSenders.asStateFlow()

    private val _isLoadingInbox = MutableStateFlow(false)
    val isLoadingInbox: StateFlow<Boolean> = _isLoadingInbox.asStateFlow()

    private val _testParserState = MutableStateFlow(TestParserUiState())
    val testParserState: StateFlow<TestParserUiState> = _testParserState.asStateFlow()

    private val _snackbarMessage = MutableStateFlow<String?>(null)
    val snackbarMessage: StateFlow<String?> = _snackbarMessage.asStateFlow()

    fun clearSnackbar() {
        _snackbarMessage.value = null
    }

    fun selectTimeframe(timeframe: TimeframeFilter) {
        _filterState.value = _filterState.value.copy(timeframe = timeframe)
    }

    fun setCustomDateRange(startMillis: Long, endMillis: Long) {
        _filterState.value = _filterState.value.copy(
            timeframe = TimeframeFilter.CUSTOM,
            customStartMillis = startMillis,
            customEndMillis = endMillis
        )
    }

    fun selectMerchantScope(scope: MerchantScopeFilter) {
        _filterState.value = _filterState.value.copy(merchantScope = scope)
    }

    fun setSearchQuery(query: String) {
        _filterState.value = _filterState.value.copy(searchQuery = query)
    }

    fun openConfirmationById(transactionId: Long) {
        viewModelScope.launch {
            val record = repository.getTransactionById(transactionId)
            if (record != null) {
                _activeConfirmationRecord.value = record
            }
        }
    }

    fun openNextPendingConfirmation() {
        val next = pendingTransactions.value.firstOrNull() ?: return
        _activeConfirmationRecord.value = next
    }

    fun dismissConfirmationSheet() {
        _activeConfirmationRecord.value = null
    }

    fun confirmTransaction(
        record: TransactionRecord,
        editedAmount: Double,
        editedRecipient: String,
        category: TransactionCategory
    ) {
        viewModelScope.launch {
            repository.confirmTransaction(record, editedAmount, editedRecipient, category)
            _activeConfirmationRecord.value = null
            _snackbarMessage.value = "Saved as ${category.name}"
        }
    }

    fun ignoreTransaction(record: TransactionRecord) {
        viewModelScope.launch {
            repository.ignoreTransaction(record)
            _activeConfirmationRecord.value = null
            _snackbarMessage.value = "Transaction ignored and excluded from reports"
        }
    }

    fun switchRecordCategory(record: TransactionRecord) {
        viewModelScope.launch {
            repository.switchCategory(record)
        }
    }

    fun deleteRecord(record: TransactionRecord) {
        viewModelScope.launch {
            repository.deleteTransaction(record.id)
            _snackbarMessage.value = "Transaction removed"
        }
    }

    // --- Sender Onboarding ---

    fun loadInboxSenders() {
        viewModelScope.launch {
            _isLoadingInbox.value = true
            _inboxSenders.value = smsInboxReader.loadUniqueSenders()
            _isLoadingInbox.value = false
        }
    }

    fun addManualSender(pattern: String, displayName: String, matchMode: MatchMode) {
        viewModelScope.launch {
            val added = repository.addSender(pattern, displayName, matchMode)
            _snackbarMessage.value = if (added) {
                "Now monitoring $pattern"
            } else {
                "Sender pattern is empty or already tracked"
            }
        }
    }

    fun addInboxSendersBatch(addresses: List<String>) {
        viewModelScope.launch {
            repository.addSendersBatch(addresses)
            if (addresses.isNotEmpty()) {
                _snackbarMessage.value = "Added ${addresses.size} sender(s) to monitor"
            }
        }
    }

    fun toggleSenderActive(sender: TrackedSender) {
        viewModelScope.launch {
            repository.toggleSenderActive(sender)
        }
    }

    fun deleteSender(sender: TrackedSender) {
        viewModelScope.launch {
            repository.deleteSender(sender.id)
            _snackbarMessage.value = "Removed ${sender.displayName}"
        }
    }

    // --- AI Model Manager ---

    fun selectModel(spec: SlmModelSpec) {
        preferences.setSelectedModelId(spec.id)
        modelDownloadManager.refreshState()
    }

    fun setCustomModelUrl(url: String) {
        preferences.setCustomModelUrl(url)
    }

    fun startOrResumeDownload(spec: SlmModelSpec = ModelCatalog.findById(settingsState.value.selectedModelId)) {
        modelDownloadManager.startOrResumeDownload(spec, settingsState.value.customModelUrl)
    }

    fun pauseDownload() {
        modelDownloadManager.pauseDownload()
    }

    fun cancelDownload() {
        modelDownloadManager.cancelDownload()
    }

    fun deleteDownloadedModels() {
        modelDownloadManager.deleteReadyModels()
        _snackbarMessage.value = "Local model storage cleared"
    }

    fun importLocalModel(uri: Uri) {
        modelDownloadManager.importLocalModel(uri)
    }

    fun setWifiOnlyDownload(enabled: Boolean) {
        preferences.setWifiOnlyDownload(enabled)
    }

    fun setUseGpuBackend(enabled: Boolean) {
        preferences.setUseGpuBackend(enabled)
    }

    // --- Cloud Sync & Test Parser ---

    fun setCloudSyncEnabled(enabled: Boolean) {
        preferences.setCloudSyncEnabled(enabled)
    }

    fun triggerManualCloudSync() {
        viewModelScope.launch {
            when (val res = repository.syncCloudBackup()) {
                is SyncResult.Success -> {
                    _snackbarMessage.value = "Synced ${res.syncedCount} record(s) via ${res.modeLabel}"
                }
                is SyncResult.Disabled -> {
                    _snackbarMessage.value = "Enable Cloud Backup first"
                }
                is SyncResult.Error -> {
                    _snackbarMessage.value = res.message
                }
            }
        }
    }

    fun runTestSmsParser(
        senderId: String,
        smsBody: String,
        allowDemoFallback: Boolean
    ) {
        val workName = SmsExtractionWorker.enqueue(
            context = app,
            senderId = senderId.trim().ifBlank { "AD-FEDBNK" },
            displayName = senderId.trim().ifBlank { "Federal Bank" },
            smsBody = smsBody,
            timestamp = System.currentTimeMillis(),
            allowDemoFallback = allowDemoFallback,
            deduplicate = false,
            source = "TEST_PARSER"
        )

        viewModelScope.launch {
            _testParserState.value = TestParserUiState(
                isRunning = true,
                statusMessage = "Running offline extraction worker..."
            )
            WorkManager.getInstance(app)
                .getWorkInfosForUniqueWorkFlow(workName)
                .collect { infos ->
                    val info = infos.firstOrNull() ?: return@collect
                    when (info.state) {
                        WorkInfo.State.SUCCEEDED -> {
                            val txnId = info.outputData.getLong(
                                SmsExtractionWorker.KEY_RESULT_TRANSACTION_ID,
                                -1L
                            )
                            _testParserState.value = TestParserUiState(
                                isRunning = false,
                                statusMessage = if (txnId > 0L) {
                                    "Decoded & notification dispatched!"
                                } else {
                                    "Classified as non-transaction (OTP/promo) and ignored."
                                },
                                lastTransactionId = txnId.takeIf { it > 0L }
                            )
                            if (txnId > 0L) {
                                openConfirmationById(txnId)
                            }
                        }
                        WorkInfo.State.FAILED, WorkInfo.State.CANCELLED -> {
                            _testParserState.value = TestParserUiState(
                                isRunning = false,
                                statusMessage = "Extraction worker failed"
                            )
                        }
                        else -> Unit
                    }
                }
        }
    }

    fun resetTestParserStatus() {
        _testParserState.value = TestParserUiState()
    }

    fun syncRecentInbox(showFeedback: Boolean = false) {
        viewModelScope.launch {
            _isSyncingInbox.value = true
            val count = app.smsInboxSyncManager.syncRecentInbox()
            _isSyncingInbox.value = false
            if (showFeedback) {
                _snackbarMessage.value = if (count > 0) {
                    "Queued $count new SMS message(s) for extraction"
                } else {
                    "Inbox scan complete — check Activity Log for details"
                }
            }
        }
    }

    fun clearActivityLogs() {
        viewModelScope.launch {
            repository.clearActivityLogs()
            _snackbarMessage.value = "Activity log cleared"
        }
    }
}
