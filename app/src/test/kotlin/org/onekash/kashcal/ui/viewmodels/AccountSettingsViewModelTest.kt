package org.onekash.kashcal.ui.viewmodels

import app.cash.turbine.test
import io.mockk.Ordering
import io.mockk.confirmVerified
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.coVerifyOrder
import io.mockk.every
import io.mockk.mockk
import io.mockk.verify
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.onekash.kashcal.R
import org.onekash.kashcal.data.calendar_provider.CalendarProviderManager
import org.onekash.kashcal.data.calendar_provider.DeviceCalendar
import org.onekash.kashcal.data.calendar_provider.FakeCalendarProviderRepository
import org.onekash.kashcal.data.calendar_provider.deviceEventReader
import org.onekash.kashcal.data.calendar_provider.deviceEventWriter
import org.onekash.kashcal.data.calendar_provider.settingsManagerMock
import org.onekash.kashcal.data.contacts.ContactEventManager
import org.onekash.kashcal.data.contacts.ContactEventSyncResult
import org.onekash.kashcal.data.credential.AccountCredentials
import org.onekash.kashcal.data.db.entity.Account
import org.onekash.kashcal.data.db.entity.Calendar
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.data.db.entity.IcsSubscription
import org.onekash.kashcal.data.db.entity.SyncLog
import org.onekash.kashcal.data.ics.IcsSubscriptionRepository
import org.onekash.kashcal.data.preferences.DefaultCalendar
import org.onekash.kashcal.data.preferences.KashCalDataStore
import org.onekash.kashcal.data.preferences.UserPreferencesRepository
import org.onekash.kashcal.data.repository.AccountRepository
import org.onekash.kashcal.domain.coordinator.EventCoordinator
import org.onekash.kashcal.domain.feeds.FeedAccount
import org.onekash.kashcal.domain.feeds.FeedListing
import org.onekash.kashcal.domain.feeds.ServerCalendarFeeds
import org.onekash.kashcal.domain.feeds.ServerFeed
import org.onekash.kashcal.domain.model.AccountProvider
import org.onekash.kashcal.domain.reader.SyncLogReader
import org.onekash.kashcal.error.CalendarError
import org.onekash.kashcal.reminder.device.DeviceCalendarReminderScheduler
import org.onekash.kashcal.sync.discovery.AccountDiscoveryService
import org.onekash.kashcal.sync.discovery.DiscoveredCalendar
import org.onekash.kashcal.sync.discovery.DiscoveryErrorReason
import org.onekash.kashcal.sync.discovery.DiscoveryResult
import org.onekash.kashcal.sync.provider.caldav.CalDavAccountDiscoveryService
import org.onekash.kashcal.sync.scheduler.SyncScheduler
import org.onekash.kashcal.sync.scheduler.SyncStatus
import org.onekash.kashcal.ui.screens.settings.AccountDetailDiscoverStatus
import org.onekash.kashcal.ui.screens.settings.AccountDetailSyncStatus
import org.onekash.kashcal.ui.screens.settings.AccountFeedRow
import org.onekash.kashcal.ui.screens.settings.AccountFeedsContent
import org.onekash.kashcal.ui.screens.settings.CalDavConnectionState
import org.onekash.kashcal.ui.screens.settings.ContactSyncConfirmation
import org.onekash.kashcal.ui.screens.settings.ICloudConnectionState
import org.onekash.kashcal.ui.shared.EventColorPalette
import org.onekash.kashcal.ui.shared.maskEmail
import org.onekash.kashcal.ui.util.UiMessage
import org.onekash.kashcal.widget.WidgetUpdateManager
import java.util.UUID
import org.onekash.kashcal.testutil.plainImportFile
import kotlinx.coroutines.withContext

/**
 * Tests AccountSettingsViewModel.
 *
 * Covers:
 * - Initial state (Loading, then Connected or NotConnected), theme mode, accent color source and
 *   seed, and the contact calendar color seeds
 * - Apple ID, password and help inputs
 * - iCloud and CalDAV sign-in (validation, timeout, errors, masked logging, display-name check,
 *   account-scoped sync, initial setup mode) and sign-out
 * - Force full sync, calendar visibility and the default calendar, Room and device
 * - Sync interval, default reminders, event duration, event emojis, time format, widget events
 *   per day, first day of week and week numbers
 * - ICS subscriptions: add, toggle, update, refresh, and delete with undo (#133)
 * - Sync logs, contact birthdays and anniversaries, and syncs after a reminder change
 * - Sheet and snackbar state, and the iCloud Connected state across a CalDAV account creation
 *   and an early calendar count
 * - Edge cases: an empty calendar list, a null default calendar, whitespace around credentials
 * - Account detail: sync now, the enable toggle, contact sync toggle and confirmation, rename,
 *   password change and calendar discovery
 * - Device calendars: refresh, toggles, list loading and ICS import
 * - Settings search state
 */
@OptIn(ExperimentalCoroutinesApi::class)
class AccountSettingsViewModelTest {

    private val testDispatcher = StandardTestDispatcher()

    // Change notifications: the stored setting and what the channels mock reports.
    private val changeNotificationsPref = MutableStateFlow(false)
    private lateinit var changeNotificationChannels: org.onekash.kashcal.sync.notification.ChangeNotificationChannels
    private var appNotificationsOn = true
    private var channelOn = true

    // Calendar notifications: what the reminder channel reports, and the device mute set.
    private var reminderChannelOn = true
    private val mutedDeviceIdsFlow = MutableStateFlow<Set<Long>>(emptySet())
    private val hiddenDeviceIdsFlow = MutableStateFlow<Set<Long>>(emptySet())

    // A separate scheduler lets tests advance viewModelScope and applicationScope apart, proving
    // a deferred commit is queued on the process-lifetime scope, not viewModelScope (#133).
    private val appDispatcher = StandardTestDispatcher()
    private val applicationScope = kotlinx.coroutines.CoroutineScope(
        kotlinx.coroutines.SupervisorJob() + appDispatcher
    )

    // Mocks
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
    private lateinit var backupExporter: org.onekash.kashcal.domain.backup.SettingsBackupExporter
    private lateinit var backupImporter: org.onekash.kashcal.domain.backup.SettingsBackupImporter
    private lateinit var permissionChecker: org.onekash.kashcal.ui.permission.FakePermissionChecker
    private lateinit var serverCalendarFeeds: ServerCalendarFeeds
    private val feedAccountsFlow = MutableStateFlow<List<FeedAccount>>(emptyList())

    // Flows we control
    private lateinit var calendarsFlow: MutableStateFlow<List<Calendar>>
    private lateinit var iCloudCalendarCountFlow: MutableStateFlow<Int>
    private lateinit var calDavAccountCountFlow: MutableStateFlow<Int>
    private lateinit var defaultCalendarIdFlow: MutableStateFlow<Long?>
    private lateinit var defaultCalendarFlow: MutableStateFlow<DefaultCalendar?>
    private lateinit var syncIntervalFlow: MutableStateFlow<Long>
    private lateinit var defaultReminderTimedFlow: MutableStateFlow<Int>
    private lateinit var defaultReminderAllDayFlow: MutableStateFlow<Int>
    private lateinit var syncLogsFlow: MutableStateFlow<List<SyncLog>>
    private lateinit var contactBirthdaysEnabledFlow: MutableStateFlow<Boolean>
    private lateinit var contactBirthdaysLastSyncFlow: MutableStateFlow<Long>
    private lateinit var contactAnniversariesEnabledFlow: MutableStateFlow<Boolean>
    private lateinit var contactAnniversariesLastSyncFlow: MutableStateFlow<Long>
    private lateinit var birthdayReminderFlow: MutableStateFlow<Int>
    private lateinit var anniversaryReminderFlow: MutableStateFlow<Int>
    private lateinit var defaultEventDurationFlow: MutableStateFlow<Int>

    // Test data
    private val testCalendars = listOf(
        Calendar(
            id = 1L,
            accountId = 1L,
            caldavUrl = "https://caldav.icloud.com/cal1",
            displayName = "Personal",
            color = 0xFF2196F3.toInt()
        ),
        Calendar(
            id = 2L,
            accountId = 1L,
            caldavUrl = "https://caldav.icloud.com/cal2",
            displayName = "Work",
            color = 0xFF4CAF50.toInt()
        ),
        Calendar(
            id = 3L,
            accountId = 1L,
            caldavUrl = "https://caldav.icloud.com/cal3",
            displayName = "Family",
            color = 0xFFFF9800.toInt()
        )
    )

    private val testDbAccount = Account(
        id = 1L,
        provider = AccountProvider.ICLOUD,
        email = "test@icloud.com",
        displayName = "iCloud",
        principalUrl = "https://caldav.icloud.com/123/principal",
        homeSetUrl = "https://caldav.icloud.com/123/calendars"
    )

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
        // Strict: an unexpected manager call throws, and absence of a call is proved with
        // verify(exactly = 0).
        calendarProviderManager = settingsManagerMock()
        calendarProviderRepository = FakeCalendarProviderRepository()
        dataStore = mockk(relaxed = true)
        widgetUpdateManager = mockk(relaxed = true)
        deviceCalendarReminderScheduler = mockk(relaxed = true)
        backupExporter = mockk(relaxed = true)
        backupImporter = mockk(relaxed = true)
        permissionChecker = org.onekash.kashcal.ui.permission.FakePermissionChecker()
        changeNotificationsPref.value = false
        changeNotificationChannels = mockk()
        every { changeNotificationChannels.areAppNotificationsEnabled() } answers { appNotificationsOn }
        every { changeNotificationChannels.isChannelEnabled() } answers { channelOn }
        every { changeNotificationChannels.canPost() } answers { appNotificationsOn && channelOn }
        every { changeNotificationChannels.cancel() } returns Unit
        every { dataStore.changeNotificationsEnabled } returns changeNotificationsPref
        reminderChannelOn = true
        mutedDeviceIdsFlow.value = emptySet()
        every { dataStore.mutedDeviceCalendarIds } returns mutedDeviceIdsFlow
        every { dataStore.hiddenDeviceCalendarIds } returns hiddenDeviceIdsFlow
        coEvery { dataStore.setDeviceCalendarMuted(any(), any()) } answers {
            val id = firstArg<Long>()
            mutedDeviceIdsFlow.value = if (secondArg()) mutedDeviceIdsFlow.value + id else mutedDeviceIdsFlow.value - id
        }
        coEvery { dataStore.setChangeNotificationsEnabled(any()) } answers { changeNotificationsPref.value = firstArg() }

        calendarsFlow = MutableStateFlow(emptyList())
        iCloudCalendarCountFlow = MutableStateFlow(0)
        calDavAccountCountFlow = MutableStateFlow(0)
        defaultCalendarIdFlow = MutableStateFlow(null)
        defaultCalendarFlow = MutableStateFlow(null)
        syncIntervalFlow = MutableStateFlow(24 * 60 * 60 * 1000L) // 24 hours
        defaultReminderTimedFlow = MutableStateFlow(15)
        defaultReminderAllDayFlow = MutableStateFlow(1440)
        syncLogsFlow = MutableStateFlow(emptyList())
        contactBirthdaysEnabledFlow = MutableStateFlow(false)
        contactBirthdaysLastSyncFlow = MutableStateFlow(0L)
        contactAnniversariesEnabledFlow = MutableStateFlow(false)
        contactAnniversariesLastSyncFlow = MutableStateFlow(0L)
        birthdayReminderFlow = MutableStateFlow(540)
        anniversaryReminderFlow = MutableStateFlow(540)
        defaultEventDurationFlow = MutableStateFlow(60) // Default 60 minutes

        // The ViewModel combines getAllCalendars and getAllAccounts for the calendar list, so both
        // must emit.
        every { eventCoordinator.getAllCalendars() } returns calendarsFlow
        every { eventCoordinator.getAllAccounts() } returns flowOf(emptyList())
        every { eventCoordinator.getICloudCalendarCount() } returns iCloudCalendarCountFlow
        // The iCloud row's enabled flag is observed from the accounts table.
        every { accountRepository.getAccountsByProviderFlow(any()) } returns flowOf(emptyList())
        every { eventCoordinator.getCalDavAccountCount() } returns calDavAccountCountFlow
        every { userPreferences.defaultCalendarId } returns defaultCalendarIdFlow
        every { userPreferences.defaultCalendar } returns defaultCalendarFlow
        every { userPreferences.syncIntervalMs } returns syncIntervalFlow
        every { userPreferences.defaultReminderTimed } returns defaultReminderTimedFlow
        every { userPreferences.defaultReminderAllDay } returns defaultReminderAllDayFlow
        every { userPreferences.defaultEventDuration } returns defaultEventDurationFlow
        every { syncLogReader.getRecentLogs(any()) } returns syncLogsFlow

        // Default: no iCloud account configured
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns emptyList()
        coEvery { accountRepository.hasCredentials(any()) } returns false

        every { eventCoordinator.getAllIcsSubscriptions() } returns flowOf(emptyList())

        // Strict: only the feed-account flow is stubbed; each feeds test stubs what it calls.
        serverCalendarFeeds = mockk()
        every { serverCalendarFeeds.observeFeedAccounts() } returns feedAccountsFlow

        every { dataStore.contactBirthdaysEnabled } returns contactBirthdaysEnabledFlow
        every { dataStore.contactBirthdaysLastSync } returns contactBirthdaysLastSyncFlow
        every { dataStore.birthdayReminder } returns birthdayReminderFlow
        coEvery { eventCoordinator.getContactBirthdaysColor() } returns null

        every { dataStore.contactAnniversariesEnabled } returns contactAnniversariesEnabledFlow
        every { dataStore.contactAnniversariesLastSync } returns contactAnniversariesLastSyncFlow
        every { dataStore.anniversaryReminder } returns anniversaryReminderFlow
        coEvery { eventCoordinator.getContactAnniversariesColor() } returns null
        coEvery { eventCoordinator.getContactBirthdayEventCount() } returns 0
        coEvery { eventCoordinator.getContactAnniversaryEventCount() } returns 0

        // Theme and accent flows are stubbed: a relaxed mock returns a flow with no emission,
        // which stalls collectors.
        every { dataStore.theme } returns flowOf(KashCalDataStore.THEME_SYSTEM)
        every { dataStore.colorSource } returns flowOf(null)
        every { dataStore.accentSeed } returns flowOf(KashCalDataStore.ACCENT_SEED_DEFAULT)
        every { userPreferences.resolvedColorSource } returns flowOf(org.onekash.kashcal.ui.theme.ColorSource.DYNAMIC)
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    private fun createViewModel(
        savedStateHandle: androidx.lifecycle.SavedStateHandle = androidx.lifecycle.SavedStateHandle(),
    ): AccountSettingsViewModel {
        // Stubs context.getString for the strings tests assert on, so messages are stable under
        // the relaxed mock.
        val stubContext: android.content.Context = io.mockk.mockk(relaxed = true) {
            every { getString(org.onekash.kashcal.R.string.password_change_error_account_not_found) } returns "Account not found"
            every { getString(org.onekash.kashcal.R.string.password_change_error_no_credentials) } returns "No existing credentials"
            every { getString(org.onekash.kashcal.R.string.password_change_error_unsupported_provider) } returns "Provider does not support password change"
            every { getString(org.onekash.kashcal.R.string.password_change_error_invalid) } returns "Invalid password"
            every { getString(org.onekash.kashcal.R.string.password_change_error_network) } returns "Network error, try again"
            every { getString(org.onekash.kashcal.R.string.contact_sync_enabled_for, "u***@example.com") } returns "Syncing contacts for u***@example.com"
            every { getString(org.onekash.kashcal.R.string.contact_sync_disabled_for, "u***@example.com") } returns "Device contacts for u***@example.com removed"
            every { getString(org.onekash.kashcal.R.string.contact_sync_disabled_kept, "u***@example.com") } returns "Contact sync off for u***@example.com. Contacts stay because another login still syncs them."
        }
        return AccountSettingsViewModel(
            accountRepository = accountRepository,
            userPreferences = userPreferences,
            syncScheduler = syncScheduler,
            discoveryService = discoveryService,
            calDavDiscoveryService = calDavDiscoveryService,
            eventCoordinator = eventCoordinator,
            serverCalendarFeeds = serverCalendarFeeds,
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
            permissionChecker = permissionChecker,
            changeNotificationChannels = changeNotificationChannels,
            reminderNotificationChannels = org.onekash.kashcal.reminder.notification.reminderNotificationChannels(
                appOn = { appNotificationsOn }, channelOn = { reminderChannelOn }
            ),
            context = stubContext,
            applicationScope = applicationScope,
            savedStateHandle = savedStateHandle,
        )
    }

