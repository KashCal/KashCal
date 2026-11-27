package org.onekash.kashcal.ui.viewmodels

import androidx.lifecycle.viewModelScope
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.yield
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.onekash.kashcal.data.calendar_provider.CalendarProviderManager
import org.onekash.kashcal.data.calendar_provider.FakeCalendarProviderRepository
import org.onekash.kashcal.data.calendar_provider.deviceEventReader
import org.onekash.kashcal.data.calendar_provider.settingsManagerMock
import org.onekash.kashcal.data.calendar_provider.deviceEventWriter
import org.onekash.kashcal.data.contacts.ContactEventManager
import org.onekash.kashcal.data.db.entity.Calendar
import org.onekash.kashcal.data.db.entity.SyncLog
import org.onekash.kashcal.data.preferences.DefaultCalendar
import org.onekash.kashcal.data.preferences.KashCalDataStore
import org.onekash.kashcal.data.preferences.UserPreferencesRepository
import org.onekash.kashcal.data.repository.AccountRepository
import org.onekash.kashcal.domain.backup.BackupEnvelope
import org.onekash.kashcal.domain.backup.BackupImportError
import org.onekash.kashcal.domain.backup.BackupParseResult
import org.onekash.kashcal.domain.backup.ImportResult
import org.onekash.kashcal.domain.backup.SettingsBackupExporter
import org.onekash.kashcal.domain.backup.SettingsBackupImporter
import org.onekash.kashcal.domain.coordinator.EventCoordinator
import org.onekash.kashcal.domain.feeds.noFeedAccountsServerCalendarFeeds
import org.onekash.kashcal.domain.model.AccountProvider
import org.onekash.kashcal.domain.reader.SyncLogReader
import org.onekash.kashcal.reminder.device.DeviceCalendarReminderScheduler
import org.onekash.kashcal.sync.discovery.AccountDiscoveryService
import org.onekash.kashcal.sync.provider.caldav.CalDavAccountDiscoveryService
import org.onekash.kashcal.sync.scheduler.SyncScheduler
import org.onekash.kashcal.ui.screens.BackupRestoreUiState
import org.onekash.kashcal.widget.WidgetUpdateManager

/**
 * Tests AccountSettingsViewModel's backup restore state machine: the transitions driven by
 * onBackupFileSelected, confirmRestore and dismissDialog, and the device calendar observer
 * re-sync after a restore succeeds, fails or is cancelled mid-apply.
 */
@OptIn(ExperimentalCoroutinesApi::class)
class BackupRestoreViewModelStateTest {

    private val testDispatcher = StandardTestDispatcher()

    private lateinit var accountRepository: AccountRepository
    private lateinit var userPreferences: UserPreferencesRepository
    private lateinit var syncScheduler: SyncScheduler
    private lateinit var discoveryService: AccountDiscoveryService
    private lateinit var calDavDiscoveryService: CalDavAccountDiscoveryService
    private lateinit var eventCoordinator: EventCoordinator
    private lateinit var syncLogReader: SyncLogReader
    private lateinit var contactEventManager: ContactEventManager
    private lateinit var calendarProviderManager: CalendarProviderManager
    private lateinit var calendarProviderRepository: FakeCalendarProviderRepository
    private lateinit var dataStore: KashCalDataStore
    private lateinit var widgetUpdateManager: WidgetUpdateManager
    private lateinit var deviceCalendarReminderScheduler: DeviceCalendarReminderScheduler
    private lateinit var backupExporter: SettingsBackupExporter
    private lateinit var backupImporter: SettingsBackupImporter

