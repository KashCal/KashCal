package org.onekash.kashcal.ui.screens

import org.onekash.kashcal.data.ics.IcsImportFile
import org.onekash.kashcal.domain.ics.GroupPlan
import org.onekash.kashcal.domain.ics.IcsImportResult
import android.net.Uri
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedContentTransitionScope
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.hilt.lifecycle.viewmodel.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.onekash.kashcal.ui.permission.ChangeNotificationsStep
import org.onekash.kashcal.reminder.notification.ReminderNotificationChannels
import org.onekash.kashcal.sync.notification.ChangeNotificationChannels
import org.onekash.kashcal.BuildConfig
import org.onekash.kashcal.R
import org.onekash.kashcal.data.ics.IcsParserService
import org.onekash.kashcal.data.preferences.DefaultCalendar
import org.onekash.kashcal.domain.backup.BackupFilename
import org.onekash.kashcal.sync.session.SyncSessionStore
import org.onekash.kashcal.ui.components.CalDavSignInSheet
import org.onekash.kashcal.ui.components.ICloudSignInSheet
import org.onekash.kashcal.ui.components.IcsImportSheet
import org.onekash.kashcal.ui.components.importSummary
import org.onekash.kashcal.ui.components.SyncHistorySheet
import org.onekash.kashcal.ui.model.offlineCalendarIds
import org.onekash.kashcal.ui.permission.LocalNetworkPermissionState
import org.onekash.kashcal.ui.permission.classifyLocalNetworkAfterRequest
import org.onekash.kashcal.ui.permission.contactSyncPermissionGranted
import org.onekash.kashcal.ui.permission.contactSyncToggleRequiresPermissionRequest
import org.onekash.kashcal.ui.permission.shouldShowLanBanner
import org.onekash.kashcal.ui.screens.settings.AccountConnectedSheet
import org.onekash.kashcal.ui.screens.settings.AccountsScreen
import org.onekash.kashcal.ui.screens.settings.BirthdaysAndAnniversariesScreen
import org.onekash.kashcal.ui.screens.settings.CalDavConnectionState
import org.onekash.kashcal.ui.screens.settings.DeviceCalendarsScreen
import org.onekash.kashcal.ui.screens.settings.OfflineCalendarsScreen
import org.onekash.kashcal.ui.screens.settings.toAccountUiModel
import org.onekash.kashcal.ui.screens.settings.ICloudConnectionState
import org.onekash.kashcal.ui.screens.settings.syncScopeOf
import org.onekash.kashcal.ui.screens.settings.RestoreConfirmationDialog
import org.onekash.kashcal.ui.screens.settings.SettingsDestination
import org.onekash.kashcal.ui.permission.DeviceCalendarsPermissionOutcome
import org.onekash.kashcal.ui.permission.deviceCalendarsPermissionOutcome
import org.onekash.kashcal.ui.screens.settings.RestoreErrorDialog
import org.onekash.kashcal.ui.screens.settings.RestoreSuccessDialog
import org.onekash.kashcal.ui.screens.settings.SubscriptionsScreen
import org.onekash.kashcal.ui.screens.settings.TagsScreen
import org.onekash.kashcal.ui.theme.ColorSource
import org.onekash.kashcal.ui.theme.KashCalTheme
import org.onekash.kashcal.ui.theme.ThemeMode
import org.onekash.kashcal.ui.screens.settings.CalendarBackupRoute
import org.onekash.kashcal.ui.screens.settings.ExportCalendarsRoute
import org.onekash.kashcal.ui.screens.settings.calendarBackupRowSubtitle
import org.onekash.kashcal.ui.viewmodels.AccountSettingsViewModel
import org.onekash.kashcal.ui.viewmodels.CalendarExportOrigin
import org.onekash.kashcal.ui.viewmodels.CalendarBackupViewModel
import org.onekash.kashcal.ui.viewmodels.CalendarExportViewModel
import org.onekash.kashcal.ui.viewmodels.TagsViewModel
import org.onekash.kashcal.util.isLanHost
import java.time.Instant
import java.time.ZoneId

private const val TAG = "SettingsRoute"