    @Test
    fun `disabling device calendars refreshes widgets after stopping provider reads`() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        vm.onToggleDeviceCalendars(false)
        advanceUntilIdle()
        coVerifyOrder {
            dataStore.setDeviceCalendarsEnabled(false)
            calendarProviderManager.onDisabled()
            widgetUpdateManager.updateAllWidgets("device_calendars_toggled")
        }
    }

    @Test
    fun `enabling device calendars refreshes widgets after starting provider reads`() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        vm.onToggleDeviceCalendars(true)
        advanceUntilIdle()
        coVerifyOrder {
            dataStore.setDeviceCalendarsEnabled(true)
            calendarProviderManager.onEnabled()
            widgetUpdateManager.updateAllWidgets("device_calendars_toggled")
        }
    }

    @Test
    fun `unticking a device calendar refreshes widgets after saving the selection`() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        vm.onToggleDeviceCalendar(calendarId = 42L, enabled = false)
        advanceUntilIdle()
        coVerifyOrder {
            dataStore.setEnabledDeviceCalendarIds(any())
            calendarProviderManager.onDeviceCalendarSettingsChanged()
            widgetUpdateManager.updateAllWidgets("device_calendar_selection_changed")
        }
    }

    @Test
    fun `showing declined events re-queries device events before refreshing widgets`() = runTest {
        val vm = createViewModel()
        advanceUntilIdle()
        vm.onToggleShowDeclinedEvents(true)
        advanceUntilIdle()
        coVerifyOrder {
            dataStore.setShowDeclinedEvents(true)
            calendarProviderManager.onDeviceCalendarSettingsChanged()
            widgetUpdateManager.updateAllWidgets("declined_events_changed")
        }
    }

    // ==================== Initial State Tests ====================

    @Test
    fun `initial state is Loading`() = runTest {
        val viewModel = createViewModel()

        // Loading until the init coroutines run.
        assertTrue(viewModel.uiState.value.isLoading)
    }

    @Test
    fun `themeMode maps a stored value with no default seed`() = runTest {
        // Cold flow: the first emission is the stored value itself, with no SYSTEM seed, which
        // lets the activity avoid a flash of the default theme on cold start.
        every { dataStore.theme } returns flowOf(KashCalDataStore.THEME_DARK)
        val viewModel = createViewModel()

        viewModel.themeMode.test {
            assertEquals(org.onekash.kashcal.ui.theme.ThemeMode.DARK, awaitItem())
            awaitComplete()
        }
    }

    @Test
    fun `themeMode maps an unknown stored value to SYSTEM`() = runTest {
        every { dataStore.theme } returns flowOf("some-future-theme")
        val viewModel = createViewModel()

        viewModel.themeMode.test {
            assertEquals(org.onekash.kashcal.ui.theme.ThemeMode.SYSTEM, awaitItem())
            awaitComplete()
        }
    }

    // ---- accent color source and seed ----

    @Test
    fun `colorSource reflects the repository's resolved source`() = runTest {
        // Resolution lives in UserPreferencesRepository.resolvedColorSource (ColorSourceTest
        // covers ColorSource.fromPrefValue); the VM surfaces it.
        every { userPreferences.resolvedColorSource } returns flowOf(org.onekash.kashcal.ui.theme.ColorSource.SEED)
        val viewModel = createViewModel()

        viewModel.colorSource.test {
            assertEquals(org.onekash.kashcal.ui.theme.ColorSource.SEED, awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `accentSeed exposes the stored seed`() = runTest {
        every { dataStore.accentSeed } returns flowOf(0xFFFF6347.toInt())
        val viewModel = createViewModel()

        viewModel.accentSeed.test {
            assertEquals(0xFFFF6347.toInt(), awaitItem())
            cancelAndIgnoreRemainingEvents()
        }
    }

    @Test
    fun `contactBirthdaysColor seeds to a palette entry`() = runTest {
        val paletteArgbs = EventColorPalette.entries.map { it.argb }.toSet()
        val viewModel = createViewModel()

        assertTrue(
            "contactBirthdaysColor seed must be a palette entry",
            viewModel.contactBirthdaysColor.value in paletteArgbs
        )
    }

    @Test
    fun `contactAnniversariesColor seeds to a palette entry`() = runTest {
        val paletteArgbs = EventColorPalette.entries.map { it.argb }.toSet()
        val viewModel = createViewModel()

        assertTrue(
            "contactAnniversariesColor seed must be a palette entry",
            viewModel.contactAnniversariesColor.value in paletteArgbs
        )
    }

    @Test
    fun `shows NotConnected when no credentials saved`() = runTest {
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns emptyList()

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.uiState.test {
            val state = expectMostRecentItem()
            assertTrue(state.iCloudState is ICloudConnectionState.NotConnected)
        }
    }

    @Test
    fun `shows Connected when credentials exist`() = runTest {
        val account = testDbAccount.copy(lastSuccessfulSyncAt = System.currentTimeMillis())
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns listOf(account)
        coEvery { accountRepository.hasCredentials(account.id) } returns true

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.uiState.test {
            val state = expectMostRecentItem()
            assertTrue(state.iCloudState is ICloudConnectionState.Connected)
            val connected = state.iCloudState as ICloudConnectionState.Connected
            assertEquals("test@icloud.com", connected.appleId)
        }
    }

    @Test
    fun `loads calendars on init`() = runTest {
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns listOf(testDbAccount)
        coEvery { accountRepository.hasCredentials(testDbAccount.id) } returns true
        calendarsFlow.value = testCalendars

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.calendars.test {
            val calendars = expectMostRecentItem()
            assertEquals(3, calendars.size)
            assertEquals("Personal", calendars[0].displayName)
        }
    }

    @Test
    fun `updates calendar count in Connected state`() = runTest {
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns listOf(testDbAccount)
        coEvery { accountRepository.hasCredentials(testDbAccount.id) } returns true
        calendarsFlow.value = testCalendars
        iCloudCalendarCountFlow.value = 3  // Connected shows the iCloud-only count

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.uiState.test {
            val state = expectMostRecentItem()
            assertTrue(state.iCloudState is ICloudConnectionState.Connected)
            assertEquals(3, (state.iCloudState as ICloudConnectionState.Connected).calendarCount)
        }
    }

    // ==================== Input Change Tests ====================

    @Test
    fun `onAppleIdChange updates NotConnected state`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onAppleIdChange("user@icloud.com")
        advanceUntilIdle()

        viewModel.uiState.test {
            val state = expectMostRecentItem()
            assertTrue(state.iCloudState is ICloudConnectionState.NotConnected)
            assertEquals("user@icloud.com", (state.iCloudState as ICloudConnectionState.NotConnected).appleId)
        }
    }

    @Test
    fun `onPasswordChange updates NotConnected state`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onPasswordChange("test-password")
        advanceUntilIdle()

        viewModel.uiState.test {
            val state = expectMostRecentItem()
            assertTrue(state.iCloudState is ICloudConnectionState.NotConnected)
            assertEquals("test-password", (state.iCloudState as ICloudConnectionState.NotConnected).password)
        }
    }

    @Test
    fun `onToggleHelp toggles help visibility`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        // Help starts hidden.
        viewModel.uiState.test {
            val state = expectMostRecentItem().iCloudState as ICloudConnectionState.NotConnected
            assertEquals(false, state.showHelp)
        }

        viewModel.onToggleHelp()
        advanceUntilIdle()

        viewModel.uiState.test {
            val state = expectMostRecentItem().iCloudState as ICloudConnectionState.NotConnected
            assertEquals(true, state.showHelp)
        }

        viewModel.onToggleHelp()
        advanceUntilIdle()

        viewModel.uiState.test {
            val state = expectMostRecentItem().iCloudState as ICloudConnectionState.NotConnected
            assertEquals(false, state.showHelp)
        }
    }

    // ==================== Sign In Tests ====================

    @Test
    fun `onSignIn shows Connecting state then Connected`() = runTest {
        coEvery { discoveryService.discoverAndCreateAccount(any(), any()) } returns DiscoveryResult.Success(
            account = testDbAccount,
            calendars = testCalendars
        )
        coEvery { accountRepository.saveCredentials(any(), any()) } returns true

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onAppleIdChange("test@icloud.com")
        viewModel.onPasswordChange("xxxx-xxxx-xxxx-xxxx")
        advanceUntilIdle()

        viewModel.onSignIn()
        advanceUntilIdle()

        viewModel.uiState.test {
            val state = expectMostRecentItem()
            assertTrue(state.iCloudState is ICloudConnectionState.Connected)
        }
    }

    @Test
    fun `onSignIn fails with empty credentials`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onSignIn()
        advanceUntilIdle()

        viewModel.uiState.test {
            val state = expectMostRecentItem()
            assertTrue(state.iCloudState is ICloudConnectionState.NotConnected)
            assertEquals(
                org.onekash.kashcal.ui.util.UiMessage.ResId(
                    org.onekash.kashcal.R.string.icloud_error_credentials_required
                ),
                (state.iCloudState as ICloudConnectionState.NotConnected).error
            )
        }
    }

    @Test
    fun `onSignIn does not log the full Apple ID`() = runTest {
        val appleId = "jane.appleseed@icloud.com"
        coEvery { discoveryService.discoverAndCreateAccount(any(), any()) } returns DiscoveryResult.Success(
            account = testDbAccount,
            calendars = testCalendars
        )

        io.mockk.mockkStatic(android.util.Log::class)
        try {
            val logMessages = mutableListOf<String>()
            every { android.util.Log.v(any(), any<String>()) } returns 0
            every { android.util.Log.i(any(), capture(logMessages)) } returns 0
            every { android.util.Log.d(any(), any<String>()) } returns 0
            every { android.util.Log.w(any(), any<String>()) } returns 0
            every { android.util.Log.e(any(), any<String>()) } returns 0
            every { android.util.Log.e(any(), any<String>(), any()) } returns 0

            val viewModel = createViewModel()
            advanceUntilIdle()

            viewModel.onAppleIdChange(appleId)
            viewModel.onPasswordChange("xxxx-xxxx-xxxx-xxxx")
            advanceUntilIdle()

            viewModel.onSignIn()
            advanceUntilIdle()

            // Against a vacuous pass: the discovery log line must be emitted, and it must carry
            // the masked form, not the raw id.
            assertTrue(
                "Expected a discovery log line to be emitted; captured: $logMessages",
                logMessages.any { it.contains("Starting iCloud discovery") }
            )
            assertTrue(
                "No log line should contain the unmasked Apple ID; captured: $logMessages",
                logMessages.none { it.contains(appleId) }
            )
            assertTrue(
                "Discovery log should contain the masked Apple ID; captured: $logMessages",
                logMessages.any { it.contains("jan***@***.com") }
            )
        } finally {
            io.mockk.unmockkStatic(android.util.Log::class)
        }
    }

    @Test
    fun `onSignIn shows Connected on successful discovery`() = runTest {
        // The discovery service saves the credentials.
        coEvery { discoveryService.discoverAndCreateAccount(any(), any()) } returns DiscoveryResult.Success(
            account = testDbAccount,
            calendars = testCalendars
        )

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onAppleIdChange("test@icloud.com")
        viewModel.onPasswordChange("xxxx-xxxx-xxxx-xxxx")
        advanceUntilIdle()

        viewModel.onSignIn()
        advanceUntilIdle()

        viewModel.uiState.test {
            val state = expectMostRecentItem()
            assertTrue(state.iCloudState is ICloudConnectionState.Connected)
            assertEquals("test@icloud.com", (state.iCloudState as ICloudConnectionState.Connected).appleId)
        }
    }

    @Test
    fun `onSignIn triggers account-scoped sync`() = runTest {
        // The discovery service saves the credentials.
        coEvery { discoveryService.discoverAndCreateAccount(any(), any()) } returns DiscoveryResult.Success(
            account = testDbAccount,
            calendars = testCalendars
        )

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onAppleIdChange("test@icloud.com")
        viewModel.onPasswordChange("xxxx-xxxx-xxxx-xxxx")
        advanceUntilIdle()

        viewModel.onSignIn()
        advanceUntilIdle()

        verify { syncScheduler.syncAccount(testDbAccount.id, forceFullSync = true) }
    }

    @Test
    fun `onSignIn shows error when discovery fails with auth error`() = runTest {
        coEvery { discoveryService.discoverAndCreateAccount(any(), any()) } returns DiscoveryResult.AuthError(
            message = "Invalid credentials"
        )

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onAppleIdChange("test@icloud.com")
        viewModel.onPasswordChange("xxxx-xxxx-xxxx-xxxx")
        advanceUntilIdle()

        viewModel.onSignIn()
        advanceUntilIdle()

        viewModel.uiState.test {
            val state = expectMostRecentItem()
            assertTrue(state.iCloudState is ICloudConnectionState.NotConnected)
            val error = (state.iCloudState as ICloudConnectionState.NotConnected).error
            assertEquals(
                org.onekash.kashcal.ui.util.UiMessage.Literal("Invalid credentials"),
                error
            )
        }
    }

    @Test
    fun `onSignIn times out and shows error after 30 seconds`() = runTest {
        // Discovery outlasts the 30 s timeout.
        coEvery { discoveryService.discoverAndCreateAccount(any(), any()) } coAnswers {
            delay(60_000L)
            DiscoveryResult.Success(
                account = testDbAccount,
                calendars = testCalendars
            )
        }

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onAppleIdChange("test@icloud.com")
        viewModel.onPasswordChange("xxxx-xxxx-xxxx-xxxx")
        advanceUntilIdle()

        viewModel.onSignIn()
        // Advances virtual time past the timeout.
        advanceUntilIdle()

        viewModel.uiState.test {
            val state = expectMostRecentItem()
            assertTrue(state.iCloudState is ICloudConnectionState.NotConnected)
            val error = (state.iCloudState as ICloudConnectionState.NotConnected).error
            assertEquals(
                org.onekash.kashcal.ui.util.UiMessage.ResId(
                    org.onekash.kashcal.R.string.icloud_error_connection_timeout
                ),
                error
            )
        }
    }

    @Test
    fun `onSignIn shows error when discovery fails with general error`() = runTest {
        coEvery { discoveryService.discoverAndCreateAccount(any(), any()) } returns DiscoveryResult.Error(
            message = "Network error"
        )

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onAppleIdChange("test@icloud.com")
        viewModel.onPasswordChange("xxxx-xxxx-xxxx-xxxx")
        advanceUntilIdle()

        viewModel.onSignIn()
        advanceUntilIdle()

        viewModel.uiState.test {
            val state = expectMostRecentItem()
            assertTrue(state.iCloudState is ICloudConnectionState.NotConnected)
            val error = (state.iCloudState as ICloudConnectionState.NotConnected).error
            assertEquals(
                org.onekash.kashcal.ui.util.UiMessage.Literal("Network error"),
                error
            )
        }
    }

    @Test
    fun `onCalDavDisplayNameChange with duplicate name emits UiMessage ResId with name arg`() = runTest {
        coEvery { calDavDiscoveryService.isDisplayNameAvailable("Personal") } returns false

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onCalDavDisplayNameChange("Personal")
        // Past the 300ms debounce in onCalDavDisplayNameChange
        advanceUntilIdle()

        viewModel.uiState.test {
            val state = expectMostRecentItem()
            val calDavState = state.calDavState
            assertTrue(calDavState is org.onekash.kashcal.ui.screens.settings.CalDavConnectionState.NotConnected)
            val error = (calDavState as org.onekash.kashcal.ui.screens.settings.CalDavConnectionState.NotConnected).error
            assertEquals(
                org.onekash.kashcal.ui.util.UiMessage.ResId(
                    org.onekash.kashcal.R.string.error_display_name_exists,
                    listOf("Personal")
                ),
                error
            )
            assertEquals(
                org.onekash.kashcal.ui.screens.settings.CalDavConnectionState.ErrorField.DISPLAY_NAME,
                calDavState.errorField
            )
        }
    }

    // ==================== Sign Out Tests ====================

    @Test
    fun `onSignOut clears credentials and shows NotConnected`() = runTest {
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns listOf(testDbAccount)
        coEvery { accountRepository.hasCredentials(testDbAccount.id) } returns true

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.iCloudState is ICloudConnectionState.Connected)

        viewModel.onSignOut()
        advanceUntilIdle()

        viewModel.uiState.test {
            val state = expectMostRecentItem()
            assertTrue(state.iCloudState is ICloudConnectionState.NotConnected)
        }

        // Account removal also cleans up the credentials.
        coVerify { discoveryService.removeAccountByEmail(testDbAccount.email) }
    }

    @Test
    fun `onSignOut delegates removal and does not cancel periodic sync itself`() = runTest {
        // Periodic sync is shared across accounts, so sign-out must not cancel it. Account
        // removal (deleteAccount, reached through removeAccountByEmail) cancels it only when no
        // syncable account remains; a cancel here would stop sync for the remaining accounts.
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns listOf(testDbAccount)
        coEvery { accountRepository.hasCredentials(testDbAccount.id) } returns true

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onSignOut()
        advanceUntilIdle()

        coVerify { discoveryService.removeAccountByEmail(testDbAccount.email) }
        verify(exactly = 0) { syncScheduler.cancelPeriodicSync() }
    }

    @Test
    fun `onCalDavSignOut delegates removal so orphaned sync work is cancelled by deleteAccount`() = runTest {
        // CalDAV sign-out goes through calDavDiscoveryService.removeAccount to
        // AccountRepository.deleteAccount, which cancels the shared one-shot sync work and, once
        // no syncable account remains, the periodic work. The ViewModel must not cancel periodic
        // sync itself.
        val accountId = 42L

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onCalDavSignOut(accountId)
        advanceUntilIdle()

        coVerify { calDavDiscoveryService.removeAccount(accountId) }
        verify(exactly = 0) { syncScheduler.cancelPeriodicSync() }
    }

    // ==================== Force Full Sync Tests ====================

    @Test
    fun `forceFullSync sets banner flag and requests sync`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.forceFullSync()
        advanceUntilIdle()

        // The banner flag is set before the sync request. Force sync is user-initiated, so it opts
        // into the visible sync notifications (showNotification = true).
        verify(ordering = io.mockk.Ordering.ORDERED) {
            syncScheduler.setShowBannerForSync(true)
            syncScheduler.requestImmediateSync(forceFullSync = true, showNotification = true)
        }
    }

    // ==================== Default Calendar Tests ====================

    @Test
    fun `observes default calendar changes`() = runTest {
        defaultCalendarIdFlow.value = 1L

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(1L, viewModel.defaultCalendarId.value)

        defaultCalendarIdFlow.value = 2L
        advanceUntilIdle()

        assertEquals(2L, viewModel.defaultCalendarId.value)
    }

    // ==================== Sync Interval Tests ====================

    @Test
    fun `onSyncIntervalChange updates preference and scheduler`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        val oneHourMs = 60 * 60 * 1000L
        viewModel.onSyncIntervalChange(oneHourMs)
        advanceUntilIdle()

        coVerify { userPreferences.setSyncIntervalMs(oneHourMs) }
        verify { syncScheduler.updatePeriodicSyncInterval(60L) } // 60 minutes
    }

    @Test
    fun `onSyncIntervalChange cancels sync when manual only`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onSyncIntervalChange(Long.MAX_VALUE)
        advanceUntilIdle()

        coVerify { userPreferences.setSyncIntervalMs(Long.MAX_VALUE) }
        verify { syncScheduler.cancelPeriodicSync() }
    }

    @Test
    fun `observes sync interval changes`() = runTest {
        val sixHoursMs = 6 * 60 * 60 * 1000L
        syncIntervalFlow.value = sixHoursMs

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.syncIntervalMs.test {
            assertEquals(sixHoursMs, expectMostRecentItem())
        }
    }

    // ==================== Reminder Preference Tests ====================

    @Test
    fun `onDefaultReminderTimedChange updates preference`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onDefaultReminderTimedChange(30)
        advanceUntilIdle()

        coVerify { userPreferences.setDefaultReminderTimed(30) }
    }

    @Test
    fun `onDefaultReminderAllDayChange updates preference`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onDefaultReminderAllDayChange(2880) // 2 days
        advanceUntilIdle()

        coVerify { userPreferences.setDefaultReminderAllDay(2880) }
    }

    @Test
    fun `observes default reminder timed changes`() = runTest {
        defaultReminderTimedFlow.value = 15

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(15, viewModel.defaultReminderTimed.value)

        defaultReminderTimedFlow.value = 60
        advanceUntilIdle()

        assertEquals(60, viewModel.defaultReminderTimed.value)
    }

    @Test
    fun `observes default reminder all-day changes`() = runTest {
        defaultReminderAllDayFlow.value = 1440

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.defaultReminderAllDay.test {
            assertEquals(1440, expectMostRecentItem())
        }
    }

    // ==================== Subscription Tests ====================

    @Test
    fun `subscriptions list is initially empty`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.subscriptions.test {
            assertTrue(expectMostRecentItem().isEmpty())
        }
    }

    @Test
    fun `subscriptionSyncing is initially false`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.subscriptionSyncing.test {
            assertEquals(false, expectMostRecentItem())
        }
    }

    @Test
    fun `subscriptions flow updates when subscriptions are loaded`() = runTest {
        val testSubscription = IcsSubscription(
            id = 1L,
            url = "https://example.com/calendar.ics",
            name = "Test Calendar",
            color = 0xFF2196F3.toInt(),
            calendarId = 10L,
            lastSync = System.currentTimeMillis(),
            enabled = true
        )
        val subscriptionsFlow = MutableStateFlow(listOf(testSubscription))
        every { eventCoordinator.getAllIcsSubscriptions() } returns subscriptionsFlow

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.subscriptions.test {
            val subscriptions = expectMostRecentItem()
            assertEquals(1, subscriptions.size)
            assertEquals("Test Calendar", subscriptions[0].name)
        }
    }

    @Test
    fun `onAddSubscription calls eventCoordinator with correct parameters`() = runTest {
        val testSubscription = IcsSubscription(
            id = 1L,
            url = "https://example.com/holidays.ics",
            name = "US Holidays",
            color = 0xFFFF5722.toInt(),
            calendarId = 10L
        )
        coEvery { eventCoordinator.addIcsSubscription(any(), any(), any()) } returns
            IcsSubscriptionRepository.SubscriptionResult.Success(testSubscription)

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onAddSubscription(
            url = "https://example.com/holidays.ics",
            name = "US Holidays",
            color = 0xFFFF5722.toInt()
        )
        advanceUntilIdle()
        // Feed mutations run on applicationScope; drain its scheduler to observe.
        appDispatcher.scheduler.advanceUntilIdle()

        coVerify {
            eventCoordinator.addIcsSubscription(
                "https://example.com/holidays.ics",
                "US Holidays",
                0xFFFF5722.toInt()
            )
        }
    }

    // EventCoordinatorTest asserts that a successful add reconciles the refresh schedule and a
    // failed one doesn't: the coordinator owns every feed mutation, so the contract lives there,
    // not with one of the screens that call it.

    @Test
    fun `onAddSubscription handles error gracefully`() = runTest {
        coEvery { eventCoordinator.addIcsSubscription(any(), any(), any()) } returns
            IcsSubscriptionRepository.SubscriptionResult.Error("Invalid URL format")

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onAddSubscription(
            url = "invalid-url",
            name = "Test",
            color = 0xFF000000.toInt()
        )
        advanceUntilIdle()
        appDispatcher.scheduler.advanceUntilIdle()

        coVerify { eventCoordinator.addIcsSubscription("invalid-url", "Test", 0xFF000000.toInt()) }
    }

    @Test
    fun `onAddSubscription duplicate URL surfaces the localized message via snackbar`() = runTest {
        coEvery { eventCoordinator.addIcsSubscription(any(), any(), any()) } returns
            IcsSubscriptionRepository.SubscriptionResult.Error(
                message = "Subscription already exists for this URL",
                isDuplicate = true
            )

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onAddSubscription(
            url = "https://example.com/holidays.ics",
            name = "Holidays",
            color = 0xFFFF5722.toInt(),
            duplicateUrlMessage = "Already subscribed to this URL"
        )
        advanceUntilIdle()
        appDispatcher.scheduler.advanceUntilIdle()

        assertEquals(
            "Already subscribed to this URL",
            viewModel.uiState.value.pendingSnackbarMessage
        )
    }

    @Test
    fun `onAddSubscription generic error does not surface duplicate message`() = runTest {
        coEvery { eventCoordinator.addIcsSubscription(any(), any(), any()) } returns
            IcsSubscriptionRepository.SubscriptionResult.Error(
                message = "Some other failure",
                isDuplicate = false
            )

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onAddSubscription(
            url = "https://example.com/holidays.ics",
            name = "Holidays",
            color = 0xFFFF5722.toInt(),
            duplicateUrlMessage = "Already subscribed to this URL"
        )
        advanceUntilIdle()
        appDispatcher.scheduler.advanceUntilIdle()

        assertNull(viewModel.uiState.value.pendingSnackbarMessage)
    }

    @Test
    fun `onAddSubscription duplicate with null message stays silent`() = runTest {
        // Without duplicateUrlMessage a duplicate is logged but surfaces no snackbar, so it
        // neither crashes nor shows the wrong text.
        coEvery { eventCoordinator.addIcsSubscription(any(), any(), any()) } returns
            IcsSubscriptionRepository.SubscriptionResult.Error(
                message = "Subscription already exists for this URL",
                isDuplicate = true
            )

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onAddSubscription(
            url = "https://example.com/holidays.ics",
            name = "Holidays",
            color = 0xFFFF5722.toInt(),
            // duplicateUrlMessage omitted: the null default
        )
        advanceUntilIdle()
        appDispatcher.scheduler.advanceUntilIdle()

        assertNull(viewModel.uiState.value.pendingSnackbarMessage)
    }

    // The add, toggle and update feed mutations run on applicationScope, not viewModelScope; a
    // manual refresh stays on viewModelScope. Each ends by reconciling the periodic refresh
    // schedule, and some wait on a network fetch first, so closing the settings screen mid-fetch
    // would cancel a viewModelScope coroutine before the schedule was updated and could leave the
    // feed with no refresh job. The deferred delete commit below runs there for the same reason.

    @Test
    fun `onAddSubscription runs on applicationScope so it survives ViewModel destruction`() = runTest {
        coEvery { eventCoordinator.addIcsSubscription(any(), any(), any()) } returns
            IcsSubscriptionRepository.SubscriptionResult.Success(
                IcsSubscription(
                    id = 1L,
                    url = "https://example.com/holidays.ics",
                    name = "US Holidays",
                    color = 0xFFFF5722.toInt(),
                    calendarId = 10L,
                )
            )

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onAddSubscription(
            url = "https://example.com/holidays.ics",
            name = "US Holidays",
            color = 0xFFFF5722.toInt()
        )
        // Drains only viewModelScope; an add queued there would run.
        advanceUntilIdle()
        coVerify(exactly = 0) { eventCoordinator.addIcsSubscription(any(), any(), any()) }

        appDispatcher.scheduler.advanceUntilIdle()
        coVerify(exactly = 1) { eventCoordinator.addIcsSubscription(any(), any(), any()) }
    }

    @Test
    fun `onToggleSubscription runs on applicationScope so it survives ViewModel destruction`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleSubscription(subscriptionId = 1L, enabled = false)
        advanceUntilIdle()
        coVerify(exactly = 0) { eventCoordinator.setIcsSubscriptionEnabled(any(), any()) }

        appDispatcher.scheduler.advanceUntilIdle()
        coVerify(exactly = 1) { eventCoordinator.setIcsSubscriptionEnabled(1L, false) }
    }

    @Test
    fun `onUpdateSubscription runs on applicationScope so it survives ViewModel destruction`() = runTest {
        // The interval change most needs to survive: the user picks "Every hour" and backs out
        // of the sheet at once.
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onUpdateSubscription(
            subscriptionId = 1L,
            name = "Renamed",
            color = 0xFF00FF00.toInt(),
            syncIntervalHours = 1,
        )
        advanceUntilIdle()
        coVerify(exactly = 0) {
            eventCoordinator.updateIcsSubscriptionSettings(any(), any(), any(), any())
        }

        appDispatcher.scheduler.advanceUntilIdle()
        coVerify(exactly = 1) {
            eventCoordinator.updateIcsSubscriptionSettings(1L, "Renamed", 0xFF00FF00.toInt(), 1)
        }
    }

    // ==================== ICS Subscription delete-with-undo (issue #133) ====================

    /**
     * Returns the flow behind the eventCoordinator.getAllIcsSubscriptions() stub. Call it once
     * before createViewModel() so the VM observes it.
     */
    private fun buildSubscriptionFlow(
        initial: List<IcsSubscription> = emptyList()
    ): MutableStateFlow<List<IcsSubscription>> {
        val flow = MutableStateFlow(initial)
        every { eventCoordinator.getAllIcsSubscriptions() } returns flow
        return flow
    }

    private fun sampleSubscription(id: Long, name: String = "sub-$id"): IcsSubscription =
        IcsSubscription(
            id = id,
            url = "https://example.com/$id.ics",
            name = name,
            color = 0xFF2196F3.toInt(),
            calendarId = 100L + id
        )

    @Test
    fun `onDeleteSubscription stages pending and does not commit`() = runTest {
        buildSubscriptionFlow(listOf(sampleSubscription(42L)))
        coEvery { eventCoordinator.removeIcsSubscription(any()) } returns Unit

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onDeleteSubscription(
            subscriptionId = 42L,
            removedMessage = "Subscription removed",
            undoActionLabel = "Undo"
        )
        advanceUntilIdle()

        // Pending state is set; the coordinator isn't called yet.
        assertEquals(42L, viewModel.uiState.value.pendingSubscriptionDeletionId)
        coVerify(exactly = 0) { eventCoordinator.removeIcsSubscription(any()) }
    }

    @Test
    fun `onDeleteSubscription emits snackbar with action and label`() = runTest {
        buildSubscriptionFlow(listOf(sampleSubscription(42L)))
        coEvery { eventCoordinator.removeIcsSubscription(any()) } returns Unit

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onDeleteSubscription(
            subscriptionId = 42L,
            removedMessage = "Subscription removed",
            undoActionLabel = "Undo"
        )
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertNotNull(state.pendingSnackbarMessage)
        assertNotNull(state.pendingSnackbarActionLabel)
        assertNotNull(state.pendingSnackbarAction)
    }

    @Test
    fun `onDeleteSubscription filters pending id from subscriptions flow`() = runTest {
        val raw = buildSubscriptionFlow(
            listOf(sampleSubscription(42L), sampleSubscription(43L))
        )
        coEvery { eventCoordinator.removeIcsSubscription(any()) } returns Unit

        val viewModel = createViewModel()
        advanceUntilIdle()
        // Both visible before the swipe.
        assertEquals(2, viewModel.subscriptions.value.size)

        viewModel.onDeleteSubscription(
            subscriptionId = 42L,
            removedMessage = "Subscription removed",
            undoActionLabel = "Undo"
        )
        advanceUntilIdle()

        val ids = viewModel.subscriptions.value.map { it.id }
        assertFalse("pending id 42 must be filtered", ids.contains(42L))
        assertTrue("non-pending id 43 must remain", ids.contains(43L))
        // The raw flow is untouched.
        assertEquals(2, raw.value.size)
    }

    @Test
    fun `onUndoSubscriptionDeletion clears pending and does not commit`() = runTest {
        buildSubscriptionFlow(listOf(sampleSubscription(42L)))
        coEvery { eventCoordinator.removeIcsSubscription(any()) } returns Unit

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onDeleteSubscription(
            subscriptionId = 42L,
            removedMessage = "Subscription removed",
            undoActionLabel = "Undo"
        )
        advanceUntilIdle()
        viewModel.onUndoSubscriptionDeletion()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.pendingSubscriptionDeletionId)
        // The subscription is back in the displayed list.
        assertTrue(viewModel.subscriptions.value.any { it.id == 42L })
        // The coordinator is never called.
        coVerify(exactly = 0) { eventCoordinator.removeIcsSubscription(any()) }
    }

    @Test
    fun `onSubscriptionDeletionSettled commits pending via coordinator and clears state`() = runTest {
        buildSubscriptionFlow(listOf(sampleSubscription(42L)))
        coEvery { eventCoordinator.removeIcsSubscription(any()) } returns Unit

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onDeleteSubscription(
            subscriptionId = 42L,
            removedMessage = "Subscription removed",
            undoActionLabel = "Undo"
        )
        advanceUntilIdle()
        viewModel.onSubscriptionDeletionSettled()
        advanceUntilIdle()
        // Commit runs on applicationScope; drain its scheduler to observe it.
        appDispatcher.scheduler.advanceUntilIdle()

        coVerify(exactly = 1) { eventCoordinator.removeIcsSubscription(42L) }
        assertNull(viewModel.uiState.value.pendingSubscriptionDeletionId)
    }

    @Test
    fun `commit runs on applicationScope so it survives ViewModel destruction`() = runTest {
        // The deferred commit is launched on a scope that outlives the ViewModel, for a user who
        // swipes and exits the Activity at once (#133, v23.7.8).
        buildSubscriptionFlow(listOf(sampleSubscription(42L)))
        coEvery { eventCoordinator.removeIcsSubscription(any()) } returns Unit

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onDeleteSubscription(
            subscriptionId = 42L,
            removedMessage = "Subscription removed",
            undoActionLabel = "Undo"
        )
        advanceUntilIdle()
        viewModel.onSubscriptionDeletionSettled()
        // Drains only viewModelScope's scheduler; a commit on viewModelScope would run here.
        advanceUntilIdle()

        coVerify(exactly = 0) { eventCoordinator.removeIcsSubscription(any()) }

        // Draining applicationScope's scheduler must fire the commit.
        appDispatcher.scheduler.advanceUntilIdle()
        coVerify(exactly = 1) { eventCoordinator.removeIcsSubscription(42L) }
    }

    @Test
    fun `eager-replace commit also runs on applicationScope`() = runTest {
        // Swiping B while A is pending must also commit A on applicationScope, not
        // viewModelScope (#133, v23.7.8).
        buildSubscriptionFlow(
            listOf(sampleSubscription(42L), sampleSubscription(43L))
        )
        coEvery { eventCoordinator.removeIcsSubscription(any()) } returns Unit

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onDeleteSubscription(42L, "Removed", "Undo")
        advanceUntilIdle()
        viewModel.onDeleteSubscription(43L, "Removed", "Undo")
        // Drains viewModelScope; the eager-replace commit for 42 must be queued on
        // applicationScope, not fired here.
        advanceUntilIdle()
        coVerify(exactly = 0) { eventCoordinator.removeIcsSubscription(42L) }

        appDispatcher.scheduler.advanceUntilIdle()
        coVerify(exactly = 1) { eventCoordinator.removeIcsSubscription(42L) }
    }

    @Test
    fun `settle after undo is a no-op`() = runTest {
        buildSubscriptionFlow(listOf(sampleSubscription(42L)))
        coEvery { eventCoordinator.removeIcsSubscription(any()) } returns Unit

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onDeleteSubscription(
            subscriptionId = 42L,
            removedMessage = "Subscription removed",
            undoActionLabel = "Undo"
        )
        advanceUntilIdle()
        viewModel.onUndoSubscriptionDeletion()
        advanceUntilIdle()
        // Material may fire Dismissed after ActionPerformed; settle must no-op.
        viewModel.onSubscriptionDeletionSettled()
        advanceUntilIdle()

        coVerify(exactly = 0) { eventCoordinator.removeIcsSubscription(any()) }
    }

    @Test
    fun `ViewModel destruction commits any pending subscription deletion`() = runTest {
        // The v23.7.8 user report: swipe a subscription, then exit the Activity (back twice,
        // finish(), ViewModel.onCleared) before the snackbar times out. The deferred commit must
        // still fire.
        buildSubscriptionFlow(listOf(sampleSubscription(42L)))
        coEvery { eventCoordinator.removeIcsSubscription(any()) } returns Unit

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onDeleteSubscription(
            subscriptionId = 42L,
            removedMessage = "Subscription removed",
            undoActionLabel = "Undo"
        )
        advanceUntilIdle()

        // The snackbar's LaunchedEffect coroutine throws CancellationException when the Activity
        // is destroyed, so SnackbarResult.Dismissed never fires; the commit must come from
        // onCleared.
        viewModel.onClearedForTest()
        advanceUntilIdle()
        appDispatcher.scheduler.advanceUntilIdle()

        coVerify(exactly = 1) { eventCoordinator.removeIcsSubscription(42L) }
    }

    @Test
    fun `ViewModel destruction with no pending deletion is a no-op`() = runTest {
        buildSubscriptionFlow(emptyList())
        coEvery { eventCoordinator.removeIcsSubscription(any()) } returns Unit

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onClearedForTest()
        advanceUntilIdle()
        appDispatcher.scheduler.advanceUntilIdle()

        coVerify(exactly = 0) { eventCoordinator.removeIcsSubscription(any()) }
    }

    @Test
    fun `ViewModel destruction after undo does not commit`() = runTest {
        // Undo clears the pending state, so ViewModel destruction must not commit a stale value.
        buildSubscriptionFlow(listOf(sampleSubscription(42L)))
        coEvery { eventCoordinator.removeIcsSubscription(any()) } returns Unit

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onDeleteSubscription(42L, "Removed", "Undo")
        advanceUntilIdle()
        viewModel.onUndoSubscriptionDeletion()
        advanceUntilIdle()
        viewModel.onClearedForTest()
        advanceUntilIdle()
        appDispatcher.scheduler.advanceUntilIdle()

        coVerify(exactly = 0) { eventCoordinator.removeIcsSubscription(any()) }
    }

    @Test
    fun `second swipe while pending commits first then stages second`() = runTest {
        buildSubscriptionFlow(
            listOf(sampleSubscription(42L), sampleSubscription(43L))
        )
        coEvery { eventCoordinator.removeIcsSubscription(any()) } returns Unit

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onDeleteSubscription(
            subscriptionId = 42L,
            removedMessage = "Subscription removed",
            undoActionLabel = "Undo"
        )
        advanceUntilIdle()
        viewModel.onDeleteSubscription(
            subscriptionId = 43L,
            removedMessage = "Subscription removed",
            undoActionLabel = "Undo"
        )
        advanceUntilIdle()
        // Eager-replace commit runs on applicationScope.
        appDispatcher.scheduler.advanceUntilIdle()

        // The first (42) is committed; the second (43) is staged.
        coVerify(exactly = 1) { eventCoordinator.removeIcsSubscription(42L) }
        assertEquals(43L, viewModel.uiState.value.pendingSubscriptionDeletionId)
    }

    @Test
    fun `pending clears if underlying flow removes the pending id mid-window`() = runTest {
        val raw = buildSubscriptionFlow(
            listOf(sampleSubscription(42L), sampleSubscription(43L))
        )
        coEvery { eventCoordinator.removeIcsSubscription(any()) } returns Unit

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onDeleteSubscription(
            subscriptionId = 42L,
            removedMessage = "Subscription removed",
            undoActionLabel = "Undo"
        )
        advanceUntilIdle()
        // Something else, such as a server-side delete, removes 42 from the underlying flow.
        raw.value = listOf(sampleSubscription(43L))
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.pendingSubscriptionDeletionId)

        // A later settle is a no-op.
        viewModel.onSubscriptionDeletionSettled()
        advanceUntilIdle()
        coVerify(exactly = 0) { eventCoordinator.removeIcsSubscription(any()) }
    }

    @Test
    fun `onToggleSubscription enables subscription`() = runTest {
        coEvery { eventCoordinator.setIcsSubscriptionEnabled(any(), any()) } returns Unit

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleSubscription(subscriptionId = 1L, enabled = true)
        advanceUntilIdle()
        // Feed mutations run on applicationScope; drain its scheduler to observe.
        appDispatcher.scheduler.advanceUntilIdle()

        coVerify { eventCoordinator.setIcsSubscriptionEnabled(1L, true) }
    }

    @Test
    fun `onToggleSubscription disables subscription`() = runTest {
        coEvery { eventCoordinator.setIcsSubscriptionEnabled(any(), any()) } returns Unit

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleSubscription(subscriptionId = 1L, enabled = false)
        advanceUntilIdle()
        appDispatcher.scheduler.advanceUntilIdle()

        coVerify { eventCoordinator.setIcsSubscriptionEnabled(1L, false) }
    }

    @Test
    fun `onSyncAllSubscriptions sets subscriptionSyncing during sync`() = runTest {
        val syncCount = IcsSubscriptionRepository.SyncCount(added = 5, updated = 2, deleted = 1)
        coEvery { eventCoordinator.forceRefreshAllIcsSubscriptions() } coAnswers {
            delay(100) // async work
            listOf(IcsSubscriptionRepository.SyncResult.Success(syncCount))
        }

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onSyncAllSubscriptions()

        // Advances the scheduler enough for the coroutine to start and set the flag.
        testScheduler.advanceTimeBy(10)
        testScheduler.runCurrent()

        assertTrue(viewModel.subscriptionSyncing.value)

        advanceUntilIdle()

        // Cleared after completion.
        assertEquals(false, viewModel.subscriptionSyncing.value)
    }

    @Test
    fun `onSyncAllSubscriptions calls eventCoordinator`() = runTest {
        val syncCount = IcsSubscriptionRepository.SyncCount(added = 10, updated = 0, deleted = 0)
        coEvery { eventCoordinator.forceRefreshAllIcsSubscriptions() } returns
            listOf(IcsSubscriptionRepository.SyncResult.Success(syncCount))

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onSyncAllSubscriptions()
        advanceUntilIdle()

        coVerify { eventCoordinator.forceRefreshAllIcsSubscriptions() }
    }

    @Test
    fun `onSyncAllSubscriptions handles mixed results`() = runTest {
        val successResult = IcsSubscriptionRepository.SyncResult.Success(
            IcsSubscriptionRepository.SyncCount(added = 5, updated = 0, deleted = 0)
        )
        val errorResult = IcsSubscriptionRepository.SyncResult.Error("Network error")
        coEvery { eventCoordinator.forceRefreshAllIcsSubscriptions() } returns
            listOf(successResult, errorResult)

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onSyncAllSubscriptions()
        advanceUntilIdle()

        coVerify { eventCoordinator.forceRefreshAllIcsSubscriptions() }
        assertEquals(false, viewModel.subscriptionSyncing.value)
    }

    @Test
    fun `onSyncAllSubscriptions handles exception`() = runTest {
        coEvery { eventCoordinator.forceRefreshAllIcsSubscriptions() } throws
            RuntimeException("Unexpected error")

        val viewModel = createViewModel()
        advanceUntilIdle()

        // The exception doesn't reach the caller.
        viewModel.onSyncAllSubscriptions()
        advanceUntilIdle()

        // subscriptionSyncing is reset even after the error.
        assertEquals(false, viewModel.subscriptionSyncing.value)
    }

    @Test
    fun `onRefreshSubscription calls eventCoordinator with correct id`() = runTest {
        val syncCount = IcsSubscriptionRepository.SyncCount(added = 0, updated = 5, deleted = 0)
        coEvery { eventCoordinator.refreshIcsSubscription(any()) } returns
            IcsSubscriptionRepository.SyncResult.Success(syncCount)

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onRefreshSubscription(subscriptionId = 123L)
        advanceUntilIdle()

        coVerify { eventCoordinator.refreshIcsSubscription(123L) }
    }

    @Test
    fun `onUpdateSubscription updates name, color, and interval`() = runTest {
        coEvery { eventCoordinator.updateIcsSubscriptionSettings(any(), any(), any(), any()) } returns Unit

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onUpdateSubscription(
            subscriptionId = 1L,
            name = "New Name",
            color = 0xFF00FF00.toInt(),
            syncIntervalHours = 12
        )
        advanceUntilIdle()
        // Feed mutations run on applicationScope; drain its scheduler to observe.
        appDispatcher.scheduler.advanceUntilIdle()

        coVerify {
            eventCoordinator.updateIcsSubscriptionSettings(
                1L,
                "New Name",
                0xFF00FF00.toInt(),
                12
            )
        }
    }

    @Test
    fun `subscriptions list updates when subscription is added`() = runTest {
        val subscriptionsFlow = MutableStateFlow<List<IcsSubscription>>(emptyList())
        every { eventCoordinator.getAllIcsSubscriptions() } returns subscriptionsFlow

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.subscriptions.test {
            assertTrue(expectMostRecentItem().isEmpty())
        }

        val newSubscription = IcsSubscription(
            id = 1L,
            url = "https://example.com/cal.ics",
            name = "New Calendar",
            color = 0xFF2196F3.toInt(),
            calendarId = 10L
        )
        subscriptionsFlow.value = listOf(newSubscription)
        advanceUntilIdle()

        viewModel.subscriptions.test {
            assertEquals(1, expectMostRecentItem().size)
        }
    }

    @Test
    fun `subscriptions list updates when subscription is removed`() = runTest {
        val testSubscription = IcsSubscription(
            id = 1L,
            url = "https://example.com/cal.ics",
            name = "Test Calendar",
            color = 0xFF2196F3.toInt(),
            calendarId = 10L
        )
        val subscriptionsFlow = MutableStateFlow(listOf(testSubscription))
        every { eventCoordinator.getAllIcsSubscriptions() } returns subscriptionsFlow

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.subscriptions.test {
            assertEquals(1, expectMostRecentItem().size)
        }

        subscriptionsFlow.value = emptyList()
        advanceUntilIdle()

        viewModel.subscriptions.test {
            assertTrue(expectMostRecentItem().isEmpty())
        }
    }

    @Test
    fun `subscription with error displays error state`() = runTest {
        val subscriptionWithError = IcsSubscription(
            id = 1L,
            url = "https://example.com/broken.ics",
            name = "Broken Calendar",
            color = 0xFFFF0000.toInt(),
            calendarId = 10L,
            lastError = "HTTP 404 Not Found"
        )
        every { eventCoordinator.getAllIcsSubscriptions() } returns flowOf(listOf(subscriptionWithError))

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.subscriptions.test {
            val subscriptions = expectMostRecentItem()
            assertEquals(1, subscriptions.size)
            assertTrue(subscriptions[0].hasError())
            assertEquals("HTTP 404 Not Found", subscriptions[0].lastError)
        }
    }

    @Test
    fun `disabled subscription is included in list`() = runTest {
        val disabledSubscription = IcsSubscription(
            id = 1L,
            url = "https://example.com/cal.ics",
            name = "Disabled Calendar",
            color = 0xFF9E9E9E.toInt(),
            calendarId = 10L,
            enabled = false
        )
        every { eventCoordinator.getAllIcsSubscriptions() } returns flowOf(listOf(disabledSubscription))

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.subscriptions.test {
            val subscriptions = expectMostRecentItem()
            assertEquals(1, subscriptions.size)
            assertEquals(false, subscriptions[0].enabled)
        }
    }

    @Test
    fun `multiple subscriptions are loaded correctly`() = runTest {
        val subscriptions = listOf(
            IcsSubscription(
                id = 1L, url = "https://example.com/cal1.ics",
                name = "Calendar 1", color = 0xFF2196F3.toInt(), calendarId = 10L
            ),
            IcsSubscription(
                id = 2L, url = "https://example.com/cal2.ics",
                name = "Calendar 2", color = 0xFF4CAF50.toInt(), calendarId = 11L
            ),
            IcsSubscription(
                id = 3L, url = "https://example.com/cal3.ics",
                name = "Calendar 3", color = 0xFFFF9800.toInt(), calendarId = 12L
            )
        )
        every { eventCoordinator.getAllIcsSubscriptions() } returns flowOf(subscriptions)

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.subscriptions.test {
            val result = expectMostRecentItem()
            assertEquals(3, result.size)
            assertEquals("Calendar 1", result[0].name)
            assertEquals("Calendar 2", result[1].name)
            assertEquals("Calendar 3", result[2].name)
        }
    }

    // ==================== Sync Logs Tests ====================

    @Test
    fun `loadSyncLogs populates sync logs`() = runTest {
        val testLogs = listOf(
            SyncLog(
                id = 1L,
                timestamp = System.currentTimeMillis(),
                calendarId = 1L,
                action = "PULL",
                result = "SUCCESS"
            )
        )
        syncLogsFlow.value = testLogs

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.loadSyncLogs()
        advanceUntilIdle()

        viewModel.syncLogs.test {
            val logs = expectMostRecentItem()
            assertEquals(1, logs.size)
            assertEquals("PULL", logs[0].action)
        }
    }

    // ==================== Flow Integration Tests ====================

    @Test
    fun `calendars flow updates state`() = runTest {
        calendarsFlow.value = testCalendars.take(2)

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(2, viewModel.calendars.value.size)

        calendarsFlow.value = testCalendars
        advanceUntilIdle()

        assertEquals(3, viewModel.calendars.value.size)
    }

    // ==================== Preferences Tests ====================

    @Test
    fun `setShowEventEmojis calls dataStore`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.setShowEventEmojis(true)
        advanceUntilIdle()

        coVerify { dataStore.setShowEventEmojis(true) }
        coVerify { widgetUpdateManager.updateAllWidgets("event_emojis_changed") }
    }

    @Test
    fun `setShowEventEmojis can be toggled off`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.setShowEventEmojis(false)
        advanceUntilIdle()

        coVerify { dataStore.setShowEventEmojis(false) }
        coVerify { widgetUpdateManager.updateAllWidgets("event_emojis_changed") }
    }

    @Test
    fun `setTimeFormat calls dataStore with format string`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.setTimeFormat("24h")
        advanceUntilIdle()

        coVerify { dataStore.setTimeFormat("24h") }
    }

    @Test
    fun `setTimeFormat accepts various formats`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.setTimeFormat("12h")
        advanceUntilIdle()
        coVerify { dataStore.setTimeFormat("12h") }

        viewModel.setTimeFormat("system")
        advanceUntilIdle()
        coVerify { dataStore.setTimeFormat("system") }
    }

    @Test
    fun `setWidgetMaxEventsPerDay saves preference and triggers widget update`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.setWidgetMaxEventsPerDay(10)
        advanceUntilIdle()

        coVerify { dataStore.setWidgetMaxEventsPerDay(10) }
        coVerify { widgetUpdateManager.updateAllWidgets("widget_max_events_changed") }
    }

    @Test
    fun `setFirstDayOfWeek calls dataStore and refreshes widgets`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.setFirstDayOfWeek(java.util.Calendar.MONDAY)
        advanceUntilIdle()

        coVerify { dataStore.setFirstDayOfWeek(java.util.Calendar.MONDAY) }
        // The month and week widgets lay out from the first day of the week, so the change must
        // reach them now, not at the next periodic update.
        coVerify { widgetUpdateManager.updateAllWidgets(any()) }
    }

    @Test
    fun `setFirstDayOfWeek accepts sunday`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.setFirstDayOfWeek(java.util.Calendar.SUNDAY)
        advanceUntilIdle()

        coVerify { dataStore.setFirstDayOfWeek(java.util.Calendar.SUNDAY) }
    }

    @Test
    fun `setShowWeekNumbers saves preference and refreshes widgets`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.setShowWeekNumbers(true)
        advanceUntilIdle()

        coVerify { dataStore.setShowWeekNumbers(true) }
        // The month widget's week-number gutter is driven by this preference, so the toggle must
        // refresh the widgets immediately, not on the next periodic tick.
        coVerify { widgetUpdateManager.updateAllWidgets(any()) }
    }

    @Test
    fun `onDefaultEventDurationChange calls userPreferences`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onDefaultEventDurationChange(30) // 30 minutes
        advanceUntilIdle()

        coVerify { userPreferences.setDefaultEventDuration(30) }
    }

    @Test
    fun `onDefaultEventDurationChange accepts various durations`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onDefaultEventDurationChange(60) // 1 hour
        advanceUntilIdle()
        coVerify { userPreferences.setDefaultEventDuration(60) }

        viewModel.onDefaultEventDurationChange(120) // 2 hours
        advanceUntilIdle()
        coVerify { userPreferences.setDefaultEventDuration(120) }
    }

    // ==================== Contact Birthdays Tests ====================

    @Test
    fun `onContactBirthdaysColorChange updates color via eventCoordinator`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        val newColor = 0xFFE91E63.toInt() // Pink
        viewModel.onContactBirthdaysColorChange(newColor)
        advanceUntilIdle()

        coVerify { eventCoordinator.updateContactBirthdaysColor(newColor) }
    }

    @Test
    fun `onContactBirthdaysReminderChange calls dataStore`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onContactBirthdaysReminderChange(1440) // 1 day before
        advanceUntilIdle()

        coVerify { dataStore.setBirthdayReminder(1440) }
    }

    @Test
    fun `onContactBirthdaysReminderChange accepts various reminder times`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onContactBirthdaysReminderChange(0) // At time of event
        advanceUntilIdle()
        coVerify { dataStore.setBirthdayReminder(0) }

        viewModel.onContactBirthdaysReminderChange(10080) // 1 week before
        advanceUntilIdle()
        coVerify { dataStore.setBirthdayReminder(10080) }
    }

    @Test
    fun `onToggleContactBirthdays enable triggers sync via onEnabled`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleContactBirthdays(true)
        advanceUntilIdle()

        verify { contactEventManager.onBirthdaysEnabled() }
    }

    @Test
    fun `onToggleContactBirthdays enable calls syncContactBirthdays in-process`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleContactBirthdays(true)
        advanceUntilIdle()

        coVerify { eventCoordinator.syncContactBirthdays() }
    }

    @Test
    fun `onToggleContactBirthdays disable calls onDisabled`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleContactBirthdays(false)
        advanceUntilIdle()

        verify { contactEventManager.onBirthdaysDisabled() }
    }

    // ==================== Contact Anniversaries Tests ====================

    @Test
    fun `onToggleContactAnniversaries enable creates calendar and calls manager`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleContactAnniversaries(true)
        advanceUntilIdle()

        coVerify { eventCoordinator.enableContactAnniversaries(any()) }
        coVerify { dataStore.setContactAnniversariesEnabled(true) }
        verify { contactEventManager.onAnniversariesEnabled() }
    }

    @Test
    fun `onToggleContactAnniversaries enable calls syncContactAnniversaries in-process`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleContactAnniversaries(true)
        advanceUntilIdle()

        coVerify { eventCoordinator.syncContactAnniversaries() }
    }

    @Test
    fun `onToggleContactAnniversaries disable removes calendar and calls manager`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleContactAnniversaries(false)
        advanceUntilIdle()

        coVerify { dataStore.setContactAnniversariesEnabled(false) }
        coVerify { dataStore.setContactAnniversariesLastSync(0L) }
        verify { contactEventManager.onAnniversariesDisabled() }
        coVerify { eventCoordinator.disableContactAnniversaries() }
    }

    @Test
    fun `onContactAnniversariesColorChange updates color via coordinator`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        val newColor = 0xFFE91E63.toInt()
        viewModel.onContactAnniversariesColorChange(newColor)
        advanceUntilIdle()

        coVerify { eventCoordinator.updateContactAnniversariesColor(newColor) }
    }

    @Test
    fun `onContactAnniversariesReminderChange updates DataStore`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onContactAnniversariesReminderChange(1440)
        advanceUntilIdle()

        coVerify { dataStore.setAnniversaryReminder(1440) }
    }

    // ==================== Reminder-change immediate-sync propagation ====================

    @Test
    fun `onContactBirthdaysReminderChange triggers syncContactBirthdays when enabled`() = runTest {
        contactBirthdaysEnabledFlow.value = true
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onContactBirthdaysReminderChange(30)
        advanceUntilIdle()

        coVerify { dataStore.setBirthdayReminder(30) }
        coVerify { eventCoordinator.syncContactBirthdays() }
    }

    @Test
    fun `onContactBirthdaysReminderChange does not sync when feature disabled`() = runTest {
        contactBirthdaysEnabledFlow.value = false
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onContactBirthdaysReminderChange(30)
        advanceUntilIdle()

        coVerify { dataStore.setBirthdayReminder(30) }
        coVerify(exactly = 0) { eventCoordinator.syncContactBirthdays() }
    }

    @Test
    fun `onContactAnniversariesReminderChange triggers syncContactAnniversaries when enabled`() = runTest {
        contactAnniversariesEnabledFlow.value = true
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onContactAnniversariesReminderChange(60)
        advanceUntilIdle()

        coVerify { dataStore.setAnniversaryReminder(60) }
        coVerify { eventCoordinator.syncContactAnniversaries() }
    }

    @Test
    fun `onContactAnniversariesReminderChange does not sync when feature disabled`() = runTest {
        contactAnniversariesEnabledFlow.value = false
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onContactAnniversariesReminderChange(60)
        advanceUntilIdle()

        coVerify { dataStore.setAnniversaryReminder(60) }
        coVerify(exactly = 0) { eventCoordinator.syncContactAnniversaries() }
    }

    @Test
    fun `rapid onContactBirthdaysReminderChange calls cancel prior in-flight sync`() = runTest {
        contactBirthdaysEnabledFlow.value = true
        // A slow sync, so an in-flight first call would still be running when the second arrives.
        coEvery { eventCoordinator.syncContactBirthdays() } coAnswers {
            delay(1_000L)
            ContactEventSyncResult.Success(0, 0, 0)
        }

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onContactBirthdaysReminderChange(30)
        viewModel.onContactBirthdaysReminderChange(60)
        advanceUntilIdle()

        // The first coroutine is queued on StandardTestDispatcher and cancelled by the second call
        // before it runs, so only the latest value is persisted and one sync call fires.
        coVerify(exactly = 0) { dataStore.setBirthdayReminder(30) }
        coVerify(exactly = 1) { dataStore.setBirthdayReminder(60) }
        coVerify(exactly = 1) { eventCoordinator.syncContactBirthdays() }
    }

    // ==================== UI Sheet State Tests ====================

    @Test
    fun `showICloudSignInSheet sets state to true`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.showICloudSignInSheet()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.showICloudSignInSheet)
    }

    @Test
    fun `hideICloudSignInSheet sets state to false`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.showICloudSignInSheet()
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.showICloudSignInSheet)

        viewModel.hideICloudSignInSheet()
        advanceUntilIdle()

        assertEquals(false, viewModel.uiState.value.showICloudSignInSheet)
    }

    @Test
    fun `showSnackbar sets snackbar message`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.showSnackbar("Test message")
        advanceUntilIdle()

        assertEquals("Test message", viewModel.uiState.value.pendingSnackbarMessage)
    }

    @Test
    fun `clearSnackbar removes snackbar message`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.showSnackbar("Test message")
        advanceUntilIdle()
        assertEquals("Test message", viewModel.uiState.value.pendingSnackbarMessage)

        viewModel.clearSnackbar()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.pendingSnackbarMessage)
    }

    // ==================== Account Connected Sheet Tests ====================

    @Test
    fun `showAccountConnectedSheet sets state correctly`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.showAccountConnectedSheet("iCloud", "test@icloud.com", 5)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.showAccountConnectedSheet)
        assertEquals("iCloud", state.connectedProviderName)
        assertEquals("test@icloud.com", state.connectedEmail)
        assertEquals(5, state.connectedCalendarCount)
    }

    @Test
    fun `hideAccountConnectedSheet clears state`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.showAccountConnectedSheet("iCloud", "test@icloud.com", 5)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.showAccountConnectedSheet)

        viewModel.hideAccountConnectedSheet()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(false, state.showAccountConnectedSheet)
        assertEquals("", state.connectedProviderName)
        assertEquals("", state.connectedEmail)
        assertEquals(0, state.connectedCalendarCount)
    }

    @Test
    fun `onAccountConnectedDone sets pendingFinishActivity`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.showAccountConnectedSheet("iCloud", "test@icloud.com", 5)
        advanceUntilIdle()

        viewModel.onAccountConnectedDone()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(false, state.showAccountConnectedSheet)
        assertTrue(state.pendingFinishActivity)
    }

    @Test
    fun `onSignIn shows success sheet when not in initial setup`() = runTest {
        coEvery { discoveryService.discoverAndCreateAccount(any(), any()) } returns DiscoveryResult.Success(
            account = testDbAccount,
            calendars = testCalendars
        )
        coEvery { accountRepository.saveCredentials(any(), any()) } returns true

        val viewModel = createViewModel()
        advanceUntilIdle()

        // Not in initial setup mode (the default).
        viewModel.onAppleIdChange("test@icloud.com")
        viewModel.onPasswordChange("xxxx-xxxx-xxxx-xxxx")
        advanceUntilIdle()

        viewModel.onSignIn()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.showAccountConnectedSheet)
        assertEquals("iCloud", state.connectedProviderName)
        assertEquals(3, state.connectedCalendarCount)
        assertEquals(false, state.pendingFinishActivity)
    }

    @Test
    fun `onSignIn skips success sheet on the onboarding iCloud route`() = runTest {
        coEvery { discoveryService.discoverAndCreateAccount(any(), any()) } returns DiscoveryResult.Success(
            account = testDbAccount,
            calendars = testCalendars
        )
        coEvery { accountRepository.saveCredentials(any(), any()) } returns true

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.applyOnboardingRoute(OnboardingRoute.ICLOUD)
        viewModel.onAppleIdChange("test@icloud.com")
        viewModel.onPasswordChange("xxxx-xxxx-xxxx-xxxx")
        advanceUntilIdle()

        viewModel.onSignIn()
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertEquals(false, state.showAccountConnectedSheet)
        assertTrue(state.pendingFinishActivity)
    }

    // ==================== Onboarding routes ====================

    @Test
    fun `the onboarding iCloud route opens the sign-in and Cancel returns to the calendar`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.applyOnboardingRoute(OnboardingRoute.ICLOUD)
        assertTrue(viewModel.uiState.value.showICloudSignInSheet)

        viewModel.hideICloudSignInSheet()

        assertFalse(viewModel.uiState.value.showICloudSignInSheet)
        assertTrue(viewModel.uiState.value.pendingFinishActivity)
    }

    @Test
    fun `the onboarding CalDAV route opens the sign-in and Cancel returns to the calendar`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.applyOnboardingRoute(OnboardingRoute.CALDAV)
        assertTrue(viewModel.uiState.value.showCalDavSignInSheet)

        viewModel.hideCalDavSignInSheet()

        assertFalse(viewModel.uiState.value.showCalDavSignInSheet)
        assertTrue(viewModel.uiState.value.pendingFinishActivity)
    }

    @Test
    fun `cancelling a sign-in opened from Settings stays in Settings`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.showICloudSignInSheet()
        viewModel.hideICloudSignInSheet()
        viewModel.showCalDavSignInSheet()
        viewModel.hideCalDavSignInSheet()

        assertFalse(viewModel.uiState.value.pendingFinishActivity)
    }

    @Test
    fun `an onboarding route is applied once per view model, so a rotation does not reopen it`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.applyOnboardingRoute(OnboardingRoute.CALDAV)
        viewModel.hideAccountConnectedSheet()
        viewModel.hideCalDavSignInSheet()
        // The activity is recreated with the same intent; the view model is kept.
        viewModel.applyOnboardingRoute(OnboardingRoute.CALDAV)

        assertFalse(viewModel.uiState.value.showCalDavSignInSheet)
        assertFalse(viewModel.uiState.value.pendingFinishActivity)
    }

    @Test
    fun `Add another on the connected sheet ends the onboarding route`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.applyOnboardingRoute(OnboardingRoute.CALDAV)
        viewModel.hideAccountConnectedSheet()
        viewModel.applyOnboardingRoute(OnboardingRoute.CALDAV)
        viewModel.showCalDavSignInSheet()
        viewModel.hideCalDavSignInSheet()

        assertFalse(viewModel.uiState.value.pendingFinishActivity)
    }

    @Test
    fun `after Add another an iCloud success shows the connected sheet`() = runTest {
        coEvery { discoveryService.discoverAndCreateAccount(any(), any()) } returns DiscoveryResult.Success(
            account = testDbAccount,
            calendars = testCalendars
        )
        coEvery { accountRepository.saveCredentials(any(), any()) } returns true
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.applyOnboardingRoute(OnboardingRoute.CALDAV)
        viewModel.hideAccountConnectedSheet()
        viewModel.onAppleIdChange("test@icloud.com")
        viewModel.onPasswordChange("xxxx-xxxx-xxxx-xxxx")
        viewModel.onSignIn()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.showAccountConnectedSheet)
        assertFalse(viewModel.uiState.value.pendingFinishActivity)
    }

    @Test
    fun `a new view model after process death applies the route again`() = runTest {
        val first = createViewModel()
        advanceUntilIdle()
        first.applyOnboardingRoute(OnboardingRoute.ICLOUD)

        val afterProcessDeath = createViewModel()
        advanceUntilIdle()
        afterProcessDeath.applyOnboardingRoute(OnboardingRoute.ICLOUD)

        assertTrue(afterProcessDeath.uiState.value.showICloudSignInSheet)
    }

    @Test
    fun `closing the iCloud sheet while it connects on the onboarding route lets the sign-in finish`() = runTest {
        coEvery { discoveryService.discoverAndCreateAccount(any(), any()) } coAnswers { awaitCancellation() }
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.applyOnboardingRoute(OnboardingRoute.ICLOUD)
        viewModel.onAppleIdChange("test@icloud.com")
        viewModel.onPasswordChange("xxxx-xxxx-xxxx-xxxx")
        viewModel.onSignIn()
        // runCurrent, not advanceUntilIdle: skipping virtual time would hit the discovery timeout.
        runCurrent()
        assertEquals(ICloudConnectionState.Connecting, viewModel.uiState.value.iCloudState)

        viewModel.hideICloudSignInSheet()

        // Finishing now would clear the view model and cancel the sign-in mid-write.
        assertFalse(viewModel.uiState.value.pendingFinishActivity)
    }

    @Test
    fun `closing the CalDAV sheet while it discovers on the onboarding route lets discovery finish`() = runTest {
        coEvery { calDavDiscoveryService.isDisplayNameAvailable(any()) } returns true
        coEvery { calDavDiscoveryService.discoverCalendars(any(), any(), any(), any()) } coAnswers {
            awaitCancellation()
        }
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.applyOnboardingRoute(OnboardingRoute.CALDAV)
        viewModel.onCalDavServerUrlChange("https://nextcloud.example.com")
        viewModel.onCalDavUsernameChange("user")
        viewModel.onCalDavPasswordChange("password123")
        advanceUntilIdle()
        viewModel.onCalDavDiscover()
        // runCurrent, not advanceUntilIdle: skipping virtual time would hit the discovery timeout.
        runCurrent()
        assertTrue(viewModel.uiState.value.calDavState is CalDavConnectionState.Discovering)

        viewModel.hideCalDavSignInSheet()

        assertFalse(viewModel.uiState.value.pendingFinishActivity)
    }

    @Test
    fun `a CalDAV sign-in on the onboarding route shows the connected sheet and Done returns`() = runTest {
        coEvery { calDavDiscoveryService.isDisplayNameAvailable(any()) } returns true
        coEvery { calDavDiscoveryService.discoverCalendars(any(), any(), any(), any()) } returns
            DiscoveryResult.CalendarsFound(
                serverUrl = "https://nextcloud.example.com",
                username = "user",
                calendarHomeUrl = "https://nextcloud.example.com/remote.php/dav/calendars/user/",
                principalUrl = "https://nextcloud.example.com/remote.php/dav/principals/users/user/",
                calendars = listOf(
                    DiscoveredCalendar(href = "/remote.php/dav/calendars/user/personal/", displayName = "Personal", color = 0)
                )
            )
        coEvery {
            calDavDiscoveryService.createAccountWithSelectedCalendars(any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns DiscoveryResult.Success(
            account = Account(id = 42L, provider = AccountProvider.CALDAV, email = "user"),
            calendars = emptyList()
        )
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.applyOnboardingRoute(OnboardingRoute.CALDAV)
        viewModel.onCalDavServerUrlChange("https://nextcloud.example.com")
        viewModel.onCalDavUsernameChange("user")
        viewModel.onCalDavPasswordChange("password123")
        advanceUntilIdle()
        viewModel.onCalDavDiscover()
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.showAccountConnectedSheet)
        assertFalse(viewModel.uiState.value.pendingFinishActivity)

        viewModel.onAccountConnectedDone()
        assertTrue(viewModel.uiState.value.pendingFinishActivity)
    }

    @Test
    fun `a route the user left stays left after process death`() = runTest {
        val handle = androidx.lifecycle.SavedStateHandle()
        val first = createViewModel(handle)
        advanceUntilIdle()
        first.applyOnboardingRoute(OnboardingRoute.CALDAV)
        first.hideAccountConnectedSheet()

        val afterProcessDeath = createViewModel(handle)
        advanceUntilIdle()
        afterProcessDeath.applyOnboardingRoute(OnboardingRoute.CALDAV)

        assertFalse(afterProcessDeath.uiState.value.showCalDavSignInSheet)
    }

    // ==================== Device calendars after Android settings ====================

    @Test
    fun `coming back from Android settings with access turns device calendars on once`() = runTest {
        permissionChecker.calendarRead = false
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.markDeviceCalendarsPendingSettings()
        // The resume right after the refused request, before the user reaches Android settings.
        viewModel.refreshCalendarPermission()
        advanceUntilIdle()
        coVerify(exactly = 0) { dataStore.setDeviceCalendarsEnabled(true) }

        permissionChecker.calendarRead = true
        viewModel.refreshCalendarPermission()
        advanceUntilIdle()
        viewModel.refreshCalendarPermission()
        advanceUntilIdle()

        coVerify(exactly = 1) { dataStore.setDeviceCalendarsEnabled(true) }
        verify(exactly = 1) { calendarProviderManager.onEnabled() }
    }

    @Test
    fun `without a pending return a granted refresh does not turn device calendars on`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.refreshCalendarPermission()
        advanceUntilIdle()

        coVerify(exactly = 0) { dataStore.setDeviceCalendarsEnabled(true) }
    }

    @Test
    fun `the pending return survives process death`() = runTest {
        permissionChecker.calendarRead = false
        val handle = androidx.lifecycle.SavedStateHandle()
        createViewModel(handle).markDeviceCalendarsPendingSettings()
        advanceUntilIdle()

        permissionChecker.calendarRead = true
        val afterProcessDeath = createViewModel(handle)
        advanceUntilIdle()
        afterProcessDeath.refreshCalendarPermission()
        advanceUntilIdle()

        coVerify(exactly = 1) { dataStore.setDeviceCalendarsEnabled(true) }
    }

    // ==================== Edge Cases ====================

    @Test
    fun `handles empty calendar list gracefully`() = runTest {
        calendarsFlow.value = emptyList()

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.calendars.test {
            assertTrue(expectMostRecentItem().isEmpty())
        }
    }

    @Test
    fun `handles null default calendar gracefully`() = runTest {
        defaultCalendarIdFlow.value = null

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.defaultCalendarId.test {
            assertNull(expectMostRecentItem())
        }
    }

    @Test
    fun `handles credentials with whitespace`() = runTest {
        coEvery { discoveryService.discoverAndCreateAccount(any(), any()) } returns DiscoveryResult.Success(
            account = testDbAccount,
            calendars = testCalendars
        )
        coEvery { accountRepository.saveCredentials(any(), any()) } returns true

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onAppleIdChange("  test@icloud.com  ")
        viewModel.onPasswordChange("  xxxx-xxxx-xxxx-xxxx  ")
        advanceUntilIdle()

        viewModel.onSignIn()
        advanceUntilIdle()

        // Discovery gets the trimmed credentials.
        coVerify {
            discoveryService.discoverAndCreateAccount(
                "test@icloud.com",
                "xxxx-xxxx-xxxx-xxxx"
            )
        }
    }

    // ==================== Account-scoped sync after sign-in ====================

    @Test
    fun `iCloud sign-in syncs only new account not all accounts`() = runTest {
        val iCloudAccount = testDbAccount.copy(id = 7L)
        coEvery { discoveryService.discoverAndCreateAccount(any(), any()) } returns DiscoveryResult.Success(
            account = iCloudAccount,
            calendars = testCalendars
        )
        coEvery { accountRepository.saveCredentials(any(), any()) } returns true

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onAppleIdChange("test@icloud.com")
        viewModel.onPasswordChange("xxxx-xxxx-xxxx-xxxx")
        advanceUntilIdle()

        viewModel.onSignIn()
        advanceUntilIdle()

        // Syncs only the new account, never a global sync of all accounts.
        verify { syncScheduler.syncAccount(7L, forceFullSync = true) }
        verify(exactly = 0) { syncScheduler.requestImmediateSync(any()) }
    }

    @Test
    fun `CalDAV account creation syncs only new account not all accounts`() = runTest {
        val calDavAccount = Account(
            id = 42L,
            provider = AccountProvider.CALDAV,
            email = "user@nextcloud.example.com",
            displayName = "Nextcloud",
            principalUrl = "https://nextcloud.example.com/remote.php/dav/principals/users/user/",
            homeSetUrl = "https://nextcloud.example.com/remote.php/dav/calendars/user/"
        )
        val discoveredCalendars = listOf(
            DiscoveredCalendar(
                href = "/remote.php/dav/calendars/user/personal/",
                displayName = "Personal",
                color = 0xFF2196F3.toInt()
            )
        )

        coEvery { calDavDiscoveryService.isDisplayNameAvailable(any()) } returns true

        // Discovery, then account creation.
        coEvery {
            calDavDiscoveryService.discoverCalendars(any(), any(), any(), any())
        } returns DiscoveryResult.CalendarsFound(
            serverUrl = "https://nextcloud.example.com",
            username = "user",
            calendarHomeUrl = "https://nextcloud.example.com/remote.php/dav/calendars/user/",
            principalUrl = "https://nextcloud.example.com/remote.php/dav/principals/users/user/",
            calendars = discoveredCalendars
        )

        coEvery {
            calDavDiscoveryService.createAccountWithSelectedCalendars(
                any(), any(), any(), any(), any(), any(), any(), any()
            )
        } returns DiscoveryResult.Success(
            account = calDavAccount,
            calendars = listOf(
                Calendar(
                    id = 10L,
                    accountId = 42L,
                    caldavUrl = "https://nextcloud.example.com/remote.php/dav/calendars/user/personal/",
                    displayName = "Personal",
                    color = 0xFF2196F3.toInt()
                )
            )
        )

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onCalDavServerUrlChange("https://nextcloud.example.com")
        viewModel.onCalDavDisplayNameChange("Nextcloud")
        viewModel.onCalDavUsernameChange("user")
        viewModel.onCalDavPasswordChange("password123")
        advanceUntilIdle()

        viewModel.onCalDavDiscover()
        advanceUntilIdle()

        // Syncs only the new CalDAV account, never a global sync of all accounts.
        verify { syncScheduler.syncAccount(42L, forceFullSync = true) }
        verify(exactly = 0) { syncScheduler.requestImmediateSync(any()) }
    }

    // ==================== iCloud state stays Connected ====================

    @Test
    fun `iCloud account visible in uiState after CalDAV creation`() = runTest {
        // iCloud is already connected.
        val iCloudAccount = testDbAccount.copy(lastSuccessfulSyncAt = System.currentTimeMillis())
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns listOf(iCloudAccount)
        coEvery { accountRepository.hasCredentials(iCloudAccount.id) } returns true
        iCloudCalendarCountFlow.value = 2

        val viewModel = createViewModel()
        advanceUntilIdle()

        val stateBeforeCalDav = viewModel.uiState.value.iCloudState
        assertTrue(
            "Expected Connected but was $stateBeforeCalDav",
            stateBeforeCalDav is ICloudConnectionState.Connected
        )

        // Then a CalDAV account is created.
        val calDavAccount = Account(
            id = 42L,
            provider = AccountProvider.CALDAV,
            email = "user@nextcloud.example.com",
            displayName = "Nextcloud",
            principalUrl = "https://nextcloud.example.com/remote.php/dav/principals/users/user/",
            homeSetUrl = "https://nextcloud.example.com/remote.php/dav/calendars/user/"
        )
        val discoveredCalendars = listOf(
            DiscoveredCalendar(
                href = "/remote.php/dav/calendars/user/personal/",
                displayName = "Personal",
                color = 0xFF2196F3.toInt()
            )
        )

        coEvery { calDavDiscoveryService.isDisplayNameAvailable(any()) } returns true
        coEvery {
            calDavDiscoveryService.discoverCalendars(any(), any(), any(), any())
        } returns DiscoveryResult.CalendarsFound(
            serverUrl = "https://nextcloud.example.com",
            username = "user",
            calendarHomeUrl = "https://nextcloud.example.com/remote.php/dav/calendars/user/",
            principalUrl = "https://nextcloud.example.com/remote.php/dav/principals/users/user/",
            calendars = discoveredCalendars
        )
        coEvery {
            calDavDiscoveryService.createAccountWithSelectedCalendars(
                any(), any(), any(), any(), any(), any(), any(), any()
            )
        } returns DiscoveryResult.Success(
            account = calDavAccount,
            calendars = emptyList()
        )

        viewModel.onCalDavServerUrlChange("https://nextcloud.example.com")
        viewModel.onCalDavDisplayNameChange("Nextcloud")
        viewModel.onCalDavUsernameChange("user")
        viewModel.onCalDavPasswordChange("password123")
        advanceUntilIdle()

        viewModel.onCalDavDiscover()
        advanceUntilIdle()

        // iCloud is still Connected after the CalDAV creation.
        val stateAfterCalDav = viewModel.uiState.value.iCloudState
        assertTrue(
            "Expected Connected but was $stateAfterCalDav",
            stateAfterCalDav is ICloudConnectionState.Connected
        )
        assertEquals(
            "test@icloud.com",
            (stateAfterCalDav as ICloudConnectionState.Connected).appleId
        )
    }

    @Test
    fun `iCloudState Connected survives early calendar count emission`() = runTest {
        // An iCloud account with credentials.
        val iCloudAccount = testDbAccount.copy(lastSuccessfulSyncAt = System.currentTimeMillis())
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns listOf(iCloudAccount)
        coEvery { accountRepository.hasCredentials(iCloudAccount.id) } returns true

        // The calendar count flow emits a non-zero value at once.
        iCloudCalendarCountFlow.value = 3

        // Init launches both loadInitialState() and observeICloudCalendarCount().
        val viewModel = createViewModel()

        // One step: the count collector runs while the state is still NotConnected and must leave
        // it alone.
        testDispatcher.scheduler.advanceTimeBy(0)

        // loadInitialState() then finishes and sets Connected.
        advanceUntilIdle()

        val state = viewModel.uiState.value.iCloudState
        assertTrue(
            "Expected Connected but was $state",
            state is ICloudConnectionState.Connected
        )
        assertEquals(3, (state as ICloudConnectionState.Connected).calendarCount)
    }

    // ==================== Account Detail Tests ====================

    private val testDetailAccount = Account(
        id = 10L,
        provider = AccountProvider.CALDAV,
        email = "user@example.com",
        displayName = "My CalDAV",
        principalUrl = "https://dav.example.com/principal",
        homeSetUrl = "https://dav.example.com/calendars",
        isEnabled = true,
        lastSuccessfulSyncAt = System.currentTimeMillis() - 60_000,
        consecutiveSyncFailures = 0
    )

    @Test
    fun `observeAccountDetail populates accountDetail in uiState`() = runTest {
        every { accountRepository.getAccountByIdFlow(10L) } returns flowOf(testDetailAccount)
        coEvery { eventCoordinator.getCalendarCountForAccount(10L) } returns 3

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.observeAccountDetail(10L)
        advanceUntilIdle()

        val detail = viewModel.uiState.value.accountDetail
        assertNotNull(detail)
        assertEquals(10L, detail!!.accountId)
        assertEquals("My CalDAV", detail.displayName)
        assertEquals(3, detail.calendarCount)
        assertTrue(detail.isEnabled)
    }

    @Test
    fun `observeAccountDetail sets null for unknown accountId`() = runTest {
        every { accountRepository.getAccountByIdFlow(999L) } returns flowOf(null)

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.observeAccountDetail(999L)
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.accountDetail)
    }

    @Test
    fun `clearAccountDetail resets all detail state`() = runTest {
        every { accountRepository.getAccountByIdFlow(10L) } returns flowOf(testDetailAccount)
        coEvery { eventCoordinator.getCalendarCountForAccount(10L) } returns 3

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.observeAccountDetail(10L)
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.accountDetail)

        viewModel.clearAccountDetail()

        assertNull(viewModel.uiState.value.accountDetail)
        assertEquals(AccountDetailSyncStatus.Idle, viewModel.uiState.value.accountDetailSyncStatus)
        assertEquals(AccountDetailDiscoverStatus.Idle, viewModel.uiState.value.accountDetailDiscoverStatus)
    }

    @Test
    fun `syncAccountNow sets Syncing then Done on success`() = runTest {
        val workId = UUID.randomUUID()
        val syncStatusFlow = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
        every { syncScheduler.syncAccount(10L) } returns workId
        every { syncScheduler.observeSyncStatus(workId) } returns syncStatusFlow
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount
        coEvery { eventCoordinator.getCalendarCountForAccount(10L) } returns 3

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.syncAccountNow(10L)
        advanceUntilIdle()

        assertEquals(AccountDetailSyncStatus.Syncing, viewModel.uiState.value.accountDetailSyncStatus)

        syncStatusFlow.value = SyncStatus.Succeeded()
        advanceUntilIdle()

        val status = viewModel.uiState.value.accountDetailSyncStatus
        assertTrue(status is AccountDetailSyncStatus.Done)
        assertTrue((status as AccountDetailSyncStatus.Done).success)
    }

    @Test
    fun `syncAccountNow sets Done with failure on Failed status`() = runTest {
        val workId = UUID.randomUUID()
        val syncStatusFlow = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
        every { syncScheduler.syncAccount(10L) } returns workId
        every { syncScheduler.observeSyncStatus(workId) } returns syncStatusFlow
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount
        coEvery { eventCoordinator.getCalendarCountForAccount(10L) } returns 3

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.syncAccountNow(10L)
        advanceUntilIdle()

        syncStatusFlow.value = SyncStatus.Failed("Network error")
        advanceUntilIdle()

        val status = viewModel.uiState.value.accountDetailSyncStatus
        assertTrue(status is AccountDetailSyncStatus.Done)
        assertFalse((status as AccountDetailSyncStatus.Done).success)
    }

    @Test
    fun `syncAccountNow also pulls contacts when contact sync is enabled for the account`() = runTest {
        // "Sync now" in the account sheet must cover contacts when contact sync is on; otherwise
        // the manual sync silently skips them until the next periodic tick.
        val workId = UUID.randomUUID()
        val syncStatusFlow = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
        every { syncScheduler.syncAccount(10L) } returns workId
        every { syncScheduler.observeSyncStatus(workId) } returns syncStatusFlow
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount.copy(contactSyncEnabled = true)

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.syncAccountNow(10L)
        advanceUntilIdle()

        // Scoped to this account: a single-account "Sync now" must not re-sweep every other
        // contact-sync login's address books.
        verify { syncScheduler.requestImmediateContactSync(10L) }
    }

    @Test
    fun `syncAccountNow does not pull contacts when contact sync is off for the account`() = runTest {
        val workId = UUID.randomUUID()
        val syncStatusFlow = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
        every { syncScheduler.syncAccount(10L) } returns workId
        every { syncScheduler.observeSyncStatus(workId) } returns syncStatusFlow
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount.copy(contactSyncEnabled = false)

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.syncAccountNow(10L)
        advanceUntilIdle()

        verify(exactly = 0) { syncScheduler.requestImmediateContactSync() }
    }

    @Test
    fun `syncAccountNow does not pull contacts when contacts permission is missing`() = runTest {
        // Even with the flag on, without the contacts grants the pull would only skip and flag,
        // so it isn't kicked (the same gate as the enable path).
        permissionChecker.readContacts = false
        permissionChecker.writeContacts = false
        val workId = UUID.randomUUID()
        val syncStatusFlow = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
        every { syncScheduler.syncAccount(10L) } returns workId
        every { syncScheduler.observeSyncStatus(workId) } returns syncStatusFlow
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount.copy(contactSyncEnabled = true)

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.syncAccountNow(10L)
        advanceUntilIdle()

        verify(exactly = 0) { syncScheduler.requestImmediateContactSync() }
    }

    @Test
    fun `syncAccountNow raises the re-grant banner when contact sync is on but permission is missing`() = runTest {
        // "Sync now" can run for a login whose periodic contact job was never scheduled, so the
        // background worker never raises the banner. It is raised here, as on the enable path,
        // so the user sees why contacts didn't refresh.
        permissionChecker.readContacts = false
        permissionChecker.writeContacts = false
        val workId = UUID.randomUUID()
        val syncStatusFlow = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
        every { syncScheduler.syncAccount(10L) } returns workId
        every { syncScheduler.observeSyncStatus(workId) } returns syncStatusFlow
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount.copy(contactSyncEnabled = true)

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.syncAccountNow(10L)
        advanceUntilIdle()

        coVerify { dataStore.setContactSyncPermissionNeeded(true) }
    }

    @Test
    fun `syncAccountNow clears the re-grant banner when contact sync is on and permission is granted`() = runTest {
        val workId = UUID.randomUUID()
        val syncStatusFlow = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
        every { syncScheduler.syncAccount(10L) } returns workId
        every { syncScheduler.observeSyncStatus(workId) } returns syncStatusFlow
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount.copy(contactSyncEnabled = true)

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.syncAccountNow(10L)
        advanceUntilIdle()

        coVerify { dataStore.setContactSyncPermissionNeeded(false) }
    }

    @Test
    fun `syncAccountNow does not touch the re-grant banner when contact sync is off`() = runTest {
        // A login without contact sync must not flip the contact-sync re-grant flag; the flag
        // belongs to that feature, not to calendar sync.
        val workId = UUID.randomUUID()
        val syncStatusFlow = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
        every { syncScheduler.syncAccount(10L) } returns workId
        every { syncScheduler.observeSyncStatus(workId) } returns syncStatusFlow
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount.copy(contactSyncEnabled = false)

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.syncAccountNow(10L)
        advanceUntilIdle()

        coVerify(exactly = 0) { dataStore.setContactSyncPermissionNeeded(any()) }
    }

    @Test
    fun `toggleAccountEnabled calls setEnabled`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.toggleAccountEnabled(10L, false)
        advanceUntilIdle()

        coVerify { accountRepository.setEnabled(10L, false) }
    }

    @Test
    fun `onToggleContactSync enable routes to repository`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleContactSync(10L, true)
        advanceUntilIdle()

        coVerify { accountRepository.setContactSyncEnabled(10L, true) }
    }

    @Test
    fun `onToggleContactSync disable routes to repository`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleContactSync(10L, false)
        advanceUntilIdle()

        coVerify { accountRepository.setContactSyncEnabled(10L, false) }
    }

    @Test
    fun `onToggleContactSync enable kicks an immediate contact pull and schedules the periodic job`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleContactSync(10L, true)
        advanceUntilIdle()

        // Without the immediate kick, contacts wouldn't sync until the next periodic tick
        // (>= 15 min), and only if periodic work was ever scheduled.
        verify { syncScheduler.requestImmediateContactSync() }
        // The recurring job is ensured too, so it isn't a one-time import.
        verify { syncScheduler.ensureContactSyncScheduled(any()) }
    }

    @Test
    fun `onToggleContactSync enable shows an inline confirmation naming the masked account`() = runTest {
        // The confirmation lives in a sheet-local uiState field, not the snackbar: the
        // SnackbarHost sits in the base window and renders behind the open ModalBottomSheet, so a
        // snackbar only appears after the sheet is dismissed.
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleContactSync(10L, true)
        advanceUntilIdle()

        assertEquals(
            "Syncing contacts for u***@example.com",
            viewModel.uiState.value.contactSyncConfirmation?.message
        )
        // Enabling is benign: the checkmark tone, not a warning.
        assertEquals(
            ContactSyncConfirmation.Tone.POSITIVE,
            viewModel.uiState.value.contactSyncConfirmation?.tone
        )
        // It must not leak into the snackbar channel behind the sheet.
        assertNull(viewModel.uiState.value.pendingSnackbarMessage)
    }

    @Test
    fun `onToggleContactSync disable shows an inline removed confirmation and kicks nothing`() = runTest {
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleContactSync(10L, false)
        advanceUntilIdle()

        verify(exactly = 0) { syncScheduler.requestImmediateContactSync() }
        verify(exactly = 0) { syncScheduler.ensureContactSyncScheduled(any()) }
        assertEquals(
            "Device contacts for u***@example.com removed",
            viewModel.uiState.value.contactSyncConfirmation?.message
        )
        // Removing device contacts is destructive, so it carries the warning tone, not the
        // checkmark enabling shows.
        assertEquals(
            ContactSyncConfirmation.Tone.WARNING,
            viewModel.uiState.value.contactSyncConfirmation?.tone
        )
        assertNull(viewModel.uiState.value.pendingSnackbarMessage)
    }

    @Test
    fun `onToggleContactSync disable kept by a sibling stays a positive-tone confirmation`() = runTest {
        // A same-email sibling still syncs the contacts, so the purge was NOT_ATTEMPTED and
        // nothing was removed; the confirmation must read as benign (positive tone).
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount
        coEvery { accountRepository.setContactSyncEnabled(10L, false) } returns
            org.onekash.kashcal.data.repository.ContactPurgeOutcome.NOT_ATTEMPTED
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleContactSync(10L, false)
        advanceUntilIdle()

        assertEquals(
            ContactSyncConfirmation.Tone.POSITIVE,
            viewModel.uiState.value.contactSyncConfirmation?.tone
        )
    }

    @Test
    fun `clearContactSyncConfirmation resets the inline confirmation`() = runTest {
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleContactSync(10L, false)
        advanceUntilIdle()
        assertNotNull(viewModel.uiState.value.contactSyncConfirmation)

        viewModel.clearContactSyncConfirmation()

        assertNull(viewModel.uiState.value.contactSyncConfirmation)
    }

    @Test
    fun `onToggleContactSync enable without contacts permission persists flag but does not kick sync`() = runTest {
        // The UI gates enabling behind a permission request, but if the VM enable path is reached
        // without read and write the pull would only skip and flag. The flag is persisted, so the
        // re-grant banner shows, but no pull is kicked and no syncing is claimed.
        permissionChecker.readContacts = false
        permissionChecker.writeContacts = false
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleContactSync(10L, true)
        advanceUntilIdle()

        coVerify { accountRepository.setContactSyncEnabled(10L, true) }
        verify(exactly = 0) { syncScheduler.requestImmediateContactSync() }
        verify(exactly = 0) { syncScheduler.ensureContactSyncScheduled(any()) }
        assertNull(viewModel.uiState.value.pendingSnackbarMessage)
        // No "Syncing contacts for…" claim when the pull can't run.
        assertNull(viewModel.uiState.value.contactSyncConfirmation)
    }

    @Test
    fun `onToggleContactSync enable with only write permission does not kick sync`() = runTest {
        // A partial grant (write but not read) can't copy server contacts to the device, so it
        // must not start the pull (contactSyncPermissionGranted).
        permissionChecker.readContacts = false
        permissionChecker.writeContacts = true
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleContactSync(10L, true)
        advanceUntilIdle()

        verify(exactly = 0) { syncScheduler.requestImmediateContactSync() }
        assertNull(viewModel.uiState.value.pendingSnackbarMessage)
    }

    @Test
    fun `hasContactsSyncPermission requires both read and write`() = runTest {
        // The sync toggle needs read and write, since it writes server contacts to the device.
        // Reusing the read-only hasContactsPermission (which gates the birthday and anniversary
        // reads) would let a read-granted, write-denied login turn the toggle on and then never
        // request write, never pull, and show nothing.
        permissionChecker.readContacts = true
        permissionChecker.writeContacts = false
        val viewModel = createViewModel()
        advanceUntilIdle()

        assertTrue(viewModel.hasContactsPermission.value)
        assertFalse(viewModel.hasContactsSyncPermission.value)

        permissionChecker.writeContacts = true
        viewModel.refreshContactsPermission()
        advanceUntilIdle()

        assertTrue(viewModel.hasContactsSyncPermission.value)
    }

    @Test
    fun `onToggleContactSync enable without permission flags the re-grant banner`() = runTest {
        // The re-grant banner reads contactSyncPermissionNeeded. Left to the background worker, a
        // never-scheduled login (manual-only, or older than the feature) would get no feedback,
        // since the worker never runs, so it is flagged at enable time.
        permissionChecker.readContacts = false
        permissionChecker.writeContacts = false
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleContactSync(10L, true)
        advanceUntilIdle()

        coVerify { dataStore.setContactSyncPermissionNeeded(true) }
    }

    @Test
    fun `onToggleContactSync enable with permission clears the re-grant flag`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleContactSync(10L, true)
        advanceUntilIdle()

        coVerify { dataStore.setContactSyncPermissionNeeded(false) }
    }

    @Test
    fun `onToggleContactSync enable on manual-only interval imports once without scheduling periodic`() = runTest {
        // Manual-only is the repository's Long.MAX_VALUE sentinel. As with calendar sync, no
        // periodic contact job is scheduled in that mode, but the one-time pull still fires so
        // enabling has an immediate effect.
        syncIntervalFlow.value = Long.MAX_VALUE
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleContactSync(10L, true)
        advanceUntilIdle()

        verify { syncScheduler.requestImmediateContactSync() }
        verify(exactly = 0) { syncScheduler.ensureContactSyncScheduled(any()) }
    }

    @Test
    fun `renameAccount updates displayName and reloads`() = runTest {
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount
        coEvery { eventCoordinator.getCalendarCountForAccount(10L) } returns 3
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.CALDAV) } returns listOf(testDetailAccount)

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.renameAccount(10L, "New Name")
        advanceUntilIdle()

        coVerify {
            accountRepository.updateAccount(match { it.displayName == "New Name" })
        }
    }

    @Test
    fun `renameAccount rejects empty name`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.renameAccount(10L, "   ")
        advanceUntilIdle()

        // No updateAccount for a blank name.
        coVerify(exactly = 0) { accountRepository.updateAccount(any()) }
    }

    @Test
    fun `changeAccountPassword saves new credentials on success`() = runTest {
        val oldCreds = AccountCredentials(
            username = "user",
            password = "old-pass",
            serverUrl = "https://dav.example.com"
        )
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount
        coEvery { accountRepository.getCredentials(10L) } returns oldCreds
        coEvery { calDavDiscoveryService.refreshCalendars(10L) } returns
            DiscoveryResult.Success(testDetailAccount, emptyList())

        val viewModel = createViewModel()
        advanceUntilIdle()

        var callbackResult: Result<Unit>? = null
        viewModel.changeAccountPassword(10L, "new-pass") { callbackResult = it }
        advanceUntilIdle()

        assertTrue(callbackResult!!.isSuccess)
        coVerify {
            accountRepository.saveCredentials(10L, match { it.password == "new-pass" })
        }
    }

    @Test
    fun `changeAccountPassword reverts credentials on AuthError`() = runTest {
        val oldCreds = AccountCredentials(
            username = "user",
            password = "old-pass",
            serverUrl = "https://dav.example.com"
        )
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount
        coEvery { accountRepository.getCredentials(10L) } returns oldCreds
        coEvery { calDavDiscoveryService.refreshCalendars(10L) } returns
            DiscoveryResult.AuthError("Invalid credentials")

        val viewModel = createViewModel()
        advanceUntilIdle()

        var callbackResult: Result<Unit>? = null
        viewModel.changeAccountPassword(10L, "wrong-pass") { callbackResult = it }
        advanceUntilIdle()

        assertTrue(callbackResult!!.isFailure)
        assertEquals("Invalid password", callbackResult!!.exceptionOrNull()?.message)
        // The new password is saved, then the old one restored.
        coVerify(ordering = Ordering.ORDERED) {
            accountRepository.saveCredentials(10L, match { it.password == "wrong-pass" })
            accountRepository.saveCredentials(10L, match { it.password == "old-pass" })
        }
    }

    @Test
    fun `changeAccountPassword reverts credentials on network Error`() = runTest {
        val oldCreds = AccountCredentials(
            username = "user",
            password = "old-pass",
            serverUrl = "https://dav.example.com"
        )
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount
        coEvery { accountRepository.getCredentials(10L) } returns oldCreds
        coEvery { calDavDiscoveryService.refreshCalendars(10L) } returns
            DiscoveryResult.Error("Connection timeout")

        val viewModel = createViewModel()
        advanceUntilIdle()

        var callbackResult: Result<Unit>? = null
        viewModel.changeAccountPassword(10L, "new-pass") { callbackResult = it }
        advanceUntilIdle()

        assertTrue(callbackResult!!.isFailure)
        assertEquals("Network error, try again", callbackResult!!.exceptionOrNull()?.message)
        // The old credentials are restored.
        coVerify {
            accountRepository.saveCredentials(10L, match { it.password == "old-pass" })
        }
    }

    @Test
    fun `discoverNewCalendars routes to CalDAV service for CALDAV`() = runTest {
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount
        coEvery { eventCoordinator.getCalendarCountForAccount(10L) } returns 3
        coEvery { calDavDiscoveryService.refreshCalendars(10L) } returns
            DiscoveryResult.Success(testDetailAccount, listOf(
                Calendar(id = 1L, accountId = 10L, caldavUrl = "/cal1", displayName = "Cal 1", color = 0xFF0000),
                Calendar(id = 2L, accountId = 10L, caldavUrl = "/cal2", displayName = "Cal 2", color = 0x00FF00),
                Calendar(id = 3L, accountId = 10L, caldavUrl = "/cal3", displayName = "Cal 3", color = 0x0000FF),
                Calendar(id = 4L, accountId = 10L, caldavUrl = "/cal4", displayName = "Cal 4", color = 0xFFFF00),
                Calendar(id = 5L, accountId = 10L, caldavUrl = "/cal5", displayName = "Cal 5", color = 0xFF00FF)
            ))

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.discoverNewCalendars(10L)
        advanceUntilIdle()

        coVerify { calDavDiscoveryService.refreshCalendars(10L) }
        val status = viewModel.uiState.value.accountDetailDiscoverStatus
        assertTrue(status is AccountDetailDiscoverStatus.Done)
        assertEquals(2, (status as AccountDetailDiscoverStatus.Done).newCount)
        assertEquals(5, status.totalCount)

        // New calendars trigger a sync.
        coVerify { syncScheduler.syncAccount(10L) }
    }

    @Test
    fun `discoverNewCalendars does not trigger sync when no new calendars`() = runTest {
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount
        coEvery { eventCoordinator.getCalendarCountForAccount(10L) } returns 3
        coEvery { calDavDiscoveryService.refreshCalendars(10L) } returns
            DiscoveryResult.Success(testDetailAccount, listOf(
                Calendar(id = 1L, accountId = 10L, caldavUrl = "/cal1", displayName = "Cal 1", color = 0xFF0000),
                Calendar(id = 2L, accountId = 10L, caldavUrl = "/cal2", displayName = "Cal 2", color = 0x00FF00),
                Calendar(id = 3L, accountId = 10L, caldavUrl = "/cal3", displayName = "Cal 3", color = 0x0000FF)
            ))

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.discoverNewCalendars(10L)
        advanceUntilIdle()

        val status = viewModel.uiState.value.accountDetailDiscoverStatus
        assertTrue(status is AccountDetailDiscoverStatus.Done)
        assertEquals(0, (status as AccountDetailDiscoverStatus.Done).newCount)

        // No new calendars, no sync.
        coVerify(exactly = 0) { syncScheduler.syncAccount(10L) }
    }

    @Test
    fun `discoverNewCalendars routes to iCloud service for ICLOUD`() = runTest {
        val iCloudAccount = testDetailAccount.copy(id = 1L, provider = AccountProvider.ICLOUD)
        coEvery { accountRepository.getAccountById(1L) } returns iCloudAccount
        coEvery { eventCoordinator.getCalendarCountForAccount(1L) } returns 2
        coEvery { discoveryService.refreshCalendars(1L) } returns
            DiscoveryResult.Success(iCloudAccount, listOf(
                Calendar(id = 1L, accountId = 1L, caldavUrl = "/cal1", displayName = "Cal 1", color = 0xFF0000),
                Calendar(id = 2L, accountId = 1L, caldavUrl = "/cal2", displayName = "Cal 2", color = 0x00FF00),
                Calendar(id = 3L, accountId = 1L, caldavUrl = "/cal3", displayName = "Cal 3", color = 0x0000FF)
            ))

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.discoverNewCalendars(1L)
        advanceUntilIdle()

        coVerify { discoveryService.refreshCalendars(1L) }
        coVerify(exactly = 0) { calDavDiscoveryService.refreshCalendars(any()) }
    }

    @Test
    fun `discoverNewCalendars handles AuthError`() = runTest {
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount
        coEvery { eventCoordinator.getCalendarCountForAccount(10L) } returns 3
        coEvery { calDavDiscoveryService.refreshCalendars(10L) } returns
            DiscoveryResult.AuthError("Token expired")

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.discoverNewCalendars(10L)
        advanceUntilIdle()

        val status = viewModel.uiState.value.accountDetailDiscoverStatus
        assertTrue(status is AccountDetailDiscoverStatus.Error)
        val message = (status as AccountDetailDiscoverStatus.Error).message
        assertTrue(message is UiMessage.Literal && message.text.contains("Authentication failed"))
    }

    @Test
    fun `discoverNewCalendars shows the refused-connection message inline`() = runTest {
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount
        coEvery { eventCoordinator.getCalendarCountForAccount(10L) } returns 3
        coEvery { calDavDiscoveryService.refreshCalendars(10L) } returns
            DiscoveryResult.Error("Could not refresh", reason = DiscoveryErrorReason.INSECURE_CONNECTION_REFUSED)

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.discoverNewCalendars(10L)
        advanceUntilIdle()

        assertEquals(
            AccountDetailDiscoverStatus.Error(UiMessage.ResId(R.string.caldav_error_connection_refused_insecure)),
            viewModel.uiState.value.accountDetailDiscoverStatus
        )
    }

    @Test
    fun `discoverNewCalendars keeps the service's text for other failures`() = runTest {
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount
        coEvery { eventCoordinator.getCalendarCountForAccount(10L) } returns 3
        coEvery { calDavDiscoveryService.refreshCalendars(10L) } returns DiscoveryResult.Error("Server error")

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.discoverNewCalendars(10L)
        advanceUntilIdle()

        assertEquals(
            AccountDetailDiscoverStatus.Error(UiMessage.Literal("Server error")),
            viewModel.uiState.value.accountDetailDiscoverStatus
        )
    }

    @Test
    fun `CalDAV sign-in shows the refused-connection message on the server field`() = runTest {
        coEvery { calDavDiscoveryService.isDisplayNameAvailable(any()) } returns true
        coEvery { calDavDiscoveryService.discoverCalendars(any(), any(), any(), any()) } returns
            DiscoveryResult.Error("CalDAV service not found", reason = DiscoveryErrorReason.INSECURE_CONNECTION_REFUSED)

        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onCalDavServerUrlChange("https://dav.example.test")
        viewModel.onCalDavDisplayNameChange("Work")
        viewModel.onCalDavUsernameChange("user")
        viewModel.onCalDavPasswordChange("password123")
        advanceUntilIdle()

        viewModel.onCalDavDiscover()
        advanceUntilIdle()

        val state = viewModel.uiState.value.calDavState as CalDavConnectionState.NotConnected
        assertEquals(UiMessage.ResId(R.string.caldav_error_connection_refused_insecure), state.error)
        assertEquals(CalDavConnectionState.ErrorField.SERVER, state.errorField)
    }

    // ==================== Device Calendar Refresh Tests ====================

    @Test
    fun `refreshDeviceCalendars does nothing when permission not granted`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        // Only refresh's effect matters, so measure from after init.
        val callsBefore = calendarProviderRepository.getDeviceCalendarsCallCount

        // FakePermissionChecker grants calendar read by default; the device-calendars switch is
        // off here (the relaxed dataStore flow never emits), and that is what stops the refresh.
        viewModel.refreshDeviceCalendars()
        advanceUntilIdle()

        // "Does nothing" means refresh triggers no device-calendar query.
        assertEquals(callsBefore, calendarProviderRepository.getDeviceCalendarsCallCount)
    }

    @Test
    fun `refreshDeviceCalendars does nothing when feature disabled`() = runTest {
        coEvery { dataStore.deviceCalendarsEnabled } returns MutableStateFlow(false)

        val viewModel = createViewModel()
        advanceUntilIdle()

        // Only refresh's effect matters, so measure from after init.
        val callsBefore = calendarProviderRepository.getDeviceCalendarsCallCount

        viewModel.refreshDeviceCalendars()
        advanceUntilIdle()

        // Feature disabled: refresh triggers no device-calendar query.
        assertEquals(callsBefore, calendarProviderRepository.getDeviceCalendarsCallCount)
    }

    // #170: some OEM builds install synced calendars with SYNC_EVENTS=0, so the sync adapter
    // never fills the Events table. Ticking a calendar calls ensureCalendarVisible, which turns the
    // flag on and requests a sync; unticking must not turn it off, since the user only meant "hide
    // from KashCal", not "disable system sync".
    @Test
    fun `onToggleDeviceCalendar enabled calls ensureCalendarVisible`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleDeviceCalendar(calendarId = 42L, enabled = true)
        advanceUntilIdle()

        assertEquals(listOf(42L), calendarProviderRepository.ensureCalendarVisibleCalls)
    }

    @Test
    fun `onToggleDeviceCalendar disabled does not call ensureCalendarVisible`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleDeviceCalendar(calendarId = 42L, enabled = false)
        advanceUntilIdle()

        assertEquals(emptyList<Long>(), calendarProviderRepository.ensureCalendarVisibleCalls)
    }

    @Test
    fun `onToggleDeviceCalendar enabled re-toggles re-run ensureCalendarVisible`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleDeviceCalendar(calendarId = 42L, enabled = true)
        advanceUntilIdle()
        viewModel.onToggleDeviceCalendar(calendarId = 42L, enabled = false)
        advanceUntilIdle()
        viewModel.onToggleDeviceCalendar(calendarId = 42L, enabled = true)
        advanceUntilIdle()

        assertEquals(listOf(42L, 42L), calendarProviderRepository.ensureCalendarVisibleCalls)
    }

    // ==================== Device calendar list, toggles and ICS import ====================

    private fun settingsDeviceCalendar(id: Long) = DeviceCalendar(
        id = id,
        displayName = "Cal $id",
        color = 0,
        accountName = "acct",
        accountType = "LOCAL",
        visible = true,
        accessLevel = 700,
    )

    @Test
    fun `loading device calendars drops enabled ids that no longer exist and lists the rest`() = runTest {
        permissionChecker.calendarRead = true
        coEvery { dataStore.deviceCalendarsEnabled } returns MutableStateFlow(true)
        coEvery { dataStore.getEnabledDeviceCalendarIds() } returns setOf(1L, 99L)
        calendarProviderRepository.calendars = listOf(settingsDeviceCalendar(1L))

        val viewModel = createViewModel()
        advanceUntilIdle()

        coVerify { dataStore.setEnabledDeviceCalendarIds(setOf(1L)) }
        assertEquals(listOf(settingsDeviceCalendar(1L)), viewModel.deviceCalendars.value)
    }

    @Test
    fun `losing calendar permission while loading leaves the device calendar list empty`() = runTest {
        permissionChecker.calendarRead = true
        coEvery { dataStore.deviceCalendarsEnabled } returns MutableStateFlow(true)
        coEvery { dataStore.getEnabledDeviceCalendarIds() } returns emptySet()
        calendarProviderRepository.shouldThrowSecurityException = true

        val viewModel = createViewModel()
        advanceUntilIdle()

        assertEquals(emptyList<DeviceCalendar>(), viewModel.deviceCalendars.value)
        assertTrue(calendarProviderRepository.getDeviceCalendarsCallCount > 0)
    }

    @Test
    fun `ticking a device calendar refreshes device views through the settings-change hook`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleDeviceCalendar(calendarId = 42L, enabled = true)
        advanceUntilIdle()

        coVerify(exactly = 1) { calendarProviderManager.onDeviceCalendarSettingsChanged() }
        coVerify { widgetUpdateManager.updateAllWidgets("device_calendar_selection_changed") }
        verify(exactly = 0) { calendarProviderManager.onEnabled() }
        verify(exactly = 0) { calendarProviderManager.notifyDeviceCalendarChanged() }
    }

    @Test
    fun `changing show declined events refreshes device views through the settings-change hook`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleShowDeclinedEvents(true)
        advanceUntilIdle()

        coVerify(exactly = 1) { calendarProviderManager.onDeviceCalendarSettingsChanged() }
        coVerify { widgetUpdateManager.updateAllWidgets("declined_events_changed") }
        verify(exactly = 0) { calendarProviderManager.onEnabled() }
        verify(exactly = 0) { calendarProviderManager.notifyDeviceCalendarChanged() }
    }

    @Test
    fun `importing ICS into a device calendar from settings refreshes device views`() = runTest {
        coEvery { dataStore.defaultReminderMinutes } returns flowOf(20)
        coEvery { dataStore.defaultAllDayReminder } returns flowOf(600)
        val viewModel = createViewModel()
        advanceUntilIdle()

        val result = viewModel.importIcsToDeviceCalendar(
            file = plainImportFile(listOf(
                Event(id = 0L, calendarId = 0L, uid = "a", title = "Timed", startTs = 1_000L, endTs = 2_000L, dtstamp = 0L),
                Event(id = 0L, calendarId = 0L, uid = "b", title = "All day", startTs = 0L, endTs = 86_399_999L, dtstamp = 0L, isAllDay = true),
            )),
            calendarId = 7L,
        )
        advanceUntilIdle()

        assertEquals(2, result.created)
        assertEquals(listOf(listOf(20), listOf(600)), calendarProviderRepository.createdEvents.map { it.reminders })
        verify(exactly = 1) { calendarProviderManager.notifyDeviceCalendarChanged() }
        verify(exactly = 0) { calendarProviderManager.onEnabled() }
        verify(exactly = 0) { calendarProviderManager.onDisabled() }
        confirmVerified(calendarProviderManager)
    }

    @Test
    fun `an ICS import from settings that creates nothing does not refresh device views`() = runTest {
        coEvery { dataStore.defaultReminderMinutes } returns flowOf(20)
        coEvery { dataStore.defaultAllDayReminder } returns flowOf(600)
        calendarProviderRepository.writeFailure = CalendarError.DeviceCalendar.WriteFailed("boom")
        val viewModel = createViewModel()
        advanceUntilIdle()

        val result = viewModel.importIcsToDeviceCalendar(
            file = plainImportFile(listOf(Event(id = 0L, calendarId = 0L, uid = "a", title = "Timed", startTs = 1_000L, endTs = 2_000L, dtstamp = 0L))),
            calendarId = 7L,
        )
        advanceUntilIdle()

        assertEquals(0, result.created)
        verify(exactly = 0) { calendarProviderManager.notifyDeviceCalendarChanged() }
    }

    // ==================== Default Calendar (DefaultCalendar type) Tests ====================

    @Test
    fun `writableDeviceCalendarGroups withWritePermission loadsWritableCalendars`() = runTest {
        permissionChecker.calendarRead = true
        permissionChecker.calendarWrite = true

        // accessLevel 500 and above is writable.
        val deviceCalendars = listOf(
            DeviceCalendar(
                id = 100L,
                displayName = "Personal",
                color = 0xFF2196F3.toInt(),
                accountName = "Google",
                accountType = "com.google",
                visible = true,
                accessLevel = 700 // OWNER, writable
            ),
            DeviceCalendar(
                id = 101L,
                displayName = "Work",
                color = 0xFF4CAF50.toInt(),
                accountName = "Google",
                accountType = "com.google",
                visible = true,
                accessLevel = 500 // CONTRIBUTOR, writable
            ),
            DeviceCalendar(
                id = 102L,
                displayName = "Holidays",
                color = 0xFFFF9800.toInt(),
                accountName = "Samsung",
                accountType = "com.samsung",
                visible = true,
                accessLevel = 200 // READ, not writable
            )
        )
        calendarProviderRepository.calendars = deviceCalendars

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.writableDeviceCalendarGroups.test {
            val groups = expectMostRecentItem()
            // One account group with its 2 writable calendars; the read-only Holidays calendar
            // (200) is left out.
            assertEquals(1, groups.size)
            assertEquals("Google", groups[0].accountName)
            assertEquals(2, groups[0].pickerCalendars.size)
        }
    }

    @Test
    fun `writableDeviceCalendarGroups withoutWritePermission returnsEmpty`() = runTest {
        permissionChecker.calendarRead = false
        permissionChecker.calendarWrite = false
        // A non-empty stub, so the empty result can't come from an empty source: a wrongly taken
        // read path would surface it.
        calendarProviderRepository.calendars = listOf(
            DeviceCalendar(
                id = 100L,
                displayName = "Should Not Appear",
                color = 0,
                accountName = "Google",
                accountType = "com.google",
                visible = true,
                accessLevel = 700
            )
        )

        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.writableDeviceCalendarGroups.test {
            val groups = expectMostRecentItem()
            assertTrue(groups.isEmpty())
        }
    }

    @Test
    fun `onDefaultCalendarSelect roomCalendar persistsRoomFormat`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onDefaultCalendarSelect(DefaultCalendar.Room(calendarId = 42L))
        advanceUntilIdle()

        coVerify {
            userPreferences.setDefaultCalendar(DefaultCalendar.Room(calendarId = 42L))
        }
    }

    @Test
    fun `onDefaultCalendarSelect deviceCalendar persistsDeviceFormat`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onDefaultCalendarSelect(DefaultCalendar.Device(calendarId = 100L))
        advanceUntilIdle()

        coVerify {
            userPreferences.setDefaultCalendar(DefaultCalendar.Device(calendarId = 100L))
        }
    }

    @Test
    fun `defaultCalendar observesNewFormat emitsCorrectType`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        defaultCalendarFlow.value = DefaultCalendar.Room(calendarId = 5L)
        advanceUntilIdle()

        viewModel.defaultCalendar.test {
            val current = expectMostRecentItem()
            assertTrue(current is DefaultCalendar.Room)
            assertEquals(5L, (current as DefaultCalendar.Room).calendarId)
        }

        defaultCalendarFlow.value = DefaultCalendar.Device(calendarId = 200L)
        advanceUntilIdle()

        viewModel.defaultCalendar.test {
            val current = expectMostRecentItem()
            assertTrue(current is DefaultCalendar.Device)
            assertEquals(200L, (current as DefaultCalendar.Device).calendarId)
        }
    }

    // ==================== Settings Search State Tests ====================

    @Test
    fun `isSearchActive defaults to false`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertEquals(false, viewModel.isSearchActive.value)
    }

    @Test
    fun `searchQuery defaults to empty string`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertEquals("", viewModel.searchQuery.value)
    }

    @Test
    fun `onSearchOpen sets isSearchActive true`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onSearchOpen()
        assertEquals(true, viewModel.isSearchActive.value)
        assertEquals("", viewModel.searchQuery.value)
    }

    @Test
    fun `onSearchQueryChange updates query without changing isSearchActive`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onSearchOpen()
        viewModel.onSearchQueryChange("time")
        assertEquals("time", viewModel.searchQuery.value)
        assertEquals(true, viewModel.isSearchActive.value)
    }

    @Test
    fun `onSearchClose resets both isSearchActive and searchQuery`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onSearchOpen()
        viewModel.onSearchQueryChange("abc")
        viewModel.onSearchClose()
        assertEquals(false, viewModel.isSearchActive.value)
        assertEquals("", viewModel.searchQuery.value)
    }

    @Test
    fun `onCleared resets search state for next ViewModel instance lifecycle`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onSearchOpen()
        viewModel.onSearchQueryChange("abc")
        viewModel.onClearedForTest()
        assertEquals(false, viewModel.isSearchActive.value)
        assertEquals("", viewModel.searchQuery.value)
    }

    // ==================== Calendar notifications ====================

    @Test
    fun `muting a Room calendar goes through the coordinator on the application scope`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleCalendarMuted(calendarId = 5L, muted = true)
        advanceUntilIdle()
        coVerify(exactly = 0) { eventCoordinator.setCalendarMuted(any(), any()) }

        appDispatcher.scheduler.advanceUntilIdle()
        coVerify(exactly = 1) { eventCoordinator.setCalendarMuted(5L, true) }
    }

    @Test
    fun `muting a device calendar writes the set, then re-picks the next device reminder`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleDeviceCalendarMuted(calendarId = 9L, muted = true)
        appDispatcher.scheduler.advanceUntilIdle()

        coVerifyOrder {
            dataStore.setDeviceCalendarMuted(9L, true)
            deviceCalendarReminderScheduler.scheduleNextReminder()
        }
    }

    @Test
    fun `two fast device toggles end with the set matching the last tap`() = runTest {
        // A behavior pin under the test dispatcher, not proof that the lock works.
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleDeviceCalendarMuted(calendarId = 9L, muted = true)
        viewModel.onToggleDeviceCalendarMuted(calendarId = 9L, muted = false)
        appDispatcher.scheduler.advanceUntilIdle()
        advanceUntilIdle()

        assertEquals(emptySet<Long>(), viewModel.mutedDeviceCalendarIds.value)
        coVerifyOrder {
            dataStore.setDeviceCalendarMuted(9L, false)
            deviceCalendarReminderScheduler.scheduleNextReminder()
        }
    }

    @Test
    fun `the muted and hidden device sets reach the screen`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        mutedDeviceIdsFlow.value = setOf(3L)
        hiddenDeviceIdsFlow.value = setOf(4L)
        advanceUntilIdle()

        assertEquals(setOf(3L), viewModel.mutedDeviceCalendarIds.value)
        assertEquals(setOf(4L), viewModel.hiddenDeviceCalendarIds.value)
    }

    @Test
    fun `unticking a device calendar clears its mute`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleDeviceCalendar(calendarId = 42L, enabled = false)
        advanceUntilIdle()

        coVerify(exactly = 1) { dataStore.setDeviceCalendarMuted(42L, false) }
    }

    @Test
    fun `unticking a device calendar re-picks the device reminder after storing the enabled set`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleDeviceCalendar(calendarId = 42L, enabled = false)
        advanceUntilIdle()

        coVerifyOrder {
            dataStore.setEnabledDeviceCalendarIds(any())
            deviceCalendarReminderScheduler.scheduleNextReminder()
        }
    }

    @Test
    fun `turning device reminders on keeps every per-calendar mute`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleDeviceCalendarReminders(true)
        advanceUntilIdle()

        coVerify(exactly = 0) { dataStore.setDeviceCalendarMuted(any(), any()) }
    }

    @Test
    fun `the device reminders switch goes through the provider manager`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onToggleDeviceCalendarReminders(true)
        advanceUntilIdle()
        viewModel.onToggleDeviceCalendarReminders(false)
        advanceUntilIdle()

        coVerifyOrder {
            dataStore.setDeviceCalendarRemindersEnabled(true)
            calendarProviderManager.onRemindersEnabled()
            dataStore.setDeviceCalendarRemindersEnabled(false)
            calendarProviderManager.onRemindersDisabled()
        }
    }

    @Test
    fun `calendar notifications show as blocked when the reminder channel or permission is off`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertNull(viewModel.calendarNotificationsBlockedBy.value)

        reminderChannelOn = false
        viewModel.refreshChangeNotifications()
        assertEquals(
            org.onekash.kashcal.ui.permission.ChangeNotificationsStep.OpenChannelSettings,
            viewModel.calendarNotificationsBlockedBy.value
        )
        assertEquals(
            org.onekash.kashcal.ui.permission.ChangeNotificationsStep.OpenChannelSettings,
            viewModel.calendarNotificationsStep()
        )

        reminderChannelOn = true
        permissionChecker.notifications = false
        viewModel.refreshChangeNotifications()
        assertEquals(
            org.onekash.kashcal.ui.permission.ChangeNotificationsStep.RequestPermission,
            viewModel.calendarNotificationsBlockedBy.value
        )
        assertEquals(
            org.onekash.kashcal.ui.permission.ChangeNotificationsStep.RequestPermission,
            viewModel.calendarNotificationsStep()
        )
    }

    @Test
    fun `a Settings notification permission answer records that the app asked`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onCalendarNotificationsPermissionResult(granted = false)
        viewModel.onChangeNotificationsPermissionResult(granted = true)
        advanceUntilIdle()

        coVerify(exactly = 2) { userPreferences.setNotificationAskDone() }
    }

    @Test
    fun `a grant from the calendar notifications banner leaves change notifications alone`() = runTest {
        permissionChecker.notifications = false
        val viewModel = createViewModel()
        advanceUntilIdle()

        permissionChecker.notifications = true
        val next = viewModel.onCalendarNotificationsPermissionResult(granted = true)
        advanceUntilIdle()

        assertNull(next)
        assertNull(viewModel.calendarNotificationsBlockedBy.value)
        assertFalse(changeNotificationsPref.value)
        coVerify(exactly = 0) { dataStore.setChangeNotificationsEnabled(any()) }
        coVerify { userPreferences.resetNotificationPermissionDeniedCount() }
    }

    @Test
    fun `a grant with the reminder channel still blocked asks for the channel settings`() = runTest {
        permissionChecker.notifications = false
        reminderChannelOn = false
        val viewModel = createViewModel()
        advanceUntilIdle()

        permissionChecker.notifications = true
        val next = viewModel.onCalendarNotificationsPermissionResult(granted = true)

        assertEquals(org.onekash.kashcal.ui.permission.ChangeNotificationsStep.OpenChannelSettings, next)
    }

    @Test
    fun `denials from the calendar notifications banner are counted`() = runTest {
        permissionChecker.notifications = false
        val viewModel = createViewModel()
        advanceUntilIdle()

        assertNull(viewModel.onCalendarNotificationsPermissionResult(granted = false))
        assertNull(viewModel.onCalendarNotificationsPermissionResult(granted = false))
        advanceUntilIdle()

        coVerify(exactly = 2) { userPreferences.incrementNotificationPermissionDeniedCount() }
        assertEquals(
            org.onekash.kashcal.ui.permission.ChangeNotificationsStep.RequestPermission,
            viewModel.calendarNotificationsBlockedBy.value
        )
    }

    // ==================== Change notifications ====================

    @Test
    fun `the switch shows on only with the setting on and notifications working`() = runTest {
        changeNotificationsPref.value = true
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertTrue(viewModel.changeNotificationsOn.value)

        appNotificationsOn = false
        viewModel.refreshChangeNotifications()
        advanceUntilIdle()
        assertFalse(viewModel.changeNotificationsOn.value)
    }

    @Test
    fun `turning it on with notifications working saves it`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        val step = viewModel.onChangeNotificationsToggle(true)
        advanceUntilIdle()

        assertEquals(org.onekash.kashcal.ui.permission.ChangeNotificationsStep.TurnOn, step)
        coVerify { dataStore.setChangeNotificationsEnabled(true) }
        assertTrue(viewModel.changeNotificationsOn.value)
    }

    @Test
    fun `turning it off saves it and clears the shown notification`() = runTest {
        changeNotificationsPref.value = true
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onChangeNotificationsToggle(false)
        advanceUntilIdle()

        coVerify { dataStore.setChangeNotificationsEnabled(false) }
        verify { changeNotificationChannels.cancel() }
        assertFalse(viewModel.changeNotificationsOn.value)
    }

    @Test
    fun `a trip to system settings that allows notifications turns it on on return`() = runTest {
        channelOn = false
        val viewModel = createViewModel()
        advanceUntilIdle()

        val step = viewModel.onChangeNotificationsToggle(true)
        assertEquals(org.onekash.kashcal.ui.permission.ChangeNotificationsStep.OpenChannelSettings, step)

        channelOn = true
        viewModel.refreshChangeNotifications()
        advanceUntilIdle()

        coVerify { dataStore.setChangeNotificationsEnabled(true) }
        assertTrue(viewModel.changeNotificationsOn.value)
    }

    @Test
    fun `a pending enable survives a resume that can't post yet`() = runTest {
        appNotificationsOn = false
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onChangeNotificationsToggle(true)

        viewModel.refreshChangeNotifications()
        advanceUntilIdle()
        assertFalse(viewModel.changeNotificationsOn.value)

        appNotificationsOn = true
        viewModel.refreshChangeNotifications()
        advanceUntilIdle()
        assertTrue(viewModel.changeNotificationsOn.value)
    }

    @Test
    fun `turning it off clears a pending enable`() = runTest {
        appNotificationsOn = false
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onChangeNotificationsToggle(true)
        viewModel.onChangeNotificationsToggle(false)

        appNotificationsOn = true
        viewModel.refreshChangeNotifications()
        advanceUntilIdle()

        assertFalse(changeNotificationsPref.value)
    }

    @Test
    fun `a granted permission turns it on`() = runTest {
        permissionChecker.notifications = false
        appNotificationsOn = false
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertEquals(
            org.onekash.kashcal.ui.permission.ChangeNotificationsStep.RequestPermission,
            viewModel.onChangeNotificationsToggle(true)
        )

        permissionChecker.notifications = true
        appNotificationsOn = true
        assertEquals(null, viewModel.onChangeNotificationsPermissionResult(true))
        advanceUntilIdle()

        coVerify { userPreferences.resetNotificationPermissionDeniedCount() }
        assertTrue(viewModel.changeNotificationsOn.value)
    }

    @Test
    fun `a denied permission leaves it off and counts the denial`() = runTest {
        permissionChecker.notifications = false
        appNotificationsOn = false
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onChangeNotificationsToggle(true)

        assertEquals(null, viewModel.onChangeNotificationsPermissionResult(false))
        viewModel.refreshChangeNotifications()
        advanceUntilIdle()

        coVerify { userPreferences.incrementNotificationPermissionDeniedCount() }
        assertFalse(changeNotificationsPref.value)
    }

    @Test
    fun `a grant with the channel still blocked goes to the channel settings and turns on on return`() = runTest {
        permissionChecker.notifications = false
        appNotificationsOn = false
        channelOn = false
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onChangeNotificationsToggle(true)

        permissionChecker.notifications = true
        appNotificationsOn = true
        assertEquals(
            org.onekash.kashcal.ui.permission.ChangeNotificationsStep.OpenChannelSettings,
            viewModel.onChangeNotificationsPermissionResult(true)
        )
        // The resume that ends the permission dialog comes before the trip to the channel settings.
        viewModel.refreshChangeNotifications()
        advanceUntilIdle()
        assertFalse(changeNotificationsPref.value)

        channelOn = true
        viewModel.refreshChangeNotifications()
        advanceUntilIdle()
        assertTrue(viewModel.changeNotificationsOn.value)
    }

    // ==================== Sign in again (#371) ====================

    private val signInAgainAccount = Account(
        id = 7L,
        provider = AccountProvider.CALDAV,
        email = "user",
        displayName = "Home",
        principalUrl = "http://192.168.1.5:8080/remote.php/dav/principals/users/user/",
        homeSetUrl = "http://192.168.1.5:8080/remote.php/dav/calendars/user/",
        isEnabled = true
    )

    private val signInAgainFound = DiscoveryResult.CalendarsFound(
        serverUrl = "http://192.168.1.5:8080",
        username = "user",
        calendarHomeUrl = "http://192.168.1.5:8080/remote.php/dav/calendars/user/",
        principalUrl = "http://192.168.1.5:8080/remote.php/dav/principals/users/user/",
        calendars = listOf(
            DiscoveredCalendar(href = "/remote.php/dav/calendars/user/personal/", displayName = "Personal", color = 0xFF2196F3.toInt())
        )
    )

    private fun stubSignInAgainDiscovery(createResult: DiscoveryResult = DiscoveryResult.Success(signInAgainAccount, emptyList())) {
        coEvery { accountRepository.getAccountById(7L) } returns signInAgainAccount
        coEvery { calDavDiscoveryService.isDisplayNameAvailable(any(), any()) } returns true
        coEvery { calDavDiscoveryService.discoverCalendars(any(), any(), any(), any()) } returns signInAgainFound
        coEvery {
            calDavDiscoveryService.createAccountWithSelectedCalendars(any(), any(), any(), any(), any(), any(), any(), any(), any())
        } returns createResult
    }

    @Test
    fun `startCalDavSignInAgain prefills the sheet from the account and records it`() = runTest {
        coEvery { accountRepository.getAccountById(7L) } returns signInAgainAccount
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.startCalDavSignInAgain(7L)
        advanceUntilIdle()

        val state = viewModel.uiState.value
        assertTrue(state.showCalDavSignInSheet)
        assertEquals(7L, state.calDavSignInAgainAccountId)
        val form = state.calDavState as CalDavConnectionState.NotConnected
        assertEquals("http://192.168.1.5:8080", form.serverUrl)
        assertEquals("user", form.username)
        assertEquals("Home", form.displayName)
        assertEquals("", form.password)
        assertFalse(form.trustInsecure)
        assertNull(form.error)
    }

    @Test
    fun `startCalDavSignInAgain with no home set or name regenerates the name as the server is typed`() = runTest {
        coEvery { accountRepository.getAccountById(7L) } returns signInAgainAccount.copy(homeSetUrl = null, displayName = null)
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.startCalDavSignInAgain(7L)
        advanceUntilIdle()
        val prefilled = viewModel.uiState.value.calDavState as CalDavConnectionState.NotConnected
        assertEquals("", prefilled.serverUrl)
        assertEquals("", prefilled.displayName)

        viewModel.onCalDavServerUrlChange("https://nextcloud.example.com")
        val typed = viewModel.uiState.value.calDavState as CalDavConnectionState.NotConnected
        assertTrue("name regenerated, got '${typed.displayName}'", typed.displayName.isNotBlank())
    }

    @Test
    fun `startCalDavSignInAgain with a home set but no name prefills the generated name`() = runTest {
        coEvery { accountRepository.getAccountById(7L) } returns signInAgainAccount.copy(displayName = null)
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.startCalDavSignInAgain(7L)
        advanceUntilIdle()

        val form = viewModel.uiState.value.calDavState as CalDavConnectionState.NotConnected
        assertTrue("generated name, got '${form.displayName}'", form.displayName.isNotBlank())
        // Marked as typed, so changing the server afterwards keeps it.
        viewModel.onCalDavServerUrlChange("https://nextcloud.example.com")
        assertEquals(form.displayName, (viewModel.uiState.value.calDavState as CalDavConnectionState.NotConnected).displayName)
    }

    @Test
    fun `startCalDavSignInAgain ignores accounts that are not CalDAV`() = runTest {
        coEvery { accountRepository.getAccountById(7L) } returns signInAgainAccount.copy(provider = AccountProvider.ICLOUD)
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.startCalDavSignInAgain(7L)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.showCalDavSignInSheet)
        assertNull(viewModel.uiState.value.calDavSignInAgainAccountId)
    }

    @Test
    fun `sign in again excludes the account from the name checks and re-attaches it with a forced sync`() = runTest {
        stubSignInAgainDiscovery()
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.startCalDavSignInAgain(7L)
        advanceUntilIdle()
        viewModel.onCalDavDisplayNameChange("Home")
        viewModel.onCalDavPasswordChange("new-pass")
        advanceUntilIdle()
        viewModel.onCalDavDiscover()
        advanceUntilIdle()

        coVerify { calDavDiscoveryService.isDisplayNameAvailable("Home", 7L) }
        coVerify(exactly = 0) { calDavDiscoveryService.isDisplayNameAvailable(any(), null) }
        coVerify {
            calDavDiscoveryService.createAccountWithSelectedCalendars(
                "http://192.168.1.5:8080", "user", "new-pass", false, any(), any(), any(), "Home", 7L
            )
        }
        verify { syncScheduler.syncAccount(7L, forceFullSync = true) }
        assertNull(viewModel.uiState.value.calDavSignInAgainAccountId)
    }

    @Test
    fun `after a successful sign in again the next Add CalDAV is a normal sign-in`() = runTest {
        stubSignInAgainDiscovery()
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.startCalDavSignInAgain(7L)
        advanceUntilIdle()
        viewModel.onCalDavPasswordChange("new-pass")
        viewModel.onCalDavDiscover()
        advanceUntilIdle()

        viewModel.showCalDavSignInSheet()
        viewModel.onCalDavServerUrlChange("http://192.168.1.5:8080")
        viewModel.onCalDavUsernameChange("other")
        viewModel.onCalDavDisplayNameChange("Second")
        viewModel.onCalDavPasswordChange("pw")
        advanceUntilIdle()
        viewModel.onCalDavDiscover()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.calDavSignInAgainAccountId)
        coVerify { calDavDiscoveryService.isDisplayNameAvailable("Second", null) }
        coVerify {
            calDavDiscoveryService.createAccountWithSelectedCalendars(any(), "other", "pw", any(), any(), any(), any(), any(), null)
        }
    }

    @Test
    fun `hiding the sheet ends sign in again`() = runTest {
        coEvery { accountRepository.getAccountById(7L) } returns signInAgainAccount
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.startCalDavSignInAgain(7L)
        advanceUntilIdle()

        viewModel.hideCalDavSignInSheet()

        assertNull(viewModel.uiState.value.calDavSignInAgainAccountId)
        assertEquals(CalDavConnectionState.NotConnected(), viewModel.uiState.value.calDavState)
    }

    @Test
    fun `dismissing the sheet during discovery still re-attaches the account it was opened from`() = runTest {
        stubSignInAgainDiscovery()
        val viewModel = createViewModel()
        coEvery { calDavDiscoveryService.discoverCalendars(any(), any(), any(), any()) } coAnswers {
            viewModel.hideCalDavSignInSheet()
            signInAgainFound
        }
        advanceUntilIdle()
        viewModel.startCalDavSignInAgain(7L)
        advanceUntilIdle()
        viewModel.onCalDavPasswordChange("new-pass")
        viewModel.onCalDavDiscover()
        advanceUntilIdle()

        coVerify {
            calDavDiscoveryService.createAccountWithSelectedCalendars(any(), any(), any(), any(), any(), any(), any(), any(), 7L)
        }
    }

    @Test
    fun `fields changed during discovery do not replace what was submitted`() = runTest {
        stubSignInAgainDiscovery()
        val viewModel = createViewModel()
        coEvery { calDavDiscoveryService.discoverCalendars(any(), any(), any(), any()) } coAnswers {
            // Reopening the sheet mid-discovery rewrites the form, as startCalDavSignInAgain does.
            viewModel.onCalDavPasswordChange("")
            viewModel.onCalDavUsernameChange("someone-else")
            signInAgainFound
        }
        advanceUntilIdle()
        viewModel.startCalDavSignInAgain(7L)
        advanceUntilIdle()
        viewModel.onCalDavPasswordChange("new-pass")
        viewModel.onCalDavDiscover()
        advanceUntilIdle()

        coVerify {
            calDavDiscoveryService.createAccountWithSelectedCalendars(
                any(), "user", "new-pass", false, any(), any(), any(), "Home", 7L
            )
        }
    }

    @Test
    fun `a different account during sign in again shows the mismatch message`() = runTest {
        stubSignInAgainDiscovery(
            createResult = DiscoveryResult.Error("different", reason = DiscoveryErrorReason.ACCOUNT_MISMATCH)
        )
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.startCalDavSignInAgain(7L)
        advanceUntilIdle()
        viewModel.onCalDavPasswordChange("new-pass")
        viewModel.onCalDavDiscover()
        advanceUntilIdle()

        val form = viewModel.uiState.value.calDavState as CalDavConnectionState.NotConnected
        assertEquals(UiMessage.ResId(R.string.caldav_error_sign_in_again_mismatch), form.error)
        verify(exactly = 0) { syncScheduler.syncAccount(any(), any()) }
    }

    @Test
    fun `account detail needs sign in only for a CalDAV account without readable credentials`() = runTest {
        val icloud = testDetailAccount.copy(id = 11L, provider = AccountProvider.ICLOUD)
        every { accountRepository.getAccountByIdFlow(10L) } returns flowOf(testDetailAccount)
        every { accountRepository.getAccountByIdFlow(11L) } returns flowOf(icloud)
        coEvery { accountRepository.getCredentials(any()) } returns null
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.observeAccountDetail(10L)
        advanceUntilIdle()
        assertTrue(viewModel.uiState.value.accountDetail!!.needsSignIn)

        viewModel.observeAccountDetail(11L)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.accountDetail!!.needsSignIn)

        coEvery { accountRepository.getCredentials(10L) } returns
            AccountCredentials(username = "user", password = "pw", serverUrl = "https://dav.example.com")
        viewModel.observeAccountDetail(10L)
        advanceUntilIdle()
        assertFalse(viewModel.uiState.value.accountDetail!!.needsSignIn)
    }

    @Test
    fun `account detail treats an unreadable stored value as needing sign in instead of crashing`() = runTest {
        every { accountRepository.getAccountByIdFlow(10L) } returns flowOf(testDetailAccount)
        // EncryptedSharedPreferences throws this for a stored value that isn't valid Base64.
        coEvery { accountRepository.getCredentials(10L) } throws IllegalArgumentException("bad base-64")
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.observeAccountDetail(10L)
        advanceUntilIdle()

        assertTrue(viewModel.uiState.value.accountDetail!!.needsSignIn)
    }

    @Test
    fun `account detail never needs sign in for a local account`() = runTest {
        every { accountRepository.getAccountByIdFlow(12L) } returns
            flowOf(testDetailAccount.copy(id = 12L, provider = AccountProvider.LOCAL))
        coEvery { accountRepository.getCredentials(any()) } returns null
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.observeAccountDetail(12L)
        advanceUntilIdle()

        assertFalse(viewModel.uiState.value.accountDetail!!.needsSignIn)
    }

    @Test
    fun `changeAccountPassword without stored credentials fails with No existing credentials`() = runTest {
        coEvery { accountRepository.getAccountById(10L) } returns testDetailAccount
        coEvery { accountRepository.getCredentials(10L) } returns null
        val viewModel = createViewModel()
        advanceUntilIdle()

        var callbackResult: Result<Unit>? = null
        viewModel.changeAccountPassword(10L, "new-pass") { callbackResult = it }
        advanceUntilIdle()

        assertEquals("No existing credentials", callbackResult!!.exceptionOrNull()?.message)
        coVerify(exactly = 0) { accountRepository.saveCredentials(any(), any()) }
    }

    // ==================== iCloud sign in again (#371) ====================

    @Test
    fun `an iCloud account without credentials prefills its Apple ID`() = runTest {
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns listOf(testDbAccount)
        coEvery { accountRepository.hasCredentials(testDbAccount.id) } returns false

        val viewModel = createViewModel()
        advanceUntilIdle()

        val state = viewModel.uiState.value.iCloudState as ICloudConnectionState.NotConnected
        assertEquals("test@icloud.com", state.appleId)
        assertEquals("", state.password)
        assertNull(state.error)
    }

    @Test
    fun `the prefilled Apple ID stays editable`() = runTest {
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns listOf(testDbAccount)
        coEvery { accountRepository.hasCredentials(testDbAccount.id) } returns false
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onAppleIdChange("other@icloud.com")

        assertEquals("other@icloud.com", (viewModel.uiState.value.iCloudState as ICloudConnectionState.NotConnected).appleId)
    }

    @Test
    fun `signing in again to the existing iCloud account runs the forced sync`() = runTest {
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns listOf(testDbAccount)
        coEvery { accountRepository.hasCredentials(testDbAccount.id) } returns false
        coEvery { discoveryService.discoverAndCreateAccount(any(), any()) } returns
            DiscoveryResult.Success(account = testDbAccount, calendars = testCalendars)
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onPasswordChange("xxxx-xxxx-xxxx-xxxx")
        viewModel.onSignIn()
        advanceUntilIdle()

        coVerify { discoveryService.discoverAndCreateAccount("test@icloud.com", "xxxx-xxxx-xxxx-xxxx") }
        verify { syncScheduler.syncAccount(testDbAccount.id, forceFullSync = true) }
    }

    // ==================== Account rows: sync on or off ====================

    @Test
    fun `CalDAV rows carry each account's enabled state`() = runTest {
        every { eventCoordinator.getCalDavAccounts() } returns flowOf(
            listOf(
                testDetailAccount.copy(id = 20L, isEnabled = false),
                testDetailAccount.copy(id = 21L, isEnabled = true),
            )
        )
        val viewModel = createViewModel()
        advanceUntilIdle()

        val rows = viewModel.uiState.value.calDavAccounts.associateBy { it.id }
        assertFalse(rows.getValue(20L).isEnabled)
        assertTrue(rows.getValue(21L).isEnabled)
    }

    @Test
    fun `iCloud Connected starts with the account's enabled state and follows the toggle`() = runTest {
        val disabled = testDbAccount.copy(isEnabled = false)
        val rows = MutableStateFlow(listOf(disabled))
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns listOf(disabled)
        coEvery { accountRepository.hasCredentials(disabled.id) } returns true
        every { accountRepository.getAccountsByProviderFlow(AccountProvider.ICLOUD) } returns rows
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertFalse((viewModel.uiState.value.iCloudState as ICloudConnectionState.Connected).isEnabled)

        rows.value = listOf(disabled.copy(isEnabled = true))
        advanceUntilIdle()
        assertTrue((viewModel.uiState.value.iCloudState as ICloudConnectionState.Connected).isEnabled)

        rows.value = listOf(disabled.copy(isEnabled = false))
        advanceUntilIdle()
        assertFalse((viewModel.uiState.value.iCloudState as ICloudConnectionState.Connected).isEnabled)
    }

    @Test
    fun `iCloud account rows leave a state that isn't Connected untouched`() = runTest {
        val rows = MutableStateFlow(listOf(testDbAccount.copy(isEnabled = false)))
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns emptyList()
        every { accountRepository.getAccountsByProviderFlow(AccountProvider.ICLOUD) } returns rows
        val viewModel = createViewModel()
        advanceUntilIdle()
        val notConnected = viewModel.uiState.value.iCloudState
        assertTrue(notConnected is ICloudConnectionState.NotConnected)

        rows.value = listOf(testDbAccount.copy(isEnabled = false, displayName = "changed"))
        advanceUntilIdle()
        assertEquals(notConnected, viewModel.uiState.value.iCloudState)
    }

    @Test
    fun `a row emitted while signing in still applies after sign-in when emitted again`() = runTest {
        // Replays and re-emits equal values, as a Room flow does after each write to the table.
        val rows = MutableSharedFlow<List<Account>>(replay = 1)
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns emptyList()
        every { accountRepository.getAccountsByProviderFlow(AccountProvider.ICLOUD) } returns rows
        val viewModel = createViewModel()
        var stateDuringSignIn: ICloudConnectionState? = null
        coEvery { discoveryService.discoverAndCreateAccount(any(), any()) } coAnswers {
            rows.emit(listOf(testDbAccount.copy(isEnabled = false)))
            // Lets the observer take the row while sign-in is still in progress.
            kotlinx.coroutines.yield()
            stateDuringSignIn = viewModel.uiState.value.iCloudState
            DiscoveryResult.Success(account = testDbAccount.copy(isEnabled = true), calendars = testCalendars)
        }
        advanceUntilIdle()

        viewModel.onAppleIdChange("test@icloud.com")
        viewModel.onPasswordChange("xxxx-xxxx-xxxx-xxxx")
        viewModel.onSignIn()
        advanceUntilIdle()
        assertTrue("taken while signing in: $stateDuringSignIn", stateDuringSignIn is ICloudConnectionState.Connecting)
        assertTrue((viewModel.uiState.value.iCloudState as ICloudConnectionState.Connected).isEnabled)

        // The stored row says off; the equal re-emission must still reach the Connected state.
        rows.emit(listOf(testDbAccount.copy(isEnabled = false)))
        advanceUntilIdle()
        assertFalse((viewModel.uiState.value.iCloudState as ICloudConnectionState.Connected).isEnabled)
    }

    @Test
    fun `signing out leaves NotConnected when the rows empty`() = runTest {
        val rows = MutableStateFlow(listOf(testDbAccount.copy(isEnabled = true)))
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns listOf(testDbAccount)
        coEvery { accountRepository.hasCredentials(testDbAccount.id) } returns true
        every { accountRepository.getAccountsByProviderFlow(AccountProvider.ICLOUD) } returns rows
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onSignOut()
        rows.value = emptyList()
        advanceUntilIdle()

        assertEquals(ICloudConnectionState.NotConnected(), viewModel.uiState.value.iCloudState)
    }

    @Test
    fun `loading builds Connected with the row's enabled state on its own`() = runTest {
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns listOf(testDbAccount.copy(isEnabled = false))
        coEvery { accountRepository.hasCredentials(testDbAccount.id) } returns true
        // No row emissions, so only loadInitialState can set the flag.
        every { accountRepository.getAccountsByProviderFlow(AccountProvider.ICLOUD) } returns flowOf(emptyList())
        val viewModel = createViewModel()
        advanceUntilIdle()

        assertFalse((viewModel.uiState.value.iCloudState as ICloudConnectionState.Connected).isEnabled)
    }

    @Test
    fun `sign-in builds Connected with the returned account's enabled state on its own`() = runTest {
        coEvery { accountRepository.getAccountsByProvider(AccountProvider.ICLOUD) } returns emptyList()
        every { accountRepository.getAccountsByProviderFlow(AccountProvider.ICLOUD) } returns flowOf(emptyList())
        coEvery { discoveryService.discoverAndCreateAccount(any(), any()) } returns
            DiscoveryResult.Success(account = testDbAccount.copy(isEnabled = false), calendars = testCalendars)
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onAppleIdChange("test@icloud.com")
        viewModel.onPasswordChange("xxxx-xxxx-xxxx-xxxx")
        viewModel.onSignIn()
        advanceUntilIdle()

        assertFalse((viewModel.uiState.value.iCloudState as ICloudConnectionState.Connected).isEnabled)
    }

    // ==================== Add from account sheet ====================

    private val nc = FeedAccount(id = 7L, displayName = "Nextcloud", email = "user@example.test")
    private val ic = FeedAccount(id = 8L, displayName = "iCloud", email = "other@example.test")
    private val usUrl = "https://feeds.example.test/us.ics"
    private val deUrl = "https://feeds.example.test/de.ics"

    private fun subscriptionsFlowOf(vararg rows: Pair<Long, String>) {
        every { eventCoordinator.getAllIcsSubscriptions() } returns flowOf(
            rows.map { (id, url) ->
                IcsSubscription(id = id, url = url, name = "Feed $id", color = 0, calendarId = 100 + id)
            }
        )
    }

    private fun feedsSection(vm: AccountSettingsViewModel, accountId: Long) =
        vm.accountFeedsSheet.value!!.sections.single { it.accountId == accountId }

    private fun rowsOf(vm: AccountSettingsViewModel, accountId: Long): List<AccountFeedRow> =
        (feedsSection(vm, accountId).content as AccountFeedsContent.Feeds).rows

    @Test
    fun `Add from account shows while a feed account exists`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()
        assertFalse(viewModel.hasFeedAccounts.value)

        feedAccountsFlow.value = listOf(nc)
        advanceUntilIdle()
        assertTrue(viewModel.hasFeedAccounts.value)
    }

    @Test
    fun `opening the sheet starts every account Checking and lists them in parallel`() = runTest {
        feedAccountsFlow.value = listOf(nc, ic)
        val ncGate = CompletableDeferred<FeedListing>()
        val icGate = CompletableDeferred<FeedListing>()
        coEvery { serverCalendarFeeds.listFeeds(7L) } coAnswers { ncGate.await() }
        coEvery { serverCalendarFeeds.listFeeds(8L) } coAnswers { icGate.await() }
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onOpenAccountFeeds()
        runCurrent()

        val sections = viewModel.accountFeedsSheet.value!!.sections
        assertEquals(listOf(7L, 8L), sections.map { it.accountId })
        assertEquals(maskEmail("user@example.test"), sections[0].maskedEmail)
        assertEquals("Nextcloud", sections[0].displayName)
        assertTrue(sections.all { it.content == AccountFeedsContent.Checking })
        coVerify(exactly = 1) { serverCalendarFeeds.listFeeds(7L) }
        coVerify(exactly = 1) { serverCalendarFeeds.listFeeds(8L) }

        icGate.complete(FeedListing.Failed)
        ncGate.complete(FeedListing.Feeds(emptyList()))
        advanceUntilIdle()
        assertEquals(AccountFeedsContent.NoFeeds, feedsSection(viewModel, 7L).content)
        assertEquals(AccountFeedsContent.Failed, feedsSection(viewModel, 8L).content)
    }

    @Test
    fun `a listing's feeds become rows with the server name, host and color`() = runTest {
        feedAccountsFlow.value = listOf(nc)
        coEvery { serverCalendarFeeds.listFeeds(7L) } returns
            FeedListing.Feeds(listOf(ServerFeed(usUrl, "US Holidays", 0xFF1E88E5.toInt())))
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onOpenAccountFeeds()
        advanceUntilIdle()

        assertEquals(
            listOf(AccountFeedRow(usUrl, "US Holidays", "feeds.example.test", 0xFF1E88E5.toInt())),
            rowsOf(viewModel, 7L),
        )
    }

    @Test
    fun `a listing that never returns shows Failed after 20 seconds`() = runTest {
        feedAccountsFlow.value = listOf(nc)
        // Like OkHttp's blocking call: cancelling the caller doesn't stop it.
        val gate = CompletableDeferred<FeedListing>()
        coEvery { serverCalendarFeeds.listFeeds(7L) } coAnswers { withContext(NonCancellable) { gate.await() } }
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onOpenAccountFeeds()
        advanceTimeBy(19_999)
        runCurrent()
        assertEquals(AccountFeedsContent.Checking, feedsSection(viewModel, 7L).content)

        advanceTimeBy(2)
        runCurrent()
        assertEquals(AccountFeedsContent.Failed, feedsSection(viewModel, 7L).content)
        gate.complete(FeedListing.Feeds(emptyList()))
    }

    @Test
    fun `Retry lists only that account again and a superseded listing never shows`() = runTest {
        feedAccountsFlow.value = listOf(nc, ic)
        val oldGate = CompletableDeferred<FeedListing>()
        var ncCalls = 0
        coEvery { serverCalendarFeeds.listFeeds(7L) } coAnswers {
            ncCalls++
            if (ncCalls == 1) withContext(NonCancellable) { oldGate.await() }
            else FeedListing.Feeds(listOf(ServerFeed(deUrl, "German", null)))
        }
        coEvery { serverCalendarFeeds.listFeeds(8L) } returns FeedListing.Feeds(emptyList())
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onOpenAccountFeeds()
        runCurrent()

        viewModel.onRetryAccountFeeds(7L)
        advanceUntilIdle()
        assertEquals(listOf(deUrl), rowsOf(viewModel, 7L).map { it.url })

        oldGate.complete(FeedListing.Failed)
        advanceUntilIdle()
        assertEquals(listOf(deUrl), rowsOf(viewModel, 7L).map { it.url })
        coVerify(exactly = 1) { serverCalendarFeeds.listFeeds(8L) }
    }

    @Test
    fun `closing the sheet cancels listings, drops the state, and each open lists fresh`() = runTest {
        feedAccountsFlow.value = listOf(nc)
        val gate = CompletableDeferred<FeedListing>()
        coEvery { serverCalendarFeeds.listFeeds(7L) } coAnswers { gate.await() }
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onOpenAccountFeeds()
        runCurrent()

        viewModel.onCloseAccountFeeds()
        gate.complete(FeedListing.Feeds(listOf(ServerFeed(usUrl, "US", null))))
        advanceUntilIdle()
        assertNull(viewModel.accountFeedsSheet.value)

        coEvery { serverCalendarFeeds.listFeeds(7L) } returns FeedListing.Feeds(emptyList())
        viewModel.onOpenAccountFeeds()
        advanceUntilIdle()
        assertEquals(AccountFeedsContent.NoFeeds, feedsSection(viewModel, 7L).content)
        coVerify(exactly = 2) { serverCalendarFeeds.listFeeds(7L) }
    }

    @Test
    fun `with no feed account left the sheet opens with no sections`() = runTest {
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onOpenAccountFeeds()
        advanceUntilIdle()

        assertEquals(emptyList<Any>(), viewModel.accountFeedsSheet.value!!.sections)
    }

    @Test
    fun `a switch is on when a Calendar Feeds entry has the same URL in any spelling, in every section`() = runTest {
        feedAccountsFlow.value = listOf(nc, ic)
        subscriptionsFlowOf(1L to "WEBCAL://Feeds.Example.test/us.ics")
        coEvery { serverCalendarFeeds.listFeeds(any()) } returns FeedListing.Feeds(
            listOf(ServerFeed(usUrl, "US", null), ServerFeed(deUrl, "DE", null))
        )
        val viewModel = createViewModel()
        advanceUntilIdle()

        viewModel.onOpenAccountFeeds()
        advanceUntilIdle()

        for (account in listOf(7L, 8L)) {
            val rows = rowsOf(viewModel, account).associateBy { it.url }
            assertTrue(rows.getValue(usUrl).isOn)
            assertFalse(rows.getValue(deUrl).isOn)
        }
    }

    @Test
    fun `switching on adds the feed on the app scope with its name and the row's color, busy until done`() = runTest {
        feedAccountsFlow.value = listOf(nc)
        coEvery { serverCalendarFeeds.listFeeds(7L) } returns FeedListing.Feeds(listOf(ServerFeed(usUrl, "US Holidays", null)))
        coEvery { eventCoordinator.addIcsSubscription(any(), any(), any()) } returns
            IcsSubscriptionRepository.SubscriptionResult.Success(
                IcsSubscription(id = 5, url = usUrl, name = "US Holidays", color = 0, calendarId = 105)
            )
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onOpenAccountFeeds()
        advanceUntilIdle()
        val color = rowsOf(viewModel, 7L).single().color
        advanceUntilIdle()
        assertEquals("the fallback color stays put", color, rowsOf(viewModel, 7L).single().color)

        viewModel.onAccountFeedSwitch(7L, usUrl, on = true)
        advanceUntilIdle()
        assertTrue("busy until the app-scope add runs", rowsOf(viewModel, 7L).single().isBusy)
        coVerify(exactly = 0) { eventCoordinator.addIcsSubscription(any(), any(), any()) }

        appDispatcher.scheduler.advanceUntilIdle()
        advanceUntilIdle()
        coVerify(exactly = 1) { eventCoordinator.addIcsSubscription(usUrl, "US Holidays", color) }
        assertFalse(rowsOf(viewModel, 7L).single().isBusy)
    }

    @Test
    fun `switching on adds the feed with the tapped section's name and color`() = runTest {
        feedAccountsFlow.value = listOf(nc, ic)
        coEvery { serverCalendarFeeds.listFeeds(7L) } returns
            FeedListing.Feeds(listOf(ServerFeed(deUrl, "German Holidays", 0xFFE53935.toInt())))
        coEvery { serverCalendarFeeds.listFeeds(8L) } returns
            FeedListing.Feeds(listOf(ServerFeed(deUrl, "Bavaria Holidays", 0xFF43A047.toInt())))
        coEvery { eventCoordinator.addIcsSubscription(any(), any(), any()) } returns
            IcsSubscriptionRepository.SubscriptionResult.Error("dup", isDuplicate = true)
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onOpenAccountFeeds()
        advanceUntilIdle()

        viewModel.onAccountFeedSwitch(8L, deUrl, on = true)
        appDispatcher.scheduler.advanceUntilIdle()
        advanceUntilIdle()

        coVerify(exactly = 1) { eventCoordinator.addIcsSubscription(deUrl, "Bavaria Holidays", 0xFF43A047.toInt()) }
    }

    @Test
    fun `switching off removes every matching entry right away with no Undo`() = runTest {
        feedAccountsFlow.value = listOf(nc)
        subscriptionsFlowOf(1L to usUrl, 2L to "webcal://feeds.example.test/us.ics", 3L to deUrl)
        coEvery { serverCalendarFeeds.listFeeds(7L) } returns FeedListing.Feeds(listOf(ServerFeed(usUrl, "US", null)))
        coEvery { eventCoordinator.removeIcsSubscription(any()) } returns Unit
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onOpenAccountFeeds()
        advanceUntilIdle()

        viewModel.onAccountFeedSwitch(7L, usUrl, on = false)
        appDispatcher.scheduler.advanceUntilIdle()
        advanceUntilIdle()

        coVerify(exactly = 1) { eventCoordinator.removeIcsSubscription(1L) }
        coVerify(exactly = 1) { eventCoordinator.removeIcsSubscription(2L) }
        coVerify(exactly = 0) { eventCoordinator.removeIcsSubscription(3L) }
        assertNull(viewModel.uiState.value.pendingSnackbarMessage)
        assertNull(viewModel.uiState.value.pendingSubscriptionDeletionId)
    }

    @Test
    fun `switching on a feed pending a swipe-delete undoes the delete instead of adding`() = runTest {
        feedAccountsFlow.value = listOf(nc)
        subscriptionsFlowOf(1L to usUrl)
        coEvery { serverCalendarFeeds.listFeeds(7L) } returns FeedListing.Feeds(listOf(ServerFeed(usUrl, "US", null)))
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onDeleteSubscription(1L, "Removed", "Undo")
        viewModel.onOpenAccountFeeds()
        advanceUntilIdle()
        assertFalse("hidden while pending", rowsOf(viewModel, 7L).single().isOn)

        viewModel.onAccountFeedSwitch(7L, usUrl, on = true)
        appDispatcher.scheduler.advanceUntilIdle()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.pendingSubscriptionDeletionId)
        assertTrue(rowsOf(viewModel, 7L).single().isOn)
        coVerify(exactly = 0) { eventCoordinator.addIcsSubscription(any(), any(), any()) }
    }

    @Test
    fun `switching off settles a matching pending swipe-delete and removes it once`() = runTest {
        feedAccountsFlow.value = listOf(nc)
        subscriptionsFlowOf(1L to usUrl, 2L to "webcal://feeds.example.test/us.ics")
        coEvery { serverCalendarFeeds.listFeeds(7L) } returns FeedListing.Feeds(listOf(ServerFeed(usUrl, "US", null)))
        coEvery { eventCoordinator.removeIcsSubscription(any()) } returns Unit
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onDeleteSubscription(1L, "Removed", "Undo")
        viewModel.onOpenAccountFeeds()
        advanceUntilIdle()

        viewModel.onAccountFeedSwitch(7L, usUrl, on = false)
        appDispatcher.scheduler.advanceUntilIdle()
        advanceUntilIdle()

        assertNull(viewModel.uiState.value.pendingSubscriptionDeletionId)
        assertNull(viewModel.uiState.value.pendingSnackbarMessage)
        coVerify(exactly = 1) { eventCoordinator.removeIcsSubscription(1L) }
        coVerify(exactly = 1) { eventCoordinator.removeIcsSubscription(2L) }

        viewModel.onSubscriptionDeletionSettled()
        appDispatcher.scheduler.advanceUntilIdle()
        coVerify(exactly = 1) { eventCoordinator.removeIcsSubscription(1L) }
    }

    @Test
    fun `a throwing add or removal clears busy and doesn't escape`() = runTest {
        feedAccountsFlow.value = listOf(nc)
        subscriptionsFlowOf(1L to deUrl)
        coEvery { serverCalendarFeeds.listFeeds(7L) } returns FeedListing.Feeds(
            listOf(ServerFeed(usUrl, "US", null), ServerFeed(deUrl, "DE", null))
        )
        coEvery { eventCoordinator.addIcsSubscription(any(), any(), any()) } throws IllegalStateException("db")
        coEvery { eventCoordinator.removeIcsSubscription(any()) } throws IllegalStateException("db")
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onOpenAccountFeeds()
        advanceUntilIdle()

        viewModel.onAccountFeedSwitch(7L, usUrl, on = true)
        viewModel.onAccountFeedSwitch(7L, deUrl, on = false)
        appDispatcher.scheduler.advanceUntilIdle()
        advanceUntilIdle()

        // runTest fails the test on an exception escaping any coroutine, so reaching here also
        // shows neither throw escaped applicationScope.
        assertTrue(rowsOf(viewModel, 7L).none { it.isBusy })
    }

    @Test
    fun `closing and reopening the sheet mid-add keeps the switch disabled`() = runTest {
        feedAccountsFlow.value = listOf(nc)
        coEvery { serverCalendarFeeds.listFeeds(7L) } returns FeedListing.Feeds(listOf(ServerFeed(usUrl, "US", null)))
        val addGate = CompletableDeferred<IcsSubscriptionRepository.SubscriptionResult>()
        coEvery { eventCoordinator.addIcsSubscription(any(), any(), any()) } coAnswers { addGate.await() }
        val viewModel = createViewModel()
        advanceUntilIdle()
        viewModel.onOpenAccountFeeds()
        advanceUntilIdle()

        viewModel.onAccountFeedSwitch(7L, usUrl, on = true)
        appDispatcher.scheduler.runCurrent()
        viewModel.onCloseAccountFeeds()
        viewModel.onOpenAccountFeeds()
        advanceUntilIdle()
        assertTrue(rowsOf(viewModel, 7L).single().isBusy)

        addGate.complete(IcsSubscriptionRepository.SubscriptionResult.Error("dup", isDuplicate = true))
        appDispatcher.scheduler.advanceUntilIdle()
        advanceUntilIdle()
        assertFalse(rowsOf(viewModel, 7L).single().isBusy)
    }
}