    @Before
    fun setup() {
        Dispatchers.setMain(testDispatcher)

        accountRepository = mockk(relaxed = true)
        userPreferences = mockk(relaxed = true)
        syncScheduler = mockk(relaxed = true)
        discoveryService = mockk(relaxed = true)
        calDavDiscoveryService = mockk(relaxed = true)
        eventCoordinator = mockk(relaxed = true)
        syncLogReader = mockk(relaxed = true)
        contactEventManager = mockk(relaxed = true)
        calendarProviderManager = settingsManagerMock()
        calendarProviderRepository = FakeCalendarProviderRepository()
        dataStore = mockk(relaxed = true)
        every { dataStore.changeNotificationsEnabled } returns kotlinx.coroutines.flow.MutableStateFlow(false)
        widgetUpdateManager = mockk(relaxed = true)
        deviceCalendarReminderScheduler = mockk(relaxed = true)
        backupExporter = mockk(relaxed = true)
        backupImporter = mockk(relaxed = true)

        // Flows the VM's init block observes.
        every { eventCoordinator.getAllCalendars() } returns MutableStateFlow(emptyList<Calendar>())
        every { eventCoordinator.getAllAccounts() } returns flowOf(emptyList())
        every { eventCoordinator.getICloudCalendarCount() } returns MutableStateFlow(0)
        every { eventCoordinator.getCalDavAccountCount() } returns MutableStateFlow(0)
        every { eventCoordinator.getCalDavAccounts() } returns flowOf(emptyList())
        every { accountRepository.getAccountsByProviderFlow(AccountProvider.ICLOUD) } returns flowOf(emptyList())
        every { eventCoordinator.getAllIcsSubscriptions() } returns flowOf(emptyList())
        every { userPreferences.defaultCalendarId } returns MutableStateFlow<Long?>(null)
        every { userPreferences.defaultCalendar } returns MutableStateFlow<DefaultCalendar?>(null)
        every { userPreferences.syncIntervalMs } returns MutableStateFlow(24 * 60 * 60 * 1000L)
        every { userPreferences.defaultReminderTimed } returns MutableStateFlow(15)
        every { userPreferences.defaultReminderAllDay } returns MutableStateFlow(1440)
        every { userPreferences.defaultEventDuration } returns MutableStateFlow(60)
        every { syncLogReader.getRecentLogs(any()) } returns MutableStateFlow(emptyList<SyncLog>())
        every { dataStore.contactBirthdaysEnabled } returns MutableStateFlow(false)
        every { dataStore.contactBirthdaysLastSync } returns MutableStateFlow(0L)
        every { dataStore.birthdayReminder } returns MutableStateFlow(540)
        every { dataStore.contactAnniversariesEnabled } returns MutableStateFlow(false)
        every { dataStore.contactAnniversariesLastSync } returns MutableStateFlow(0L)
        every { dataStore.anniversaryReminder } returns MutableStateFlow(540)
        every { dataStore.deviceCalendarsEnabled } returns MutableStateFlow(false)
        every { dataStore.enabledDeviceCalendarIds } returns MutableStateFlow(emptySet<Long>())
        every { dataStore.showDeclinedEvents } returns MutableStateFlow(false)
        every { dataStore.deviceCalendarRemindersEnabled } returns MutableStateFlow(false)
        every { dataStore.showEventEmojis } returns MutableStateFlow(true)
        every { dataStore.timeFormat } returns MutableStateFlow(KashCalDataStore.TIME_FORMAT_SYSTEM)
        every { dataStore.firstDayOfWeek } returns MutableStateFlow(java.util.Calendar.SUNDAY)
        every { dataStore.showWeekNumbers } returns MutableStateFlow(false)
        every { dataStore.showMonthFullGridLines } returns MutableStateFlow(false)
        every { dataStore.widgetMaxEventsPerDay } returns MutableStateFlow(5)
        every { dataStore.syncPastDays } returns MutableStateFlow(KashCalDataStore.DEFAULT_SYNC_PAST_DAYS)
        every { dataStore.quickAddEnabled } returns MutableStateFlow(false)
        every { dataStore.titleSuggestionsEnabled } returns MutableStateFlow(true)
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns emptyList()
        coEvery { accountRepository.hasCredentials(any()) } returns false
        coEvery { eventCoordinator.getContactBirthdayEventCount() } returns 0
        coEvery { eventCoordinator.getContactAnniversaryEventCount() } returns 0
        coEvery { eventCoordinator.getContactBirthdaysColor() } returns null
        coEvery { eventCoordinator.getContactAnniversariesColor() } returns null
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(): AccountSettingsViewModel = AccountSettingsViewModel(
        accountRepository = accountRepository,
        userPreferences = userPreferences,
        syncScheduler = syncScheduler,
        discoveryService = discoveryService,
        calDavDiscoveryService = calDavDiscoveryService,
        eventCoordinator = eventCoordinator,
        serverCalendarFeeds = noFeedAccountsServerCalendarFeeds(),
        syncLogReader = syncLogReader,
        contactEventManager = contactEventManager,
        calendarProviderManager = calendarProviderManager,
        deviceEventReader = calendarProviderRepository.deviceEventReader(),
        deviceEventWriter = calendarProviderRepository.deviceEventWriter(dataStore, calendarProviderManager),
        dataStore = dataStore,
        widgetUpdateManager = widgetUpdateManager,
        deviceCalendarReminderScheduler = deviceCalendarReminderScheduler,
        backupExporter = backupExporter,
        backupImporter = backupImporter,
        permissionChecker = org.onekash.kashcal.ui.permission.FakePermissionChecker(),
        changeNotificationChannels = org.onekash.kashcal.sync.notification.blockedChangeNotificationChannels(),
        reminderNotificationChannels = org.onekash.kashcal.reminder.notification.allowedReminderNotificationChannels(),
        context = io.mockk.mockk(relaxed = true),
        applicationScope = CoroutineScope(SupervisorJob() + testDispatcher),
    )

    private fun envelope(
        subscriptions: Int = 0,
        preferences: Int = 3,
    ): BackupEnvelope = BackupEnvelope(
        fileFormatVersion = 1,
        appVersion = "23.6.4",
        exportedAt = "2026-04-23T14-30-00Z",
        preferences = (0 until preferences).associate {
            "KEY_$it" to org.onekash.kashcal.domain.backup.BackupPreferenceValue.BoolPref(true)
        },
        subscriptions = (0 until subscriptions).map {
            org.onekash.kashcal.domain.backup.BackupSubscription(
                url = "https://feed.example/$it.ics",
                name = "Feed $it",
                color = 0xFFFFFFFF.toInt(),
                syncIntervalHours = 24,
                enabled = true,
            )
        },
    )

    @Test
    fun `onBackupFileSelected with valid JSON sets PendingConfirmation with summary`() = runTest {
        val env = envelope(subscriptions = 1, preferences = 7)
        every { backupImporter.parseAndValidate(any()) } returns BackupParseResult.Ok(env)

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onBackupFileSelected("{\"ignored\":\"parse is mocked\"}")
        advanceUntilIdle()

        val state = viewModel.backupRestoreState.value
        assertTrue("expected PendingConfirmation, was $state", state is BackupRestoreUiState.PendingConfirmation)
        val pending = state as BackupRestoreUiState.PendingConfirmation
        assertEquals(env, pending.envelope)
        assertEquals(1, pending.summary.subscriptions)
        assertEquals("23.6.4", pending.summary.appVersion)
    }

    @Test
    fun `onBackupFileSelected with malformed JSON sets Error`() = runTest {
        val err = BackupImportError.MalformedJson("not json")
        every { backupImporter.parseAndValidate(any()) } returns BackupParseResult.Error(err)

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onBackupFileSelected("nope")
        advanceUntilIdle()

        val state = viewModel.backupRestoreState.value
        assertTrue("expected Error, was $state", state is BackupRestoreUiState.Error)
        assertEquals(err, (state as BackupRestoreUiState.Error).error)
    }

    @Test
    fun `confirmRestore on Idle is a no-op`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.confirmRestore()
        advanceUntilIdle()

        assertEquals(BackupRestoreUiState.Idle, viewModel.backupRestoreState.value)
        coVerify(exactly = 0) { backupImporter.applyBackup(any()) }
        coVerify(exactly = 0) { calendarProviderManager.applyDeviceCalendarsSetting() }
    }

