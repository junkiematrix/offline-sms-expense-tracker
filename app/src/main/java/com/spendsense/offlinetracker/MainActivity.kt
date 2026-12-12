package com.spendsense.offlinetracker

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import com.spendsense.offlinetracker.data.local.MatchMode
import com.spendsense.offlinetracker.notifications.NotificationHelper
import com.spendsense.offlinetracker.sms.EmailAndMessageNotificationListener
import com.spendsense.offlinetracker.ui.MainViewModel
import com.spendsense.offlinetracker.ui.components.BatchTransactionReviewSheet
import com.spendsense.offlinetracker.ui.components.TestSmsParserDialog
import com.spendsense.offlinetracker.ui.components.TransactionConfirmationSheet
import com.spendsense.offlinetracker.ui.navigation.AppDestination
import com.spendsense.offlinetracker.ui.navigation.NavigationTransitions
import com.spendsense.offlinetracker.ui.screens.ActivityLogScreen
import com.spendsense.offlinetracker.ui.screens.AiEngineScreen
import com.spendsense.offlinetracker.ui.screens.DashboardScreen
import com.spendsense.offlinetracker.ui.screens.ManageTagsScreen
import com.spendsense.offlinetracker.ui.screens.SettingsScreen
import com.spendsense.offlinetracker.ui.screens.TrackedSendersScreen
import com.spendsense.offlinetracker.ui.theme.SpendSenseTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)

        handleDeepLinkIntent(intent)

        setContent {
            SpendSenseTheme {
                SpendSenseRoot(viewModel = viewModel)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handleDeepLinkIntent(intent)
    }

    private fun handleDeepLinkIntent(intent: Intent?) {
        if (intent == null) return
        val extraId = intent.getLongExtra(NotificationHelper.EXTRA_TRANSACTION_ID, -1L)
        val uriId = intent.data?.lastPathSegment?.toLongOrNull() ?: -1L
        val targetId = if (extraId > 0L) extraId else uriId
        if (targetId > 0L) {
            viewModel.openConfirmationById(targetId)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SpendSenseRoot(viewModel: MainViewModel) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val navController = rememberNavController()
    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentRoute = backStackEntry?.destination?.route ?: AppDestination.DASHBOARD.route
    val currentDestination = AppDestination.fromRoute(currentRoute)

    val summary by viewModel.spendingSummary.collectAsStateWithLifecycle()
    val tags by viewModel.tags.collectAsStateWithLifecycle()
    val filterState by viewModel.filterState.collectAsStateWithLifecycle()
    val pendingTransactions by viewModel.pendingTransactions.collectAsStateWithLifecycle()
    val trackedSenders by viewModel.trackedSenders.collectAsStateWithLifecycle()
    val activityLogs by viewModel.activityLogs.collectAsStateWithLifecycle()
    val isSyncingInbox by viewModel.isSyncingInbox.collectAsStateWithLifecycle()
    val inboxSenders by viewModel.inboxSenders.collectAsStateWithLifecycle()
    val isLoadingInbox by viewModel.isLoadingInbox.collectAsStateWithLifecycle()
    val modelDownloadState by viewModel.modelDownloadState.collectAsStateWithLifecycle()
    val settingsState by viewModel.settingsState.collectAsStateWithLifecycle()
    val activeConfirmation by viewModel.activeConfirmationRecord.collectAsStateWithLifecycle()
    val batchReviewState by viewModel.batchReviewState.collectAsStateWithLifecycle()
    val testParserState by viewModel.testParserState.collectAsStateWithLifecycle()
    val snackbarMessage by viewModel.snackbarMessage.collectAsStateWithLifecycle()

    val snackbarHostState = remember { SnackbarHostState() }
    var showTestParserDialog by remember { mutableStateOf(false) }
    var showPermissionRationale by remember { mutableStateOf(false) }

    fun checkSmsPermissions(): Boolean {
        val receive = ContextCompat.checkSelfPermission(context, Manifest.permission.RECEIVE_SMS) ==
            PackageManager.PERMISSION_GRANTED
        val read = ContextCompat.checkSelfPermission(context, Manifest.permission.READ_SMS) ==
            PackageManager.PERMISSION_GRANTED
        return receive && read
    }

    fun checkNotificationPermission(): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    var hasSmsPermissions by remember { mutableStateOf(checkSmsPermissions()) }
    var hasNotificationPermission by remember { mutableStateOf(checkNotificationPermission()) }
    var hasEmailNotificationAccess by remember {
        mutableStateOf(EmailAndMessageNotificationListener.isEnabled(context))
    }

    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                hasSmsPermissions = checkSmsPermissions()
                hasNotificationPermission = checkNotificationPermission()
                hasEmailNotificationAccess = EmailAndMessageNotificationListener.isEnabled(context)
                if (hasSmsPermissions) {
                    viewModel.syncRecentInbox(showFeedback = false)
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestMultiplePermissions()
    ) { results ->
        hasSmsPermissions = checkSmsPermissions() ||
            (results[Manifest.permission.READ_SMS] == true &&
                results[Manifest.permission.RECEIVE_SMS] == true)
        hasNotificationPermission = checkNotificationPermission() ||
            (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                results[Manifest.permission.POST_NOTIFICATIONS] == true)
        if (hasSmsPermissions) {
            showPermissionRationale = false
        }
    }

    fun requestNeededPermissions() {
        val needed = buildList {
            add(Manifest.permission.RECEIVE_SMS)
            add(Manifest.permission.READ_SMS)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
                add(Manifest.permission.POST_NOTIFICATIONS)
            }
        }.toTypedArray()
        permissionLauncher.launch(needed)
    }

    LaunchedEffect(snackbarMessage) {
        val msg = snackbarMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearSnackbar()
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    AnimatedContent(
                        targetState = currentDestination.title,
                        transitionSpec = {
                            fadeIn() togetherWith fadeOut()
                        },
                        label = "topBarTitle"
                    ) { title ->
                        Text(title)
                    }
                },
                navigationIcon = {
                    if (!currentDestination.showInBottomBar) {
                        IconButton(onClick = { navController.popBackStack() }) {
                            Icon(
                                imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
                                contentDescription = "Back"
                            )
                        }
                    }
                }
            )
        },
        snackbarHost = { SnackbarHost(hostState = snackbarHostState) },
        bottomBar = {
            NavigationBar {
                AppDestination.bottomBarDestinations.forEach { dest ->
                    val selected = currentRoute == dest.route ||
                        (dest == AppDestination.SETTINGS && currentRoute == AppDestination.TAGS.route)
                    NavigationBarItem(
                        selected = selected,
                        onClick = {
                            if (currentRoute == AppDestination.TAGS.route && dest == AppDestination.SETTINGS) {
                                navController.popBackStack()
                            } else if (currentRoute != dest.route) {
                                navController.navigate(dest.route) {
                                    popUpTo(AppDestination.DASHBOARD.route) { saveState = true }
                                    launchSingleTop = true
                                    restoreState = true
                                }
                            }
                        },
                        icon = { Icon(dest.icon, contentDescription = dest.label) },
                        label = { Text(dest.label) }
                    )
                }
            }
        }
    ) { innerPadding ->
        NavHost(
            navController = navController,
            startDestination = AppDestination.DASHBOARD.route,
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(innerPadding),
            enterTransition = { NavigationTransitions.enterTransition(this) },
            exitTransition = { NavigationTransitions.exitTransition(this) },
            popEnterTransition = { NavigationTransitions.popEnterTransition(this) },
            popExitTransition = { NavigationTransitions.popExitTransition(this) }
        ) {
            composable(AppDestination.DASHBOARD.route) {
                OpaqueScreenWrapper {
                    DashboardScreen(
                        summary = summary,
                        tags = tags,
                        filterState = filterState,
                        pendingTransactions = pendingTransactions,
                        onSelectTimeframe = viewModel::selectTimeframe,
                        onCustomDateRangeSelected = viewModel::setCustomDateRange,
                        onSelectTagFilter = viewModel::selectTagFilter,
                        onSearchQueryChange = viewModel::setSearchQuery,
                        onOpenPendingQueue = viewModel::openNextPendingConfirmation,
                        onRetagRecord = viewModel::retagRecord,
                        onDeleteRecord = viewModel::deleteRecord,
                        onOpenTestParser = {
                            viewModel.resetTestParserStatus()
                            showTestParserDialog = true
                        },
                        onNavigateToSenders = {
                            navController.navigate(AppDestination.SENDERS.route) {
                                popUpTo(AppDestination.DASHBOARD.route) { saveState = true }
                                launchSingleTop = true
                                restoreState = true
                            }
                        }
                    )
                }
            }

            composable(AppDestination.SENDERS.route) {
                LaunchedEffect(Unit) {
                    hasSmsPermissions = checkSmsPermissions()
                    hasNotificationPermission = checkNotificationPermission()
                }
                OpaqueScreenWrapper {
                    TrackedSendersScreen(
                        trackedSenders = trackedSenders,
                        inboxSenders = inboxSenders,
                        isLoadingInbox = isLoadingInbox,
                        hasSmsPermissions = hasSmsPermissions,
                        onRequestSmsPermissions = { showPermissionRationale = true },
                        onLoadInbox = viewModel::loadInboxSenders,
                        onAddManualSender = viewModel::addManualSender,
                        onAddInboxBatch = viewModel::addInboxSendersBatch,
                        onToggleActive = viewModel::toggleSenderActive,
                        onDeleteSender = viewModel::deleteSender
                    )
                }
            }

            composable(AppDestination.ACTIVITY.route) {
                OpaqueScreenWrapper {
                    ActivityLogScreen(
                        logs = activityLogs,
                        isSyncingInbox = isSyncingInbox,
                        hasSmsPermissions = hasSmsPermissions,
                        onScanInboxNow = { viewModel.syncRecentInbox(showFeedback = true) },
                        onClearLogs = viewModel::clearActivityLogs,
                        onQuickTrackSender = { senderId ->
                            viewModel.addManualSender(senderId, senderId, MatchMode.CONTAINS)
                        },
                        onTrackAndProcessSince = viewModel::trackAndProcessSince
                    )
                }
            }

            composable(AppDestination.AI_ENGINE.route) {
                OpaqueScreenWrapper {
                    AiEngineScreen(
                        downloadState = modelDownloadState,
                        settings = settingsState,
                        onSelectModel = viewModel::selectModel,
                        onCustomUrlChange = viewModel::setCustomModelUrl,
                        onStartOrResumeDownload = { viewModel.startOrResumeDownload() },
                        onPauseDownload = viewModel::pauseDownload,
                        onCancelDownload = viewModel::cancelDownload,
                        onDeleteModels = viewModel::deleteDownloadedModels,
                        onImportLocalModel = viewModel::importLocalModel,
                        onWifiOnlyChange = viewModel::setWifiOnlyDownload,
                        onGpuBackendChange = viewModel::setUseGpuBackend
                    )
                }
            }

            composable(AppDestination.SETTINGS.route) {
                LaunchedEffect(Unit) {
                    hasSmsPermissions = checkSmsPermissions()
                    hasNotificationPermission = checkNotificationPermission()
                    hasEmailNotificationAccess = EmailAndMessageNotificationListener.isEnabled(context)
                }
                OpaqueScreenWrapper {
                    SettingsScreen(
                        settings = settingsState,
                        tags = tags,
                        hasSmsPermissions = hasSmsPermissions,
                        hasNotificationPermission = hasNotificationPermission,
                        hasEmailNotificationAccess = hasEmailNotificationAccess,
                        onAddTag = viewModel::addTag,
                        onOpenManageTags = {
                            navController.navigate(AppDestination.TAGS.route) {
                                launchSingleTop = true
                            }
                        },
                        onRequestPermissions = { showPermissionRationale = true },
                        onOpenNotificationListenerSettings = {
                            context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                        },
                        onOpenTestParser = {
                            viewModel.resetTestParserStatus()
                            showTestParserDialog = true
                        },
                        onCloudSyncToggle = viewModel::setCloudSyncEnabled,
                        onTriggerCloudSync = viewModel::triggerManualCloudSync
                    )
                }
            }

            composable(AppDestination.TAGS.route) {
                OpaqueScreenWrapper {
                    ManageTagsScreen(
                        tags = tags,
                        onAddTag = viewModel::addTag,
                        onDeleteTag = viewModel::deleteTag
                    )
                }
            }
        }
    }

    activeConfirmation?.let { record ->
        TransactionConfirmationSheet(
            record = record,
            tags = tags,
            onDismiss = viewModel::dismissConfirmationSheet,
            onConfirm = { amount, recipient, tagName ->
                viewModel.confirmTransaction(record, amount, recipient, tagName)
            },
            onIgnore = {
                viewModel.ignoreTransaction(record)
            }
        )
    }

    if (batchReviewState.isVisible) {
        BatchTransactionReviewSheet(
            state = batchReviewState,
            tags = tags,
            onSelectTag = viewModel::setBatchItemSelection,
            onAmountChange = viewModel::setBatchItemAmount,
            onRecipientChange = viewModel::setBatchItemRecipient,
            onSetAllSelection = viewModel::setAllBatchSelection,
            onSaveAll = viewModel::saveBatchReviewSelections,
            onDismiss = viewModel::dismissBatchReview
        )
    }

    if (showTestParserDialog) {
        TestSmsParserDialog(
            modelStatus = modelDownloadState.status,
            testState = testParserState,
            onRunTest = { sender, body, allowDemo ->
                viewModel.runTestSmsParser(sender, body, allowDemo)
            },
            onDismiss = { showTestParserDialog = false }
        )
    }

    if (showPermissionRationale) {
        AlertDialog(
            onDismissRequest = { showPermissionRationale = false },
            title = { Text("Offline SMS & Alert Permissions") },
            text = {
                Text(
                    "SpendSense processes SMS strictly on your device using LiteRT-LM:\n\n" +
                        "• RECEIVE_SMS & READ_SMS: Monitor selected bank senders and list your inbox senders.\n" +
                        "• POST_NOTIFICATIONS: Alert you to categorize decoded transactions by tag (Me, Home, etc.) or Ignore."
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        showPermissionRationale = false
                        requestNeededPermissions()
                    }
                ) {
                    Text("Continue")
                }
            },
            dismissButton = {
                TextButton(onClick = { showPermissionRationale = false }) {
                    Text("Not Now")
                }
            }
        )
    }
}

@Composable
private fun OpaqueScreenWrapper(content: @Composable () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        content()
    }
}
