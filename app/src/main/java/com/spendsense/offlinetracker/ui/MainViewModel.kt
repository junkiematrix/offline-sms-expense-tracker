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
import com.spendsense.offlinetracker.ai.SlmExtractionOutcome
import com.spendsense.offlinetracker.ai.SlmModelSpec
import com.spendsense.offlinetracker.ai.TransactionJsonParser
import com.spendsense.offlinetracker.data.local.ActivityLogEntry
import com.spendsense.offlinetracker.data.local.ActivityOutcome
import com.spendsense.offlinetracker.data.local.ExpenseTag
import com.spendsense.offlinetracker.data.local.MatchMode
import com.spendsense.offlinetracker.data.local.TrackedSender
import com.spendsense.offlinetracker.data.local.TransactionCategory
import com.spendsense.offlinetracker.data.local.TransactionRecord
import com.spendsense.offlinetracker.data.preferences.SettingsState
import com.spendsense.offlinetracker.data.repository.TagAddResult
import com.spendsense.offlinetracker.data.sync.SyncResult
import com.spendsense.offlinetracker.domain.SenderMatcher
import com.spendsense.offlinetracker.domain.SpendingAnalytics
import com.spendsense.offlinetracker.domain.SpendingSummary
import com.spendsense.offlinetracker.domain.TimeframeFilter
import com.spendsense.offlinetracker.notifications.NotificationHelper
import com.spendsense.offlinetracker.sms.InboxSenderPreview
import com.spendsense.offlinetracker.sms.SmsInboxMessage
import com.spendsense.offlinetracker.worker.SmsExtractionWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Locale

data class DashboardFilterState(
    val timeframe: TimeframeFilter = TimeframeFilter.THIS_MONTH,
    val customStartMillis: Long? = null,
    val customEndMillis: Long? = null,
    val selectedTagFilter: String? = null,
    val searchQuery: String = ""
)

data class TestParserUiState(
    val isRunning: Boolean = false,
    val statusMessage: String? = null,
    val lastTransactionId: Long? = null
)

data class BatchReviewItem(
    val record: TransactionRecord,
    val selectedTagName: String? = TransactionCategory.TAG_ME,
    val editedAmount: String,
    val editedRecipient: String,
    val note: String? = null
)