    @Test
    fun `dismissDialog from PendingConfirmation returns to Idle`() = runTest {
        val env = envelope()
        every { backupImporter.parseAndValidate(any()) } returns BackupParseResult.Ok(env)

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onBackupFileSelected("{}")
        advanceUntilIdle()
        assertTrue(viewModel.backupRestoreState.value is BackupRestoreUiState.PendingConfirmation)

        viewModel.dismissDialog()
        advanceUntilIdle()

        assertEquals(BackupRestoreUiState.Idle, viewModel.backupRestoreState.value)
    }

    @Test
    fun `dismissDialog from Error returns to Idle`() = runTest {
        every { backupImporter.parseAndValidate(any()) } returns
            BackupParseResult.Error(BackupImportError.MalformedJson("bad"))

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onBackupFileSelected("nope")
        advanceUntilIdle()

        viewModel.dismissDialog()
        advanceUntilIdle()

        assertEquals(BackupRestoreUiState.Idle, viewModel.backupRestoreState.value)
    }

    @Test
    fun `dismissDialog from Success returns to Idle`() = runTest {
        val env = envelope()
        every { backupImporter.parseAndValidate(any()) } returns BackupParseResult.Ok(env)
        val result = ImportResult(
            subscriptionsCreated = 0,
            subscriptionsUpdated = 0,
            categoriesRestored = 0,
            preferencesApplied = 3,
            deviceCalendarsNoteNeeded = false,
        )
        coEvery { backupImporter.applyBackup(env) } returns result

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onBackupFileSelected("{}")
        advanceUntilIdle()
        viewModel.confirmRestore()
        advanceUntilIdle()
        assertTrue(viewModel.backupRestoreState.value is BackupRestoreUiState.Success)

        viewModel.dismissDialog()
        advanceUntilIdle()
        assertEquals(BackupRestoreUiState.Idle, viewModel.backupRestoreState.value)
    }