/**
 * Wraps [AccountSettingsScreen] with state: owns the [AccountSettingsViewModel] collection, the
 * activity-result launchers, the detail-screen navigation and the [KashCalTheme] wrapper.
 * [AccountSettingsScreen] stays stateless and param-driven, so its compose tests drive it
 * without a Hilt activity.
 *
 * The view model is passed in, not taken from `hiltViewModel()` here, because the host activity
 * calls the same instance for its `onResume` permission refresh, its intent-extra bootstrap after
 * `setContent`, and its export snackbars. Passing it in also lets
 * `AccountSettingsScreenViewModelWiringTest` inject a `mockk` of the real type. The three
 * cold-start theme values are read synchronously in the host and passed in as seeds, so the first
 * frame doesn't flash the default theme.
 *
 * Work that needs the activity, an injected collaborator or the content resolver comes in as
 * narrow lambdas; everything else lives here.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsRoute(
    viewModel: AccountSettingsViewModel,
    initialThemeMode: ThemeMode,
    initialColorSource: ColorSource,
    initialAccentSeed: Int,
    syncSessionStore: SyncSessionStore,
    // True when the account hub launched straight into tag management: the route opens on the
    // Tags screen, and backing out of it finishes the activity to the hub instead of revealing
    // the Settings root the user never chose.
    openTagsInitially: Boolean = false,
    onShowTagEvents: ((name: String) -> Unit)? = null,
    // True when the onboarding sheet launched straight into Device calendars: the route opens
    // there, and backing out finishes the activity to HomeScreen.
    openDeviceCalendarsInitially: Boolean = false,
    onFinish: () -> Unit = {},
    // Calendar export (the Export calendars sheet and an offline calendar's Export). Null, as in
    // tests and previews, leaves both inert.
    calendarExportViewModel: CalendarExportViewModel? = null,
    calendarBackupViewModel: CalendarBackupViewModel? = null,
    // The five I/O lambdas below have no defaults: a no-op default would silently write an
    // empty backup or import zero events while showing a success message. A caller that
    // forgets one must fail to compile, not ship silent data loss. The other lambdas stay
    // defaulted; omitting one gives an inert control, never lost data.
    readIcsContent: suspend (Uri) -> Result<String>,
    importIcsToRoom: suspend (file: IcsImportFile, calendarId: Long) -> IcsImportResult,
    previewIcsInRoom: suspend (file: IcsImportFile, calendarId: Long) -> List<GroupPlan>,
    writeBackup: suspend (uri: Uri, json: String) -> Unit,
    readBackup: suspend (uri: Uri) -> String,
    resolveLanPermissionState: () -> LocalNetworkPermissionState = { LocalNetworkPermissionState.NotRequired },
    shouldShowLanRationale: () -> Boolean = { false },
    // Change and calendar notifications: whether POST_NOTIFICATIONS can no longer be asked for
    // (needs the activity), and opening the system notification settings (a channel's page for
    // a channel id, the app's for null).
    isNotificationPermissionPermanentlyDenied: suspend () -> Boolean = { false },
    openNotificationSettings: (channelId: String?) -> Unit = {},
    onExportDebugReport: () -> Unit = {},
    // Device calendars request (its switch and its access note's Allow): whether Android would
    // still explain the calendar permission (needs the activity), and opening the app's settings
    // page, returning whether it opened. The defaults read as "can ask again" and "no settings
    // screen", which leave the switch off.
    shouldShowCalendarRationale: () -> Boolean = { true },
    openAppDetailsSettings: () -> Boolean = { false },
) {
    val themeMode by viewModel.themeMode.collectAsStateWithLifecycle(initialValue = initialThemeMode)
    val colorSource by viewModel.colorSource.collectAsStateWithLifecycle(initialValue = initialColorSource)
    val accentSeed by viewModel.accentSeed.collectAsStateWithLifecycle(initialValue = initialAccentSeed)
    KashCalTheme(themeMode = themeMode, colorSource = colorSource, accentSeed = accentSeed) {
        val context = LocalContext.current
        val uiState by viewModel.uiState.collectAsStateWithLifecycle()
        val calendars by viewModel.calendars.collectAsStateWithLifecycle()
        val offlineCalendars by viewModel.offlineCalendars.collectAsStateWithLifecycle()
        val calendarGroups by viewModel.calendarGroups.collectAsStateWithLifecycle()
        val defaultCalendar by viewModel.defaultCalendar.collectAsStateWithLifecycle()
        val writableDeviceCalendarGroups by viewModel.writableDeviceCalendarGroups.collectAsStateWithLifecycle()
        val syncIntervalMs by viewModel.syncIntervalMs.collectAsStateWithLifecycle()
        val subscriptions by viewModel.subscriptions.collectAsStateWithLifecycle()
        val subscriptionSyncing by viewModel.subscriptionSyncing.collectAsStateWithLifecycle()
        val hasFeedAccounts by viewModel.hasFeedAccounts.collectAsStateWithLifecycle()
        val accountFeedsSheet by viewModel.accountFeedsSheet.collectAsStateWithLifecycle()
        val defaultReminderTimed by viewModel.defaultReminderTimed.collectAsStateWithLifecycle()
        val defaultReminderAllDay by viewModel.defaultReminderAllDay.collectAsStateWithLifecycle()
        val defaultEventDuration by viewModel.defaultEventDuration.collectAsStateWithLifecycle()
        val showEventEmojis by viewModel.showEventEmojis.collectAsStateWithLifecycle()
        val quickAddEnabled by viewModel.quickAddEnabled.collectAsStateWithLifecycle()
        val titleSuggestionsEnabled by viewModel.titleSuggestionsEnabled.collectAsStateWithLifecycle()
        val changeNotificationsOn by viewModel.changeNotificationsOn.collectAsStateWithLifecycle()
        val timeFormat by viewModel.timeFormat.collectAsStateWithLifecycle()
        val firstDayOfWeek by viewModel.firstDayOfWeek.collectAsStateWithLifecycle()
        val showWeekNumbers by viewModel.showWeekNumbers.collectAsStateWithLifecycle()
        val showMonthFullGridLines by viewModel.showMonthFullGridLines.collectAsStateWithLifecycle()
        val showMultiDayTimedInAllDayStrip by viewModel.showMultiDayTimedInAllDayStrip.collectAsStateWithLifecycle()
        val widgetMaxEventsPerDay by viewModel.widgetMaxEventsPerDay.collectAsStateWithLifecycle()
        val widgetDetailedRows by viewModel.widgetDetailedRows.collectAsStateWithLifecycle()
        val syncLookbackDays by viewModel.syncLookbackDays.collectAsStateWithLifecycle()
        val isSearchActive by viewModel.isSearchActive.collectAsStateWithLifecycle()
        val searchQuery by viewModel.searchQuery.collectAsStateWithLifecycle()

        // Contact birthdays state
        val contactBirthdaysEnabled by viewModel.contactBirthdaysEnabled.collectAsStateWithLifecycle()
        val contactBirthdaysColor by viewModel.contactBirthdaysColor.collectAsStateWithLifecycle()
        val contactBirthdaysReminder by viewModel.contactBirthdaysReminder.collectAsStateWithLifecycle()
        val hasContactsPermission by viewModel.hasContactsPermission.collectAsStateWithLifecycle()
        val birthdayCount by viewModel.birthdayCount.collectAsStateWithLifecycle()

        // Contact anniversaries state
        val contactAnniversariesEnabled by viewModel.contactAnniversariesEnabled.collectAsStateWithLifecycle()
        val contactAnniversariesColor by viewModel.contactAnniversariesColor.collectAsStateWithLifecycle()
        val contactAnniversariesReminder by viewModel.contactAnniversariesReminder.collectAsStateWithLifecycle()
        val anniversaryCount by viewModel.anniversaryCount.collectAsStateWithLifecycle()

        // Device calendars state
        val deviceCalendarsEnabled by viewModel.deviceCalendarsEnabled.collectAsStateWithLifecycle()
        val hasReadCalendarPermission by viewModel.hasReadCalendarPermission.collectAsStateWithLifecycle()
        val hasWriteCalendarPermission by viewModel.hasWriteCalendarPermission.collectAsStateWithLifecycle()
        val deviceCalendars by viewModel.deviceCalendars.collectAsStateWithLifecycle()
        val enabledDeviceCalendarIds by viewModel.enabledDeviceCalendarIds.collectAsStateWithLifecycle()
        val hiddenEventsCount by viewModel.hiddenEventsCount.collectAsStateWithLifecycle()
        val hiddenEvents by viewModel.hiddenEvents.collectAsStateWithLifecycle()
        val showDeclinedEvents by viewModel.showDeclinedEvents.collectAsStateWithLifecycle()
        val deviceCalendarRemindersEnabled by viewModel.deviceCalendarRemindersEnabled.collectAsStateWithLifecycle()
        val hiddenDeviceCalendarIds by viewModel.hiddenDeviceCalendarIds.collectAsStateWithLifecycle()
        val mutedDeviceCalendarIds by viewModel.mutedDeviceCalendarIds.collectAsStateWithLifecycle()
        val calendarNotificationsBlockedBy by viewModel.calendarNotificationsBlockedBy.collectAsStateWithLifecycle()

        // iCloud account for AccountsScreen, derived from uiState (the single source of truth)
        val iCloudAccount = remember(uiState.iCloudState) {
            (uiState.iCloudState as? ICloudConnectionState.Connected)?.toAccountUiModel()
        }

        // Which toggle started the contacts permission request
        var pendingContactPermissionAction by remember {
            mutableStateOf<String?>(null) // "birthdays" or "anniversaries"
        }

        // Contacts permission launcher
        val contactsPermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { isGranted ->
            viewModel.refreshContactsPermission()
            if (isGranted) {
                when (pendingContactPermissionAction) {
                    "birthdays" -> viewModel.onToggleContactBirthdays(true)
                    "anniversaries" -> viewModel.onToggleContactAnniversaries(true)
                }
            }
            pendingContactPermissionAction = null
        }

        // Per-account CardDAV contact-sync toggle. Enabling needs both READ_CONTACTS and
        // WRITE_CONTACTS, since the sync writes server contacts to the device. A denied request
        // leaves sync off. The sheet's inline re-grant row follows `contactSyncPermissionNeeded`,
        // whose set and clear conditions are on `KashCalDataStore.contactSyncPermissionNeeded`.
        val contactSyncPermissionNeeded by viewModel.contactSyncPermissionNeeded
            .collectAsStateWithLifecycle()
        var pendingContactSyncAccountId by remember { mutableStateOf<Long?>(null) }
        val contactSyncPermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions()
        ) { permissions ->
            viewModel.refreshContactsPermission()
            val granted = contactSyncPermissionGranted(
                readGranted = permissions[android.Manifest.permission.READ_CONTACTS] == true,
                writeGranted = permissions[android.Manifest.permission.WRITE_CONTACTS] == true,
            )
            val accountId = pendingContactSyncAccountId
            if (granted && accountId != null) {
                viewModel.onToggleContactSync(accountId, true)
            }
            pendingContactSyncAccountId = null
        }
        val onToggleContactSync: (Long, Boolean) -> Unit = { accountId, enabled ->
            // Gate on hasContactsSyncPermission (read and write), not hasContactsPermission
            // (read only, for the birthday reads). The read-only signal would skip the WRITE
            // request for a read-granted, write-denied login, leaving a dead toggle.
            if (contactSyncToggleRequiresPermissionRequest(enabled, viewModel.hasContactsSyncPermission.value)) {
                // Defer the enable until the permission returns granted.
                pendingContactSyncAccountId = accountId
                contactSyncPermissionLauncher.launch(
                    arrayOf(
                        android.Manifest.permission.READ_CONTACTS,
                        android.Manifest.permission.WRITE_CONTACTS,
                    )
                )
            } else {
                viewModel.onToggleContactSync(accountId, enabled)
            }
        }
        val onGrantContactsPermission = {
            contactSyncPermissionLauncher.launch(
                arrayOf(
                    android.Manifest.permission.READ_CONTACTS,
                    android.Manifest.permission.WRITE_CONTACTS,
                )
            )
        }

        // Local-network permission (Android 17+) for LAN CalDAV servers and subscription URLs.
        // The host owns the rationale and state reads (they need the activity); the resolved
        // state is pushed to the VM so the sign-in sheet can ask proactively.
        // Whether the user dismissed the banner in the current sheet session.
        var localNetworkBannerDismissed by remember { mutableStateOf(false) }
        // Rationale sampled just before launching, so the callback can detect the
        // rationale flip that signals "don't ask again".
        var localNetworkRationaleBefore by remember { mutableStateOf(false) }
        val localNetworkPermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { isGranted ->
            viewModel.updateLocalNetworkPermissionState(
                classifyLocalNetworkAfterRequest(
                    granted = isGranted,
                    rationaleBefore = localNetworkRationaleBefore,
                    rationaleAfter = shouldShowLanRationale(),
                )
            )
        }
        // Local-network wiring for the ICS add-subscription dialog (Settings root and the
        // Subscriptions screen). The CalDAV sign-in sheet below uses the same launcher but seeds
        // its state in its own LaunchedEffect.
        val localNetworkPermissionState by viewModel.localNetworkPermissionState
            .collectAsStateWithLifecycle()
        val onRequestLocalNetwork = {
            localNetworkRationaleBefore = shouldShowLanRationale()
            localNetworkPermissionLauncher.launch(android.Manifest.permission.ACCESS_LOCAL_NETWORK)
        }
        val onSubscriptionDialogOpened = {
            viewModel.updateLocalNetworkPermissionState(resolveLanPermissionState())
        }

        // Calendar permission launcher for the Device calendars switch and its access note's
        // Allow, both through `requestCalendarAccess` below. Requests READ and WRITE together so
        // users can also create and edit device events; with READ already held, Android grants
        // WRITE from the same group without a dialog.
        val calendarPermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestMultiplePermissions()
        ) { permissions ->
            viewModel.refreshCalendarPermission()
            val outcome = deviceCalendarsPermissionOutcome(
                readGranted = permissions[android.Manifest.permission.READ_CALENDAR] == true,
                rationaleAfter = shouldShowCalendarRationale(),
            )
            when (outcome) {
                DeviceCalendarsPermissionOutcome.ENABLE -> viewModel.onToggleDeviceCalendars(true)
                DeviceCalendarsPermissionOutcome.OPEN_SETTINGS ->
                    if (openAppDetailsSettings()) viewModel.markDeviceCalendarsPendingSettings()
                DeviceCalendarsPermissionOutcome.NONE -> Unit
            }
        }
        val requestCalendarAccess = {
            calendarPermissionLauncher.launch(arrayOf(
                android.Manifest.permission.READ_CALENDAR,
                android.Manifest.permission.WRITE_CALENDAR
            ))
        }

        val coroutineScope = rememberCoroutineScope()
        val snackbarHostState = remember { SnackbarHostState() }

        // Change notifications switch and Calendar notifications banner. The ViewModel picks the
        // step; the host asks for the permission or opens system settings (the app's page, or
        // the channel's: Calendar updates for the switch, event reminders for the banner), and
        // the next resume re-reads the state. Each has its own permission launcher, so a grant
        // from the banner never turns Change notifications on.
        val openSettingsFor: (ChangeNotificationsStep?, String) -> Unit = { step, channelId ->
            when (step) {
                ChangeNotificationsStep.OpenAppSettings -> openNotificationSettings(null)
                ChangeNotificationsStep.OpenChannelSettings -> openNotificationSettings(channelId)
                ChangeNotificationsStep.TurnOn, ChangeNotificationsStep.TurnOff,
                ChangeNotificationsStep.RequestPermission, null -> Unit
            }
        }
        val runNotificationStep: (ChangeNotificationsStep, () -> Unit, String) -> Unit =
            { step, launchPermission, channelId ->
                if (step == ChangeNotificationsStep.RequestPermission) {
                    coroutineScope.launch {
                        if (isNotificationPermissionPermanentlyDenied()) {
                            openNotificationSettings(null)
                        } else {
                            launchPermission()
                        }
                    }
                } else {
                    openSettingsFor(step, channelId)
                }
            }
        val changeNotificationsPermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { granted ->
            openSettingsFor(viewModel.onChangeNotificationsPermissionResult(granted), ChangeNotificationChannels.CHANNEL_ID)
        }
        val onChangeNotificationsChange: (Boolean) -> Unit = { enable ->
            runNotificationStep(
                viewModel.onChangeNotificationsToggle(enable),
                { changeNotificationsPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS) },
                ChangeNotificationChannels.CHANNEL_ID,
            )
        }
        val calendarNotificationsPermissionLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { granted ->
            openSettingsFor(
                viewModel.onCalendarNotificationsPermissionResult(granted),
                ReminderNotificationChannels.CHANNEL_REMINDERS,
            )
        }
        val onFixCalendarNotifications: () -> Unit = {
            runNotificationStep(
                viewModel.calendarNotificationsStep(),
                { calendarNotificationsPermissionLauncher.launch(android.Manifest.permission.POST_NOTIFICATIONS) },
                ReminderNotificationChannels.CHANNEL_REMINDERS,
            )
        }

        // Debug log sheet state
        var showDebugLogSheet by remember { mutableStateOf(false) }

        // Detail-screen navigation state; rememberSaveable keeps it across config changes
        var showAccountsScreen by rememberSaveable { mutableStateOf(false) }
        var showSubscriptionsScreen by rememberSaveable { mutableStateOf(false) }
        var showExportCalendarsSheet by rememberSaveable { mutableStateOf(false) }
        var showCalendarBackupSheet by rememberSaveable { mutableStateOf(false) }
        // The backup failure notification asks through the view model, at launch or while
        // Settings is open.
        val calendarBackupSheetRequested =
            calendarBackupViewModel?.sheetRequested?.collectAsStateWithLifecycle()?.value == true
        LaunchedEffect(calendarBackupSheetRequested) {
            if (calendarBackupSheetRequested) {
                showCalendarBackupSheet = true
                calendarBackupViewModel.consumeSheetRequest()
            }
        }
        // Search's Sync settings link; the Root screen opens the sheet and clears the request.
        val syncLookbackRequested = viewModel.syncLookbackSheetRequested.collectAsStateWithLifecycle().value
        val calendarBackupModel = calendarBackupViewModel?.model?.collectAsStateWithLifecycle()?.value
        val backupRow = calendarBackupRowSubtitle(calendarBackupModel)
        var showBirthdaysAnniversariesScreen by rememberSaveable { mutableStateOf(false) }
        // Seeded from the launch intent so a hub-initiated open lands on Tags at once;
        // rememberSaveable keeps the choice across rotation.
        var showTagsScreen by rememberSaveable { mutableStateOf(openTagsInitially) }
        var showDeviceCalendarsScreen by rememberSaveable { mutableStateOf(openDeviceCalendarsInitially) }
        var showOfflineCalendarsScreen by rememberSaveable { mutableStateOf(false) }

        // ICS import state
        var icsImportFile by remember { mutableStateOf<IcsImportFile?>(null) }

        // Subscription snackbar strings (issue #133), hoisted so the root and Subscriptions
        // screens pass the same strings and the ViewModel stays Context-free.
        val subscriptionRemovedMessage = stringResource(R.string.snackbar_subscription_removed)
        val subscriptionUndoLabel = stringResource(R.string.snackbar_action_undo)
        val subscriptionAlreadyExistsMessage = stringResource(R.string.snackbar_subscription_already_exists)
        val onDeleteSubscriptionWithUndo: (Long) -> Unit = { id ->
            viewModel.onDeleteSubscription(id, subscriptionRemovedMessage, subscriptionUndoLabel)
        }
        val onAddSubscriptionWithDuplicateGuard: (String, String, Int) -> Unit = { url, name, color ->
            viewModel.onAddSubscription(url, name, color, subscriptionAlreadyExistsMessage)
        }

        // Backup error strings, resolved at composable scope for the launcher/callback coroutines.
        val backupBuildFailedMessage = stringResource(R.string.backup_error_build_failed)
        val backupWriteFailedMessage = stringResource(R.string.backup_error_write_failed)
        val backupReadFailedMessage = stringResource(R.string.backup_error_read_failed)

        // Account connected sheet state. Skips the partial-expansion anchor: the content is
        // short and doesn't scroll, so a partial detent has no stable resting height and the
        // sheet jitters on drag.
        val accountConnectedSheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

        // The only pending snackbar with an action is the subscription delete undo: ActionPerformed
        // undoes, Dismissed commits. Settling is a no-op when no deletion is pending.
        LaunchedEffect(uiState.pendingSnackbarMessage, uiState.pendingSnackbarActionLabel) {
            uiState.pendingSnackbarMessage?.let { message ->
                val action = uiState.pendingSnackbarAction
                val result = snackbarHostState.showSnackbar(
                    message = message,
                    actionLabel = uiState.pendingSnackbarActionLabel,
                    duration = SnackbarDuration.Short
                )
                when (result) {
                    SnackbarResult.ActionPerformed -> action?.invoke()
                    SnackbarResult.Dismissed -> viewModel.onSubscriptionDeletionSettled()
                }
                viewModel.clearSnackbar()
            }
        }

        // Finish on request: closing a sign-in on an onboarding route, an iCloud sign-in there,
        // or Done in the connected sheet
        LaunchedEffect(uiState.pendingFinishActivity) {
            if (uiState.pendingFinishActivity) {
                Log.d(TAG, "Returning to HomeScreen")
                onFinish()
            }
        }

        // ICS import snackbar strings, resolved at composable scope for the launcher and
        // callback coroutines below.
        val icsImportNoEventsMessage = stringResource(R.string.error_import_no_events)
        val icsImportInvalidMessage = stringResource(R.string.error_import_invalid_format)
        val icsImportReadFailedMessage = stringResource(R.string.error_import_file_not_found)
        val icsImportFailedMessage = stringResource(R.string.error_import_failed)

        // File picker for ICS import
        val importFileLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri ->
            uri?.let { selectedUri ->
                coroutineScope.launch {
                    readIcsContent(selectedUri)
                        .onSuccess { content ->
                            val file = withContext(Dispatchers.Default) {
                                runCatching { IcsParserService.parseForImport(content) }.getOrNull()
                            }
                            when {
                                file == null -> viewModel.showSnackbar(icsImportInvalidMessage)
                                file.events.isEmpty() -> viewModel.showSnackbar(icsImportNoEventsMessage)
                                else -> icsImportFile = file
                            }
                        }
                        .onFailure { e ->
                            Log.e(TAG, "Failed to read ICS file", e)
                            viewModel.showSnackbar(icsImportReadFailedMessage)
                        }
                }
            }
        }

        val backupExportLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.CreateDocument(BACKUP_MIME_TYPE)
        ) { uri ->
            val json = viewModel.consumePendingExportJson()
            if (uri == null || json == null) return@rememberLauncherForActivityResult
            coroutineScope.launch {
                try {
                    writeBackup(uri, json)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to write backup file", e)
                    viewModel.showSnackbar(backupWriteFailedMessage)
                }
            }
        }

        val backupImportLauncher = rememberLauncherForActivityResult(
            contract = ActivityResultContracts.OpenDocument()
        ) { uri ->
            uri ?: return@rememberLauncherForActivityResult
            coroutineScope.launch {
                try {
                    val json = readBackup(uri)
                    viewModel.onBackupFileSelected(json)
                } catch (e: Exception) {
                    Log.e(TAG, "Failed to read backup file", e)
                    viewModel.showSnackbar(backupReadFailedMessage)
                }
            }
        }

        val backupRestoreState by viewModel.backupRestoreState.collectAsStateWithLifecycle()

        // Backing out of the screen Settings was launched on (Tags from the hub, Device calendars
        // from onboarding) finishes the activity, so the Settings root the user never opened
        // stays hidden. Otherwise it closes the detail screen.
        val launchedOn = when {
            openTagsInitially -> SettingsDestination.Tags
            openDeviceCalendarsInitially -> SettingsDestination.DeviceCalendars
            else -> null
        }
        val closeTags = {
            if (SettingsDestination.Tags.closesActivity(launchedOn)) {
                onFinish()
            } else {
                showTagsScreen = false
            }
        }
        val closeDeviceCalendars = {
            if (SettingsDestination.DeviceCalendars.closesActivity(launchedOn)) {
                onFinish()
            } else {
                showDeviceCalendarsScreen = false
            }
        }

        BackHandler(
            enabled = showAccountsScreen ||
                showBirthdaysAnniversariesScreen ||
                showSubscriptionsScreen ||
                showTagsScreen ||
                showDeviceCalendarsScreen ||
                showOfflineCalendarsScreen
        ) {
            if (showTagsScreen) {
                closeTags()
                return@BackHandler
            }
            if (showDeviceCalendarsScreen) {
                closeDeviceCalendars()
                return@BackHandler
            }
            showAccountsScreen = false
            showBirthdaysAnniversariesScreen = false
            showSubscriptionsScreen = false
            showOfflineCalendarsScreen = false
        }

        // State-based navigation between the root and detail screens, animated as a directional
        // slide: a detail slides in from the trailing edge, and backing out reverses it.
        val settingsDestination = SettingsDestination.from(
            accounts = showAccountsScreen,
            birthdaysAnniversaries = showBirthdaysAnniversariesScreen,
            subscriptions = showSubscriptionsScreen,
            tags = showTagsScreen,
            deviceCalendars = showDeviceCalendarsScreen,
            offlineCalendars = showOfflineCalendarsScreen,
        )

        Box(modifier = Modifier.fillMaxSize()) {
            AnimatedContent(
                targetState = settingsDestination,
                transitionSpec = {
                    // Start/End, not Left/Right, so the direction follows layout direction in
                    // RTL locales. All panes are fillMaxSize, so a null SizeTransform skips the
                    // default clip and size animation.
                    val towards = if (initialState.isForwardTo(targetState)) {
                        AnimatedContentTransitionScope.SlideDirection.Start
                    } else {
                        AnimatedContentTransitionScope.SlideDirection.End
                    }
                    (slideIntoContainer(towards) + fadeIn()) togetherWith
                        (slideOutOfContainer(towards) + fadeOut()) using null
                },
                label = "settingsDestination",
            ) { destination ->
                when (destination) {
                    SettingsDestination.Accounts -> {
                        AccountsScreen(
                            iCloudAccount = iCloudAccount,
                            showAddICloud = uiState.iCloudState is ICloudConnectionState.NotConnected,
                            calDavAccounts = uiState.calDavAccounts,
                            onNavigateBack = { showAccountsScreen = false },
                            onAddICloud = viewModel::showICloudSignInSheet,
                            onICloudSignOut = viewModel::onSignOut,
                            onAddCalDav = viewModel::showCalDavSignInSheet,
                            onCalDavSignOut = viewModel::onCalDavSignOut,
                            accountDetail = uiState.accountDetail,
                            accountDetailSyncStatus = uiState.accountDetailSyncStatus,
                            accountDetailDiscoverStatus = uiState.accountDetailDiscoverStatus,
                            onObserveAccountDetail = viewModel::observeAccountDetail,
                            onClearAccountDetail = viewModel::clearAccountDetail,
                            onSyncAccountNow = viewModel::syncAccountNow,
                            onToggleAccountEnabled = viewModel::toggleAccountEnabled,
                            onToggleContactSync = onToggleContactSync,
                            contactSyncPermissionNeeded = contactSyncPermissionNeeded,
                            contactSyncConfirmation = uiState.contactSyncConfirmation,
                            onDismissContactSyncConfirmation = viewModel::clearContactSyncConfirmation,
                            onGrantContactsPermission = onGrantContactsPermission,
                            onRenameAccount = viewModel::renameAccount,
                            onChangeAccountPassword = viewModel::changeAccountPassword,
                            onDiscoverCalendars = viewModel::discoverNewCalendars,
                            onSignInAgain = viewModel::startCalDavSignInAgain
                        )
                    }
                    SettingsDestination.BirthdaysAnniversaries -> {
                        BirthdaysAndAnniversariesScreen(
                            birthdaysEnabled = contactBirthdaysEnabled,
                            birthdaysColor = contactBirthdaysColor,
                            birthdaysReminder = contactBirthdaysReminder,
                            birthdayCount = birthdayCount,
                            anniversariesEnabled = contactAnniversariesEnabled,
                            anniversariesColor = contactAnniversariesColor,
                            anniversariesReminder = contactAnniversariesReminder,
                            anniversaryCount = anniversaryCount,
                            hasPermission = hasContactsPermission,
                            timeFormat = timeFormat,
                            onToggleBirthdays = { enabled ->
                                if (enabled && !hasContactsPermission) {
                                    pendingContactPermissionAction = "birthdays"
                                    contactsPermissionLauncher.launch(android.Manifest.permission.READ_CONTACTS)
                                } else {
                                    viewModel.onToggleContactBirthdays(enabled)
                                }
                            },
                            onBirthdaysColorChange = viewModel::onContactBirthdaysColorChange,
                            onBirthdaysReminderChange = viewModel::onContactBirthdaysReminderChange,
                            onToggleAnniversaries = { enabled ->
                                if (enabled && !hasContactsPermission) {
                                    pendingContactPermissionAction = "anniversaries"
                                    contactsPermissionLauncher.launch(android.Manifest.permission.READ_CONTACTS)
                                } else {
                                    viewModel.onToggleContactAnniversaries(enabled)
                                }
                            },
                            onAnniversariesColorChange = viewModel::onContactAnniversariesColorChange,
                            onAnniversariesReminderChange = viewModel::onContactAnniversariesReminderChange,
                            onNavigateBack = { showBirthdaysAnniversariesScreen = false }
                        )
                    }
                    SettingsDestination.Subscriptions -> {
                        SubscriptionsScreen(
                            subscriptions = subscriptions,
                            onNavigateBack = { showSubscriptionsScreen = false },
                            onAddSubscription = onAddSubscriptionWithDuplicateGuard,
                            onToggleSubscription = viewModel::onToggleSubscription,
                            onDeleteSubscription = onDeleteSubscriptionWithUndo,
                            onRefreshSubscription = viewModel::onRefreshSubscription,
                            onUpdateSubscription = viewModel::onUpdateSubscription,
                            localNetworkPermissionState = localNetworkPermissionState,
                            onRequestLocalNetwork = onRequestLocalNetwork,
                            onSubscriptionDialogOpened = onSubscriptionDialogOpened,
                            showAddFromAccount = hasFeedAccounts,
                            onOpenAccountFeeds = viewModel::onOpenAccountFeeds,
                            accountFeedsSheet = accountFeedsSheet,
                            onAccountFeedSwitch = viewModel::onAccountFeedSwitch,
                            onRetryAccountFeeds = viewModel::onRetryAccountFeeds,
                            onCloseAccountFeeds = viewModel::onCloseAccountFeeds,
                        )
                    }
                    SettingsDestination.Tags -> {
                        val tagsViewModel: TagsViewModel = hiltViewModel()
                        val tags by tagsViewModel.tags.collectAsStateWithLifecycle()
                        val tagDeleteUndoLabel = stringResource(R.string.tags_delete_undo)
                        // Resources, not LocalContext, so the deleted-message format follows a
                        // locale change; the tag name is only known at tap.
                        val resources = LocalResources.current
                        TagsScreen(
                            tags = tags,
                            onNavigateBack = closeTags,
                            onSetColor = { name, color -> tagsViewModel.onSetColor(name, color) },
                            onRename = tagsViewModel::onRename,
                            onShowEvents = onShowTagEvents,
                            onDelete = { name ->
                                // Deletes at once with an undo window: the row disappears through
                                // the live Room flow, and Undo on the snackbar restores it.
                                tagsViewModel.onDelete(name)
                                val deletedMessage =
                                    resources.getString(R.string.tags_deleted, name)
                                coroutineScope.launch {
                                    val result = snackbarHostState.showSnackbar(
                                        message = deletedMessage,
                                        actionLabel = tagDeleteUndoLabel,
                                        duration = SnackbarDuration.Short,
                                    )
                                    if (result == SnackbarResult.ActionPerformed) {
                                        tagsViewModel.onUndoDelete()
                                    }
                                }
                            },
                        )
                    }
                    SettingsDestination.DeviceCalendars -> {
                        DeviceCalendarsScreen(
                            isEnabled = deviceCalendarsEnabled,
                            hasReadPermission = hasReadCalendarPermission,
                            deviceCalendars = deviceCalendars,
                            enabledCalendarIds = enabledDeviceCalendarIds,
                            onNavigateBack = closeDeviceCalendars,
                            onToggle = { enabled ->
                                if (enabled && !(hasReadCalendarPermission && hasWriteCalendarPermission)) {
                                    requestCalendarAccess()
                                } else {
                                    viewModel.onToggleDeviceCalendars(enabled)
                                }
                            },
                            onToggleCalendar = viewModel::onToggleDeviceCalendar,
                            onAllowCalendarAccess = requestCalendarAccess,
                            onRefresh = viewModel::refreshDeviceCalendars
                        )
                    }
                    SettingsDestination.OfflineCalendars -> {
                        val offlineDefaultCalendarId by viewModel.offlineDefaultCalendarId.collectAsStateWithLifecycle()
                        OfflineCalendarsScreen(
                            calendars = offlineCalendars,
                            defaultCalendarId = offlineDefaultCalendarId,
                            onNavigateBack = { showOfflineCalendarsScreen = false },
                            onCreateCalendar = viewModel::createOfflineCalendar,
                            onRenameCalendar = viewModel::renameOfflineCalendar,
                            onRecolorCalendar = viewModel::recolorOfflineCalendar,
                            onExportCalendar = { id ->
                                calendarExportViewModel?.export(id, CalendarExportOrigin.CALENDAR_SHEET)
                            },
                            onDeleteCalendar = viewModel::deleteOfflineCalendar,
                        )
                    }
                    SettingsDestination.Root -> {
                        AccountSettingsScreen(
                            uiState = uiState,
                            openSyncLookback = syncLookbackRequested,
                            onSyncLookbackOpened = viewModel::consumeSyncLookbackSheetRequest,
                            onShowICloudSignIn = viewModel::showICloudSignInSheet,
                            onHideICloudSignIn = viewModel::hideICloudSignInSheet,
                            onAppleIdChange = viewModel::onAppleIdChange,
                            onPasswordChange = viewModel::onPasswordChange,
                            onToggleHelp = viewModel::onToggleHelp,
                            onSignIn = viewModel::onSignIn,
                            onSignOut = viewModel::onSignOut,
                            // CalDAV callbacks
                            onShowCalDavSignIn = viewModel::showCalDavSignInSheet,
                            onHideCalDavSignIn = viewModel::hideCalDavSignInSheet,
                            onCalDavServerUrlChange = viewModel::onCalDavServerUrlChange,
                            onCalDavDisplayNameChange = viewModel::onCalDavDisplayNameChange,
                            onCalDavUsernameChange = viewModel::onCalDavUsernameChange,
                            onCalDavPasswordChange = viewModel::onCalDavPasswordChange,
                            onCalDavTrustInsecureChange = viewModel::onCalDavTrustInsecureChange,
                            onCalDavDiscover = viewModel::onCalDavDiscover,
                            onCalDavSignOut = viewModel::onCalDavSignOut,
                            onNavigateBack = onFinish,
                            // Calendars
                            calendars = calendars,
                            calendarGroups = calendarGroups,
                            // Sync settings
                            syncIntervalMs = syncIntervalMs,
                            onSyncIntervalChange = viewModel::onSyncIntervalChange,
                            onForceFullSync = viewModel::forceFullSync,
                            syncLookbackDays = syncLookbackDays,
                            onSyncLookbackChange = viewModel::onSyncLookbackChange,
                            // Default calendar
                            defaultCalendar = defaultCalendar,
                            writableDeviceCalendarGroups = writableDeviceCalendarGroups,
                            onDefaultCalendarSelect = viewModel::onDefaultCalendarSelect,
                            // ICS Subscriptions
                            subscriptions = subscriptions,
                            subscriptionSyncing = subscriptionSyncing,
                            onAddSubscription = onAddSubscriptionWithDuplicateGuard,
                            onHideAddSubscriptionDialog = viewModel::hideAddSubscriptionDialog,
                            onDeleteSubscription = onDeleteSubscriptionWithUndo,
                            onToggleSubscription = viewModel::onToggleSubscription,
                            onRefreshSubscription = viewModel::onRefreshSubscription,
                            onUpdateSubscription = viewModel::onUpdateSubscription,
                            onSyncAllSubscriptions = viewModel::onSyncAllSubscriptions,
                            // Android 17+ local-network permission for LAN subscription URLs
                            localNetworkPermissionState = localNetworkPermissionState,
                            onRequestLocalNetwork = onRequestLocalNetwork,
                            onSubscriptionDialogOpened = onSubscriptionDialogOpened,
                            // Troubleshooting
                            onShowSyncLogs = { showDebugLogSheet = true },
                            onExportDebugReport = onExportDebugReport,
                            // Default reminders and event duration
                            defaultReminderTimed = defaultReminderTimed,
                            defaultReminderAllDay = defaultReminderAllDay,
                            defaultEventDuration = defaultEventDuration,
                            onDefaultReminderTimedChange = viewModel::onDefaultReminderTimedChange,
                            onDefaultReminderAllDayChange = viewModel::onDefaultReminderAllDayChange,
                            onDefaultEventDurationChange = viewModel::onDefaultEventDurationChange,
                            // ICS Import
                            onImportCalendarFile = {
                                importFileLauncher.launch(arrayOf(
                                    "text/calendar",
                                    "application/ics",
                                    "text/x-vcalendar"
                                ))
                            },
                            onBackupSettings = {
                                coroutineScope.launch {
                                    try {
                                        viewModel.prepareExport()
                                        backupExportLauncher.launch(
                                            BackupFilename.generate(
                                                Instant.now(),
                                                ZoneId.systemDefault(),
                                            )
                                        )
                                    } catch (e: Exception) {
                                        Log.e(TAG, "Failed to build backup JSON", e)
                                        viewModel.showSnackbar(backupBuildFailedMessage)
                                    }
                                }
                            },
                            onRestoreSettings = {
                                backupImportLauncher.launch(arrayOf(BACKUP_MIME_TYPE))
                            },
                            // ICS Export
                            onOpenExportCalendars = { showExportCalendarsSheet = true },
                            onOpenCalendarBackup = { showCalendarBackupSheet = true },
                            calendarBackupSubtitle = backupRow.first,
                            calendarBackupProblem = backupRow.second,
                            // Navigate to Subscriptions detail screen
                            onNavigateToSubscriptions = { viewModel.onSearchClose(); showSubscriptionsScreen = true },
                            // Navigate to Birthdays & Anniversaries detail screen
                            onNavigateToBirthdaysAnniversaries = { viewModel.onSearchClose(); showBirthdaysAnniversariesScreen = true },
                            // Contact event counts (for B&A row subtitle)
                            birthdayCount = birthdayCount,
                            anniversaryCount = anniversaryCount,
                            // Device calendars
                            deviceCalendarsEnabled = deviceCalendarsEnabled,
                            deviceCalendars = deviceCalendars,
                            enabledDeviceCalendarIds = enabledDeviceCalendarIds,
                            showDeclinedEvents = showDeclinedEvents,
                            onToggleShowDeclinedEvents = viewModel::onToggleShowDeclinedEvents,
                            deviceCalendarRemindersEnabled = deviceCalendarRemindersEnabled,
                            onToggleDeviceCalendarReminders = viewModel::onToggleDeviceCalendarReminders,
                            onRefreshDeviceCalendars = viewModel::refreshDeviceCalendars,
                            // Calendar notifications
                            hiddenDeviceCalendarIds = hiddenDeviceCalendarIds,
                            mutedDeviceCalendarIds = mutedDeviceCalendarIds,
                            calendarNotificationsBlockedBy = calendarNotificationsBlockedBy,
                            onToggleCalendarMuted = viewModel::onToggleCalendarMuted,
                            onToggleDeviceCalendarMuted = viewModel::onToggleDeviceCalendarMuted,
                            onFixCalendarNotifications = onFixCalendarNotifications,
                            // Display settings
                            showEventEmojis = showEventEmojis,
                            onShowEventEmojisChange = viewModel::setShowEventEmojis,
                            quickAddEnabled = quickAddEnabled,
                            onQuickAddEnabledChange = viewModel::setQuickAddEnabled,
                            changeNotificationsOn = changeNotificationsOn,
                            onChangeNotificationsChange = onChangeNotificationsChange,
                            titleSuggestionsEnabled = titleSuggestionsEnabled,
                            onTitleSuggestionsEnabledChange = viewModel::setTitleSuggestionsEnabled,
                            timeFormat = timeFormat,
                            onTimeFormatChange = viewModel::setTimeFormat,
                            firstDayOfWeek = firstDayOfWeek,
                            onFirstDayOfWeekChange = viewModel::setFirstDayOfWeek,
                            showWeekNumbers = showWeekNumbers,
                            onShowWeekNumbersChange = viewModel::setShowWeekNumbers,
                            showMonthFullGridLines = showMonthFullGridLines,
                            onShowMonthFullGridLinesChange = viewModel::setShowMonthFullGridLines,
                            showMultiDayTimedInAllDayStrip = showMultiDayTimedInAllDayStrip,
                            onShowMultiDayTimedInAllDayStripChange = viewModel::setShowMultiDayTimedInAllDayStrip,
                            widgetMaxEventsPerDay = widgetMaxEventsPerDay,
                            onWidgetMaxEventsPerDayChange = viewModel::setWidgetMaxEventsPerDay,
                            widgetDetailedRows = widgetDetailedRows,
                            onWidgetDetailedRowsChange = viewModel::setWidgetDetailedRows,
                            hiddenEventsCount = hiddenEventsCount,
                            hiddenEvents = hiddenEvents,
                            onRestoreHiddenEvent = viewModel::restoreHiddenEvent,
                            onRestoreHiddenEvents = viewModel::restoreHiddenEvents,
                            // Version footer
                            versionName = BuildConfig.VERSION_NAME,
                            // Navigate to Accounts detail screen
                            onNavigateToAccounts = { viewModel.onSearchClose(); showAccountsScreen = true },
                            // Navigate to Device Calendars detail screen
                            onNavigateToDeviceCalendars = { viewModel.onSearchClose(); showDeviceCalendarsScreen = true },
                            onNavigateToOfflineCalendars = { viewModel.onSearchClose(); showOfflineCalendarsScreen = true },
                            offlineCalendarCount = offlineCalendars.size,
                            // Inline search
                            isSearchActive = isSearchActive,
                            searchQuery = searchQuery,
                            onSearchOpen = viewModel::onSearchOpen,
                            onSearchClose = viewModel::onSearchClose,
                            onSearchQueryChange = viewModel::onSearchQueryChange,
                        )
                    }
                }
            }

            SnackbarHost(
                hostState = snackbarHostState,
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .padding(16.dp)
            )

            if (showCalendarBackupSheet && calendarBackupViewModel != null) {
                CalendarBackupRoute(
                    viewModel = calendarBackupViewModel,
                    onOpenNotificationSettings = openNotificationSettings,
                    onDismiss = { showCalendarBackupSheet = false },
                )
            }

            if (showExportCalendarsSheet && calendarExportViewModel != null) {
                ExportCalendarsRoute(
                    viewModel = calendarExportViewModel,
                    calendarGroups = calendarGroups,
                    onDismiss = { showExportCalendarsSheet = false },
                )
            }

            // ICS Import Sheet
            icsImportFile?.let { file ->
                val defaultRoomCalendarId = (defaultCalendar as? DefaultCalendar.Room)?.calendarId
                val defaultDeviceCalendarId = (defaultCalendar as? DefaultCalendar.Device)?.calendarId
                IcsImportSheet(
                    file = file,
                    calendars = calendars,
                    defaultCalendarId = defaultRoomCalendarId,
                    deviceCalendarGroups = writableDeviceCalendarGroups,
                    defaultDeviceCalendarId = defaultDeviceCalendarId,
                    offlineCalendarIds = remember(calendarGroups) { calendarGroups.offlineCalendarIds() },
                    loadPreview = { calendarId, isDeviceCalendar ->
                        if (isDeviceCalendar) {
                            viewModel.previewIcsImportOnDevice(file, calendarId)
                        } else {
                            previewIcsInRoom(file, calendarId)
                        }
                    },
                    onDismiss = { icsImportFile = null },
                    onImport = { calendarId, isDeviceCalendar ->
                        coroutineScope.launch {
                            try {
                                val result = if (isDeviceCalendar) {
                                    viewModel.importIcsToDeviceCalendar(file, calendarId)
                                } else {
                                    importIcsToRoom(file, calendarId)
                                }
                                viewModel.showSnackbar(importSummary(result, context.resources))
                            } catch (e: Exception) {
                                Log.e(TAG, "Failed to import events", e)
                                viewModel.showSnackbar(icsImportFailedMessage)
                            }
                            icsImportFile = null
                        }
                    }
                )
            }

            // Sync history bottom sheet
            if (showDebugLogSheet) {
                SyncHistorySheet(
                    syncSessionStore = syncSessionStore,
                    hasSyncAccount = syncScopeOf(uiState.iCloudState, uiState.calDavAccounts).hasSyncAccount,
                    onDismiss = { showDebugLogSheet = false }
                )
            }

            // iCloud Sign-In Sheet (at top level so it shows from any screen)
            if (uiState.showICloudSignInSheet) {
                val iCloudState = uiState.iCloudState
                val notConnectedState = iCloudState as? ICloudConnectionState.NotConnected
                ICloudSignInSheet(
                    appleId = notConnectedState?.appleId.orEmpty(),
                    password = notConnectedState?.password.orEmpty(),
                    showHelp = notConnectedState?.showHelp ?: false,
                    error = notConnectedState?.error,
                    isConnecting = iCloudState is ICloudConnectionState.Connecting,
                    onAppleIdChange = viewModel::onAppleIdChange,
                    onPasswordChange = viewModel::onPasswordChange,
                    onToggleHelp = viewModel::onToggleHelp,
                    onSignIn = viewModel::onSignIn,
                    onDismiss = viewModel::hideICloudSignInSheet
                )
            }

            // CalDAV Sign-In Sheet (at top level so it shows from any screen)
            if (uiState.showCalDavSignInSheet) {
                // Resolve the live permission state when the sheet opens and reset the
                // per-session dismissal.
                LaunchedEffect(Unit) {
                    localNetworkBannerDismissed = false
                    viewModel.updateLocalNetworkPermissionState(resolveLanPermissionState())
                }
                val lanPermissionState by viewModel.localNetworkPermissionState.collectAsStateWithLifecycle()
                val lanHintActive by viewModel.localNetworkHintActive.collectAsStateWithLifecycle()
                val serverUrl = (uiState.calDavState as? CalDavConnectionState.NotConnected)?.serverUrl.orEmpty()
                // Show the banner for a recognizably local URL, or after a discovery failure
                // that looks like a blocked LAN socket (bare hostnames isLanHost can't classify).
                val showLanBanner = !localNetworkBannerDismissed &&
                    shouldShowLanBanner(isLanHost(serverUrl) || lanHintActive, lanPermissionState)

                CalDavSignInSheet(
                    state = uiState.calDavState,
                    onServerUrlChange = viewModel::onCalDavServerUrlChange,
                    onDisplayNameChange = viewModel::onCalDavDisplayNameChange,
                    onUsernameChange = viewModel::onCalDavUsernameChange,
                    onPasswordChange = viewModel::onCalDavPasswordChange,
                    onTrustInsecureChange = viewModel::onCalDavTrustInsecureChange,
                    onDiscover = viewModel::onCalDavDiscover,
                    onDismiss = viewModel::hideCalDavSignInSheet,
                    showLocalNetworkBanner = showLanBanner,
                    onRequestLocalNetwork = {
                        localNetworkRationaleBefore = shouldShowLanRationale()
                        localNetworkPermissionLauncher.launch(android.Manifest.permission.ACCESS_LOCAL_NETWORK)
                    },
                    onDismissLocalNetworkBanner = { localNetworkBannerDismissed = true },
                    title = stringResource(
                        if (uiState.calDavSignInAgainAccountId != null) R.string.signin_caldav_sign_in_again_title
                        else R.string.signin_caldav_title
                    ),
                )
            }

            when (val state = backupRestoreState) {
                is BackupRestoreUiState.PendingConfirmation -> RestoreConfirmationDialog(
                    summary = state.summary,
                    onConfirm = viewModel::confirmRestore,
                    onDismiss = viewModel::dismissDialog,
                )
                is BackupRestoreUiState.Error -> RestoreErrorDialog(
                    error = state.error,
                    onDismiss = viewModel::dismissDialog,
                )
                is BackupRestoreUiState.Success -> RestoreSuccessDialog(
                    result = state.result,
                    onDismiss = viewModel::dismissDialog,
                )
                BackupRestoreUiState.Idle -> Unit
            }

            // Account connected sheet, shown after an iCloud or CalDAV connection
            if (uiState.showAccountConnectedSheet) {
                AccountConnectedSheet(
                    sheetState = accountConnectedSheetState,
                    providerName = uiState.connectedProviderName,
                    email = uiState.connectedEmail,
                    calendarCount = uiState.connectedCalendarCount,
                    onAddAnother = viewModel::hideAccountConnectedSheet,
                    onDone = viewModel::onAccountConnectedDone,
                    onDismiss = viewModel::hideAccountConnectedSheet
                )
            }
        }
    }
}

private const val BACKUP_MIME_TYPE = "application/json"