data class BatchReviewState(
    val isVisible: Boolean = false,
    val senderLabel: String = "",
    val isProcessing: Boolean = false,
    val processedCount: Int = 0,
    val totalCount: Int = 0,
    val discardedNonTxnCount: Int = 0,
    val items: List<BatchReviewItem> = emptyList(),
    val statusMessage: String? = null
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

    val tags: StateFlow<List<ExpenseTag>> =
        repository.observeTags()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    init {
        viewModelScope.launch {
            repository.ensureDefaultTags()
        }
    }

    val modelDownloadState: StateFlow<ModelDownloadState> = modelDownloadManager.state
    val settingsState: StateFlow<SettingsState> = preferences.state

    val spendingSummary: StateFlow<SpendingSummary> = combine(
        confirmedTransactions,
        tags,
        _filterState
    ) { records, configuredTags, filter ->
        val (start, end) = SpendingAnalytics.computeDateRange(
            filter = filter.timeframe,
            customStartMillis = filter.customStartMillis,
            customEndMillis = filter.customEndMillis
        )
        SpendingAnalytics.summarize(
            allRecords = records,
            startMillis = start,
            endMillis = end,
            configuredTags = configuredTags,
            selectedTagFilter = filter.selectedTagFilter,
            searchQuery = filter.searchQuery
        )
    }.stateIn(
        viewModelScope,
        SharingStarted.WhileSubscribed(5_000),
        SpendingSummary(
            totalSpend = 0.0,
            tagTotals = emptyList(),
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

    private val _batchReviewState = MutableStateFlow(BatchReviewState())
    val batchReviewState: StateFlow<BatchReviewState> = _batchReviewState.asStateFlow()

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

    fun selectTagFilter(tagName: String?) {
        val current = _filterState.value.selectedTagFilter
        val next = if (tagName != null && current != null && current.equals(tagName, ignoreCase = true)) {
            null
        } else {
            tagName
        }
        _filterState.value = _filterState.value.copy(selectedTagFilter = next)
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
        tagName: String
    ) {
        viewModelScope.launch {
            repository.confirmTransaction(record, editedAmount, editedRecipient, tagName)
            _activeConfirmationRecord.value = null
            _snackbarMessage.value = "Saved under '$tagName'"
        }
    }

    fun ignoreTransaction(record: TransactionRecord) {
        viewModelScope.launch {
            repository.ignoreTransaction(record)
            _activeConfirmationRecord.value = null
            _snackbarMessage.value = "Transaction ignored and excluded from reports"
        }
    }

    fun retagRecord(record: TransactionRecord, newTagName: String) {
        viewModelScope.launch {
            repository.retagTransaction(record, newTagName)
            _snackbarMessage.value = "Moved to '$newTagName'"
        }
    }

    fun addTag(name: String, colorHex: Long) {
        viewModelScope.launch {
            when (val res = repository.addTag(name, colorHex)) {
                is TagAddResult.Added -> _snackbarMessage.value = "Tag '${res.tag.name}' added"
                is TagAddResult.Error -> _snackbarMessage.value = res.message
            }
        }
    }

    fun deleteTag(tag: ExpenseTag) {
        viewModelScope.launch {
            val removed = repository.deleteTag(tag)
            if (removed) {
                if (_filterState.value.selectedTagFilter?.equals(tag.name, ignoreCase = true) == true) {
                    _filterState.value = _filterState.value.copy(selectedTagFilter = null)
                }
                _snackbarMessage.value = "Removed tag '${tag.name}'"
            } else {
                _snackbarMessage.value = "Default tags cannot be removed"
            }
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

    // --- Batch Track & Process Since Message ---

    fun trackAndProcessSince(entry: ActivityLogEntry) {
        if (_batchReviewState.value.isProcessing) {
            _snackbarMessage.value = "Batch analysis is already running"
            return
        }

        viewModelScope.launch {
            val tracked = repository.ensureSenderActive(
                pattern = entry.senderId,
                displayName = entry.senderId,
                matchMode = MatchMode.CONTAINS
            )
            if (tracked == null) {
                _snackbarMessage.value = "Could not add sender ${entry.senderId}"
                return@launch
            }

            _batchReviewState.value = BatchReviewState(
                isVisible = true,
                senderLabel = entry.senderId,
                isProcessing = true,
                statusMessage = "Loading messages from ${entry.senderId}..."
            )

            try {
                val collectedMessages = withContext(Dispatchers.IO) {
                    val inboxList = app.smsInboxReader.loadMessagesFromSenderSince(
                        sender = tracked,
                        sinceTimestamp = entry.timestamp
                    )
                    val byHash = linkedMapOf<String, SmsInboxMessage>()
                    inboxList.forEach { msg ->
                        byHash[SenderMatcher.computeMessageHash(msg.address, msg.body)] = msg
                    }

                    // Also include matching log entries since that message if not present in SMS inbox (e.g. RCS/Email)
                    val relatedLogs = repository.getActivityLogsBySenderSince(
                        senderId = entry.senderId,
                        sinceTimestamp = (entry.timestamp - 5_000L).coerceAtLeast(0L)
                    )
                    for (logItem in relatedLogs) {
                        if (logItem.messagePreview.isNotBlank()) {
                            val h = SenderMatcher.computeMessageHash(logItem.senderId, logItem.messagePreview)
                            val alreadyInInbox = byHash.values.any {
                                SenderMatcher.computeMessageHash(it.address, it.body).startsWith(h.take(8)) ||
                                    it.body.contains(logItem.messagePreview.take(40))
                            }
                            if (!alreadyInInbox && byHash.isEmpty()) {
                                byHash[h] = SmsInboxMessage(
                                    address = logItem.senderId,
                                    body = logItem.messagePreview,
                                    timestamp = logItem.timestamp
                                )
                            }
                        }
                    }

                    if (byHash.isEmpty() && entry.messagePreview.isNotBlank()) {
                        val h = SenderMatcher.computeMessageHash(entry.senderId, entry.messagePreview)
                        byHash[h] = SmsInboxMessage(
                            address = entry.senderId,
                            body = entry.messagePreview,
                            timestamp = entry.timestamp
                        )
                    }

                    byHash.values.sortedBy { it.timestamp }
                }

                if (collectedMessages.isEmpty()) {
                    _batchReviewState.value = BatchReviewState(
                        isVisible = true,
                        senderLabel = entry.senderId,
                        isProcessing = false,
                        statusMessage = "No SMS messages found from ${entry.senderId} since that timestamp."
                    )
                    return@launch
                }

                _batchReviewState.value = _batchReviewState.value.copy(
                    totalCount = collectedMessages.size,
                    statusMessage = "Analyzing ${collectedMessages.size} message(s) offline..."
                )

                val useGpu = settingsState.value.useGpuBackend
                var discarded = 0
                val reviewItems = mutableListOf<BatchReviewItem>()

                for ((idx, sms) in collectedMessages.withIndex()) {
                    val hash = SenderMatcher.computeMessageHash(sms.address, sms.body)
                    val preview = sms.body.trim().replace(Regex("\\s+"), " ").take(160)
                    val existing = repository.findTransactionByHash(hash)

                    if (existing != null) {
                        if (existing.category == TransactionCategory.PENDING ||
                            existing.category == TransactionCategory.NEEDS_REVIEW
                        ) {
                            reviewItems.add(
                                BatchReviewItem(
                                    record = existing,
                                    selectedTagName = TransactionCategory.TAG_ME,
                                    editedAmount = if (existing.amount > 0.0) {
                                        String.format(Locale.US, "%.2f", existing.amount)
                                    } else "",
                                    editedRecipient = existing.recipient,
                                    note = "Previously awaiting confirmation"
                                )
                            )
                        }
                        _batchReviewState.value = _batchReviewState.value.copy(
                            processedCount = idx + 1,
                            items = reviewItems.toList(),
                            discardedNonTxnCount = discarded
                        )
                        continue
                    }

                    val outcome = app.slmManager.extractTransaction(
                        smsSender = sms.address,
                        smsBody = sms.body,
                        useGpu = useGpu,
                        releaseAfterInference = false
                    )

                    val savedRecord: TransactionRecord?
                    var note: String? = null

                    when (outcome) {
                        is SlmExtractionOutcome.Transaction -> {
                            note = outcome.note
                            savedRecord = repository.insertTransactionRecord(
                                TransactionRecord(
                                    senderId = sms.address,
                                    rawMessage = sms.body,
                                    messageHash = hash,
                                    amount = outcome.data.amount,
                                    currency = outcome.data.currency,
                                    recipient = outcome.data.recipient,
                                    category = TransactionCategory.PENDING,
                                    timestamp = sms.timestamp
                                )
                            )
                            val formatted = NotificationHelper.formatCurrency(savedRecord.amount, savedRecord.currency)
                            repository.logActivity(
                                ActivityLogEntry(
                                    timestamp = System.currentTimeMillis(),
                                    source = "BATCH_SYNC",
                                    senderId = sms.address,
                                    matchedSenderName = tracked.displayName,
                                    messagePreview = preview,
                                    outcome = ActivityOutcome.PROCESSED_TRANSACTION,
                                    details = "Batch decoded $formatted at ${savedRecord.recipient} -> Awaiting tag selection."
                                )
                            )
                        }
                        is SlmExtractionOutcome.NotTransaction -> {
                            discarded++
                            savedRecord = null
                            repository.logActivity(
                                ActivityLogEntry(
                                    timestamp = System.currentTimeMillis(),
                                    source = "BATCH_SYNC",
                                    senderId = sms.address,
                                    matchedSenderName = tracked.displayName,
                                    messagePreview = preview,
                                    outcome = ActivityOutcome.DISCARDED_NON_TRANSACTION,
                                    details = "Batch AI classified as OTP/Promo/Non-transaction -> Skipped."
                                )
                            )
                        }
                        is SlmExtractionOutcome.NeedsReview -> {
                            note = outcome.reason
                            savedRecord = repository.insertTransactionRecord(
                                TransactionRecord(
                                    senderId = sms.address,
                                    rawMessage = sms.body,
                                    messageHash = hash,
                                    amount = 0.0,
                                    currency = "INR",
                                    recipient = tracked.displayName,
                                    category = TransactionCategory.NEEDS_REVIEW,
                                    timestamp = sms.timestamp
                                )
                            )
                            repository.logActivity(
                                ActivityLogEntry(
                                    timestamp = System.currentTimeMillis(),
                                    source = "BATCH_SYNC",
                                    senderId = sms.address,
                                    matchedSenderName = tracked.displayName,
                                    messagePreview = preview,
                                    outcome = ActivityOutcome.NEEDS_REVIEW,
                                    details = "Batch saved for Manual Review (${outcome.reason})."
                                )
                            )
                        }
                        is SlmExtractionOutcome.ModelMissing -> {
                            val fallback = TransactionJsonParser.extractTransactionFallback(sms.body)
                            if (fallback != null) {
                                note = "Rule parser (no .litertlm model downloaded)"
                                savedRecord = repository.insertTransactionRecord(
                                    TransactionRecord(
                                        senderId = sms.address,
                                        rawMessage = sms.body,
                                        messageHash = hash,
                                        amount = fallback.amount,
                                        currency = fallback.currency,
                                        recipient = fallback.recipient,
                                        category = TransactionCategory.PENDING,
                                        timestamp = sms.timestamp
                                    )
                                )
                                val formatted = NotificationHelper.formatCurrency(savedRecord.amount, savedRecord.currency)
                                repository.logActivity(
                                    ActivityLogEntry(
                                        timestamp = System.currentTimeMillis(),
                                        source = "BATCH_SYNC",
                                        senderId = sms.address,
                                        matchedSenderName = tracked.displayName,
                                        messagePreview = preview,
                                        outcome = ActivityOutcome.PROCESSED_TRANSACTION,
                                        details = "Batch decoded $formatted at ${savedRecord.recipient} ($note)."
                                    )
                                )
                            } else {
                                discarded++
                                savedRecord = null
                                repository.logActivity(
                                    ActivityLogEntry(
                                        timestamp = System.currentTimeMillis(),
                                        source = "BATCH_SYNC",
                                        senderId = sms.address,
                                        matchedSenderName = tracked.displayName,
                                        messagePreview = preview,
                                        outcome = ActivityOutcome.DISCARDED_NON_TRANSACTION,
                                        details = "Batch skipped non-transaction (no .litertlm model)."
                                    )
                                )
                            }
                        }
                    }

                    if (savedRecord != null) {
                        reviewItems.add(
                            BatchReviewItem(
                                record = savedRecord,
                                selectedTagName = TransactionCategory.TAG_ME,
                                editedAmount = if (savedRecord.amount > 0.0) {
                                    String.format(Locale.US, "%.2f", savedRecord.amount)
                                } else "",
                                editedRecipient = savedRecord.recipient,
                                note = note
                            )
                        )
                    }

                    _batchReviewState.value = _batchReviewState.value.copy(
                        processedCount = idx + 1,
                        items = reviewItems.toList(),
                        discardedNonTxnCount = discarded,
                        statusMessage = "Analyzed ${idx + 1} of ${collectedMessages.size} message(s)..."
                    )
                }

                _batchReviewState.value = _batchReviewState.value.copy(
                    isProcessing = false,
                    statusMessage = if (reviewItems.isEmpty()) {
                        "Analyzed ${collectedMessages.size} message(s) — no financial transactions found ($discarded OTP/promo skipped)."
                    } else {
                        "Found ${reviewItems.size} transaction(s) from ${entry.senderId}. Choose a tag or Ignore below."
                    }
                )
            } finally {
                app.slmManager.releaseEngine()
            }
        }
    }

    fun setBatchItemSelection(recordId: Long, tagName: String?) {
        _batchReviewState.value = _batchReviewState.value.copy(
            items = _batchReviewState.value.items.map { item ->
                if (item.record.id == recordId) item.copy(selectedTagName = tagName) else item
            }
        )
    }

    fun setBatchItemAmount(recordId: Long, amountText: String) {
        _batchReviewState.value = _batchReviewState.value.copy(
            items = _batchReviewState.value.items.map { item ->
                if (item.record.id == recordId) item.copy(editedAmount = amountText) else item
            }
        )
    }

    fun setBatchItemRecipient(recordId: Long, recipientText: String) {
        _batchReviewState.value = _batchReviewState.value.copy(
            items = _batchReviewState.value.items.map { item ->
                if (item.record.id == recordId) item.copy(editedRecipient = recipientText) else item
            }
        )
    }

    fun setAllBatchSelection(tagName: String?) {
        _batchReviewState.value = _batchReviewState.value.copy(
            items = _batchReviewState.value.items.map { it.copy(selectedTagName = tagName) }
        )
    }

    fun saveBatchReviewSelections() {
        val currentItems = _batchReviewState.value.items
        viewModelScope.launch {
            var addedCount = 0
            var ignoredCount = 0
            for (item in currentItems) {
                val chosenTag = item.selectedTagName
                if (chosenTag != null) {
                    val parsedAmount = item.editedAmount.replace(",", "").toDoubleOrNull()
                        ?: item.record.amount
                    if (parsedAmount > 0.0) {
                        repository.confirmTransaction(
                            record = item.record,
                            newAmount = parsedAmount,
                            newRecipient = item.editedRecipient,
                            tagName = chosenTag
                        )
                        addedCount++
                    }
                } else {
                    repository.ignoreTransaction(item.record)
                    ignoredCount++
                }
            }
            _batchReviewState.value = BatchReviewState()
            _snackbarMessage.value = "Added $addedCount transaction(s) to Dashboard" +
                if (ignoredCount > 0) " ($ignoredCount ignored)" else ""
        }
    }

    fun dismissBatchReview() {
        _batchReviewState.value = BatchReviewState()
    }
}