    @Test
    fun `confirmRestore from PendingConfirmation applies and transitions to Success`() = runTest {
        val env = envelope(subscriptions = 2, preferences = 4)
        every { backupImporter.parseAndValidate(any()) } returns BackupParseResult.Ok(env)
        val result = ImportResult(
            subscriptionsCreated = 2,
            subscriptionsUpdated = 0,
            categoriesRestored = 0,
            preferencesApplied = 4,
            deviceCalendarsNoteNeeded = true,
        )
        coEvery { backupImporter.applyBackup(env) } returns result

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onBackupFileSelected("{}")
        advanceUntilIdle()
        viewModel.confirmRestore()
        advanceUntilIdle()

        val state = viewModel.backupRestoreState.value
        assertTrue("expected Success, was $state", state is BackupRestoreUiState.Success)
        assertEquals(result, (state as BackupRestoreUiState.Success).result)
        coVerify(exactly = 1) { backupImporter.applyBackup(env) }
        // The restored device-calendars switch decides whether the provider is observed.
        coVerify(exactly = 1) { calendarProviderManager.applyDeviceCalendarsSetting() }
    }

    @Test
    fun `confirmRestore surfaces ApplyFailed when applyBackup throws`() = runTest {
        val env = envelope()
        every { backupImporter.parseAndValidate(any()) } returns BackupParseResult.Ok(env)
        coEvery { backupImporter.applyBackup(env) } throws IllegalStateException("disk full")

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onBackupFileSelected("{}")
        advanceUntilIdle()
        viewModel.confirmRestore()
        advanceUntilIdle()

        val state = viewModel.backupRestoreState.value
        assertTrue("expected Error, was $state", state is BackupRestoreUiState.Error)
        val err = (state as BackupRestoreUiState.Error).error
        assertTrue("expected ApplyFailed, was $err", err is BackupImportError.ApplyFailed)
        // A failed apply may still have written some settings, so the observer is re-synced.
        coVerify(exactly = 1) { calendarProviderManager.applyDeviceCalendarsSetting() }
    }

    @Test
    fun `a restore cancelled mid-apply still re-syncs device calendar observing`() = runTest {
        // The settings edit can commit before the cancellation reaches the caller, so the
        // observer must be re-synced even then.
        val env = envelope()
        every { backupImporter.parseAndValidate(any()) } returns BackupParseResult.Ok(env)
        coEvery { backupImporter.applyBackup(env) } coAnswers { awaitCancellation() }
        // The real re-sync suspends (it reads DataStore), so a cancelled caller only reaches its
        // end when shielded from the cancellation.
        var resynced = false
        coEvery { calendarProviderManager.applyDeviceCalendarsSetting() } coAnswers {
            yield()
            resynced = true
        }

        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onBackupFileSelected("{}")
        viewModel.confirmRestore()
        advanceUntilIdle()
        coVerify(exactly = 0) { calendarProviderManager.applyDeviceCalendarsSetting() }

        viewModel.viewModelScope.cancel()
        advanceUntilIdle()

        coVerify(exactly = 1) { calendarProviderManager.applyDeviceCalendarsSetting() }
        assertTrue("the re-sync ran to completion despite the cancellation", resynced)
    }
}
