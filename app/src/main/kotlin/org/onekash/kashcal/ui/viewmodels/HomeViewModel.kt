package org.onekash.kashcal.ui.viewmodels

import org.onekash.kashcal.data.ics.IcsImportFile
import org.onekash.kashcal.domain.ics.GroupPlan
import org.onekash.kashcal.domain.ics.IcsImportResult
import android.content.Context
import android.os.Build
import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.ImmutableMap
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.collections.immutable.toPersistentList
import kotlinx.collections.immutable.toPersistentMap
import kotlinx.collections.immutable.toPersistentSet
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.async
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.flow.onStart
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.onekash.kashcal.R
import org.onekash.kashcal.domain.reminders.shouldShowRemindersOffBanner
import org.onekash.kashcal.reminder.scheduler.ReminderScheduler
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.data.db.entity.Occurrence
import org.onekash.kashcal.data.preferences.DefaultCalendar
import org.onekash.kashcal.data.contacts.ContactEventUtils
import org.onekash.kashcal.data.preferences.KashCalDataStore
import org.onekash.kashcal.data.preferences.PreferencesKeys
import org.onekash.kashcal.domain.identity.canEditAsOrganizer
import org.onekash.kashcal.domain.identity.effectiveAddresses
import org.onekash.kashcal.data.repository.AccountRepository
import org.onekash.kashcal.di.ApplicationScope
import org.onekash.kashcal.di.IoDispatcher
import org.onekash.kashcal.domain.changes.RecentChangeItem
import org.onekash.kashcal.domain.changes.isSeriesRow
import org.onekash.kashcal.domain.changes.opens
import org.onekash.kashcal.domain.coordinator.EventCoordinator
import org.onekash.kashcal.domain.rrule.RruleShift
import org.onekash.kashcal.domain.rrule.MoveNotExpressibleException
import org.onekash.kashcal.domain.rrule.SeriesMove
import org.onekash.kashcal.util.zone.ZoneCatalog
import org.onekash.kashcal.domain.model.DisplayEvent
import org.onekash.kashcal.domain.model.isStripItem
import org.onekash.kashcal.domain.planner.PlannerWeekState
import org.onekash.kashcal.domain.planner.lookUpRoomSeriesAllDay
import org.onekash.kashcal.domain.monthfull.clampMonthFullZoom
import org.onekash.kashcal.domain.planner.clampPlannerZoom
import org.onekash.kashcal.domain.onboarding.shouldShowOnboarding
import org.onekash.kashcal.domain.model.AccountProvider
import org.onekash.kashcal.ui.util.plannerPageForDate
import org.onekash.kashcal.ui.util.plannerWeekStart
import org.onekash.kashcal.domain.model.toEventForDuplicate
import org.onekash.kashcal.domain.reader.DeviceEventReader
import org.onekash.kashcal.domain.reader.DisplayEventRepository
import org.onekash.kashcal.domain.reader.EventReader
import org.onekash.kashcal.error.CalendarError
import org.onekash.kashcal.error.ErrorActionCallback
import org.onekash.kashcal.error.ErrorMapper
import org.onekash.kashcal.error.ErrorPresentation
import org.onekash.kashcal.network.NetworkMonitor
import org.onekash.kashcal.sync.scheduler.SyncScheduler
import org.onekash.kashcal.sync.scheduler.SyncStatus
import org.onekash.kashcal.sync.session.SyncTrigger
import org.onekash.kashcal.ui.components.EventFormState
import org.onekash.kashcal.ui.components.occurrenceDateChanged
import org.onekash.kashcal.ui.components.startEndAnchoredToSeries
import org.onekash.kashcal.ui.components.toStartEndTs
import org.onekash.kashcal.ui.components.SyncBannerState
import org.onekash.kashcal.ui.components.attendees.AttendeeStatus
import org.onekash.kashcal.ui.components.attendees.AttendeeUiModel
import org.onekash.kashcal.ui.components.generateSnackbarMessage
import org.onekash.kashcal.ui.components.hub.normalizeInitials
import org.onekash.kashcal.ui.components.weekview.WeekViewUtils
import org.onekash.kashcal.ui.model.CalendarGroup
import org.onekash.kashcal.ui.model.localizedDisplayName
import org.onekash.kashcal.ui.shared.deduplicateAndSortReminders
import org.onekash.kashcal.ui.util.CalendarSpan
import org.onekash.kashcal.ui.util.DayPagerUtils
import org.onekash.kashcal.ui.util.SelectedDay
import org.onekash.kashcal.domain.whatsnew.ALL_RELEASE_NOTES
import org.onekash.kashcal.domain.whatsnew.WhatsNewGate
import org.onekash.kashcal.domain.whatsnew.WhatsNewSeeder
import org.onekash.kashcal.domain.writer.DeviceEventDraft
import org.onekash.kashcal.domain.writer.DeviceEventWriter
import org.onekash.kashcal.BuildConfig
import org.onekash.kashcal.KashCalApplication
import org.onekash.kashcal.util.DateTimeUtils
import org.onekash.kashcal.util.TimezoneUtils
import org.onekash.kashcal.util.ZoneSource
import org.onekash.kashcal.domain.search.SearchQuery
import org.onekash.kashcal.domain.search.SearchOutcome
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneId
import java.util.Calendar
import javax.inject.Inject

private const val TAG = "HomeViewModel"

/** Quiet time after a keystroke before search runs. */
private const val SEARCH_TYPING_DELAY_MS = 300L

/** Upcoming window shown by the agenda view (90 days). */
private const val AGENDA_WINDOW_MS = 90L * 24 * 60 * 60 * 1000

/**
 * How long a saved drag stays drawn when the grid's data hasn't dropped the original occurrence,
 * for example a device row that keeps its instance id; see [HomeViewModel.releaseRefreshedMoves].
 */
private const val SAVED_MOVE_REFRESH_TIMEOUT_MS = 2_000L

private data class CalendarsSnapshot(
    val calendars: List<org.onekash.kashcal.data.db.entity.Calendar>,
    val groups: List<CalendarGroup>,
    val validatedDefault: DefaultCalendar?,
    val deviceGroups: List<CalendarGroup>
)

/**
 * A range in epoch millis that keys the agenda event StateFlow. The query treats both ends as
 * inclusive ([DisplayEventRepository.getDisplayEventsForRange]). A null key keeps the derived
 * Flow idle.
 */
data class EpochRange(val startMs: Long, val endMs: Long)

/**
 * The time grid's loaded dates, both inclusive, that key [HomeViewModel.weekEvents]. Dates, not
 * millis, so the query bounds can be taken in the zone current when it runs.
 */
private data class TimeGridDates(val start: LocalDate, val endInclusive: LocalDate)

/** UI state for the week, 3-day and day grids: timed and all-day events, each sorted by start. */
data class WeekEventsUiState(
    val timedEvents: ImmutableList<DisplayEvent> = persistentListOf(),
    val allDayEvents: ImmutableList<DisplayEvent> = persistentListOf(),
    val isLoading: Boolean = false,
    val error: String? = null
) {
    companion object {
        val EMPTY = WeekEventsUiState()

        fun ofError(message: String?) = WeekEventsUiState(error = message ?: "Failed to load events")

        /** Splits [events] into timed rows and strip items by [isStripItem]. */
        fun fromEvents(
            events: List<DisplayEvent>,
            showMultiDayTimedInAllDayStrip: Boolean =
                PreferencesKeys.DEFAULT_SHOW_MULTIDAY_TIMED_IN_ALLDAY_STRIP
        ): WeekEventsUiState = WeekEventsUiState(
            timedEvents = events.filter { !it.isStripItem(showMultiDayTimedInAllDayStrip) }
                .sortedBy { it.startTs }.toPersistentList(),
            allDayEvents = events.filter { it.isStripItem(showMultiDayTimedInAllDayStrip) }
                .sortedBy { it.startTs }.toPersistentList(),
            isLoading = false,
            error = null
        )
    }
}

/** Raw range-query result before the multi-day-strip preference partitions it. */
private data class RawWeekEvents(
    val events: List<DisplayEvent> = emptyList(),
    val error: String? = null
) {
    companion object {
        val EMPTY = RawWeekEvents()
    }
}

/**
 * A drag-to-reschedule drop waiting out its Undo window. Nothing is written until
 * [HomeViewModel] saves it; until then the time grid shows [shown] in place of [original].
 *
 * @property original the occurrence as the grid showed it at the drop
 * @property shown [original] at [newStartTs], drawn over it on the grid
 * @property snackbarId the Undo snackbar's [HomeUiState.pendingSnackbarId]
 */
internal data class PendingMove(
    val original: DisplayEvent,
    val shown: DisplayEvent,
    val scope: EditScope,
    val newStartTs: Long,
    val newEndTs: Long,
    val snackbarId: Long,
    val state: State = State.PENDING,
) {
    enum class State {
        /** Undo is on offer; nothing is written. */
        PENDING,

        /**
         * Dropped again on another day; the new spot is being checked for the move's scope.
         * The window ending saves nothing in this state; a save still saves the first spot.
         */
        HELD,

        /** Being written; Undo no longer applies. */
        SAVING,

        /** Written; [shown] stays drawn until the grid's data has caught up. */
        SAVED,
    }
}

/** How a drag's save ended. */
internal enum class MoveSaveOutcome {
    SAVED,

    /** Nothing written: the event changed since the drop, or its series no longer allows it. */
    CHANGED,

    /** Nothing written: the event is gone, or (device) couldn't be read. */
    GONE,

    /** The write failed. */
    FAILED,
}

/** A drag the stored series no longer allows, refused before any write. */
private class MoveRefusedException(message: String) : IllegalStateException(message)

/** UI state for the agenda's upcoming-events list; [isLoading] drives its spinner. */
data class AgendaUiState(
    val events: ImmutableList<DisplayEvent> = persistentListOf(),
    val isLoading: Boolean = false
) {
    companion object {
        val EMPTY = AgendaUiState()
        val LOADING = AgendaUiState(isLoading = true)
    }
}

/** Viewing month key (0-indexed month) for the reactive full-height month grid. */
data class MonthKey(val year: Int, val month: Int)

/**
 * Returns the (startDayCode, endDayCode) range, YYYYMMDD, covering the viewing month and one
 * month either side plus the grid's leading and trailing days, so adjacent month-pager pages have
 * data mid-swipe.
 */
private fun monthGridDayCodeRange(year: Int, month: Int): Pair<Int, Int> {
    val prevMonth = LocalDate.of(year, month + 1, 1).minusMonths(1)
    val startDate = prevMonth.withDayOfMonth(1).minusDays(6)
    val nextMonth = LocalDate.of(year, month + 1, 1).plusMonths(1)
    val endDate = nextMonth.withDayOfMonth(nextMonth.lengthOfMonth()).plusDays(13)
    val startDayCode = startDate.year * 10000 + startDate.monthValue * 100 + startDate.dayOfMonth
    val endDayCode = endDate.year * 10000 + endDate.monthValue * 100 + endDate.dayOfMonth
    return startDayCode to endDayCode
}

/**
 * Holds the state of the main calendar screen: the calendar views, search, sync status, sheets
 * and the event forms' reads and writes.
 *
 * The calendar views read Room and device-calendar events together through
 * [DisplayEventRepository]. Room events are written through [EventCoordinator] and read singly
 * through [EventReader]; device-calendar events are written through [DeviceEventWriter] and read
 * singly through [DeviceEventReader].
 */
@HiltViewModel
class HomeViewModel(
    private val eventCoordinator: EventCoordinator,
    private val eventReader: EventReader,
    private val displayEventRepository: DisplayEventRepository,
    private val dataStore: KashCalDataStore,
    private val accountRepository: AccountRepository,
    private val syncScheduler: SyncScheduler,
    private val networkMonitor: NetworkMonitor,
    private val deviceEventReader: DeviceEventReader,
    private val deviceEventWriter: DeviceEventWriter,
    private val attendeeBackfill: org.onekash.kashcal.domain.reader.AttendeeBackfill,
    private val contactEmailReader: org.onekash.kashcal.data.contacts.ContactEmailReader,
    private val context: Context,
    @IoDispatcher private val ioDispatcher: CoroutineDispatcher,
    /** Runs a drag's save, which must finish even when this ViewModel is cleared. */
    private val applicationScope: CoroutineScope,
    private val currentDayCodeProvider: () -> Int,
    /** Hilt passes the app's singleton; the default is for tests that build the ViewModel. */
    private val zoneSource: ZoneSource = ZoneSource(),
) : ViewModel() {

    @Inject
    constructor(
        eventCoordinator: EventCoordinator,
        eventReader: EventReader,
        displayEventRepository: DisplayEventRepository,
        dataStore: KashCalDataStore,
        accountRepository: AccountRepository,
        syncScheduler: SyncScheduler,
        networkMonitor: NetworkMonitor,
        deviceEventReader: DeviceEventReader,
        deviceEventWriter: DeviceEventWriter,
        attendeeBackfill: org.onekash.kashcal.domain.reader.AttendeeBackfill,
        contactEmailReader: org.onekash.kashcal.data.contacts.ContactEmailReader,
        @ApplicationContext context: Context,
        @IoDispatcher ioDispatcher: CoroutineDispatcher,
        @ApplicationScope applicationScope: CoroutineScope,
        zoneSource: ZoneSource = ZoneSource(),
    ) : this(
        eventCoordinator,
        eventReader,
        displayEventRepository,
        dataStore,
        accountRepository,
        syncScheduler,
        networkMonitor,
        deviceEventReader,
        deviceEventWriter,
        attendeeBackfill,
        contactEmailReader,
        context,
        ioDispatcher,
        applicationScope,
        { DayPagerUtils.msToDayCode(System.currentTimeMillis()) },
        zoneSource,
    )

    private val _uiState = MutableStateFlow(HomeUiState())
    val uiState: StateFlow<HomeUiState> = _uiState.asStateFlow()

    // The zone the stored dates and the reads are in; [handleZoneChange] moves both to a new one.
    private var lastHandledZone: ZoneId = ZoneId.systemDefault()

    private val _displayZone = MutableStateFlow(lastHandledZone)

    /**
     * The device zone the home screen is laid out in. It changes after [handleZoneChange] has
     * moved the stored dates; the reactive views below restart their reads on it
     * ([restartOnZoneChange]).
     */
    val displayZone: StateFlow<ZoneId> = _displayZone.asStateFlow()

    /** Emits each key again when [displayZone] changes, so a `flatMapLatest` re-runs its read. */
    private fun <K> Flow<K>.restartOnZoneChange(): Flow<K> = combine(this, _displayZone) { key, _ -> key }

    /** The drag waiting out its Undo window, or being saved; see [savePendingMove]. */
    private val _pendingMove = MutableStateFlow<PendingMove?>(null)

    /** [_pendingMove], read-only, for tests to wait on a save. */
    internal val pendingMoveState: StateFlow<PendingMove?> = _pendingMove.asStateFlow()

    /**
     * A move still saving, or saved and still drawn, when a newer drop took [_pendingMove], so
     * the grid keeps drawing it until its data catches up.
     */
    private val _settlingMove = MutableStateFlow<PendingMove?>(null)

    /** [_settlingMove], read-only, for tests. */
    internal val settlingMoveState: StateFlow<PendingMove?> = _settlingMove.asStateFlow()

    /** The last drag save; the next one waits for it. */
    private var moveSaveJob: Job? = null

    /** The check of a moved copy dropped on another day; see [retargetPendingMove]. */
    private var retargetCheckJob: Job? = null

    /**
     * Pinch-zoom hour-heights awaiting persistence. A pinch calls the setter many times per
     * second; [observeHourHeightPersistence] debounces this so only the settled zoom is written.
     * DROP_OLDEST keeps only the latest pending value.
     */
    private val hourHeightToPersist = MutableSharedFlow<Float>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    /** Planner zoom scales awaiting persistence, debounced like [hourHeightToPersist]. */
    private val plannerZoomToPersist = MutableSharedFlow<Float>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    /** Month view zoom scales awaiting persistence, debounced like [hourHeightToPersist]. */
    private val monthFullZoomToPersist = MutableSharedFlow<Float>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    /** Network connectivity, for the UI. */
    val isOnline: StateFlow<Boolean> = networkMonitor.isOnline

    /** Default reminder for timed events, in minutes before the start. */
    val defaultReminderTimed: StateFlow<Int> = dataStore.defaultReminderMinutes
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 15)

    /** Default reminder for all-day events, in minutes before the start. */
    val defaultReminderAllDay: StateFlow<Int> = dataStore.defaultAllDayReminder
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 1440) // 1 day

    /** Default event duration, in minutes. */
    val defaultEventDuration: StateFlow<Int> = dataStore.defaultEventDuration
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), KashCalDataStore.DEFAULT_EVENT_DURATION_MINUTES)

    /** Whether Quick Add is enabled. */
    val quickAddEnabled: StateFlow<Boolean> = dataStore.quickAddEnabled
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /**
     * Suggests prior event titles matching [prefix] for the form autocomplete.
     *
     * Returns an empty list when the title-suggestions preference is off. The check lives here
     * so the composable doesn't need to know about the preference.
     */
    suspend fun suggestTitles(prefix: String): List<org.onekash.kashcal.data.db.dao.TitleSuggestion> {
        if (!dataStore.getTitleSuggestionsEnabled()) return emptyList()
        return displayEventRepository.suggestTitles(prefix)
    }

    /** Time format preference: "system", "12h" or "24h". */
    val timeFormat: StateFlow<String> = dataStore.timeFormat
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), KashCalDataStore.TIME_FORMAT_SYSTEM)

    /**
     * App theme, derived from the stored theme string; drives KashCalTheme in MainActivity.
     *
     * A cold flow, not stateIn: the activity seeds the first frame with a synchronous read, and
     * this flow's first emission is the same stored value, so the default theme never flashes on
     * cold start. Later writes recolor the app live.
     */
    val themeMode: Flow<org.onekash.kashcal.ui.theme.ThemeMode> = dataStore.theme
        .map { org.onekash.kashcal.ui.theme.ThemeMode.fromPrefValue(it) }

    /**
     * Where app colors come from (dynamic or accent seed); with no explicit choice, the retired
     * teal theme maps to the seed.
     */
    val colorSource: Flow<org.onekash.kashcal.ui.theme.ColorSource> =
        combine(dataStore.colorSource, dataStore.theme) { explicit, legacyTheme ->
            org.onekash.kashcal.ui.theme.ColorSource.fromPrefValue(explicit, legacyTheme)
        }

    /** Current accent seed color (packed ARGB); meaningful when [colorSource] is SEED. */
    val accentSeed: Flow<Int> = dataStore.accentSeed

    /** First day of week preference: 0=system, 1=Sunday, 2=Monday, 7=Saturday. */
    val firstDayOfWeek: StateFlow<Int> = dataStore.firstDayOfWeek
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), Calendar.SUNDAY)

    /**
     * Whether the share-as-card Share icon's first-time coach mark has been shown. False until
     * it first appears, then true for good. The initial value matches the DataStore default
     * (false), so a slow DataStore start doesn't silently suppress the tooltip on a new install.
     */
    val shownShareCardTooltip: StateFlow<Boolean> = dataStore.shownShareCardTooltip
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /** Persists that the share-card coach mark has been shown. */
    fun markShareCardTooltipShown() {
        viewModelScope.launch { dataStore.setShownShareCardTooltip(true) }
    }

    /**
     * Whether the user permanently declined contact suggestions in the attendee picker. When
     * true, the picker's contacts-permission banner is never shown. Survives restart.
     */
    val contactSuggestionsDeclined: StateFlow<Boolean> = dataStore.contactSuggestionsDeclined
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /**
     * Persists that the user declined contact suggestions: "No thanks", or a system-dialog denial
     * that won't prompt again.
     */
    fun declineContactSuggestions() {
        viewModelScope.launch { dataStore.setContactSuggestionsDeclined(true) }
    }

    /** Persists whether the event form's tag row sits above the notes, not below them. */
    fun setTagsAboveNotes(above: Boolean) {
        viewModelScope.launch { dataStore.setTagsAboveNotes(above) }
    }

    /**
     * Zones picked before in the event form's time zone sheet, newest first. Its own flow, kept
     * out of the UI state's combines, so a data store that never emits can't hold them up.
     */
    val recentTimeZones: StateFlow<List<String>> = dataStore.recentTimeZones
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Records [zoneId] as recent with [KashCalDataStore.addRecentTimeZone]. */
    fun recordRecentTimeZone(zoneId: String) {
        viewModelScope.launch { dataStore.addRecentTimeZone(zoneId, TimezoneUtils.getDeviceTimezone()) }
    }

    /** Persists whether the Agenda view's top week bar is expanded. */
    fun setAgendaWeekBarExpanded(expanded: Boolean) {
        viewModelScope.launch { dataStore.setAgendaWeekBarExpanded(expanded) }
    }

    /** Persists whether the Day view's top week-strip date picker is expanded. */
    fun setDayWeekBarExpanded(expanded: Boolean) {
        viewModelScope.launch { dataStore.setDayWeekBarExpanded(expanded) }
    }

    /** Persists whether the time-grid all-day strip is expanded (up to 3 rows). */
    fun setAllDayRowsExpanded(expanded: Boolean) {
        viewModelScope.launch { dataStore.setAllDayRowsExpanded(expanded) }
    }

    /**
     * Persists the user's avatar initials, normalized so the stored value is at most two
     * uppercase letters, or empty to clear.
     */
    fun setUserInitials(raw: String) {
        viewModelScope.launch { dataStore.setUserInitials(normalizeInitials(raw)) }
    }

    /**
     * Pending CalDAV invitations, the rows of `InvitationInboxSheet`. [pendingInvitationsCount]
     * derives from it, so the badge can't disagree with the sheet.
     */
    val pendingInvitations: StateFlow<List<org.onekash.kashcal.domain.reader.PendingInvitation>> =
        eventReader.getPendingInvitations()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Count of pending CalDAV invitations: the single source of truth for it.
     *
     * The app-bar badge and the Invites overflow menu item both read it, so a re-emission during
     * sync can't drift them apart. `distinctUntilChanged` collapses repeated same-size lists,
     * common when sync writes attendees but the NEEDS-ACTION set is unchanged.
     */
    val pendingInvitationsCount: StateFlow<Int> = pendingInvitations
        .map { it.size }
        .distinctUntilChanged()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), 0)

    // Attendee chip surfaces.

    private val quickViewEventId = MutableStateFlow<Long?>(null)
    private val formEventId = MutableStateFlow<Long?>(null)
    private val dayVisibleEventIds = MutableStateFlow<List<Long>>(emptyList())

    /** Attendees of the active quick-view event, for its chips; null when no event is active. */
    @Suppress("OPT_IN_USAGE")
    val quickViewAttendees: StateFlow<EventAttendeeUiState?> =
        quickViewEventId
            .flatMapLatest { id -> if (id == null) flowOf(null) else buildAttendeeFlow(id) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     * The active quick-view event, re-read by id whenever it changes. The sheet renders this over
     * the snapshot taken at tap time, so an edit's new title, time or location shows even when
     * the list that produced the snapshot is stale (search results don't re-run after an edit).
     * Null when no event is active or the event was deleted.
     */
    @Suppress("OPT_IN_USAGE")
    val quickViewEventLive: StateFlow<Event?> =
        quickViewEventId
            .flatMapLatest { id -> if (id == null) flowOf(null) else eventReader.getEventByIdFlow(id) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /** Attendees of the event open in the EventFormSheet, for its read-only chip row. */
    @Suppress("OPT_IN_USAGE")
    val formAttendees: StateFlow<EventAttendeeUiState?> =
        formEventId
            .flatMapLatest { id -> if (id == null) flowOf(null) else buildAttendeeFlow(id) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     * Drives the EventFormSheet's read-only banner and disabled Save. True when the event's
     * ORGANIZER doesn't match its calendar's account, or no account resolves; the rule lives in
     * [org.onekash.kashcal.domain.identity.canEditAsOrganizer].
     */
    @Suppress("OPT_IN_USAGE")
    val formIsReadOnly: StateFlow<Boolean> =
        formEventId
            .flatMapLatest { id ->
                if (id == null) flowOf(false) else flow {
                    val event = eventReader.getEventById(id)
                    val calendar = event?.let { e ->
                        uiState.value.calendars.firstOrNull { it.id == e.calendarId }
                    }
                    val account = calendar?.accountId?.let { accountRepository.getAccountById(it) }
                    emit(
                        event != null && !account.canEditAsOrganizer(event)
                    )
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    /**
     * Attendee models by event ID for the day view's card badges. One Flow for the whole visible
     * set, no per-card subscription; each event's models are built with its own account, so
     * [AttendeeUiModel.isYou] marks the right attendee.
     */
    @Suppress("OPT_IN_USAGE")
    val dayAttendees: StateFlow<Map<Long, List<AttendeeUiModel>>> =
        dayVisibleEventIds
            .flatMapLatest { ids -> buildDayAttendeesFlow(ids) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    fun setQuickViewEventId(eventId: Long?) {
        quickViewEventId.value = eventId
    }

    fun setFormEventId(eventId: Long?) {
        formEventId.value = eventId
    }

    fun setVisibleEventIds(ids: List<Long>) {
        dayVisibleEventIds.value = ids
    }

    // Time-grid (week, 3-day, day) events. The visible dates and [displayZone] are the keys:
    // navigation sets the dates, and [weekEvents] re-queries when a key or the data changes. A
    // create, edit, delete or sync shows up without a manual reload because
    // [DisplayEventRepository.getDisplayEventsForRange] is reactive (#297). The dates are null,
    // and the upstream Flow idle, only until the first time-grid load; leaving the view keeps
    // them.
    private val timeGridRange = MutableStateFlow<TimeGridDates?>(null)

    /** Sets the visible time-grid range; no caller passes null. */
    private fun setTimeGridRange(range: TimeGridDates?) {
        timeGridRange.value = range
    }

    /**
     * Week, 3-day and day grid events, split into timed and all-day, with any load error folded
     * in. Re-emits while subscribed whenever a source of
     * [DisplayEventRepository.getDisplayEventsForRange] changes.
     *
     * Emits no loading or empty state on a range change, unlike [agendaEvents]: the grid keeps
     * the last events until the new range resolves, and an empty emission would blank it
     * mid-swipe.
     */
    @Suppress("OPT_IN_USAGE")
    val weekEvents: StateFlow<WeekEventsUiState> =
        timeGridRange.restartOnZoneChange()
            .flatMapLatest { range ->
                if (range == null) {
                    flowOf(RawWeekEvents.EMPTY)
                } else {
                    // The dates' midnights in the current zone, so a zone change re-reads them.
                    val startMs = WeekViewUtils.dateToEpochMs(range.start)
                    val endMs = WeekViewUtils.dateToEpochMs(range.endInclusive.plusDays(1))
                    displayEventRepository.getDisplayEventsForRange(startMs, endMs)
                        .map { events -> RawWeekEvents(events) }
                        .catch { e ->
                            if (e is CancellationException) throw e
                            Log.e(TAG, "Error loading time-grid events", e)
                            emit(RawWeekEvents(error = e.message ?: "Failed to load events"))
                        }
                }
            }
            .combine(combine(_pendingMove, _settlingMove, ::Pair)) { raw, (move, settling) ->
                Triple(raw, move, settling)
            }
            // Releases a saved move the data has caught up with, then draws the rest; the next
            // emission draws without a released move.
            .onEach { (raw, move, settling) -> releaseRefreshedMoves(raw, move, settling) }
            .map { (raw, move, settling) -> withPendingMove(withPendingMove(raw, settling), move) }
            // Combined after flatMapLatest so toggling the preference re-partitions the events in
            // memory; combined before it, a toggle would cancel and restart the DB query.
            .combine(dataStore.showMultiDayTimedInAllDayStrip) { raw, showMultiDayTimedInAllDayStrip ->
                if (raw.error != null) {
                    WeekEventsUiState.ofError(raw.error)
                } else {
                    WeekEventsUiState.fromEvents(raw.events, showMultiDayTimedInAllDayStrip)
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), WeekEventsUiState.EMPTY)

    // Agenda events, keyed by an [EpochRange]: a [AGENDA_WINDOW_MS] window set on entering the
    // agenda and nulled on leaving, so the upstream Flow and its device-calendar
    // queries go idle while the agenda isn't shown.
    private val agendaRange = MutableStateFlow<EpochRange?>(null)

    /** Sets the agenda window; null clears it when the view is left. */
    private fun setAgendaRange(range: EpochRange?) {
        agendaRange.value = range
    }

    /**
     * Agenda events for the next [AGENDA_WINDOW_MS]: a loading state while the query runs, then
     * the merged Room and device list, or empty on an error. Re-emits while subscribed on the
     * same sources as [weekEvents].
     */
    @Suppress("OPT_IN_USAGE")
    val agendaEvents: StateFlow<AgendaUiState> =
        agendaRange.restartOnZoneChange()
            .flatMapLatest { range ->
                if (range == null) {
                    flowOf(AgendaUiState.EMPTY)
                } else {
                    displayEventRepository.getDisplayEventsForRange(range.startMs, range.endMs)
                        .map { events -> AgendaUiState(events = events, isLoading = false) }
                        .onStart { emit(AgendaUiState.LOADING) }
                        .catch { e ->
                            if (e is CancellationException) throw e
                            Log.e(TAG, "Error observing agenda", e)
                            emit(AgendaUiState.EMPTY)
                        }
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AgendaUiState.EMPTY)

    // Full-height month grid events, keyed by the viewing (year, month): set only while
    // MONTH_FULL is active, null otherwise. The repository groups them by day code. The month and
    // year dots aren't reactive: they come from one-shot queries rebuilt explicitly, for example
    // by reloadCurrentView.
    private val monthGridKey = MutableStateFlow<MonthKey?>(null)

    /** Sets the full-height month grid key; null clears it when the view is left. */
    private fun setMonthGridKey(key: MonthKey?) {
        monthGridKey.value = key
    }

    /**
     * Full-height month grid events for [monthGridDayCodeRange], grouped by day code. Re-emits
     * while subscribed on the sources of [DisplayEventRepository.getDisplayEventsForDateRange].
     */
    @Suppress("OPT_IN_USAGE")
    val monthEvents: StateFlow<ImmutableMap<Int, ImmutableList<DisplayEvent>>> =
        monthGridKey.restartOnZoneChange()
            .flatMapLatest { key ->
                if (key == null) {
                    flowOf(persistentMapOf())
                } else {
                    val (startDayCode, endDayCode) = monthGridDayCodeRange(key.year, key.month)
                    displayEventRepository.getDisplayEventsForDateRange(startDayCode, endDayCode)
                        .catch { e ->
                            if (e is CancellationException) throw e
                            Log.e(TAG, "Error loading month grid events", e)
                            emit(persistentMapOf())
                        }
                }
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), persistentMapOf())

    /** Holds one read of the day sheet's day: its day code and that day's events. */
    private data class DayDetailRead(val dayCode: Int, val events: ImmutableList<DisplayEvent>)

    /**
     * The day sheet's shown day and its events, read on their own for that one day, so a step
     * needs no other view to have the day loaded. Null while the sheet is closed and until the
     * shown day's first read after opening. A step keeps the previous day until the next one
     * reads, so the sheet never shows an empty list between two days; a failed read shows its
     * day with no events. The time of day and the arrows follow [HomeUiState.dayDetailDate] at
     * once whenever it is still the read's day, as after a zone change keeps the local day.
     */
    @Suppress("OPT_IN_USAGE")
    val dayDetail: StateFlow<DayDetailState?> =
        _uiState
            .map { state -> if (state.isDayDetailOpen) DayPagerUtils.msToDayCode(state.dayDetailDate) else null }
            .distinctUntilChanged()
            .restartOnZoneChange()
            .flatMapLatest { dayCode ->
                if (dayCode == null) {
                    flowOf(null)
                } else {
                    displayEventRepository.getDisplayEventsForDateRange(dayCode, dayCode)
                        .map { byDay -> DayDetailRead(dayCode, byDay[dayCode] ?: persistentListOf()) }
                        .catch { e ->
                            if (e is CancellationException) throw e
                            Log.e(TAG, "Error loading day sheet events", e)
                            emit(DayDetailRead(dayCode, persistentListOf()))
                        }
                }
            }
            .combine(_uiState) { read, state -> read?.let { dayDetailState(it, state) } }
            .distinctUntilChanged()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     * Returns [read] as the sheet shows it: at [HomeUiState.dayDetailDate]'s time of day while
     * that is still the read's day, else at the read day's noon until the next read lands; the
     * arrows stop at the [CalendarSpan] ends.
     */
    private fun dayDetailState(read: DayDetailRead, state: HomeUiState): DayDetailState {
        val zone = ZoneId.systemDefault()
        val day = DayPagerUtils.dayCodeToLocalDate(read.dayCode)
        val dateMs = if (state.isDayDetailOpen && DayPagerUtils.msToDayCode(state.dayDetailDate) == read.dayCode) {
            state.dayDetailDate
        } else {
            day.atTime(12, 0).atZone(zone).toInstant().toEpochMilli()
        }
        return DayDetailState(
            dayCode = read.dayCode,
            dateMs = dateMs,
            events = read.events,
            canGoBack = CalendarSpan.canStepDay(day, -1),
            canGoForward = CalendarSpan.canStepDay(day, 1),
        )
    }

    // Planner events, keyed by the day code of the settled week's first day: set only while
    // PLANNER is active, null otherwise, like monthGridKey.
    private val plannerWeekKey = MutableStateFlow<Int?>(null)

    /**
     * The Planner's events for the settled week and one week either side, so a page swiped into
     * view already has its days. Null before the first load after the Planner is entered, and
     * after it is left. A re-key (swipe, Today, a picked date) keeps the previous state until
     * the new range loads, so a page never blanks mid-swipe. Re-emits while subscribed on the
     * sources of [DisplayEventRepository.getDisplayEventsForDateRange] and on the multi-day
     * strip setting.
     */
    @Suppress("OPT_IN_USAGE")
    val plannerState: StateFlow<PlannerWeekState?> =
        plannerWeekKey.restartOnZoneChange()
            .flatMapLatest { weekStartDayCode ->
                if (weekStartDayCode == null) {
                    flowOf(null)
                } else {
                    val weekStart = DayPagerUtils.dayCodeToLocalDate(weekStartDayCode)
                    val rangeStart = DayPagerUtils.localDateToDayCode(weekStart.minusDays(7))
                    val rangeEnd = DayPagerUtils.localDateToDayCode(weekStart.plusDays(13))
                    displayEventRepository.getDisplayEventsForDateRange(rangeStart, rangeEnd)
                        .map { byDay ->
                            PlannerWeekState(
                                eventsByDayCode = byDay,
                                rangeStartDayCode = rangeStart,
                                rangeEndDayCode = rangeEnd,
                                roomSeriesAllDayById = eventReader.lookUpRoomSeriesAllDay(byDay.values.flatten()),
                            )
                        }
                        .catch { e ->
                            if (e is CancellationException) throw e
                            Log.e(TAG, "Error loading planner events", e)
                            emit(PlannerWeekState(persistentMapOf(), rangeStart, rangeEnd))
                        }
                }
            }
            // Combined after flatMapLatest so a toggle re-partitions in memory, as in weekEvents.
            .combine(dataStore.showMultiDayTimedInAllDayStrip) { state, show ->
                state?.copy(showMultiDayTimedInAllDayStrip = show)
            }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    /**
     * Emits the attendee state of [eventId] for the quick view and the form.
     *
     * Resolves the event's calendar and account, runs
     * [org.onekash.kashcal.domain.reader.AttendeeBackfill.backfillIfEmpty] once (a failure is
     * logged and skipped), then maps the attendees Flow through [AttendeeUiModel.fromRoom] with
     * that account so the user is marked `isYou`.
     */
    private fun buildAttendeeFlow(eventId: Long): Flow<EventAttendeeUiState?> = flow {
        val event = eventReader.getEventById(eventId)
        val calendar = event?.let { e ->
            uiState.value.calendars.firstOrNull { it.id == e.calendarId }
        }
        val account = calendar?.accountId?.let { accountRepository.getAccountById(it) }

        try {
            attendeeBackfill.backfillIfEmpty(eventId)
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            Log.w(TAG, "backfillIfEmpty failed for event $eventId: ${e.javaClass.simpleName}")
        }

        emitAll(
            eventReader.getAttendeesForEvent(eventId).map { rows ->
                EventAttendeeUiState(
                    models = AttendeeUiModel.fromRoom(
                        attendees = rows,
                        currentAccount = account,
                        organizerAddress = event?.organizerEmail,
                        organizerName = event?.organizerName
                    ),
                    isCurrentUserOnList = AttendeeUiModel.isCurrentUserOnList(
                        rows, account, event?.organizerEmail
                    )
                )
            }
        )
    }

    /**
     * Emits attendee models by event ID for the day pager's card badges (`EventCardAttendeeBadge`).
     *
     * Resolves each event's account once, from the cached `uiState.calendars` and one
     * [AccountRepository.getAccountById] call per distinct account, then maps every emission of
     * the attendees Flow through [AttendeeUiModel.fromRoom], so the badge needn't resolve
     * identity itself.
     */
    private fun buildDayAttendeesFlow(eventIds: List<Long>): Flow<Map<Long, List<AttendeeUiModel>>> = flow {
        if (eventIds.isEmpty()) {
            emit(emptyMap())
            return@flow
        }

        val events = eventReader.getEventsByIds(eventIds)
        val calendarsById = uiState.value.calendars.associateBy { it.id }
        val accountIds = events.values.mapNotNull { calendarsById[it.calendarId]?.accountId }.toSet()
        val accountsById = accountIds
            .mapNotNull { id -> accountRepository.getAccountById(id)?.let { id to it } }
            .toMap()

        emitAll(
            eventReader.getAttendeesForEvents(eventIds).map { rowsByEventId ->
                rowsByEventId.mapValues { (eventId, rows) ->
                    val event = events[eventId]
                    val calendar = event?.let { calendarsById[it.calendarId] }
                    val account = calendar?.accountId?.let { accountsById[it] }
                    AttendeeUiModel.fromRoom(
                        attendees = rows,
                        currentAccount = account,
                        organizerAddress = event?.organizerEmail,
                        organizerName = event?.organizerName
                    )
                }
            }
        )
    }

    // Set once the startup sync, or the first sync after account setup, has been requested.
    private var hasTriggeredStartupSync = false

    // Debounced search; cancelled when a new query arrives.
    private var searchJob: Job? = null

    // Reads the Recent changes log while its sheet shows.
    private var recentChangesJob: Job? = null

    // The "Reminders are off" banner: the permission facts the activity reported (null until it
    // has), the running evaluation, and a latch set once the user answered, so an evaluation
    // already running can't bring the banner back.
    private var notificationPermissionFacts: NotificationPermissionFacts? = null
    private var remindersOffJob: Job? = null
    private var remindersOffAnswered = false

    /**
     * Whether the immediate sync is running, not just enqueued: an enqueued sync waits for a
     * network that may not come, so it doesn't hold the banner back.
     */
    private var syncWorkRunning = false

    /** Checks which series scopes a staged cross-day drop may offer. */
    private var dragAvailabilityJob: Job? = null

    // On-demand month dots load; cancelled by the next one on a fast swipe.
    private var loadDotsJob: Job? = null

    // Debounced missing-occurrence repair; cancelled by the next one on a rapid swipe.
    private var repairJob: Job? = null
    private var occurrenceRepairDone = false

    // Day pager cache collection; cancelled when the cache is reloaded.
    private var dayEventsCacheJob: Job? = null

    // Debounced day pager range load; cancelled by the next one on a fast swipe.
    private var dayPagerLoadJob: Job? = null

    // Year dots load; cancelled by the next one on a fast year swipe.
    private var yearDotsJob: Job? = null

    // The time-grid range last loaded, so a page inside it doesn't reload; null forces a load.
    private var currentLoadedRange: Pair<LocalDate, LocalDate>? = null

    // Null until the first resume, which only records the day; later resumes snap to today when
    // the day differs.
    private var lastResumeDayCode: Int? = null

    init {
        Log.d(TAG, "ViewModel init")

        // Start the viewing month on today.
        val today = Calendar.getInstance()
        _uiState.update {
            it.copy(
                viewingMonth = today.get(Calendar.MONTH),
                viewingYear = today.get(Calendar.YEAR)
            )
        }

        viewModelScope.launch {
            initializeAsync()
        }

        // Sync status, for the inline banner.
        observeSyncStatus()

        // Sync changes, for the snackbar.
        observeSyncChanges()

        observeDisplaySettings()

        // Device calendar changes, which invalidate the event dots.
        observeDeviceCalendarChanges()

        // Zone changes, which move the stored dates and re-read the home views.
        zoneSource.refresh()
        observeZoneChanges()

        // Persists the settled pinch-zoom level across restarts.
        observeHourHeightPersistence()
        observePlannerZoomPersistence()
        observeMonthFullZoomPersistence()
    }

    /**
     * Loads the startup state off the constructor: calendars, account status, onboarding and
     * What's New, the persisted view and time-grid position, then lands on today. A failure is
     * logged and shown as the sync message.
     */
    private suspend fun initializeAsync() {
        try {
            Log.d(TAG, "initializeAsync - START")

            // Calendar visibility comes from Calendar.isVisible, the source of truth in the DB.
            observeCalendars()

            observeDeviceCalendarDrawerState()

            checkAccountStatus()

            if (readShouldShowOnboarding()) {
                Log.d(TAG, "Showing onboarding sheet (nothing set up yet)")
                _uiState.update { it.copy(showOnboardingSheet = true) }
            }

            // What's New: release notes the user hasn't acknowledged. MainActivity shows them only
            // once onboarding is out of the way. A new install records the current version and
            // shows nothing, so later upgrades are detected.
            initializeWhatsNew()

            // Seed previousNonInsightsMode from the same persisted default, so going back from
            // Insights lands on the user's preferred view, not MONTH. DataStore's VALID_VIEWS
            // refuses to store "insights", so the seed isn't INSIGHTS.
            val defaultView = ViewMode.fromKey(dataStore.getDefaultCalendarView())
            // Seed the persisted time-grid scroll position in the same update that sets viewMode.
            // viewMode starts at MONTH, so the time grid (WeekViewContent) can't compose before
            // this update: the restored value is there on its first composition, before the
            // debounced scroll writer can overwrite it.
            val savedScrollMinutes = dataStore.getWeekViewScrollMinutes()
            // Seed the persisted zoom in the same update. The scroll restore converts the saved
            // clock minutes to pixels with the hour-height, so the zoom must be there on the
            // grid's first composition, or the restore lands on the wrong time. A non-finite
            // stored value falls back to 60 (coerceIn leaves NaN as NaN), and the rest is clamped,
            // so a corrupt value can't render a degenerate grid.
            val storedHourHeight = dataStore.getWeekViewHourHeight()
            val savedHourHeight = (if (storedHourHeight.isFinite()) storedHourHeight else 60f)
                .coerceIn(WeekViewUtils.MIN_HOUR_HEIGHT_DP, WeekViewUtils.MAX_HOUR_HEIGHT_DP)
            _uiState.update {
                it.copy(
                    viewMode = defaultView,
                    previousNonInsightsMode = defaultView,
                    weekViewSavedScrollMinutes = savedScrollMinutes,
                    weekViewHourHeight = savedHourHeight,
                    plannerZoom = clampPlannerZoom(dataStore.getPlannerZoom()),
                    monthFullZoom = clampMonthFullZoom(dataStore.getMonthFullZoom())
                )
            }

            when (defaultView) {
                ViewMode.AGENDA -> {
                    val now = System.currentTimeMillis()
                    setAgendaRange(EpochRange(now, now + AGENDA_WINDOW_MS))
                }
                ViewMode.DAY -> {} // goToToday() below handles week initialization
                ViewMode.THREE_DAYS -> {} // goToToday() below handles week initialization
                ViewMode.WEEK -> {} // goToToday() below handles week initialization
                ViewMode.PLANNER -> enterPlanner()
                ViewMode.MONTH -> {} // goToToday() below handles dot loading + day selection
                ViewMode.MONTH_FULL -> setMonthGridKey(MonthKey(_uiState.value.viewingYear, _uiState.value.viewingMonth))
                ViewMode.YEAR -> loadYearDots(_uiState.value.viewingYear)
                ViewMode.INSIGHTS -> {}
            }

            // Event dots for the current month +/- 6 months.
            val today = Calendar.getInstance()
            buildEventDots(today.get(Calendar.YEAR), today.get(Calendar.MONTH))

            // Land on today in the current view. Cold start lands without animation so the month
            // pager settles in one frame; the Today button keeps its animation.
            goToToday(animate = false)

            Log.d(TAG, "initializeAsync - COMPLETE")
        } catch (e: Exception) {
            Log.e(TAG, "initializeAsync FAILED", e)
            _uiState.update {
                it.copy(syncMessage = "Initialization failed: ${e.message}")
            }
        }
    }

    /**
     * Reads the facts for [shouldShowOnboarding]. A failed read hides the sheet, so startup
     * carries on to What's New and today.
     */
    private suspend fun readShouldShowOnboarding(): Boolean = try {
        shouldShowOnboarding(
            isCompleted = { dataStore.onboardingCompleted.first() },
            hasSignedInSyncAccount = { _uiState.value.isConfigured },
            hasFeedOrBirthdaysAccount = {
                withContext(ioDispatcher) { accountRepository.getAllAccounts() }.any {
                    it.provider == AccountProvider.ICS || it.provider == AccountProvider.CONTACTS
                }
            },
            deviceCalendarsEnabled = { dataStore.deviceCalendarsEnabled.first() },
            eventCount = { withContext(ioDispatcher) { eventReader.getTotalEventCount() } },
        )
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        Log.e(TAG, "Onboarding check failed; not showing the sheet", e)
        false
    }

    // ==================== Reminders are off ====================

    /** What the activity read about the notification permission on its last resume. */
    private data class NotificationPermissionFacts(
        val granted: Boolean,
        val rationaleDue: Boolean,
        val sdkInt: Int,
    )

    /**
     * Takes the notification permission state the activity read on resume and re-checks the
     * "Reminders are off" banner. Below Android 13 the activity reports [granted] as true.
     */
    fun onNotificationPermissionChecked(
        granted: Boolean,
        rationaleDue: Boolean,
        sdkInt: Int = Build.VERSION.SDK_INT,
    ) {
        notificationPermissionFacts = NotificationPermissionFacts(granted, rationaleDue, sdkInt)
        evaluateRemindersOffBanner()
    }

    /**
     * Hides the banner for good and records the ask: called for the banner's Not now and Turn on,
     * and for every answer to Android's notification dialog. A dismissed dialog leaves no
     * rationale, so without this the next resume could show the banner before the answer is
     * written.
     */
    fun endRemindersOffBanner() {
        remindersOffAnswered = true
        remindersOffJob?.cancel()
        _uiState.update { it.copy(remindersOffBannerCount = null) }
        viewModelScope.launch {
            try {
                dataStore.setNotificationAskDone()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to record the notification ask", e)
            }
        }
    }

    /** Confirms a grant from the banner's Turn on with a snackbar. */
    fun onRemindersOffPermissionResult(granted: Boolean) {
        if (granted) showSnackbar(context.getString(R.string.reminders_on_snackbar))
    }

    /**
     * Re-checks the banner once the permission facts are known, one check at a time; a failed
     * read leaves it hidden.
     */
    private fun evaluateRemindersOffBanner() {
        val facts = notificationPermissionFacts ?: return
        if (remindersOffAnswered) return
        remindersOffJob?.cancel()
        remindersOffJob = viewModelScope.launch {
            val count = try {
                readRemindersOffCount(facts)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Reminders-are-off check failed; not showing the banner", e)
                null
            }
            if (remindersOffAnswered) return@launch
            _uiState.update { it.copy(remindersOffBannerCount = count) }
        }
    }

    /**
     * Returns the banner's count when it should show, else null; see
     * [shouldShowRemindersOffBanner].
     */
    private suspend fun readRemindersOffCount(facts: NotificationPermissionFacts): Int? {
        val askDone = dataStore.notificationAskDone.first()
        if (facts.granted) {
            // Remembered, so a later switch-off in Android settings never shows the banner.
            if (!askDone) dataStore.setNotificationAskDone()
            return null
        }
        val deniedCount = dataStore.notificationPermissionDeniedCount.first()
        val alreadyShown = _uiState.value.remindersOffBannerCount != null
        // The cheap facts first: the counts are read only when nothing else rules it out.
        if (!shouldShowRemindersOffBanner(
                sdkInt = facts.sdkInt,
                permissionGranted = false,
                askDone = askDone,
                deniedCount = deniedCount,
                rationaleDue = facts.rationaleDue,
                syncRunning = syncWorkRunning,
                alreadyShown = alreadyShown,
                eventsWithReminders = 1,
            )
        ) return null
        val now = System.currentTimeMillis()
        val windowEnd = now + ReminderScheduler.SCHEDULE_WINDOW_MS
        val roomCount = withContext(ioDispatcher) {
            eventReader.countOccurrencesWithPendingReminders(now, windowEnd)
        }
        val total = roomCount + deviceReminderCount(now, windowEnd)
        return total.takeIf { it > 0 }
    }

    /**
     * Counts device events with a reminder in [fromMs]..[toMs] in the calendars whose reminders
     * KashCal shows: device calendars and their reminders on, enabled calendars minus muted ones.
     */
    private suspend fun deviceReminderCount(fromMs: Long, toMs: Long): Int {
        if (!dataStore.deviceCalendarsEnabled.first()) return 0
        if (!dataStore.deviceCalendarRemindersEnabled.first()) return 0
        val ids = dataStore.enabledDeviceCalendarIds.first() - dataStore.mutedDeviceCalendarIds.first()
        return withContext(ioDispatcher) { deviceEventReader.countInstancesWithReminders(ids, fromMs, toMs) }
    }

    // ==================== Account Status ====================

    /**
     * Sets `isConfigured` to whether an account of a provider with `supportsCalDAV` (iCloud,
     * CalDAV) has credentials.
     */
    private suspend fun checkAccountStatus() {
        val allAccounts = withContext(ioDispatcher) {
            accountRepository.getAllAccounts()
        }
        val syncableAccounts = allAccounts.filter { it.provider.supportsCalDAV }

        val hasConfiguredAccount = syncableAccounts.any { account ->
            withContext(ioDispatcher) { accountRepository.hasCredentials(account.id) }
        }

        _uiState.update {
            it.copy(isConfigured = hasConfiguredAccount)
        }

        if (hasConfiguredAccount) {
            Log.d(TAG, "Account configured (${syncableAccounts.size} syncable accounts)")
        } else {
            Log.d(TAG, "No configured accounts")
        }
    }

    /**
     * Refreshes the account status and the calendars; MainActivity calls it on every resume but
     * the first. When an account is configured and no startup sync was requested yet, it starts
     * a sync with the banner shown.
     */
    fun refreshAccountStatus() {
        viewModelScope.launch {
            checkAccountStatus()

            // observeCalendars follows the DB already; this one-shot reload is a fallback.
            loadCalendars()

            if (_uiState.value.isConfigured && !hasTriggeredStartupSync) {
                // First sync after account setup: the banner confirms it to the user.
                hasTriggeredStartupSync = true
                syncScheduler.setShowBannerForSync(true)
                Log.d(TAG, "refreshAccountStatus: First sync after account setup (with banner)")
                performSync()
            }

            // Rebuild the dots for any new calendars.
            reloadCurrentView()
        }
    }

    // ==================== Startup Sync ====================

    /**
     * Starts the silent startup sync once per ViewModel, when an account is configured. Called
     * from MainActivity's LaunchedEffect, so the lifecycle is STARTED.
     */
    fun triggerStartupSync() {
        if (!_uiState.value.isConfigured) {
            Log.d(TAG, "triggerStartupSync: Not configured, skipping")
            return
        }
        if (hasTriggeredStartupSync) {
            Log.d(TAG, "triggerStartupSync: Already triggered, skipping")
            return
        }
        hasTriggeredStartupSync = true
        syncScheduler.setShowBannerForSync(false)
        Log.d(TAG, "triggerStartupSync: Starting sync (silent)")
        performSync(SyncTrigger.FOREGROUND_APP_OPEN)
    }

    // ==================== Sync Status Observation ====================

    /**
     * Mirrors the immediate sync's WorkManager status into the sync flags and the banner.
     *
     * The banner follows `syncScheduler.showBannerForSync`: set for a forced full sync and the
     * first sync after account setup, clear for the startup, resume and pull-to-refresh syncs.
     * A partial error shows the banner regardless. A failure shows it only with the flag; a
     * failed pull-to-refresh goes to [showError] instead.
     */
    private fun observeSyncStatus() {
        viewModelScope.launch {
            syncScheduler.observeImmediateSyncStatus().collect { status ->
                val showBanner = syncScheduler.showBannerForSync.value
                Log.d(TAG, "Sync status changed: $status (showBanner=$showBanner)")
                syncWorkRunning = status is SyncStatus.Running
                when (status) {
                    is SyncStatus.Running, is SyncStatus.Enqueued -> {
                        // isSyncing is the duplicate-sync guard, true while work is live. It
                        // isn't the spinner: showRefreshSpinner is set only by an in-session
                        // pull-to-refresh, so a status replayed into a new process never shows
                        // it. The banner shows only with the flag.
                        _uiState.update {
                            it.copy(
                                isSyncing = true,
                                showSyncBanner = showBanner,
                                syncBannerState = if (status is SyncStatus.Running)
                                    SyncBannerState.Syncing else SyncBannerState.Preparing,
                                syncErrorDetail = null
                            )
                        }
                    }
                    is SyncStatus.Succeeded -> {
                        occurrenceRepairDone = false
                        val hasPartialError = status.errorMessage != null
                        _uiState.update {
                            it.copy(
                                isSyncing = false,
                                showRefreshSpinner = false,
                                showSyncBanner = showBanner || hasPartialError,
                                syncBannerState = if (hasPartialError)
                                    SyncBannerState.PartialError else SyncBannerState.Success,
                                syncErrorDetail = null
                            )
                        }
                        reloadCurrentView()
                        // The sync's reminders are armed now; re-checked before the banner's delay.
                        evaluateRemindersOffBanner()
                        // Auto-dismiss.
                        if (showBanner || hasPartialError) {
                            delay(if (hasPartialError) 3000 else 2000)
                            _uiState.update { it.copy(showSyncBanner = false) }
                            syncScheduler.resetBannerFlag()
                        }
                    }
                    is SyncStatus.Failed -> {
                        val wasPull = _uiState.value.showRefreshSpinner
                        if (wasPull) {
                            // A pull-to-refresh failed: report it through showError, with no
                            // banner.
                            _uiState.update {
                                it.copy(
                                    isSyncing = false,
                                    showRefreshSpinner = false,
                                    showSyncBanner = false,
                                    syncBannerState = SyncBannerState.Syncing,
                                    syncErrorDetail = null
                                )
                            }
                            // Clear the banner flag so a stale one (for example from a force sync
                            // on another screen) can't leak a banner into the next silent sync.
                            syncScheduler.resetBannerFlag()
                            showError(CalendarError.Unknown(status.errorMessage ?: "Sync failed"))
                            evaluateRemindersOffBanner()
                        } else {
                            // Banner only with the flag (force sync, first sync after setup); a
                            // silent sync's failure shows nothing on a normal app open.
                            _uiState.update {
                                it.copy(
                                    isSyncing = false,
                                    showRefreshSpinner = false,
                                    showSyncBanner = showBanner,
                                    syncBannerState = SyncBannerState.Error,
                                    syncErrorDetail = status.errorMessage
                                )
                            }
                            evaluateRemindersOffBanner()
                            if (showBanner) {
                                delay(3000)
                                _uiState.update { it.copy(showSyncBanner = false) }
                                syncScheduler.resetBannerFlag()
                            }
                        }
                    }
                    is SyncStatus.Idle, is SyncStatus.Cancelled, is SyncStatus.Blocked -> {
                        _uiState.update {
                            it.copy(
                                showSyncBanner = false,
                                showRefreshSpinner = false,
                                isSyncing = false,
                                syncBannerState = SyncBannerState.Syncing  // No stale Error flash
                            )
                        }
                        evaluateRemindersOffBanner()
                    }
                }
            }
        }
    }

    /**
     * Shows a snackbar for every worker sync that published Recent changes (a background sync whose
     * changes [org.onekash.kashcal.sync.notification.ChangeNotifier.notify] announced publishes
     * none), with a "View" action that opens the Recent changes sheet. The published entries are
     * cleared once shown, so a later ViewModel doesn't show them again; the log stays in Room.
     */
    private fun observeSyncChanges() {
        viewModelScope.launch {
            syncScheduler.lastSyncChanges.collect { changes ->
                if (changes.isNotEmpty()) {
                    val message = generateSnackbarMessage(changes, context.resources)
                    if (message != null) {
                        Log.d(TAG, "Sync changes notification: ${changes.size} changes")
                        showSnackbar(message, context.getString(R.string.action_view)) { openRecentChanges() }
                    }
                    syncScheduler.clearSyncChanges()
                }
            }
        }
    }

    /**
     * Copies the display preferences into uiState as they change (emojis, time format, first day
     * of week, week numbers, the bars' expanded states, tag placement, initials), plus the recent
     * tags and tag colors.
     */
    private fun observeDisplaySettings() {
        viewModelScope.launch {
            dataStore.showEventEmojis.collect { showEmojis ->
                _uiState.update { it.copy(showEventEmojis = showEmojis) }
            }
        }
        viewModelScope.launch {
            dataStore.timeFormat.collect { format ->
                _uiState.update { it.copy(timeFormat = format) }
            }
        }
        viewModelScope.launch {
            dataStore.firstDayOfWeek.collect { day ->
                _uiState.update { it.copy(firstDayOfWeek = day) }
                // Planner pages count weeks from a week start, which a new first day moves.
                if (_uiState.value.plannerAnchorDayCode != null) reanchorPlanner()
            }
        }
        viewModelScope.launch {
            dataStore.showWeekNumbers.collect { show ->
                _uiState.update { it.copy(showWeekNumbers = show) }
            }
        }
        viewModelScope.launch {
            dataStore.showMonthFullGridLines.collect { show ->
                _uiState.update { it.copy(showMonthFullGridLines = show) }
            }
        }
        viewModelScope.launch {
            dataStore.agendaWeekBarExpanded.collect { expanded ->
                _uiState.update { it.copy(agendaWeekBarExpanded = expanded) }
            }
        }
        viewModelScope.launch {
            dataStore.dayWeekBarExpanded.collect { expanded ->
                _uiState.update { it.copy(dayWeekBarExpanded = expanded) }
            }
        }
        viewModelScope.launch {
            dataStore.allDayRowsExpanded.collect { expanded ->
                _uiState.update { it.copy(allDayRowsExpanded = expanded) }
            }
        }
        viewModelScope.launch {
            dataStore.tagsAboveNotes.collect { above ->
                _uiState.update { it.copy(tagsAboveNotes = above) }
            }
        }
        viewModelScope.launch {
            dataStore.userInitials.collect { initials ->
                _uiState.update { it.copy(userInitials = initials) }
            }
        }
        viewModelScope.launch {
            eventReader.getRecentCategories().collect { tags ->
                _uiState.update { it.copy(categorySuggestions = tags.toPersistentList()) }
            }
        }
        viewModelScope.launch {
            eventReader.observeTagColors().collect { colors ->
                _uiState.update { it.copy(tagColors = colors.toPersistentMap()) }
            }
        }
    }

    /**
     * Rebuilds the event dots on each device calendar change signal (a ContentObserver signal
     * from CalendarProviderManager). The day pager, agenda, time grid and month grid follow the
     * signal themselves through DisplayEventRepository's combined flows.
     */
    private fun observeDeviceCalendarChanges() {
        viewModelScope.launch {
            displayEventRepository.deviceCalendarChangeSignal
                .collect { signal ->
                    if (signal > 0) {
                        _uiState.update {
                            it.copy(
                                loadedMonths = persistentSetOf(),
                                eventDots = persistentMapOf()
                            )
                        }
                        // Rebuild around the viewing month.
                        buildEventDots(
                            _uiState.value.viewingYear,
                            _uiState.value.viewingMonth
                        )
                    }
                }
        }
    }

    /** Handles each device zone [ZoneSource] reports; see [handleZoneChange]. */
    private fun observeZoneChanges() {
        viewModelScope.launch {
            zoneSource.zone.collect { handleZoneChange(it) }
        }
    }

    /**
     * Moves the home screen to [newZone] when it differs from the zone last handled; a zone
     * already handled (the collector after [onAppResume], or the first emission) does nothing.
     *
     * The dates kept as local midnights move to the same date's midnight in [newZone] (the day
     * sheet's date keeps its time of day too), the cached dots are dropped with them, and the
     * time-grid pager, whose pages count from today, moves to the page of the date it showed.
     * Then [displayZone] changes, which restarts the reactive reads, the dots and the day pager
     * cache are rebuilt ([reloadCurrentView]), and an open search runs again.
     */
    private fun handleZoneChange(newZone: ZoneId) {
        val oldZone = lastHandledZone
        if (newZone == oldZone) return
        lastHandledZone = newZone
        Log.d(TAG, "Zone changed from $oldZone to $newZone")

        val oldToday = LocalDate.now(oldZone)
        val newToday = LocalDate.now(newZone)
        val state = _uiState.value
        val newPagerPosition = rezonePagerPosition(
            state.weekViewPagerPosition, state.viewMode, state.firstDayOfWeek, oldToday, newToday
        )
        _uiState.update {
            it.copy(
                selectedDate = rezoneMidnight(it.selectedDate, oldZone, newZone),
                cacheRangeCenter = rezoneMidnight(it.cacheRangeCenter, oldZone, newZone),
                // The day sheet holds the tapped day at a time of day, which seeds "+".
                dayDetailDate = rezoneLocalDateTime(it.dayDetailDate, oldZone, newZone),
                searchDateRangeStart = it.searchDateRangeStart
                    ?.let { ms -> rezoneMidnight(ms, oldZone, newZone) },
                searchDateFilter = it.searchDateFilter?.let { filter -> rezoneDateFilter(filter, oldZone, newZone) },
                loadedMonths = persistentSetOf(),
                loadedYears = persistentSetOf(),
                eventDots = persistentMapOf(),
            )
        }
        if (newPagerPosition != state.weekViewPagerPosition) {
            if (state.viewMode.isTimeGrid) {
                _uiState.update { it.copy(pendingWeekViewPagerPosition = newPagerPosition) }
                onDayPagerPageChanged(newPagerPosition)
            } else {
                _uiState.update { it.copy(weekViewPagerPosition = newPagerPosition) }
            }
        }
        _displayZone.value = newZone
        reloadCurrentView()
        // reloadCurrentView leaves the day pager cache alone in MONTH_FULL, but the Month view
        // comes back to it, and its old job would write the old zone's center back.
        val center = _uiState.value.cacheRangeCenter
        if (_uiState.value.viewMode == ViewMode.MONTH_FULL && center != 0L) {
            loadEventsForDayPagerRange(center)
        }
        // Search results hold the old zone's ranges, day codes and past rule.
        restartSearch()
    }

    // ==================== Sync Operations ====================

    /**
     * Runs a pull-to-refresh sync, the only sync that shows the refresh spinner, a contact sync
     * and a refresh of every feed that is not paused. Unconfigured it shows a snackbar.
     * While another sync runs (including one waiting offline for the network) it only requests
     * the feed refresh; otherwise, offline, it shows an error.
     */
    fun refreshSync() {
        if (!_uiState.value.isConfigured) {
            Log.d(TAG, "Pull-to-refresh: not configured, showing snackbar")
            showSnackbar("No sync accounts configured")
            return
        }
        if (_uiState.value.isSyncing) {
            Log.d(TAG, "Sync already in progress, skipping calendar sync, requesting feeds")
            // A resume or startup sync doesn't refresh the feeds. Repeat requests are safe:
            // see [SyncScheduler.requestImmediateIcsRefresh].
            syncScheduler.requestImmediateIcsRefresh()
            return
        }
        if (!networkMonitor.isOnline.value) {
            Log.d(TAG, "Pull-to-refresh: offline, showing error")
            showError(CalendarError.Network.Offline)
            return
        }
        _uiState.update { it.copy(showRefreshSpinner = true) }
        syncScheduler.setShowBannerForSync(false)
        Log.d(TAG, "Pull-to-refresh: starting sync (with spinner)")
        performSync(SyncTrigger.FOREGROUND_PULL_TO_REFRESH)
        // The contact worker syncs only accounts with contact sync enabled, so requesting it
        // unconditionally is cheap.
        syncScheduler.requestImmediateContactSync()
        // Feeds need their own request ([SyncScheduler.requestImmediateIcsRefresh]). Of the
        // syncs Home starts only the pull refreshes them: a resume would re-download every feed
        // each time the app is opened. [IcsSubscriptionRepository.forceRefreshAll] skips paused
        // feeds.
        syncScheduler.requestImmediateIcsRefresh()
    }

    /**
     * Requests a full sync that ignores the ctag and sync-token, with the banner, unless a sync
     * is running.
     */
    fun forceFullSync() {
        if (_uiState.value.isSyncing) {
            Log.d(TAG, "Sync already in progress, ignoring force sync")
            return
        }
        syncScheduler.setShowBannerForSync(true)
        Log.d(TAG, "Force full sync requested (with banner)")

        // A forced sync gives parse failures a fresh set of retries (v16.7.0).
        viewModelScope.launch {
            dataStore.clearAllParseFailureRetries()
        }

        syncScheduler.requestImmediateSync(
            forceFullSync = true,
            trigger = SyncTrigger.FOREGROUND_MANUAL,
            showNotification = true
        )
    }

    /**
     * Starts a silent sync unless one is running. MainActivity.onResume calls it on a return
     * from outside the app.
     *
     * No cooldown; every resume syncs, because:
     * - Casual users have long gaps (hours) between app opens anyway
     * - The ctag check is lightweight (~50ms) if nothing changed
     * - Shared calendar users need fresh data when returning to the app
     */
    fun syncOnResumeIfNeeded() {
        if (!_uiState.value.isConfigured) {
            Log.d(TAG, "syncOnResumeIfNeeded: Not configured, skipping")
            return
        }
        if (_uiState.value.isSyncing) {
            Log.d(TAG, "syncOnResumeIfNeeded: Already syncing, skipping")
            return
        }
        Log.d(TAG, "syncOnResumeIfNeeded: Triggering sync on app resume")
        syncScheduler.setShowBannerForSync(false)
        performSync(SyncTrigger.FOREGROUND_APP_OPEN)
    }

    /**
     * Requests an immediate sync, unless unconfigured or already syncing.
     *
     * Sets isSyncing at once as the duplicate-sync guard, then enqueues the work. Every other
     * state update (isSyncing false, reloadCurrentView) comes from [observeSyncStatus] as
     * WorkManager reports the status.
     *
     * @param trigger the trigger recorded in the sync history
     */
    private fun performSync(trigger: SyncTrigger = SyncTrigger.FOREGROUND_MANUAL) {
        if (!_uiState.value.isConfigured) {
            Log.d(TAG, "performSync: Not configured, skipping")
            return
        }
        // A second enqueue would replace the live sync, and could attach an in-flight pull's
        // spinner to a different silent sync, whose failure would then read as a pull failure.
        // Not every caller checks isSyncing, so the guard lives here.
        if (_uiState.value.isSyncing) {
            Log.d(TAG, "performSync: Sync already in progress, skipping")
            return
        }

        // Closes the window before observeSyncStatus receives Running. Only a pull-to-refresh
        // sets the spinner (showRefreshSpinner), so this guard shows nothing on its own.
        _uiState.update { it.copy(isSyncing = true) }

        Log.d(TAG, "performSync: Requesting immediate sync (trigger=${trigger.name})")
        syncScheduler.requestImmediateSync(trigger = trigger)
    }

    // ==================== Calendar Loading ====================

    /**
     * Keeps the calendars, their drawer groups, the device calendar groups and the default
     * calendar in uiState as the DB and preferences change.
     *
     * The default is the user's preference from Settings: a device calendar as stored, a Room
     * calendar only while it exists, otherwise null.
     */
    private fun observeCalendars() {
        viewModelScope.launch {
            try {
                combine(
                    eventCoordinator.getAllCalendars(),
                    eventCoordinator.getAllAccounts(),
                    dataStore.defaultCalendar,
                    dataStore.deviceCalendarsEnabled,
                    dataStore.enabledDeviceCalendarIds
                ) { calendars, accounts, userPrefDefault, deviceEnabled, enabledIds ->
                    val validatedDefault = when (userPrefDefault) {
                        is DefaultCalendar.Room -> {
                            if (calendars.any { it.id == userPrefDefault.calendarId }) userPrefDefault
                            else null
                        }
                        is DefaultCalendar.Device -> userPrefDefault
                        null -> null
                    }
                    val groups = CalendarGroup.fromCalendarsAndAccounts(
                        calendars,
                        accounts,
                        localLabel = context.getString(R.string.drawer_account_offline),
                        icsLabel = context.getString(R.string.subscriptions_title),
                        localizeCalendarName = { it.localizedDisplayName(context.resources) }
                    )
                    val deviceCalendars = deviceEventReader.getEnabledDeviceCalendars(deviceEnabled, enabledIds)
                    val deviceGroups = CalendarGroup.fromDeviceCalendars(deviceCalendars, writableOnly = true)
                    CalendarsSnapshot(calendars, groups, validatedDefault, deviceGroups)
                }.collect { snap ->
                    _uiState.update {
                        it.copy(
                            calendars = snap.calendars.toPersistentList(),
                            calendarGroups = snap.groups.toPersistentList(),
                            deviceCalendarGroups = snap.deviceGroups.toPersistentList(),
                            defaultCalendar = snap.validatedDefault
                        )
                    }
                    Log.d(TAG, "Calendars updated: ${snap.calendars.size} calendars, ${snap.groups.size} groups, ${snap.deviceGroups.size} device groups, default=${snap.validatedDefault}")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Error observing calendars", e)
            }
        }
    }

    /** Loads the same state as [observeCalendars] once, for a manual refresh. */
    private fun loadCalendars() {
        viewModelScope.launch {
            try {
                val snap = withContext(ioDispatcher) {
                    val cals = eventCoordinator.getAllCalendars().first()
                    val accounts = eventCoordinator.getAllAccounts().first()
                    val userPrefDefault = dataStore.getDefaultCalendar()
                    val validDefault = when (userPrefDefault) {
                        is DefaultCalendar.Room -> {
                            if (cals.any { it.id == userPrefDefault.calendarId }) userPrefDefault
                            else null
                        }
                        is DefaultCalendar.Device -> userPrefDefault
                        null -> null
                    }
                    val calGroups = CalendarGroup.fromCalendarsAndAccounts(
                        cals,
                        accounts,
                        localLabel = context.getString(R.string.drawer_account_offline),
                        icsLabel = context.getString(R.string.subscriptions_title),
                        localizeCalendarName = { it.localizedDisplayName(context.resources) }
                    )
                    val deviceEnabled = dataStore.getDeviceCalendarsEnabled()
                    val enabledIds = dataStore.getEnabledDeviceCalendarIds()
                    val deviceCalendars = deviceEventReader.getEnabledDeviceCalendars(deviceEnabled, enabledIds)
                    val deviceGroups = CalendarGroup.fromDeviceCalendars(deviceCalendars, writableOnly = true)
                    CalendarsSnapshot(cals, calGroups, validDefault, deviceGroups)
                }

                _uiState.update {
                    it.copy(
                        calendars = snap.calendars.toPersistentList(),
                        calendarGroups = snap.groups.toPersistentList(),
                        deviceCalendarGroups = snap.deviceGroups.toPersistentList(),
                        defaultCalendar = snap.validatedDefault
                    )
                }
                Log.d(TAG, "Loaded ${snap.calendars.size} calendars, ${snap.groups.size} groups, ${snap.deviceGroups.size} device groups, default=${snap.validatedDefault}")
            } catch (e: Exception) {
                Log.e(TAG, "Error loading calendars", e)
            }
        }
    }

    /**
     * Keeps the device calendar drawer state in uiState: the device calendars flag, the enabled
     * calendars, the hidden IDs, the muted IDs and the device reminders setting. Only a change to
     * the device calendars flag or the enabled IDs queries the provider for the calendar list; the
     * others only update state.
     */
    private fun observeDeviceCalendarDrawerState() {
        viewModelScope.launch {
            combine(
                dataStore.deviceCalendarsEnabled,
                dataStore.enabledDeviceCalendarIds
            ) { enabled, enabledIds ->
                Pair(enabled, enabledIds)
            }.collect { (enabled, enabledIds) ->
                val deviceCalendars = deviceEventReader.getEnabledDeviceCalendars(enabled, enabledIds)
                _uiState.update {
                    it.copy(
                        deviceCalendarsEnabled = enabled,
                        enabledDeviceCalendars = deviceCalendars.toPersistentList()
                    )
                }
            }
        }
        viewModelScope.launch {
            dataStore.hiddenDeviceCalendarIds.collect { hiddenIds ->
                _uiState.update {
                    it.copy(hiddenDeviceCalendarIds = hiddenIds.toPersistentSet())
                }
            }
        }
        viewModelScope.launch {
            dataStore.mutedDeviceCalendarIds.collect { mutedIds ->
                _uiState.update {
                    it.copy(mutedDeviceCalendarIds = mutedIds.toPersistentSet())
                }
            }
        }
        viewModelScope.launch {
            dataStore.deviceCalendarRemindersEnabled.collect { enabled ->
                _uiState.update { it.copy(deviceRemindersEnabled = enabled) }
            }
        }
    }

    /** Reloads the calendars once. */
    fun refreshCalendars() {
        loadCalendars()
    }

    // ==================== Calendar Visibility ====================

    /** Toggles a Room calendar's visibility, stored in Calendar.isVisible (the source of truth). */
    fun toggleCalendarVisibility(calendarId: Long) {
        viewModelScope.launch {
            val calendar = _uiState.value.calendars.find { it.id == calendarId }
            val newVisible = !(calendar?.isVisible ?: true)

            // The calendars Flow carries the change to the UI.
            eventCoordinator.setCalendarVisibility(calendarId, newVisible)

            // Only the dots need a rebuild: they come from a one-shot query, and the other
            // views follow the visibility through their Flows.
            buildEventDots(_uiState.value.viewingYear, _uiState.value.viewingMonth)
        }
    }

    /**
     * Toggles a device calendar's visibility in the drawer. It's stored in the hidden-IDs
     * preference and doesn't affect reminders or which calendars are enabled.
     */
    fun toggleDeviceCalendarVisibility(calendarId: Long) {
        viewModelScope.launch {
            eventCoordinator.toggleDeviceCalendarVisibility(calendarId)
            reloadCurrentView()
        }
    }

    // ==================== Event Dots ====================

    /**
     * Encodes a year and 0-indexed month as `year * 12 + month`, so month ranges compare and step
     * across year boundaries.
     */
    private fun encodeMonth(year: Int, month: Int): Int = year * 12 + month

    /** Decodes [encodeMonth]'s value back to (year, 0-indexed month). */
    private fun decodeMonth(encoded: Int): Pair<Int, Int> = (encoded / 12) to (encoded % 12)

    /**
     * Returns true when a month's dots finished loading. `loadedMonths` records only completed
     * loads, so a cancelled one isn't a cache hit.
     */
    private fun isMonthCached(year: Int, month: Int): Boolean {
        val encoded = encodeMonth(year, month)
        return encoded in _uiState.value.loadedMonths
    }

    /** Loads a month's dots unless they're cached. */
    private fun ensureDotsForMonth(year: Int, month: Int) {
        if (!isMonthCached(year, month)) {
            loadDotsForMonth(year, month)
        }
    }

    /**
     * Loads one month's dots on demand, for months outside the initial cache. Cancels a load
     * still running, for a fast swipe.
     */
    private fun loadDotsForMonth(year: Int, month: Int) {
        loadDotsJob?.cancel()

        loadDotsJob = viewModelScope.launch {
            try {
                // month is 0-indexed (Calendar.MONTH); LocalDate's is 1-indexed.
                val firstDay = LocalDate.of(year, month + 1, 1)
                val lastDay = firstDay.withDayOfMonth(firstDay.lengthOfMonth())
                val startDayCode = firstDay.year * 10000 + firstDay.monthValue * 100 + firstDay.dayOfMonth
                val endDayCode = lastDay.year * 10000 + lastDay.monthValue * 100 + lastDay.dayOfMonth

                val eventsMap = withContext(ioDispatcher) {
                    displayEventRepository.getDisplayEventsGroupedByDayOnce(startDayCode, endDayCode)
                }

                val monthKey = String.format(java.util.Locale.ROOT, "%04d-%02d", year, month + 1)
                val monthDots = mutableMapOf<Int, MutableList<Int>>()

                for ((dayCode, events) in eventsMap) {
                    val (occYear, occMonth, day) = parseDayFormat(dayCode)
                    // Multi-day events spanning a month boundary expand into dayCodes
                    // from both months; ignore the ones outside the loaded month so
                    // a Dec 31→Jan 1 event doesn't paint a phantom dot on day 1 of
                    // the wrong month.
                    if (occYear != year || occMonth != month) continue
                    val dayColors = monthDots.getOrPut(day) { mutableListOf() }
                    for (event in events) {
                        val color = (event.eventColor ?: event.calendarColor).takeIf { it != 0 } ?: 0xFF6200EE.toInt()
                        if (!dayColors.contains(color)) {
                            dayColors.add(color)
                        }
                    }
                }

                val currentDots = _uiState.value.eventDots.toMutableMap()
                currentDots[monthKey] = monthDots.mapValues { it.value.toPersistentList() }.toPersistentMap()

                // Marked only once loaded, so a cancelled load leaves the month uncached.
                val loadedMonthEncoded = encodeMonth(year, month)
                _uiState.update {
                    it.copy(
                        eventDots = currentDots.toPersistentMap(),
                        loadedMonths = it.loadedMonths.adding(loadedMonthEncoded)
                    )
                }

                Log.d(TAG, "Loaded dots for $year-${month + 1}, total cached months: ${_uiState.value.loadedMonths.size}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error loading dots for month $year-${month + 1}", e)
            }
        }
    }

    /**
     * Rebuilds the event dots for the given month +/- 6 months, replacing the cached dots and
     * the loaded-months set.
     */
    private fun buildEventDots(year: Int, month: Int) {
        viewModelScope.launch {
            try {
                val dots = mutableMapOf<String, MutableMap<Int, MutableList<Int>>>()

                val centerEncoded = encodeMonth(year, month)
                val startEncoded = centerEncoded - 6
                val endEncoded = centerEncoded + 6

                val (startYear, startMonth) = decodeMonth(startEncoded)
                val (endYear, endMonth) = decodeMonth(endEncoded)
                val firstDay = LocalDate.of(startYear, startMonth + 1, 1)
                val lastDay = LocalDate.of(endYear, endMonth + 1, 1)
                    .withDayOfMonth(LocalDate.of(endYear, endMonth + 1, 1).lengthOfMonth())
                val startDayCode = firstDay.year * 10000 + firstDay.monthValue * 100 + firstDay.dayOfMonth
                val endDayCode = lastDay.year * 10000 + lastDay.monthValue * 100 + lastDay.dayOfMonth

                // Room and device events, grouped by day.
                val eventsMap = withContext(ioDispatcher) {
                    displayEventRepository.getDisplayEventsGroupedByDayOnce(startDayCode, endDayCode)
                }

                // The repository already puts a multi-day event in each of its days.
                for ((dayCode, events) in eventsMap) {
                    val (occYear, occMonth, day) = parseDayFormat(dayCode)
                    val key = String.format(java.util.Locale.ROOT, "%04d-%02d", occYear, occMonth + 1)

                    val monthMap = dots.getOrPut(key) { mutableMapOf() }
                    val dayColors = monthMap.getOrPut(day) { mutableListOf() }
                    for (event in events) {
                        val color = (event.eventColor ?: event.calendarColor).takeIf { it != 0 } ?: 0xFF6200EE.toInt()
                        if (!dayColors.contains(color)) {
                            dayColors.add(color)
                        }
                    }
                }

                val immutableDots = dots.mapValues { (_, monthMap) ->
                    monthMap.mapValues { (_, dayColors) -> dayColors.toPersistentList() }.toPersistentMap()
                }.toPersistentMap()

                val loadedMonthsSet = (startEncoded..endEncoded)
                    .toSet()
                    .toPersistentSet()

                _uiState.update {
                    it.copy(
                        eventDots = immutableDots,
                        loadedMonths = loadedMonthsSet
                    )
                }

                Log.d(TAG, "Built event dots for ${dots.size} months, loaded ${loadedMonthsSet.size} months: $startYear-${startMonth + 1} to $endYear-${endMonth + 1}")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error building event dots", e)
            }
        }
    }

    // ==================== Year View Dots ====================

    /**
     * Loads the event dots for a whole year and merges them into the cached dots. Cancels a
     * load still running, for a fast swipe.
     */
    private fun loadYearDots(year: Int) {
        yearDotsJob?.cancel()

        yearDotsJob = viewModelScope.launch {
            try {
                val startDayCode = year * 10000 + 101   // Jan 1
                val endDayCode = year * 10000 + 1231    // Dec 31

                val eventsMap = withContext(ioDispatcher) {
                    displayEventRepository.getDisplayEventsGroupedByDayOnce(startDayCode, endDayCode)
                }

                val dots = mutableMapOf<String, MutableMap<Int, MutableList<Int>>>()

                for ((dayCode, events) in eventsMap) {
                    val (occYear, occMonth, day) = parseDayFormat(dayCode)
                    val key = String.format(java.util.Locale.ROOT, "%04d-%02d", occYear, occMonth + 1)

                    val monthMap = dots.getOrPut(key) { mutableMapOf() }
                    val dayColors = monthMap.getOrPut(day) { mutableListOf() }
                    for (event in events) {
                        val color = (event.eventColor ?: event.calendarColor).takeIf { it != 0 } ?: 0xFF6200EE.toInt()
                        if (!dayColors.contains(color)) {
                            dayColors.add(color)
                        }
                    }
                }

                // Merged per month: a month this load found no events in keeps its cached dots.
                val currentDots = _uiState.value.eventDots.toMutableMap()
                for ((key, monthMap) in dots) {
                    currentDots[key] = monthMap.mapValues { it.value.toPersistentList() }.toPersistentMap()
                }

                _uiState.update {
                    it.copy(
                        eventDots = currentDots.toPersistentMap(),
                        loadedYears = it.loadedYears.adding(year)
                    )
                }

                Log.d(TAG, "Loaded year dots for $year, ${dots.size} months with events")
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error loading year dots for $year", e)
            }
        }
    }

    /** Loads a year's dots unless they're cached. */
    fun ensureDotsForYear(year: Int) {
        if (year !in _uiState.value.loadedYears) {
            loadYearDots(year)
        }
    }

    // ==================== Navigation ====================

    /**
     * Moves the current view to today: the day and week pagers to today's page, the agenda to
     * its top, the month views to today's month with today selected, the year view to this
     * year, the Planner to this week. Insights is left alone.
     *
     * @param animate true (the Today button) animates the month pager's scroll; false (the
     *   cold-start landing) jumps so the pager settles in one frame. Only the month views read
     *   it.
     */
    fun goToToday(animate: Boolean = true) {
        when (_uiState.value.viewMode) {
            ViewMode.DAY, ViewMode.THREE_DAYS, ViewMode.WEEK -> {
                goToTodayWeek()
            }
            ViewMode.AGENDA -> {
                _uiState.update { it.copy(pendingScrollAgendaToTop = true) }
            }
            ViewMode.MONTH, ViewMode.MONTH_FULL -> {
                val today = Calendar.getInstance()
                val year = today.get(Calendar.YEAR)
                val month = today.get(Calendar.MONTH)

                _uiState.update {
                    it.copy(
                        viewingYear = year,
                        viewingMonth = month,
                        pendingNavigateToToday = animate,
                        pendingNavigateToTodayInstant = !animate
                    )
                }

                if (_uiState.value.viewMode == ViewMode.MONTH_FULL) {
                    setMonthGridKey(MonthKey(year, month))
                }

                selectDate(today.timeInMillis)
            }
            ViewMode.YEAR -> {
                _uiState.update { it.copy(pendingNavigateToToday = true) }
            }
            ViewMode.PLANNER -> goToTodayPlanner()
            ViewMode.INSIGHTS -> {}
        }
    }

    /** Clears the navigate-to-today flag once the UI has consumed it. */
    fun clearNavigateToToday() {
        _uiState.update { it.copy(pendingNavigateToToday = false) }
    }

    /** Clears the instant navigate-to-today flag once the UI has consumed it. */
    fun clearNavigateToTodayInstant() {
        _uiState.update { it.copy(pendingNavigateToTodayInstant = false) }
    }

    /**
     * Moves the month pager to [date]'s month and selects [date]. MainActivity calls it for a
     * GoToDate pending action (a widget's go-to-date), after a Quick Add save, and to land on a
     * device event's start date when its occurrence doesn't resolve. A date outside the
     * [CalendarSpan] lands on its nearest end, a day the month pager can show.
     */
    fun navigateToDate(requested: LocalDate) {
        val date = CalendarSpan.clamp(requested)
        _uiState.update {
            it.copy(
                viewingYear = date.year,
                viewingMonth = date.monthValue - 1,  // 0-indexed
                pendingNavigateToMonth = date.year to (date.monthValue - 1)
            )
        }

        val dateMs = date.atStartOfDay(ZoneId.systemDefault())
            .toInstant()
            .toEpochMilli()
        selectDate(dateMs)
    }

    /** Clears the scroll-agenda-to-top flag once the UI has consumed it. */
    fun clearScrollAgendaToTop() {
        _uiState.update { it.copy(pendingScrollAgendaToTop = false) }
    }

    /**
     * Moves the month pager to a month (0-based), closes the year overlay and loads its dots if
     * needed. A month outside the [CalendarSpan] lands on its nearest end month.
     */
    fun navigateToMonth(requestedYear: Int, requestedMonth: Int) {
        val target = CalendarSpan.clamp(YearMonth.of(requestedYear, requestedMonth + 1))
        val year = target.year
        val month = target.monthValue - 1
        _uiState.update {
            it.copy(
                viewingYear = year,
                viewingMonth = month,
                pendingNavigateToMonth = year to month,
                showYearOverlay = false
            )
        }

        // Loads only an uncached month, not a full rebuild.
        ensureDotsForMonth(year, month)
    }

    /** Clears the navigate-to-month flag once the UI has consumed it. */
    fun clearNavigateToMonth() {
        _uiState.update { it.copy(pendingNavigateToMonth = null) }
    }

    /** Sets the viewing month after a month-pager swipe and loads what that month needs. */
    fun setViewingMonth(year: Int, month: Int) {
        _uiState.update {
            it.copy(
                viewingYear = year,
                viewingMonth = month
            )
        }

        // MONTH_FULL skips the dots: its grid has the full events.
        if (_uiState.value.viewMode != ViewMode.MONTH_FULL) {
            ensureDotsForMonth(year, month)
        }

        if (_uiState.value.viewMode == ViewMode.MONTH_FULL) {
            setMonthGridKey(MonthKey(year, month))
        }

        triggerOccurrenceRepair(year, month)
    }

    /**
     * Regenerates the series that have no occurrence rows, 500 ms after the last month swipe,
     * until a run repairs nothing (reset after each successful sync), and reloads the month's
     * dots when it repaired any. Extending series to the month the user reaches is the read's
     * own job: each [DisplayEventRepository] range read expands its range first.
     */
    private fun triggerOccurrenceRepair(year: Int, month: Int) {
        if (occurrenceRepairDone) return
        repairJob?.cancel()
        repairJob = viewModelScope.launch {
            delay(500L)

            try {
                val repaired = withContext(ioDispatcher) { eventCoordinator.repairMissingOccurrences() }
                if (repaired == 0) occurrenceRepairDone = true
                if (repaired > 0) {
                    Log.d(TAG, "Repaired occurrences of $repaired series (navigated to $year-${month + 1})")
                    loadDotsForMonth(year, month)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Failed to repair occurrences: ${e.message}")
            }
        }
    }

    // ==================== Week View Navigation ====================

    /** Moves the day or week pager back one step (the view mode's step); no-op at page 0. */
    fun navigateDaysPagerPrevious() {
        val currentPage = _uiState.value.weekViewPagerPosition
        if (currentPage <= 0) return
        val step = _uiState.value.viewMode.pagerNextStep ?: return
        val targetPage = currentPage - step
        _uiState.update { it.copy(pendingWeekViewPagerPosition = targetPage) }
        onDayPagerPageChanged(targetPage)
    }

    /** Moves the day or week pager forward one step (the view mode's step). */
    fun navigateDaysPagerNext() {
        val currentPage = _uiState.value.weekViewPagerPosition
        val step = _uiState.value.viewMode.pagerNextStep ?: return
        val targetPage = currentPage + step
        _uiState.update { it.copy(pendingWeekViewPagerPosition = targetPage) }
        onDayPagerPageChanged(targetPage)
    }

    /**
     * Moves the time grid to today: CENTER_WEEK_PAGE in WEEK mode, CENTER_DAY_PAGE in DAY and
     * THREE_DAYS. Forces a reload.
     */
    fun goToTodayWeek() {
        val targetPage = if (_uiState.value.viewMode == ViewMode.WEEK)
            WeekViewUtils.CENTER_WEEK_PAGE else WeekViewUtils.CENTER_DAY_PAGE

        currentLoadedRange = null

        _uiState.update {
            it.copy(pendingWeekViewPagerPosition = targetPage)
        }
        onDayPagerPageChanged(targetPage)
    }

    // ==================== Infinite Day Pager Functions ====================

    /**
     * Records the time-grid pager's page and, 300 ms after the last change, sets the load range
     * around it unless the visible days are already loaded.
     *
     * @param currentPage the leftmost visible page
     */
    fun onDayPagerPageChanged(currentPage: Int) {
        // Updated at once for the context-aware FAB.
        _uiState.update { it.copy(weekViewPagerPosition = currentPage) }

        dayPagerLoadJob?.cancel()
        dayPagerLoadJob = viewModelScope.launch {
            delay(300)

            // Week mode pages by week; the day and 3-day modes page by day.
            val isWeekMode = _uiState.value.viewMode == ViewMode.WEEK
            val firstDayOfWeek = _uiState.value.firstDayOfWeek
            val (visibleStart, visibleEnd) = if (isWeekMode) {
                val start = WeekViewUtils.weekPageToStartDate(currentPage, firstDayOfWeek)
                start to start.plusDays(6)
            } else {
                WeekViewUtils.getVisibleDateRange(currentPage)
            }
            val (loadStart, loadEnd) = if (isWeekMode) {
                // The week plus one week either side.
                val start = WeekViewUtils.weekPageToStartDate(currentPage, firstDayOfWeek)
                start.minusDays(7) to start.plusDays(13)
            } else {
                WeekViewUtils.getLoadingDateRange(currentPage)
            }

            currentLoadedRange?.let { (loadedStart, loadedEnd) ->
                if (visibleStart >= loadedStart && visibleEnd <= loadedEnd) {
                    Log.d(TAG, "Day pager: range already loaded, skipping")
                    return@launch
                }
            }

            Log.d(TAG, "Day pager: loading range $loadStart to $loadEnd")
            loadEventsForDateRange(loadStart, loadEnd)
            currentLoadedRange = loadStart to loadEnd
        }
    }

    /**
     * Returns the start for a new event from the time-grid FAB: today at the next hour, the same
     * default as the other FABs. The grid's scroll position and zoom only restore where the
     * grid was looking; they deliberately don't seed the event.
     */
    fun computeTimeGridEventSeedTs(): Long {
        return Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, (get(Calendar.HOUR_OF_DAY) + 1) % 24)
            set(Calendar.MINUTE, 0)
            set(Calendar.SECOND, 0)
            set(Calendar.MILLISECOND, 0)
        }.timeInMillis
    }

    /**
     * Sets the time-grid range key to [startDate]..[endDate], both inclusive; [weekEvents] does
     * the loading.
     */
    private fun loadEventsForDateRange(startDate: LocalDate, endDate: LocalDate) {
        setTimeGridRange(TimeGridDates(startDate, endDate))
    }

    /**
     * Loads today's range and returns today's page for the pager to scroll to: CENTER_WEEK_PAGE
     * in WEEK mode, else CENTER_DAY_PAGE.
     */
    fun goToTodayInDayPager(): Int {
        val targetPage = if (_uiState.value.viewMode == ViewMode.WEEK)
            WeekViewUtils.CENTER_WEEK_PAGE else WeekViewUtils.CENTER_DAY_PAGE

        currentLoadedRange = null

        onDayPagerPageChanged(targetPage)

        return targetPage
    }

    /** Loads [dateMs]'s range and returns its page (week page in WEEK mode) for the pager. */
    fun navigateDayPagerToDate(dateMs: Long): Int {
        val date = WeekViewUtils.epochMsToDate(dateMs)
        val targetPage = if (_uiState.value.viewMode == ViewMode.WEEK)
            WeekViewUtils.dateToWeekPage(date, _uiState.value.firstDayOfWeek)
        else WeekViewUtils.dateToPage(date)

        currentLoadedRange = null

        onDayPagerPageChanged(targetPage)

        return targetPage
    }

    /** Keeps the time grid's scroll position for this session, in pixels, in memory only. */
    fun setWeekViewScrollPosition(position: Int) {
        _uiState.update { it.copy(weekViewScrollPosition = position) }
    }

    /**
     * Persists the time-grid scroll position as minutes from midnight so it survives a restart.
     * Clock time, unlike pixels, restores to the same time after a zoom change. The grid calls
     * this on a longer debounce than the in-session pixel path.
     */
    fun setWeekViewScrollMinutes(minutesOfDay: Int) {
        viewModelScope.launch {
            dataStore.setWeekViewScrollMinutes(minutesOfDay)
        }
    }

    fun setWeekViewHourHeight(height: Float) {
        val clamped = height.coerceIn(WeekViewUtils.MIN_HOUR_HEIGHT_DP, WeekViewUtils.MAX_HOUR_HEIGHT_DP)
        _uiState.update { it.copy(weekViewHourHeight = clamped) }
        // Queued for debounced persistence.
        hourHeightToPersist.tryEmit(clamped)
    }

    /**
     * Persists the settled pinch-zoom level, debounced so a pinch writes DataStore once, not once
     * per frame. [initializeAsync] restores it on cold launch.
     */
    private fun observeHourHeightPersistence() {
        viewModelScope.launch {
            @OptIn(FlowPreview::class)
            hourHeightToPersist
                .debounce(1000)
                .distinctUntilChanged()
                .collect { dataStore.setWeekViewHourHeight(it) }
        }
    }

    /** Records the time-grid pager position, for the context-aware FAB. */
    fun setWeekViewPagerPosition(position: Int) {
        _uiState.update { it.copy(weekViewPagerPosition = position) }
    }

    /** Shows the time grid's date picker. */
    fun showWeekViewDatePicker() {
        _uiState.update { it.copy(showWeekViewDatePicker = true) }
    }

    /** Hides the time grid's date picker. */
    fun hideWeekViewDatePicker() {
        _uiState.update { it.copy(showWeekViewDatePicker = false) }
    }

    /**
     * Closes the time grid's date picker and moves the pager to the picked date. In Week view and
     * the Planner a date outside the [CalendarSpan] lands on its nearest end; the Day and 3-day
     * pagers have no end.
     */
    fun onWeekViewDateSelected(dateMs: Long) {
        hideWeekViewDatePicker()

        val date = WeekViewUtils.epochMsToDate(dateMs)
        if (_uiState.value.viewMode == ViewMode.PLANNER) {
            navigatePlannerToDate(date)
            return
        }
        val targetPage = if (_uiState.value.viewMode == ViewMode.WEEK)
            WeekViewUtils.dateToWeekPage(CalendarSpan.clamp(date), _uiState.value.firstDayOfWeek)
        else WeekViewUtils.dateToPage(date)

        currentLoadedRange = null

        _uiState.update {
            it.copy(pendingWeekViewPagerPosition = targetPage)
        }
        onDayPagerPageChanged(targetPage)
    }

    /**
     * Opens one day from a week or 3-day column header. The mode switch must land first, so
     * the navigation resolves against the DAY pager, not the week pager it came from.
     */
    fun onWeekViewDayHeaderClick(date: LocalDate) {
        // Transient: drilling in shouldn't change what the app opens in.
        setViewMode(ViewMode.DAY, persist = false)
        onWeekViewDateSelected(WeekViewUtils.dateToEpochMs(date))
    }

    /**
     * Switches the time grid to [visibleDays] (1, 3 or 7) after a sideways pinch and opens it on
     * [date]: that day, a 3-day view starting on it, or the week holding it. Unlike a header
     * drill-in it is a view choice, saved as the startup view the way the drawer saves one. Any
     * other count, or the view already shown, does nothing.
     */
    fun onWeekViewPinchSwitch(visibleDays: Int, date: LocalDate) {
        val mode = when (visibleDays) {
            1 -> ViewMode.DAY
            3 -> ViewMode.THREE_DAYS
            7 -> ViewMode.WEEK
            else -> return
        }
        if (_uiState.value.viewMode == mode) return
        // Mode first, as in onWeekViewDayHeaderClick.
        setViewMode(mode)
        onWeekViewDateSelected(WeekViewUtils.dateToEpochMs(date))
    }

    /** Clears the pending pager position once the UI has consumed it. */
    fun clearPendingWeekViewPagerPosition() {
        _uiState.update { it.copy(pendingWeekViewPagerPosition = null) }
    }

    // ==================== Planner ====================

    /** Returns the day code of the first day of the week holding today. */
    private fun thisWeekStartDayCode(): Int =
        DayPagerUtils.localDateToDayCode(WeekViewUtils.getWeekStart(LocalDate.now(), _uiState.value.firstDayOfWeek))

    /** Keys [plannerState] to the week of Planner page [page]; does nothing before an anchor. */
    private fun keyPlannerWeek(page: Int) {
        val anchor = _uiState.value.plannerAnchorDayCode ?: return
        plannerWeekKey.value = DayPagerUtils.localDateToDayCode(plannerWeekStart(anchor, page, _uiState.value.firstDayOfWeek))
    }

    /** Anchors the Planner on this week the first time it is shown and keys its current page. */
    private fun enterPlanner() {
        if (_uiState.value.plannerAnchorDayCode == null) {
            _uiState.update { it.copy(plannerAnchorDayCode = thisWeekStartDayCode()) }
        }
        keyPlannerWeek(_uiState.value.plannerWeekPagerPosition)
    }

    /** Re-anchors the Planner on this week and asks its pager to scroll there. */
    private fun goToTodayPlanner() {
        val center = WeekViewUtils.CENTER_WEEK_PAGE
        _uiState.update {
            it.copy(
                plannerAnchorDayCode = thisWeekStartDayCode(),
                plannerWeekPagerPosition = center,
                pendingPlannerPagerPosition = center
            )
        }
        keyPlannerWeek(center)
    }

    /**
     * Re-anchors on this week after a first-day change, keeping the page, so the same relative
     * week shows, aligned to the new first day.
     */
    private fun reanchorPlanner() {
        _uiState.update { it.copy(plannerAnchorDayCode = thisWeekStartDayCode()) }
        if (_uiState.value.viewMode == ViewMode.PLANNER) keyPlannerWeek(_uiState.value.plannerWeekPagerPosition)
    }

    /**
     * Moves the Planner to the week holding [date], or to the [CalendarSpan]'s nearest end when
     * the date is outside it. The page is kept on the pager too, in case the anchor is old.
     */
    private fun navigatePlannerToDate(date: LocalDate) {
        val anchor = _uiState.value.plannerAnchorDayCode ?: thisWeekStartDayCode()
        val page = plannerPageForDate(anchor, CalendarSpan.clamp(date), _uiState.value.firstDayOfWeek)
            .coerceIn(0, WeekViewUtils.TOTAL_WEEK_PAGES - 1)
        _uiState.update {
            it.copy(plannerAnchorDayCode = anchor, plannerWeekPagerPosition = page, pendingPlannerPagerPosition = page)
        }
        keyPlannerWeek(page)
    }

    /**
     * Records the Planner pager's settled page and keys its week while the Planner shows. A
     * page other than a pending target means a swipe interrupted that scroll, so the pending
     * target is dropped; left in place it would equal the next Today's target and that Today
     * wouldn't scroll.
     */
    fun onPlannerPageChanged(page: Int) {
        _uiState.update {
            val pending = it.pendingPlannerPagerPosition
            it.copy(
                plannerWeekPagerPosition = page,
                pendingPlannerPagerPosition = pending?.takeIf { target -> target == page },
            )
        }
        if (_uiState.value.viewMode == ViewMode.PLANNER) keyPlannerWeek(page)
    }

    /** Clears the Planner's pending page once the pager has scrolled to it. */
    fun clearPendingPlannerPagerPosition() {
        _uiState.update { it.copy(pendingPlannerPagerPosition = null) }
    }

    /** Sets the Planner's pinch zoom at once and queues it for debounced persistence. */
    fun setPlannerZoom(zoom: Float) {
        val clamped = clampPlannerZoom(zoom)
        _uiState.update { it.copy(plannerZoom = clamped) }
        plannerZoomToPersist.tryEmit(clamped)
    }

    /** Persists the settled Planner zoom, debounced so a pinch writes DataStore once. */
    private fun observePlannerZoomPersistence() {
        viewModelScope.launch {
            @OptIn(FlowPreview::class)
            plannerZoomToPersist
                .debounce(1000)
                .distinctUntilChanged()
                .collect { dataStore.setPlannerZoom(it) }
        }
    }

    /**
     * Sets the full-height month view's pinch zoom at once and queues it for debounced
     * persistence.
     */
    fun setMonthFullZoom(zoom: Float) {
        val clamped = clampMonthFullZoom(zoom)
        _uiState.update { it.copy(monthFullZoom = clamped) }
        monthFullZoomToPersist.tryEmit(clamped)
    }

    /** Persists the settled month view zoom, debounced so a pinch writes DataStore once. */
    private fun observeMonthFullZoomPersistence() {
        viewModelScope.launch {
            @OptIn(FlowPreview::class)
            monthFullZoomToPersist
                .debounce(1000)
                .distinctUntilChanged()
                .collect { dataStore.setMonthFullZoom(it) }
        }
    }

    // ==================== Day Selection ====================

    /**
     * Selects a date and sets its label.
     *
     * The timestamp may carry a time of day (cold start passes Calendar.getInstance(), others an
     * event start). It's normalized to that day's local midnight so every selectedDate writer
     * agrees: the day pager's page math, month sync and dot highlighting key off the day, and a
     * time-bearing value would force a redundant rewrite when those midnight-based paths echo
     * back. A day outside the [CalendarSpan] (an imported file's first event, say) becomes its
     * nearest end. 0L, "no selection", is kept as is.
     */
    fun selectDate(dateMillis: Long) {
        val normalized = if (dateMillis == 0L) {
            0L
        } else {
            CalendarSpan.clamp(Instant.ofEpochMilli(dateMillis).atZone(ZoneId.systemDefault()).toLocalDate())
                .atStartOfDay(ZoneId.systemDefault())
                .toInstant()
                .toEpochMilli()
        }
        _uiState.update {
            it.copy(
                selectedDate = normalized,
                selectedDayLabel = formatDateLabel(normalized)
            )
        }
    }

    // ==================== Day Detail Sheet ====================

    fun showDayDetail(dateMs: Long) {
        _uiState.update {
            it.copy(showDayDetailSheet = true, dayDetailDate = dateMs)
        }
    }

    /**
     * Moves the day sheet [step] days (-1 or 1), keeping the time of day it was opened with; a
     * time inside a spring-forward gap moves forward as [java.time.ZonedDateTime.plusDays] does.
     * Only the sheet's day changes: the selected day, the viewing month and the Planner week stay
     * where the user left them, so closing the sheet returns there. Does nothing while the sheet
     * is closed or past the [CalendarSpan] ends.
     */
    fun stepDayDetail(step: Int) {
        val state = _uiState.value
        if (!state.isDayDetailOpen) return
        val shown = Instant.ofEpochMilli(state.dayDetailDate).atZone(ZoneId.systemDefault())
        if (!CalendarSpan.canStepDay(shown.toLocalDate(), step)) return
        val next = shown.plusDays(step.toLong()).toInstant().toEpochMilli()
        _uiState.update { it.copy(dayDetailDate = next) }
    }

    fun dismissDayDetail() {
        _uiState.update {
            it.copy(showDayDetailSheet = false, dayDetailDate = 0L)
        }
    }

    // ==================== Day Pager Cache ====================

    /**
     * Keeps the day pager cache filled with the events around [centerDateMs], grouped by day
     * code ([DisplayEventRepository.getDisplayEventsForDayRange]), updating as they change.
     * Marks the 7 days from 3 before to 3 after as loaded.
     */
    fun loadEventsForDayPagerRange(centerDateMs: Long) {
        dayEventsCacheJob?.cancel()

        Log.d(TAG, "Day pager cache: loading range centered on ${DayPagerUtils.msToDayCode(centerDateMs)}")

        dayEventsCacheJob = viewModelScope.launch {
            try {
                // Merged Room and device events; a multi-day event is in each of its days.
                displayEventRepository.getDisplayEventsForDayRange(centerDateMs)
                    .collect { grouped ->
                        // Loaded days, empty ones included.
                        val loadedCodes = (-3..3).map { offset ->
                            DayPagerUtils.msToDayCode(centerDateMs + (offset * DayPagerUtils.DAY_MS))
                        }.toPersistentSet()

                        _uiState.update {
                            it.copy(
                                dayEventsCache = grouped,
                                cacheRangeCenter = centerDateMs,
                                loadedDayCodes = loadedCodes
                            )
                        }

                        Log.d(TAG, "Day pager cache: loaded events across ${grouped.size} days")
                    }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error loading day pager cache", e)
            }
        }
    }

    // ==================== Day Pager Cache Refresh ====================

    /**
     * Returns true when the day pager cache needs a reload for the page at [currentDateMs]: the
     * cache is empty, or the page is more than a day from its center.
     */
    fun shouldRefreshDayPagerCache(currentDateMs: Long): Boolean {
        val cacheCenter = _uiState.value.cacheRangeCenter
        if (cacheCenter == 0L) return true

        val distanceFromCenter = kotlin.math.abs(currentDateMs - cacheCenter)
        // Leaves at least 2 loaded days either side of the page.
        return distanceFromCenter > DayPagerUtils.DAY_MS
    }

    /**
     * Formats [dateMillis]'s day in the device zone in the locale's long form, e.g. "December 17,
     * 2024" in English, with the locale's digits.
     */
    private fun formatDateLabel(dateMillis: Long): String =
        SelectedDay.localDate(dateMillis).format(DateTimeUtils.localizedFormatter("yMMMMd"))

    // ==================== Search ====================

    /**
     * Opens search with an empty query, Upcoming selected, no date range and hidden calendars
     * left out. Every entry point (toolbar, widget, shortcut, notification) comes through here.
     */
    fun activateSearch() {
        searchJob?.cancel()
        _uiState.update { it.withSearchReset(active = true) }
    }

    /**
     * Opens search on the events tagged [name], with [SearchQuery.tagText] as the query, the
     * keyboard down and any day sheet closed; does nothing for a name no search text reads back
     * as that tag.
     */
    fun openTagSearch(name: String) {
        val text = SearchQuery.tagText(name) ?: return
        activateSearch()
        // A day sheet the quick view was opened from would cover the results.
        dismissDayDetail()
        _uiState.update { it.copy(searchFocusOnOpen = false, tagSearchOpens = it.tagSearchOpens + 1) }
        updateSearchQuery(text)
    }

    /** Closes search and resets its state; see [activateSearch]. */
    fun deactivateSearch() {
        searchJob?.cancel()
        _uiState.update { it.withSearchReset(active = false) }
    }

    private fun HomeUiState.withSearchReset(active: Boolean) = copy(
        isSearchActive = active,
        searchQuery = "",
        searchFocusOnOpen = true,
        searchState = SearchResultsState.Idle,
        searchTab = SearchTab.UPCOMING,
        searchDateFilter = null,
        searchIncludeHidden = false,
        showSearchDateMenu = false,
        showSearchDatePicker = false,
        searchDateRangeStart = null,
    )

    /**
     * Sets the search query and searches [SEARCH_TYPING_DELAY_MS] later, cancelling the search
     * before. A query that isn't [SearchQuery.isSearchable] (one-letter words and no tag, only
     * separators) shows [SearchResultsState.TooShort]; an empty one [SearchResultsState.Idle].
     * The selected list, the date range and the hidden-calendar choice stay.
     */
    fun updateSearchQuery(query: String) {
        _uiState.update { it.copy(searchQuery = query) }
        searchJob?.cancel()
        val parsed = SearchQuery.of(query)
        when {
            query.isEmpty() -> _uiState.update { it.copy(searchState = SearchResultsState.Idle) }
            !parsed.isSearchable -> _uiState.update { it.copy(searchState = SearchResultsState.TooShort) }
            else -> searchJob = viewModelScope.launch {
                delay(SEARCH_TYPING_DELAY_MS)
                collectSearch(parsed)
            }
        }
    }

    /** Runs the current query again at once, for a new date range or zone. */
    private fun restartSearch() {
        val state = _uiState.value
        val parsed = SearchQuery.of(state.searchQuery)
        if (!state.isSearchActive || !parsed.isSearchable) return
        searchJob?.cancel()
        searchJob = viewModelScope.launch { collectSearch(parsed) }
    }

    /**
     * Shows [query]'s results until cancelled: one observed search
     * ([DisplayEventRepository.observeSearch]) whose every emission replaces the results, so an
     * edit or a sync while search is open shows at once. Logs one timing line for the first
     * result; the query text is not logged. An error is logged and puts back the results shown
     * before this search started.
     */
    private suspend fun collectSearch(query: SearchQuery) {
        val state = _uiState.value
        val zone = _displayZone.value
        val range = state.searchDateFilter?.getTimeRange(zone, state.firstDayOfWeek)?.let { (from, to) -> from..to }
        val before = state.searchState
        _uiState.update { it.copy(searchState = SearchResultsState.Loading) }
        val started = System.nanoTime()
        var logged = false
        try {
            displayEventRepository.observeSearch(query, System.currentTimeMillis(), zone, range).collect { outcome ->
                _uiState.update { it.copy(searchState = SearchResultsState.Loaded(outcome)) }
                if (!logged) {
                    logged = true
                    logSearchTiming(query, outcome, (System.nanoTime() - started) / 1_000_000)
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Search error", e)
            _uiState.update {
                if (it.searchState == SearchResultsState.Loading) it.copy(searchState = before) else it
            }
        }
    }

    private fun logSearchTiming(query: SearchQuery, outcome: SearchOutcome, totalMs: Long) {
        val t = outcome.timing
        Log.i(
            TAG,
            "Search timing: words=${query.words.size} tags=${query.tags.size} room=${t.roomMs}ms device=${t.deviceMs}ms total=${totalMs}ms " +
                "coverage=${t.coverageMs?.let { "${it}ms" } ?: "none"} upcoming=${outcome.upcoming.size} " +
                "past=${outcome.past.size} hidden=${outcome.hiddenUpcoming.size + outcome.hiddenPast.size} " +
                "range=${outcome.range?.size ?: "none"}"
        )
    }

    /**
     * Shows the Upcoming or Past list without searching again, and clears a date range: the
     * running search already holds both lists.
     */
    fun selectSearchTab(tab: SearchTab) {
        _uiState.update { it.copy(searchTab = tab, searchDateFilter = null, showSearchDateMenu = false) }
    }

    /** Opens the Date chip's menu. */
    fun openSearchDateMenu() {
        _uiState.update { it.copy(showSearchDateMenu = true) }
    }

    /** Closes the Date chip's menu. */
    fun dismissSearchDateMenu() {
        _uiState.update { it.copy(showSearchDateMenu = false) }
    }

    /** Shows or leaves out matches in calendars hidden in the app, for this search only. */
    fun setSearchIncludeHidden(include: Boolean) {
        _uiState.update { it.copy(searchIncludeHidden = include) }
    }

    // ==================== Search Date Filter ====================

    /**
     * Narrows search to [filter], closes the Date menu and the date picker, and searches again
     * for that range. Called for This week, This month and a date picked in the picker.
     */
    fun setSearchDateFilter(filter: DateFilter) {
        _uiState.update {
            it.copy(
                searchDateFilter = filter,
                showSearchDateMenu = false,
                showSearchDatePicker = false,
                searchDateRangeStart = null
            )
        }
        restartSearch()
    }

    /** Shows the search date picker sheet with no range started, closing the Date menu. */
    fun showSearchDatePicker() {
        _uiState.update {
            it.copy(
                showSearchDateMenu = false,
                showSearchDatePicker = true,
                searchDateRangeStart = null
            )
        }
    }

    /** Hides the search date picker sheet and drops a started range. */
    fun hideSearchDatePicker() {
        _uiState.update {
            it.copy(
                showSearchDatePicker = false,
                searchDateRangeStart = null
            )
        }
    }

    /**
     * Handles a tap on a date in the search date picker:
     * - First tap: stores the date as the range start
     * - Second tap on the same day: applies a SingleDay filter
     * - Second tap on another day: applies a CustomRange filter, earlier day first
     */
    fun onSearchDateSelected(dateMs: Long) {
        val rangeStart = _uiState.value.searchDateRangeStart

        if (rangeStart == null) {
            _uiState.update { it.copy(searchDateRangeStart = dateMs) }
        } else {
            val normalizedStart = normalizeToMidnight(rangeStart)
            val normalizedEnd = normalizeToMidnight(dateMs)

            val filter = if (normalizedStart == normalizedEnd) {
                DateFilter.SingleDay(dateMs)
            } else {
                val (start, end) = if (normalizedStart <= normalizedEnd) {
                    normalizedStart to normalizedEnd
                } else {
                    normalizedEnd to normalizedStart
                }
                DateFilter.CustomRange(start, end)
            }

            setSearchDateFilter(filter)
        }
    }

    /** Returns the start of [epochMs]'s day in the system timezone. */
    private fun normalizeToMidnight(epochMs: Long): Long {
        val instant = Instant.ofEpochMilli(epochMs)
        val localDate = instant.atZone(ZoneId.systemDefault()).toLocalDate()
        return localDate.atStartOfDay(ZoneId.systemDefault()).toInstant().toEpochMilli()
    }

    // ==================== UI Sheets/Dialogs ====================

    // Open and close are separate so a quick double tap on a hub row can't open its sheet and
    // close it again.
    fun openAboutSheet() {
        _uiState.update { it.copy(showAboutSheet = true) }
    }

    fun closeAboutSheet() {
        _uiState.update { it.copy(showAboutSheet = false) }
    }

    fun openMoreAppsSheet() {
        _uiState.update { it.copy(showMoreAppsSheet = true) }
    }

    fun closeMoreAppsSheet() {
        _uiState.update { it.copy(showMoreAppsSheet = false) }
    }

    fun openShareAvailabilitySheet() {
        _uiState.update { it.copy(showShareAvailabilitySheet = true) }
    }

    fun dismissShareAvailabilitySheet() {
        _uiState.update { it.copy(showShareAvailabilitySheet = false) }
    }

    fun openInvitationInbox() {
        _uiState.update { it.copy(isInvitationInboxOpen = true) }
    }

    fun dismissInvitationInbox() {
        _uiState.update { it.copy(isInvitationInboxOpen = false) }
    }

    /** Records the onboarding sheet as answered and closes it; called for every choice. */
    fun completeOnboarding() {
        viewModelScope.launch {
            // Persist first, so a process death between the UI clear and the write can't
            // re-show the sheet on the next launch.
            try {
                dataStore.setOnboardingCompleted(true)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to persist onboarding completion", e)
            }
            _uiState.update { it.copy(showOnboardingSheet = false) }
        }
    }

    /**
     * Sets the release notes to show. With nothing stored yet (0), first seeds the last-shown
     * version from KashCalApplication's previous-version record ([WhatsNewSeeder]): an upgrading
     * user gets the notes since that version, a new install records the current version and
     * sees none. Then [WhatsNewGate] picks the releases.
     *
     * DataStore IO failures must never propagate from a viewModelScope.launch: they would
     * escape to Looper.main and crash the app on cold start.
     */
    private suspend fun initializeWhatsNew() {
        try {
            val current = BuildConfig.VERSION_CODE
            val initialDsLastShown = dataStore.getLastWhatsNewVersionShown()
            val seedValue = if (initialDsLastShown == 0) {
                val prefs = context.getSharedPreferences(KashCalApplication.PREFS_NAME, Context.MODE_PRIVATE)
                val prevVersion = prefs.getInt(KashCalApplication.KEY_PREVIOUS_VERSION, 0)
                WhatsNewSeeder.decideSeed(initialDsLastShown, prevVersion, current)
            } else {
                null
            }
            val effectiveLastShown = if (seedValue != null) {
                dataStore.setLastWhatsNewVersionShown(seedValue)
                seedValue
            } else {
                initialDsLastShown
            }
            val toShow = WhatsNewGate.releasesToShow(
                releases = ALL_RELEASE_NOTES,
                lastShownVersion = effectiveLastShown,
                currentVersion = current,
            )
            if (toShow.isNotEmpty()) {
                _uiState.update { it.copy(whatsNewReleases = toShow.toPersistentList()) }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Throwable) {
            Log.e(TAG, "Failed to initialize What's New state", e)
        }
    }

    fun dismissWhatsNewSheet() {
        // ModalBottomSheet's onDismissRequest can fire more than once during the dismiss
        // animation; the empty-list check makes a second call a no-op, with no duplicate write.
        if (_uiState.value.whatsNewReleases.isEmpty()) return
        viewModelScope.launch {
            // Persist first, so a process death between the UI clear and the write can't
            // re-show the release notes on the next launch.
            try {
                dataStore.setLastWhatsNewVersionShown(BuildConfig.VERSION_CODE)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                Log.e(TAG, "Failed to persist What's New dismissal", e)
            }
            _uiState.update { it.copy(whatsNewReleases = persistentListOf()) }
        }
    }

    /**
     * Opens the Recent changes sheet and reads the log while it shows. The expiry window
     * ([EventReader.observeRecentChanges]) starts from now each time the sheet opens. Clears the
     * change notification, whose changes the sheet now shows.
     */
    fun openRecentChanges() {
        syncScheduler.cancelChangeNotification()
        _uiState.update { it.copy(isRecentChangesOpen = true) }
        recentChangesJob?.cancel()
        recentChangesJob = viewModelScope.launch {
            eventReader.observeRecentChanges(System.currentTimeMillis()).collect { items ->
                _uiState.update { it.copy(recentChanges = items.toPersistentList()) }
            }
        }
    }

    /** Closes the Recent changes sheet and stops reading the log; the rows stay stored. */
    fun closeRecentChanges() {
        recentChangesJob?.cancel()
        recentChangesJob = null
        _uiState.update {
            it.copy(
                isRecentChangesOpen = false,
                recentChanges = persistentListOf(),
                recentChangesClearedIds = persistentListOf()
            )
        }
    }

    /** Hides one Recent changes row (a swipe). A log row isn't an event, so there is no undo. */
    fun dismissRecentChange(id: Long) {
        viewModelScope.launch { eventCoordinator.dismissRecentChanges(listOf(id)) }
    }

    /**
     * Hides every row the sheet shows and offers one undo for them. Only the shown rows: one a
     * sync adds meanwhile stays.
     */
    fun clearAllRecentChanges() {
        val ids = _uiState.value.recentChanges.map { it.id }
        if (ids.isEmpty()) return
        _uiState.update { it.copy(recentChangesClearedIds = ids.toPersistentList()) }
        viewModelScope.launch { eventCoordinator.dismissRecentChanges(ids) }
    }

    /** Brings back the rows the last Clear all hid, while its undo is on offer. */
    fun undoClearRecentChanges() {
        val ids = _uiState.value.recentChangesClearedIds
        if (ids.isEmpty()) return
        _uiState.update { it.copy(recentChangesClearedIds = persistentListOf()) }
        viewModelScope.launch { eventCoordinator.restoreRecentChanges(ids) }
    }

    /** Ends Clear all's undo offer once the sheet's Undo row has timed out. */
    fun onRecentChangesUndoShown() {
        _uiState.update { it.copy(recentChangesClearedIds = persistentListOf()) }
    }

    /**
     * Handles a change notification's tap and clears the notification. Returns the quick view to
     * open when [recentChangeId] is a row still in the log that opens
     * ([resolveRecentChangeTarget]), closing the Recent changes sheet if it is open, as a row tap
     * in the sheet does; otherwise opens the sheet and returns null.
     */
    suspend fun openChangeNotification(recentChangeId: Long?): RecentChangeTarget? {
        val target = recentChangeId?.let { id ->
            val row = withContext(ioDispatcher) {
                eventReader.observeRecentChanges(System.currentTimeMillis()).first().find { it.id == id }
            }
            row?.let { resolveRecentChangeTarget(it) }
        }
        if (target == null) {
            openRecentChanges()
        } else {
            syncScheduler.cancelChangeNotification()
            if (_uiState.value.isRecentChangesOpen) closeRecentChanges()
        }
        return target
    }

    /**
     * Returns where a Recent changes row opens, or null for a deleted row or one whose event is
     * gone or waiting to be deleted. A series row opens at its next occurrence, since its stored
     * start is the first one, possibly months back; when that occurrence was changed on its own,
     * the changed occurrence opens instead, and with none left the series opens at its start.
     */
    suspend fun resolveRecentChangeTarget(item: RecentChangeItem): RecentChangeTarget? {
        val eventId = item.eventId?.takeIf { item.opens } ?: return null
        val event = getEventForEdit(eventId)?.takeUnless { it.isPendingDelete }
            ?: return null
        if (!item.isSeriesRow) return RecentChangeTarget(event, null)
        val next = withContext(ioDispatcher) { eventReader.getNextOccurrence(eventId, System.currentTimeMillis()) }
            ?: return RecentChangeTarget(event, null)
        val changed = next.exceptionEventId?.let { getEventForEdit(it) }
        return if (changed != null) RecentChangeTarget(changed, null) else RecentChangeTarget(event, next.startTs)
    }

    /**
     * Returns the source the duplicate form copies for [event] opened at [occurrenceTs]: the
     * occurrence's own row when it is a changed one, else [event], built with
     * [toEventForDuplicate].
     *
     * Search opens a series row with the start of its next occurrence, which can be a moved
     * one, so the row behind the occurrence is looked up here. With no occurrence at exactly
     * [occurrenceTs] the copy is built from [event].
     */
    suspend fun duplicateSourceFor(
        event: org.onekash.kashcal.data.db.entity.Event,
        occurrenceTs: Long?,
    ): org.onekash.kashcal.data.db.entity.Event {
        val shown = if (occurrenceTs != null && event.isRecurring && !event.isException) {
            withContext(ioDispatcher) { eventReader.getOccurrenceWithEvent(event.id, occurrenceTs) }?.event
        } else {
            null
        }
        return (shown ?: event).toEventForDuplicate(occurrenceTs)
    }

    /**
     * Switches the calendar view, persists it as the startup view, clears the agenda,
     * month-grid and Planner keys when leaving those views, and sets the new view's key or loads
     * its data.
     * A switch to Insights only sets the mode: nothing is persisted, cleared or loaded.
     *
     * @param persist write the new mode as the startup default. False for transient switches,
     *   e.g. drilling into a day from a column header.
     */
    fun setViewMode(mode: ViewMode, persist: Boolean = true) {
        val oldMode = _uiState.value.viewMode
        if (oldMode == mode) return
        // Only the time grids draw a pending drag.
        if (!mode.isTimeGrid) savePendingMove()

        _uiState.update {
            if (mode == ViewMode.INSIGHTS) {
                it.copy(viewMode = mode)
            } else {
                it.copy(viewMode = mode, previousNonInsightsMode = mode)
            }
        }

        if (mode == ViewMode.INSIGHTS) return

        // Best effort: a DataStore setter throw must never crash Looper.main.
        if (persist) {
            viewModelScope.launch {
                try {
                    dataStore.setDefaultCalendarView(mode.key)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Throwable) {
                    Log.e(TAG, "Failed to persist view mode ${mode.key}", e)
                }
            }
        }

        // Null the key of a reactive view being left so its Flow stops querying; entering sets
        // it below.
        if (mode != ViewMode.AGENDA) {
            setAgendaRange(null)
        }
        if (mode != ViewMode.MONTH_FULL) {
            setMonthGridKey(null)
        }
        if (mode != ViewMode.PLANNER) {
            plannerWeekKey.value = null
        }

        when (mode) {
            ViewMode.AGENDA -> {
                val now = System.currentTimeMillis()
                setAgendaRange(EpochRange(now, now + AGENDA_WINDOW_MS))
            }
            ViewMode.DAY, ViewMode.THREE_DAYS, ViewMode.WEEK -> {
                if (currentLoadedRange == null) {
                    goToTodayWeek()
                }
            }
            ViewMode.MONTH -> {
                syncPagerToSelectedDate()
            }
            ViewMode.MONTH_FULL -> {
                syncPagerToSelectedDate()
                setMonthGridKey(MonthKey(_uiState.value.viewingYear, _uiState.value.viewingMonth))
            }
            ViewMode.YEAR -> {
                loadYearDots(_uiState.value.viewingYear)
            }
            ViewMode.PLANNER -> enterPlanner()
            ViewMode.INSIGHTS -> {}
        }
    }

    /**
     * Moves the month pager to the selected date's month on a switch to a month view, which
     * stops a flicker after the user browsed another month in the day or week grids.
     */
    private fun syncPagerToSelectedDate() {
        val state = _uiState.value
        // selectedDate is 0L until a day is picked (the Agenda view never sets it). With no
        // selection, stay on the viewing month; syncing to 0L would show December 1969.
        if (state.selectedDate == 0L) return
        val (year, month) = SelectedDay.yearMonth0(state.selectedDate)
        if (year != state.viewingYear || month != state.viewingMonth) {
            navigateToMonth(year, month)
        }
    }


    fun toggleYearOverlay() {
        _uiState.update { it.copy(showYearOverlay = !it.showYearOverlay) }
    }

    // ==================== Snackbar ====================

    /**
     * Shows a snackbar under a new [HomeUiState.pendingSnackbarId], with an optional button
     * labelled [actionLabel] that runs [action], after saving any drag still waiting on its
     * Undo. Internal, not private, for tests.
     */
    internal fun showSnackbar(message: String, actionLabel: String? = null, action: (() -> Unit)? = null) {
        // This message replaces a drag's Undo snackbar, so its window ends here.
        savePendingMove()
        postSnackbar(message, actionLabel) { action }
    }

    /**
     * Posts a snackbar under a new id, its action built from that id, and returns the id. Saves
     * nothing; [showSnackbar] is the entry point for messages other than a drag's Undo.
     */
    private fun postSnackbar(message: String, actionLabel: String?, action: (Long) -> (() -> Unit)?): Long =
        _uiState.updateAndGet {
            val id = it.pendingSnackbarId + 1
            it.copy(
                pendingSnackbarMessage = message,
                pendingSnackbarActionLabel = actionLabel,
                pendingSnackbarAction = action(id),
                pendingSnackbarId = id,
            )
        }.pendingSnackbarId

    /**
     * Ends the snackbar the UI has finished with: clears it, and saves the drag it offered to
     * undo unless Undo was tapped. A no-op when [id] isn't the pending snackbar, so a result
     * reported for an older message can't end a newer one.
     */
    fun clearSnackbar(id: Long) {
        withdrawSnackbar(id)
        if (_pendingMove.value?.let { it.snackbarId == id && it.state == PendingMove.State.PENDING } == true) {
            savePendingMove()
        }
    }

    /** Ends whatever snackbar is pending, as [clearSnackbar] does. */
    fun clearSnackbar() = clearSnackbar(_uiState.value.pendingSnackbarId)

    /** Takes snackbar [id] off screen if it is still the pending one, without saving anything. */
    private fun withdrawSnackbar(id: Long) {
        _uiState.update {
            if (it.pendingSnackbarId != id) {
                it
            } else {
                it.copy(
                    pendingSnackbarMessage = null,
                    pendingSnackbarActionLabel = null,
                    pendingSnackbarAction = null,
                )
            }
        }
    }

    // ==================== Pending Actions (from intents) ====================

    /** The [requestCreateEvent] still reading the Quick Add setting, if any. */
    private var createEventRequestJob: Job? = null

    /**
     * Sets an action for the UI to run; MainActivity.handleIncomingIntent calls it for a
     * notification, widget or shortcut tap. It replaces a [requestCreateEvent] that is still
     * reading the setting, so that request can't overwrite it later.
     *
     * The event is held as state, not a Channel: the UI observes it in a LaunchedEffect and
     * clears it with [clearPendingAction] once handled.
     *
     * @see <a href="https://developer.android.com/topic/architecture/ui-layer/events">UI events</a>
     */
    fun setPendingAction(action: PendingAction) {
        createEventRequestJob?.cancel()
        publishPendingAction(action)
    }

    /**
     * Sets [PendingAction.OpenQuickAdd] when there is no [startTs] and the stored Quick Add
     * setting is on, else [PendingAction.CreateEvent]. With no [startTs] it reads the stored
     * value, not [quickAddEnabled]: on a cold start that still holds its `false` placeholder
     * when the request arrives (#403). A later request or [setPendingAction] replaces
     * one still reading.
     *
     * @param startTs start in epoch millis, set by the week widget; null for the next hour.
     */
    fun requestCreateEvent(startTs: Long?) {
        createEventRequestJob?.cancel()
        if (startTs != null) {
            publishPendingAction(PendingAction.CreateEvent(startTs))
            return
        }
        createEventRequestJob = viewModelScope.launch {
            val quickAdd = dataStore.quickAddEnabled.first()
            publishPendingAction(
                if (quickAdd) PendingAction.OpenQuickAdd else PendingAction.CreateEvent()
            )
        }
    }

    private fun publishPendingAction(action: PendingAction) {
        Log.d(TAG, "pendingAction: $action")
        _uiState.update { it.copy(pendingAction = action) }
    }

    /** Clears the pending action; the UI's LaunchedEffect calls it after handling the action. */
    fun clearPendingAction() {
        Log.d(TAG, "clearPendingAction")
        _uiState.update { it.copy(pendingAction = null) }
    }

    // ==================== Refresh ====================

    /**
     * Handles a zone change whose broadcast was missed ([handleZoneChange], which reloads), then
     * snaps to today when the calendar day has changed since the previous resume. Otherwise
     * events need no reload here: the range-keyed StateFlows and the day pager cache follow the
     * data.
     */
    fun onAppResume() {
        // A zone change whose broadcast was missed, handled before the day check so a snap to
        // today works on dates already in the new zone.
        zoneSource.refresh()
        handleZoneChange(zoneSource.zone.value)
        val currentDayCode = currentDayCodeProvider()
        val previous = lastResumeDayCode
        if (previous != null && previous != currentDayCode) {
            goToToday()
        }
        lastResumeDayCode = currentDayCode
    }

    /**
     * Rebuilds the one-shot state: the month dots, the day pager cache (outside MONTH_FULL, once
     * loaded) and, in the year view, the year dots. Called after, for example, an event write, a
     * device calendar visibility toggle or a successful sync.
     */
    private fun reloadCurrentView() {
        buildEventDots(_uiState.value.viewingYear, _uiState.value.viewingMonth)
        // The month grid (monthEvents), the agenda and the time grid follow the data themselves.
        if (_uiState.value.viewMode != ViewMode.MONTH_FULL && _uiState.value.cacheRangeCenter != 0L) {
            loadEventsForDayPagerRange(_uiState.value.cacheRangeCenter)
        }
        if (_uiState.value.viewMode == ViewMode.YEAR) {
            loadYearDots(_uiState.value.viewingYear)
        }
    }

    // ==================== Event CRUD Operations ====================

    /** Returns the Room event to edit, or null when it doesn't exist. */
    suspend fun getEventForEdit(eventId: Long): org.onekash.kashcal.data.db.entity.Event? {
        return withContext(ioDispatcher) {
            eventCoordinator.getEventById(eventId)
        }
    }

    /**
     * Returns an event's attendee rows once, for the form's picker to seed from on edit. Room
     * rows, not the lossy [AttendeeUiModel] projection, so the picker keeps the role, cutype,
     * RSVP and delegation fields the next push would otherwise strip.
     */
    suspend fun getAttendeesForEdit(eventId: Long): List<org.onekash.kashcal.data.db.entity.Attendee> {
        return withContext(ioDispatcher) {
            eventReader.getAttendeesForEvent(eventId).first()
        }
    }

    /** Looks up contact emails for the attendee picker's type-ahead, which debounces the calls. */
    suspend fun queryContactEmails(prefix: String): List<org.onekash.kashcal.data.contacts.ContactEmail> =
        contactEmailReader.query(prefix)

    /**
     * Returns the account of a calendar and whether it can send invitations. Schedulable means
     * the account has an email-shaped address, so an ORGANIZER can be resolved; the picker gates
     * editing on it so it doesn't create an event with attendees and no ORGANIZER. A null
     * [calendarId] is schedulable, with no account.
     */
    suspend fun getFormAttendeeContext(calendarId: Long?): FormAttendeeContext {
        if (calendarId == null) return FormAttendeeContext(account = null, isSchedulable = true)
        return withContext(ioDispatcher) {
            val calendar = uiState.value.calendars.firstOrNull { it.id == calendarId }
            val account = calendar?.accountId?.let { accountRepository.getAccountById(it) }
            // No account resolves when no loaded Room calendar has this id (a device calendar,
            // for example) or its account row is missing; that counts as schedulable so the
            // picker stays usable.
            val schedulable = account == null ||
                account.effectiveAddresses().any {
                    org.onekash.kashcal.util.AddressNormalizer.isEmailShaped(it)
                }
            FormAttendeeContext(account = account, isSchedulable = schedulable)
        }
    }

    /**
     * Returns the day code (YYYYMMDD) of a device event's start, or null when the event is
     * missing or can't be read.
     *
     * For an external VIEW intent with no occurrence timestamp: no exact occurrence can open, so
     * the calendar goes to the event's start date, not silently to today. All-day events
     * resolve to the right local day in negative UTC offsets.
     */
    suspend fun getDeviceEventDayCode(eventId: Long): Int? {
        return withContext(ioDispatcher) {
            deviceEventReader.getEventStartDayCode(eventId)
        }
    }

    /**
     * Returns a device event's guests for the quick-view and form chips. Reads the `Attendees`
     * rows on demand, not through the grid's bulk query, takes the calendar's `OWNER_ACCOUNT` as
     * the "you" identity, and maps them with [deviceAttendeeUiState].
     *
     * The state is empty (no chips, not on the list) when the event has no attendee rows or the
     * read fails, so the quick view shows no guest section at all.
     *
     * @param eventId the CalendarProvider event id, master or exception
     * @param calendarId the event's calendar, for the owner email; null marks no one "you"
     */
    suspend fun getDeviceEventAttendeeState(eventId: Long, calendarId: Long?): EventAttendeeUiState {
        return withContext(ioDispatcher) {
            val rows = deviceEventReader.getAttendeesWithOwner(eventId, calendarId)
            deviceAttendeeUiState(rows.attendees, rows.ownerEmail)
        }
    }

    /**
     * Writes the user's RSVP on a device event through [DeviceEventWriter.replyRsvp]. Reloads
     * the view when a row was written and shows a write error when the write fails. Nothing
     * written (no owner address, or the user isn't on the list) is still a success.
     *
     * @param calendarId the event's calendar, whose owner email is "you"
     */
    suspend fun replyDeviceRsvp(eventId: Long, calendarId: Long, status: AttendeeStatus): Result<Unit> {
        return withContext(ioDispatcher) {
            deviceEventWriter.replyRsvp(eventId, calendarId, status.toDeviceStatus())
                .onSuccess { written -> if (written) reloadCurrentView() }
                .onFailure { e ->
                    Log.e(TAG, "Failed to update device RSVP", e)
                    showError(CalendarError.DeviceCalendar.WriteFailed(e.message ?: "Unknown error"))
                }
                .map { }
        }
    }

    /**
     * Returns a device event for the quick view from its CalendarProvider ID alone, or null when
     * no occurrence resolves. For an external VIEW intent that carries only the ID, and to
     * re-read an open one-off event.
     *
     * The occurrence shown ([DeviceEventReader.resolveQuickViewOccurrenceStart]):
     * - A series: its first instance from a day before now, so today's is kept, read from the
     *   Instances view so RRULE, RDATE and EXDATE apply. The master's DTSTART is the first,
     *   possibly long past, occurrence and must not be used. An ended series gives null.
     * - Anything else: its own DTSTART, past or future.
     */
    suspend fun getDeviceEventForQuickViewById(eventId: Long): DisplayEvent.Device? {
        return withContext(ioDispatcher) {
            val occurrenceTs = deviceEventReader.resolveQuickViewOccurrenceStart(
                eventId,
                nowMs = System.currentTimeMillis(),
            ) ?: return@withContext null
            getDeviceEventForQuickView(eventId, occurrenceTs)
        }
    }

    /**
     * Returns the device event occurrence of [eventId] starting at [occurrenceTs], for the quick
     * view (a ShowDeviceEventQuickView action, or a re-read of an open occurrence), or null when
     * none matches or the read fails. Reads the instances on that day.
     */
    suspend fun getDeviceEventForQuickView(eventId: Long, occurrenceTs: Long): DisplayEvent.Device? {
        return withContext(ioDispatcher) {
            try {
                // All-day events use UTC midnight timestamps, which in negative UTC offsets map
                // to the previous local day when read as timed. Query both possible days in one
                // call.
                val timedDayCode = DateTimeUtils.eventTsToDayCode(occurrenceTs, isAllDay = false)
                val allDayDayCode = DateTimeUtils.eventTsToDayCode(occurrenceTs, isAllDay = true)
                val startDay = minOf(timedDayCode, allDayDayCode)
                val endDay = maxOf(timedDayCode, allDayDayCode)

                val eventsMap = displayEventRepository.getDisplayEventsGroupedByDayOnce(startDay, endDay)

                eventsMap.values.flatten()
                    .filterIsInstance<DisplayEvent.Device>()
                    .find { it.instance.eventId == eventId && it.startTs == occurrenceTs }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to get device event for quick view: eventId=$eventId, occurrenceTs=$occurrenceTs", e)
                null
            }
        }
    }

    /**
     * Saves a Room event from the form: creates it, or edits it at the chosen scope.
     *
     * @param scope the scope picked in the scope sheet; null for a save that didn't ask. With no
     *   scope, an occurrence timestamp in the form makes it a single-occurrence edit.
     * @return the created or updated event (the new series for this and future), or a failure:
     *   a missing event or master, a date change on a later occurrence for all events, or any
     *   exception thrown, cancellation included
     */
    suspend fun saveEvent(
        formState: EventFormState,
        scope: EditScope? = null,
    ): Result<org.onekash.kashcal.data.db.entity.Event> {
        _uiState.update { it.copy(formSaveError = null) }
        return withContext(ioDispatcher) {
            try {
                // toStartEndTs is shared with the Save-and-notify change detection, so both use
                // the math that is persisted.
                val (startTs, endTs) = formState.toStartEndTs()

                val reminders = buildRemindersList(formState.reminders)

                // The local calendar when none is selected.
                val calendarId = formState.selectedCalendarId
                    ?: eventCoordinator.getLocalCalendarId()

                // Attendees the user edited. null means the form isn't managing them, so stored or
                // pulled rows stay as they are; a list is the set to persist. The picker hands
                // back Room rows (it seeds from and edits the real rows), so nothing is lost in
                // conversion, and an open-and-save without edits passes null even when the event
                // has attendees, keeping their wire fields.
                val attendeesArg = formState.attendees.takeIf { formState.attendeesEdited }

                // THIS_AND_FUTURE splits the series here. THIS_EVENT and ALL_EVENTS take the
                // exception and update branches below; with no scope, an editingOccurrenceTs
                // makes it a single-occurrence edit.
                if (
                    scope == EditScope.THIS_AND_FUTURE &&
                    formState.editingOccurrenceTs != null &&
                    formState.editingEventId != null
                ) {
                    val editingEvent = eventCoordinator.getEventById(formState.editingEventId)
                    val masterEventId = editingEvent?.originalEventId ?: formState.editingEventId
                    val splitEvent = eventCoordinator.editThisAndFuture(
                        masterEventId = masterEventId,
                        splitTimeMs = formState.editingOccurrenceTs,
                        attendees = attendeesArg,
                        changes = { master ->
                            master.copy(
                                title = formState.title.ifBlank { "Untitled" },
                                startTs = startTs,
                                endTs = endTs,
                                isAllDay = formState.isAllDay,
                                location = formState.location.ifBlank { null },
                                description = formState.description.ifBlank { null },
                                // A null rrule is "Does not repeat": passed through, the new
                                // series row becomes non-recurring.
                                rrule = formState.rrule,
                                reminders = reminders,
                                calendarId = calendarId,
                                transp = formState.transp,
                                color = formState.eventColor,
                                categories = formState.categories.ifEmpty { null },
                                timezone = if (formState.isAllDay) null else (formState.timezone ?: master.timezone),
                                updatedAt = System.currentTimeMillis(),
                            )
                        }
                    )
                    reloadCurrentView()
                    Log.d(TAG, "Event split for this-and-future: ${splitEvent.title} (id=${splitEvent.id})")
                    return@withContext Result.success(splitEvent)
                }

                // ALL_EVENTS is a master update even when the form was opened on an occurrence.
                val effectiveOccurrenceTs =
                    if (scope == EditScope.ALL_EVENTS) null else formState.editingOccurrenceTs

                val savedEvent = if (effectiveOccurrenceTs != null && formState.editingEventId != null) {
                    // One occurrence: create or update its exception. An exception's ID is
                    // resolved to its master's.
                    val editingEvent = eventCoordinator.getEventById(formState.editingEventId)
                    val masterEventId = editingEvent?.originalEventId ?: formState.editingEventId
                    eventCoordinator.editSingleOccurrence(
                        masterEventId = masterEventId,
                        occurrenceTimeMs = effectiveOccurrenceTs,
                        attendees = attendeesArg,
                        changes = { masterEvent ->
                            masterEvent.copy(
                                title = formState.title.ifBlank { "Untitled" },
                                startTs = startTs,
                                endTs = endTs,
                                isAllDay = formState.isAllDay,
                                location = formState.location.ifBlank { null },
                                description = formState.description.ifBlank { null },
                                rrule = null, // An exception has no RRULE
                                reminders = reminders,
                                calendarId = calendarId,
                                transp = formState.transp,
                                color = formState.eventColor,
                                categories = formState.categories.ifEmpty { null },
                                // Kept from the master so the exception round-trips:
                                timezone = masterEvent.timezone,
                                status = masterEvent.status,
                                classification = masterEvent.classification,
                                extraProperties = masterEvent.extraProperties,
                                updatedAt = System.currentTimeMillis()
                            )
                        }
                    )
                } else if (formState.isEditMode && formState.editingEventId != null) {
                    // The whole event, or every occurrence of a series.
                    val loadedEvent = eventCoordinator.getEventById(formState.editingEventId)
                        ?: return@withContext Result.failure(IllegalStateException("Event not found"))

                    // ALL_EVENTS must rewrite the master row. A form opened on a detached
                    // exception climbs to its master, as the branches above do; otherwise an
                    // rrule change would land on the exception row, not the series.
                    val existingEvent =
                        if (scope == EditScope.ALL_EVENTS && loadedEvent.originalEventId != null) {
                            eventCoordinator.getEventById(loadedEvent.originalEventId)
                                ?: return@withContext Result.failure(IllegalStateException("Master event not found"))
                        } else {
                            loadedEvent
                        }
                    val targetEventId = existingEvent.id

                    // ALL_EVENTS on a series keeps its first date ([seriesEdit]); null when a date
                    // change on a later occurrence is refused.
                    val seriesTiming = if (scope == EditScope.ALL_EVENTS && !existingEvent.rrule.isNullOrEmpty()) {
                        seriesEdit(formState, existingEvent, EditScope.ALL_EVENTS, openedOnException = loadedEvent.originalEventId != null)
                            ?: return@withContext Result.failure(
                                IllegalStateException("Date change on a later occurrence can't apply to all events")
                            )
                    } else {
                        null
                    }
                    val seriesStartTs = seriesTiming?.startTs ?: startTs
                    val seriesEndTs = seriesTiming?.endTs ?: endTs

                    val calendarChanged = existingEvent.calendarId != calendarId

                    // EventWriter bumps SEQUENCE; the ViewModel doesn't.

                    if (calendarChanged) {
                        // Check the series move before the calendar move, so a refused one moves
                        // nothing.
                        if (seriesTiming != null &&
                            SeriesMove.planSave(existingEvent, seriesTiming, existingEvent.startTs, eventReader.getExceptionsForMaster(existingEvent.id)) == null
                        ) {
                            throw MoveNotExpressibleException()
                        }
                        // The coordinator queues the server side of the move (a MOVE, or a
                        // CREATE and DELETE, depending on the accounts).
                        eventCoordinator.moveEventToCalendar(targetEventId, calendarId)

                        // Then the other field changes apply to the moved event.
                        val movedEvent = eventCoordinator.getEventById(targetEventId)
                            ?: return@withContext Result.failure(IllegalStateException("Event not found after move"))

                        val finalEvent = movedEvent.copy(
                            title = formState.title.ifBlank { "Untitled" },
                            startTs = seriesStartTs,
                            endTs = seriesEndTs,
                            isAllDay = formState.isAllDay,
                            timezone = if (formState.isAllDay) null else (formState.timezone ?: movedEvent.timezone),
                            location = formState.location.ifBlank { null },
                            description = formState.description.ifBlank { null },
                            rrule = formState.rrule,
                            reminders = reminders,
                            transp = formState.transp,
                            color = formState.eventColor,
                            categories = formState.categories.ifEmpty { null },
                            updatedAt = System.currentTimeMillis()
                        )
                        eventCoordinator.updateEvent(finalEvent, attendees = attendeesArg)
                    } else {
                        val updatedEvent = existingEvent.copy(
                            title = formState.title.ifBlank { "Untitled" },
                            startTs = seriesStartTs,
                            endTs = seriesEndTs,
                            isAllDay = formState.isAllDay,
                            timezone = if (formState.isAllDay) null else (formState.timezone ?: existingEvent.timezone),
                            location = formState.location.ifBlank { null },
                            description = formState.description.ifBlank { null },
                            rrule = formState.rrule,
                            reminders = reminders,
                            calendarId = calendarId,
                            transp = formState.transp,
                            color = formState.eventColor,
                            categories = formState.categories.ifEmpty { null },
                            updatedAt = System.currentTimeMillis()
                        )
                        eventCoordinator.updateEvent(updatedEvent, attendees = attendeesArg)
                    }
                } else {
                    val now = System.currentTimeMillis()
                    val newEvent = org.onekash.kashcal.data.db.entity.Event(
                        // Blank: EventWriter mints the @kashcal.onekash.org UID, so the form
                        // isn't a second minting authority.
                        uid = "",
                        calendarId = calendarId,
                        title = formState.title.ifBlank { "Untitled" },
                        startTs = startTs,
                        endTs = endTs,
                        // All-day: no timezone (stored as UTC midnight). Timed: the selected
                        // timezone, or the device's.
                        timezone = if (formState.isAllDay) null else (formState.timezone ?: java.util.TimeZone.getDefault().id),
                        isAllDay = formState.isAllDay,
                        location = formState.location.ifBlank { null },
                        description = formState.description.ifBlank { null },
                        rrule = formState.rrule,
                        reminders = reminders,
                        transp = formState.transp,
                        color = formState.eventColor,
                        categories = formState.categories.ifEmpty { null },
                        dtstamp = now,
                        createdAt = now,
                        updatedAt = now
                    )

                    eventCoordinator.createEvent(newEvent, calendarId, attendees = attendeesArg)
                }

                reloadCurrentView()

                Log.d(TAG, "Event saved: ${savedEvent.title} (id=${savedEvent.id})")
                Result.success(savedEvent)

            } catch (e: MoveNotExpressibleException) {
                Log.w(TAG, "The repeat rule can't express this edit", e)
                _uiState.update { it.copy(formSaveError = context.getString(R.string.event_form_move_not_expressible)) }
                Result.failure(e)
            } catch (e: Exception) {
                Log.e(TAG, "Error saving event", e)
                Result.failure(e)
            }
        }
    }

    fun rescheduleEvent(
        displayEvent: DisplayEvent,
        targetDate: LocalDate,
        targetStartMinutes: Int,
        editScope: EditScope = EditScope.THIS_EVENT
    ) {
        val move = _pendingMove.value
        if (move != null) {
            if (displayEvent == move.shown) {
                // The moved copy again: move the pending move, unless it is past its window
                // (being checked, saving or saved).
                if (move.state == PendingMove.State.PENDING) {
                    retargetPendingMove(move, targetDate, targetStartMinutes)
                } else {
                    showSnackbar(context.getString(R.string.snackbar_reschedule_failed))
                }
                return
            }
            savePendingMove()
            if (move.changesSeriesOf(displayEvent)) {
                // This copy was read before the series changed under it.
                showSnackbar(context.getString(R.string.snackbar_reschedule_failed))
                return
            }
        }

        if (displayEvent.isSeriesOccurrence && editScope == EditScope.THIS_EVENT) {
            // A cross-day drop, and a same-day drop of a Room series (whose rule may pin
            // clock times), is checked off the main thread against the stored series, and
            // the sheet greys the series scopes until the check lands. A same-day device
            // drop blocks nothing and is known at once.
            val needsCheck = displayEvent is DisplayEvent.Room ||
                isCrossDayMove(displayEvent, droppedStartTs(displayEvent, targetDate, targetStartMinutes))
            val pending = PendingDragReschedule(
                displayEvent, targetDate, targetStartMinutes,
                blockedScopes = if (needsCheck) null else emptySet(),
            )
            dragAvailabilityJob?.cancel()
            _uiState.update { it.copy(pendingDragReschedule = pending) }
            if (needsCheck) resolveDragAvailability(pending)
            return
        }

        performReschedule(displayEvent, targetDate, targetStartMinutes, editScope)
    }

    fun confirmReschedule(editScope: EditScope) {
        val pending = _uiState.value.pendingDragReschedule ?: return
        dragAvailabilityJob?.cancel()
        _uiState.update { it.copy(pendingDragReschedule = null) }
        // A series scope the drop's check blocked, or hasn't cleared yet, would only fail at
        // the save, after the Undo window; refuse it now. The recurring device All events
        // case is left to performReschedule, which refuses it without a message.
        val blocked = pending.blockedScopes
        if (editScope != EditScope.THIS_EVENT && !isRefusedDeviceSeriesMove(pending.displayEvent, editScope) &&
            (blocked == null || editScope in blocked)
        ) {
            showSnackbar(context.getString(R.string.snackbar_reschedule_failed))
            return
        }
        performReschedule(pending.displayEvent, pending.targetDate, pending.targetStartMinutes, editScope)
    }

    fun cancelPendingReschedule() {
        dragAvailabilityJob?.cancel()
        _uiState.update { it.copy(pendingDragReschedule = null) }
    }

    /**
     * Returns this occurrence moved to [newStartTs] with its length kept, day codes recomputed
     * the way its source computes them, for drawing a [PendingMove].
     */
    private fun DisplayEvent.movedTo(newStartTs: Long): DisplayEvent {
        val newEndTs = newStartTs + (endTs - startTs)
        val endDay = DateTimeUtils.eventTsToEndDayCode(endTs = newEndTs, startTs = newStartTs, isAllDay = isAllDay)
        return when (this) {
            // A single row (a one-off or a changed occurrence) moves its own times too, so a
            // copy dragged again after its save matches the row it saved.
            is DisplayEvent.Room -> copy(
                event = if (isSeriesOccurrence) event else event.copy(startTs = newStartTs, endTs = newEndTs),
                occurrence = occurrence.copy(
                    startTs = newStartTs,
                    endTs = newEndTs,
                    startDay = Occurrence.toDayFormat(newStartTs, isAllDay),
                    endDay = endDay,
                ),
                zone = ZoneId.systemDefault(),
            )
            is DisplayEvent.Device -> copy(
                instance = instance.copy(
                    startTs = newStartTs,
                    endTs = newEndTs,
                    startDay = DateTimeUtils.eventTsToDayCode(newStartTs, isAllDay),
                    endDay = endDay,
                )
            )
        }
    }

    /** Returns a drop's new start: [targetDate] at the clamped minute, in the phone's zone. */
    private fun droppedStartTs(displayEvent: DisplayEvent, targetDate: LocalDate, targetStartMinutes: Int): Long =
        droppedTimes(displayEvent, targetDate, targetStartMinutes).first

    /** Returns a drop's new start and end, the occurrence's length kept in whole minutes. */
    private fun droppedTimes(displayEvent: DisplayEvent, targetDate: LocalDate, targetStartMinutes: Int): Pair<Long, Long> {
        val durationMinutes = ((displayEvent.endTs - displayEvent.startTs) / 60000).toInt()
        val clampedStart = WeekViewUtils.clampDragStartMinutes(targetStartMinutes, durationMinutes)
        return WeekViewUtils.calculateNewTimestamps(targetDate, clampedStart, durationMinutes)
    }

    /** Returns true when [droppedStartTs] is on another day than the occurrence, in its zone. */
    private fun isCrossDayMove(displayEvent: DisplayEvent, droppedStartTs: Long): Boolean {
        val (zone, occurrenceStartTs) = when (displayEvent) {
            is DisplayEvent.Room ->
                RruleShift.zoneFor(displayEvent.event.timezone, displayEvent.event.isAllDay) to displayEvent.occurrence.startTs
            is DisplayEvent.Device ->
                RruleShift.zoneFor(displayEvent.instance.timezone, displayEvent.instance.isAllDay) to displayEvent.instance.startTs
        }
        return Instant.ofEpochMilli(occurrenceStartTs).atZone(zone).toLocalDate() !=
            Instant.ofEpochMilli(droppedStartTs).atZone(zone).toLocalDate()
    }

    private fun resolveDragAvailability(pending: PendingDragReschedule) {
        val dropped = pending.displayEvent
        dragAvailabilityJob = viewModelScope.launch {
            val blocked = blockedScopesFor(
                dropped, droppedStartTs(dropped, pending.targetDate, pending.targetStartMinutes),
            )
            _uiState.update { state ->
                val current = state.pendingDragReschedule
                if (current != null && current.isSameDropAs(pending)) {
                    state.copy(pendingDragReschedule = current.copy(blockedScopes = blocked))
                } else {
                    state
                }
            }
        }
    }

    /**
     * The series scopes a drop of [dropped] at [droppedStartTs] can't use, from the source's own
     * check off the main thread; both series scopes when the check fails.
     */
    private suspend fun blockedScopesFor(dropped: DisplayEvent, droppedStartTs: Long): Set<EditScope> =
        withContext(ioDispatcher) {
            try {
                when (dropped) {
                    is DisplayEvent.Room -> blockedDragScopes(dropped, droppedStartTs)
                    is DisplayEvent.Device -> blockedDeviceDragScopes(dropped, droppedStartTs)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.w(TAG, "Couldn't check the drop's scopes", e)
                setOf(EditScope.ALL_EVENTS, EditScope.THIS_AND_FUTURE)
            }
        }

    /**
     * The series scopes a drop of [room] can't use, read from the stored series (not the
     * snapshot the timeline showed). A same-day drop is checked against what the save writes
     * ([SeriesMove.planSave], [SeriesMove.canSplit]); a cross-day drop with
     * [RruleShift.dragAvailability].
     */
    private suspend fun blockedDragScopes(room: DisplayEvent.Room, droppedStartTs: Long): Set<EditScope> {
        val master = eventReader.getEventById(room.event.originalEventId ?: room.event.id)
            ?: return setOf(EditScope.ALL_EVENTS, EditScope.THIS_AND_FUTURE)
        if (!isCrossDayMove(room, droppedStartTs)) {
            val exceptions = eventReader.getExceptionsForMaster(master.id)
            val delta = droppedStartTs - room.occurrence.startTs
            val allEvents = master.copy(startTs = master.startTs + delta, endTs = master.endTs + delta)
            val draggedLength = room.endTs - room.startTs
            val thisAndFuture = master.copy(startTs = droppedStartTs, endTs = droppedStartTs + draggedLength)
            return buildSet {
                if (SeriesMove.planSave(master, allEvents, master.startTs, exceptions) == null) add(EditScope.ALL_EVENTS)
                if (!SeriesMove.canSplit(master, room.occurrence.startTs, thisAndFuture, exceptions)) add(EditScope.THIS_AND_FUTURE)
            }
        }
        val availability = RruleShift.dragAvailability(
            master = master,
            exceptions = eventReader.getExceptionsForMaster(master.id),
            occurrenceStartMs = room.occurrence.startTs,
            droppedStartMs = droppedStartTs,
        )
        return buildSet {
            if (!availability.allEvents) add(EditScope.ALL_EVENTS)
            if (!availability.thisAndFuture) add(EditScope.THIS_AND_FUTURE)
        }
    }

    /**
     * The series scopes a cross-day drop of [device] can't use. All events is
     * never offered for a device series; this and future needs a repeat rule
     * that can follow the move.
     */
    private suspend fun blockedDeviceDragScopes(device: DisplayEvent.Device, droppedStartTs: Long): Set<EditScope> =
        if (shiftedDeviceRule(device, droppedStartTs) == null) {
            setOf(EditScope.ALL_EVENTS, EditScope.THIS_AND_FUTURE)
        } else {
            setOf(EditScope.ALL_EVENTS)
        }

    /**
     * The repeat rule for the part of [device]'s series from the dragged
     * occurrence on, moved to [droppedStartTs] (a Tuesday series dropped on a
     * Wednesday repeats on Wednesdays), or null when the rule can't follow the
     * move or the series can't be read. Read from the stored series, not the
     * snapshot the timeline showed.
     */
    private suspend fun shiftedDeviceRule(device: DisplayEvent.Device, droppedStartTs: Long): String? {
        val series = deviceEventReader.getDeviceEvent(device.instance.eventId) ?: return null
        val rule = series.rrule?.takeIf { it.isNotEmpty() } ?: return null
        return RruleShift.shift(rule, device.instance.startTs, droppedStartTs, series.timezone, series.isAllDay)
    }

    /**
     * Stages a form save until the user picks a scope in the scope sheet.
     *
     * The event form decides when to defer: an edit opened on one occurrence of an event that
     * was recurring when loaded, outside the read-only view. Other saves go straight to
     * [saveEvent] or [saveDeviceEvent], and the read-only view saves only its reminders
     * ([saveAttendeeReminders]).
     *
     * The form passes `masterStartTs`, `isDetachedException` and `loadedIsAllDay` from the
     * event it loaded, so the scope rules don't derive them from the user-edited form state.
     */
    fun requestFormSave(
        formState: org.onekash.kashcal.ui.components.EventFormState,
        occurrenceTs: Long,
        originalRrule: String?,
        masterStartTs: Long,
        isDetachedException: Boolean,
        isRecurringDevice: Boolean,
        loadedIsAllDay: Boolean,
    ) {
        val (formStart, _) = formState.toStartEndTs()
        // A Room series edit that moves the start, zone or all-day flag is checked against the
        // stored series before its series scopes are offered.
        val checksMove = !isRecurringDevice && formState.editingEventId != null && (
            formStart != occurrenceTs || formState.isAllDay != loadedIsAllDay ||
                (!formState.isAllDay && !ZoneCatalog.sameZone(formState.timezone ?: formState.editingZone, formState.editingZone))
            )
        _uiState.update {
            it.copy(
                pendingFormSave = PendingFormSave(
                    formState = formState,
                    occurrenceTs = occurrenceTs,
                    originalRrule = originalRrule,
                    masterStartTs = masterStartTs,
                    isDetachedException = isDetachedException,
                    isRecurringDevice = isRecurringDevice,
                    loadedIsAllDay = loadedIsAllDay,
                    occurrenceDateChanged = formState.occurrenceDateChanged(occurrenceTs, loadedIsAllDay),
                    blockedScopes = if (checksMove) null else emptySet(),
                )
            )
        }
        formScopeCheckJob?.cancel()
        if (!checksMove) return
        val editingId = formState.editingEventId
        formScopeCheckJob = viewModelScope.launch {
            val blocked = withContext(ioDispatcher) {
                try {
                    formBlockedScopes(formState, editingId, occurrenceTs)
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    Log.w(TAG, "Couldn't check the form save's scopes", e)
                    setOf(EditScope.ALL_EVENTS, EditScope.THIS_AND_FUTURE)
                }
            }
            _uiState.update { state ->
                val pending = state.pendingFormSave
                if (pending != null && pending.formState == formState) {
                    state.copy(pendingFormSave = pending.copy(blockedScopes = blocked))
                } else {
                    state
                }
            }
        }
    }

    private var formScopeCheckJob: Job? = null

    /**
     * The series scopes a form save of [formState] can't use: what [saveEvent] would write for
     * each, planned against the stored series ([SeriesMove.planSave], [SeriesMove.canSplit]).
     */
    private suspend fun formBlockedScopes(formState: org.onekash.kashcal.ui.components.EventFormState, editingId: Long, occurrenceTs: Long): Set<EditScope> {
        val loaded = eventReader.getEventById(editingId) ?: return setOf(EditScope.ALL_EVENTS, EditScope.THIS_AND_FUTURE)
        val master = loaded.originalEventId?.let { eventReader.getEventById(it) } ?: loaded
        val exceptions = eventReader.getExceptionsForMaster(master.id)
        return buildSet {
            val all = seriesEdit(formState, master, EditScope.ALL_EVENTS, openedOnException = loaded.originalEventId != null)
            if (all != null && SeriesMove.planSave(master, all, master.startTs, exceptions) == null) add(EditScope.ALL_EVENTS)
            val future = seriesEdit(formState, master, EditScope.THIS_AND_FUTURE, openedOnException = loaded.originalEventId != null)
            if (future != null && !SeriesMove.canSplit(master, occurrenceTs, future, exceptions)) add(EditScope.THIS_AND_FUTURE)
        }
    }

    /**
     * The series start, end, all-day flag, zone and rule an All events or This and future save
     * of [formState] writes over [master], or null when All events refuses a date change made
     * on a later occurrence. One computation for [saveEvent] and its scope check.
     */
    private fun seriesEdit(
        formState: org.onekash.kashcal.ui.components.EventFormState,
        master: org.onekash.kashcal.data.db.entity.Event,
        scope: EditScope,
        openedOnException: Boolean,
    ): org.onekash.kashcal.data.db.entity.Event? {
        val (startTs, endTs) = formState.toStartEndTs()
        val (seriesStart, seriesEnd) = if (scope == EditScope.ALL_EVENTS) {
            // "All events" from a form opened on a later occurrence: the form holds that
            // occurrence's date, but the series starts earlier. Keep the series' own first date
            // so no occurrence before this one is cut; only a changed clock time or zone moves it.
            // A changed date isn't offered for a later occurrence (the scope sheet withholds All
            // events), so it is refused here too.
            val later = formState.editingOccurrenceTs?.takeIf { openedOn ->
                !openedOnException && !master.rrule.isNullOrEmpty() && openedOn > master.startTs
            }
            if (later != null && formState.occurrenceDateChanged(later, master.isAllDay)) return null
            later?.let { formState.startEndAnchoredToSeries(it, master.startTs, master.isAllDay, master.timezone) } ?: (startTs to endTs)
        } else {
            startTs to endTs
        }
        return master.copy(
            startTs = seriesStart,
            endTs = seriesEnd,
            isAllDay = formState.isAllDay,
            timezone = if (formState.isAllDay) null else (formState.timezone ?: master.timezone),
            rrule = formState.rrule,
        )
    }

    /** Clears the form's inline save error, when the form closes. */
    fun clearFormSaveError() {
        _uiState.update { it.copy(formSaveError = null) }
    }

    fun cancelPendingFormSave() {
        formScopeCheckJob?.cancel()
        _uiState.update { it.copy(pendingFormSave = null) }
    }

    /**
     * Ticks the failure counter, so the form's LaunchedEffect resets its `isSaving` flag.
     * Called after a deferred save fails and after a cancel from the scope sheet: both leave the
     * form open with the user's edits, and Save must be enabled again for a retry.
     */
    fun signalFormSaveFailed() {
        _uiState.update { it.copy(formSaveFailedTick = it.formSaveFailedTick + 1) }
    }

    /**
     * Stages a delete of a Room series occurrence until the user picks a scope;
     * [requestDeleteDevice] is the device twin. Each captures its source's fields (the event row
     * here, the master and calendar ids there) and the scope rules' context (masterStartTs,
     * isDetachedException).
     *
     * Deletes of a non-recurring event or an exception don't stage: callers delete them
     * directly, for example through [deleteEventOptimistic], [deleteSingleOccurrence] or
     * [deleteDeviceEvent].
     */
    fun requestDeleteRoom(
        event: org.onekash.kashcal.data.db.entity.Event,
        occurrenceTs: Long,
        masterStartTs: Long,
        isDetachedException: Boolean,
        isAllDay: Boolean,
    ) {
        _uiState.update {
            it.copy(
                pendingDelete = PendingDelete.Room(
                    event = event,
                    occurrenceTs = occurrenceTs,
                    masterStartTs = masterStartTs,
                    isDetachedException = isDetachedException,
                    isAllDay = isAllDay,
                )
            )
        }
    }

    fun requestDeleteDevice(
        masterEventId: Long,
        calendarId: Long,
        occurrenceTs: Long,
        masterStartTs: Long,
        isDetachedException: Boolean,
        isAllDay: Boolean,
    ) {
        _uiState.update {
            it.copy(
                pendingDelete = PendingDelete.Device(
                    masterEventId = masterEventId,
                    calendarId = calendarId,
                    occurrenceTs = occurrenceTs,
                    masterStartTs = masterStartTs,
                    isDetachedException = isDetachedException,
                    isAllDay = isAllDay,
                )
            )
        }
    }

    fun cancelPendingDelete() {
        _uiState.update { it.copy(pendingDelete = null) }
    }

    /**
     * Applies the staged delete with the user's scope, through the Room or the device path by
     * its type. The delete methods report their own failures.
     */
    fun confirmDelete(scope: EditScope) {
        val pending = _uiState.value.pendingDelete ?: return
        _uiState.update { it.copy(pendingDelete = null) }

        when (pending) {
            is PendingDelete.Device -> {
                viewModelScope.launch {
                    try {
                        when (scope) {
                            EditScope.THIS_EVENT -> deleteDeviceSingleOccurrence(
                                masterEventId = pending.masterEventId,
                                originalInstanceTime = pending.occurrenceTs,
                                isAllDay = pending.isAllDay,
                            )
                            EditScope.THIS_AND_FUTURE -> deleteDeviceThisAndFuture(
                                masterEventId = pending.masterEventId,
                                fromTimeMs = pending.occurrenceTs,
                                isAllDay = pending.isAllDay,
                            )
                            EditScope.ALL_EVENTS -> deleteDeviceEvent(pending.masterEventId)
                        }
                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "confirmDelete (device) failed", e)
                    }
                }
            }
            is PendingDelete.Room -> {
                val masterId = pending.event.originalEventId ?: pending.event.id
                when (scope) {
                    EditScope.THIS_EVENT -> deleteSingleOccurrence(masterId, pending.occurrenceTs)
                    EditScope.THIS_AND_FUTURE -> deleteThisAndFuture(masterId, pending.occurrenceTs)
                    EditScope.ALL_EVENTS -> deleteEventOptimistic(masterId)
                }
            }
        }
    }

    /**
     * Moves a Room series (all of it, or from the dragged occurrence on) to
     * another day, rewriting its repeat rule so every moved occurrence lands on
     * its new day at the dropped time in the event's zone. Checked again against
     * the stored series first; a move the rule can't express, or one that would
     * strand deleted, added or edited occurrences, throws [MoveRefusedException]
     * before any write.
     */
    private suspend fun moveSeriesToAnotherDay(room: DisplayEvent.Room, newStartTs: Long, scope: EditScope) {
        val masterId = room.event.originalEventId ?: room.event.id
        val master = eventReader.getEventById(masterId) ?: throw IllegalStateException("Series not found")
        val occurrenceTs = room.occurrence.startTs
        if (scope in blockedDragScopes(room, newStartTs)) {
            throw MoveRefusedException("This move can't be applied to $scope")
        }
        val now = System.currentTimeMillis()
        // The writer rewrites the stored rule for the move ([SeriesMove]).
        if (scope == EditScope.ALL_EVENTS) {
            val start = RruleShift.movedStart(master, occurrenceTs, newStartTs)
            eventCoordinator.updateEvent(
                master.copy(startTs = start, endTs = start + (master.endTs - master.startTs), updatedAt = now)
            )
        } else {
            val draggedDuration = room.endTs - room.startTs
            eventCoordinator.editThisAndFuture(
                masterEventId = masterId,
                splitTimeMs = occurrenceTs,
                changes = { fresh ->
                    // The check refused any deleted or added date from the split on, so the ones
                    // left are all before it. Carried over they could hit a slot of the new series
                    // (a move to an earlier day), so the new series starts without them.
                    fresh.copy(
                        startTs = newStartTs, endTs = newStartTs + draggedDuration,
                        exdate = null, rdate = null, updatedAt = now,
                    )
                },
            )
        }
    }

    /** Whether [scope] is All events on a device series, which [performReschedule] refuses. */
    private fun isRefusedDeviceSeriesMove(displayEvent: DisplayEvent, scope: EditScope): Boolean =
        displayEvent is DisplayEvent.Device && displayEvent.instance.hasRrule && scope == EditScope.ALL_EVENTS

    /**
     * Stages a drop at [targetDate] and [targetStartMinutes] as a [PendingMove] behind an Undo
     * snackbar; [savePendingMove] writes it once the window ends.
     */
    private fun performReschedule(
        displayEvent: DisplayEvent,
        targetDate: LocalDate,
        targetStartMinutes: Int,
        editScope: EditScope
    ) {
        // The scope sheet never offers "All events" for a recurring device event:
        // CalendarProvider can't split the series, so the only way to honour it is
        // to move the master's DTSTART, which can leave it out of step with a BYDAY
        // rule (RFC 5545 §3.8.5.3 leaves such a recurrence set undefined). Refuse it
        // here too so a caller can't request it directly.
        if (isRefusedDeviceSeriesMove(displayEvent, editScope)) {
            Log.w(TAG, "Refusing all-events drag of a recurring device event")
            return
        }

        val (newStartTs, newEndTs) = droppedTimes(displayEvent, targetDate, targetStartMinutes)
        stageMove(
            PendingMove(
                original = displayEvent,
                shown = displayEvent.movedTo(newStartTs),
                scope = editScope,
                newStartTs = newStartTs,
                newEndTs = newEndTs,
                snackbarId = 0L,
            )
        )
    }

    /**
     * Re-reads the event [move] changes and, when it is as the grid showed it at the drop
     * ([checkRoomMove], [checkDeviceMove]), writes the move through the event's own path:
     * [EventCoordinator] for a Room event, [DeviceEventWriter] for a device one. A Room
     * occurrence already changed moves as that occurrence of its series
     * ([EventCoordinator.editSingleOccurrence]), keyed by its original start (RFC 5545
     * §3.8.4.4), so it stays one override, uploaded with the series on a synced calendar.
     */
    private suspend fun writeMove(move: PendingMove): MoveSaveOutcome {
        val displayEvent = move.original
        val editScope = move.scope
        val newStartTs = move.newStartTs
        val newEndTs = move.newEndTs
        return try {
            // Device writes report failure through Result rather than throwing; Room writes
            // throw and are handled by the catch below.
            withContext(ioDispatcher) {
                when (displayEvent) {
                    is DisplayEvent.Room -> {
                        // The stored row, so fields a sync changed since the drop are kept.
                        val event = eventReader.getEventById(displayEvent.event.id)
                        when (checkRoomMove(displayEvent.event, event)) {
                            DragSaveCheck.GONE -> return@withContext MoveSaveOutcome.GONE
                            DragSaveCheck.CHANGED -> return@withContext MoveSaveOutcome.CHANGED
                            DragSaveCheck.FRESH -> Unit
                        }
                        if (event == null) return@withContext MoveSaveOutcome.GONE
                        val isRecurring = event.rrule != null
                        val isException = event.originalEventId != null

                        when {
                            isException -> {
                                // Without its key the occurrence can't be found in its series,
                                // and writing it would add a second override.
                                val key = event.originalInstanceTime ?: return@withContext MoveSaveOutcome.CHANGED
                                eventCoordinator.editSingleOccurrence(
                                    masterEventId = requireNotNull(event.originalEventId),
                                    occurrenceTimeMs = key,
                                    // The occurrence's own row, not the series projection the
                                    // lambda receives, so its title and other edits stay.
                                    changes = {
                                        event.copy(startTs = newStartTs, endTs = newEndTs, updatedAt = System.currentTimeMillis())
                                    },
                                )
                            }
                            !isRecurring -> {
                                eventCoordinator.updateEvent(
                                    event.copy(startTs = newStartTs, endTs = newEndTs, updatedAt = System.currentTimeMillis())
                                )
                            }
                            editScope == EditScope.THIS_EVENT -> {
                                val masterEventId = event.originalEventId ?: event.id
                                eventCoordinator.editSingleOccurrence(
                                    masterEventId = masterEventId,
                                    occurrenceTimeMs = displayEvent.occurrence.startTs,
                                    changes = { master ->
                                        master.copy(
                                            startTs = newStartTs,
                                            endTs = newEndTs,
                                            rrule = null,
                                            updatedAt = System.currentTimeMillis()
                                        )
                                    }
                                )
                            }
                            // Another day, whole series or its future: move the repeat
                            // rule with it (RFC 5545 section 3.8.5.3), or refuse.
                            isCrossDayMove(displayEvent, newStartTs) ->
                                moveSeriesToAnotherDay(displayEvent, newStartTs, editScope)
                            editScope == EditScope.THIS_AND_FUTURE -> {
                                val masterEventId = event.originalEventId ?: event.id
                                eventCoordinator.editThisAndFuture(
                                    masterEventId = masterEventId,
                                    splitTimeMs = displayEvent.occurrence.startTs,
                                    changes = { master ->
                                        // endTs follows the dragged occurrence's own
                                        // duration. master.endTs + delta would sit
                                        // days before the new startTs, and RFC 5545
                                        // §3.8.2.2 says DTEND MUST be later than
                                        // DTSTART.
                                        val draggedDuration =
                                            displayEvent.endTs - displayEvent.startTs
                                        master.copy(
                                            startTs = newStartTs,
                                            endTs = newStartTs + draggedDuration,
                                            updatedAt = System.currentTimeMillis(),
                                        )
                                    }
                                )
                            }
                            editScope == EditScope.ALL_EVENTS -> {
                                val delta = newStartTs - displayEvent.startTs
                                eventCoordinator.updateEvent(
                                    event.copy(
                                        startTs = event.startTs + delta,
                                        endTs = event.endTs + delta,
                                        updatedAt = System.currentTimeMillis()
                                    )
                                )
                            }
                        }
                        MoveSaveOutcome.SAVED
                    }
                    is DisplayEvent.Device -> {
                        val instance = displayEvent.instance
                        val stored = deviceEventReader.getDeviceEvent(instance.eventId)
                        val isActive = stored != null && deviceEventReader.isEventActive(instance.eventId)
                        when (checkDeviceMove(instance, stored, isActive)) {
                            DragSaveCheck.GONE -> return@withContext MoveSaveOutcome.GONE
                            DragSaveCheck.CHANGED -> return@withContext MoveSaveOutcome.CHANGED
                            DragSaveCheck.FRESH -> Unit
                        }
                        // Provider writes set AVAILABILITY and EVENT_COLOR on every call,
                        // and a new row otherwise gets the defaults, so carry the instance's
                        // current values or the drag resets the event to busy and strips its
                        // per-event colour. Guests and tags are not passed: an existing row
                        // keeps its own, and a new row or the future half of a split copies
                        // the series'.
                        // Reminders are null so the provider keeps them as stored, types
                        // included: the instance only carries their minutes, and none at all
                        // when the range load failed to read them.
                        val draft = DeviceEventDraft(
                            calendarId = instance.calendarId,
                            title = instance.title,
                            description = instance.description,
                            location = instance.location,
                            startTs = newStartTs,
                            endTs = newEndTs,
                            isAllDay = instance.isAllDay,
                            rrule = instance.rrule,
                            timezone = instance.timezone ?: TimezoneUtils.getDeviceTimezone(),
                            reminders = null,
                            availability = instance.availability,
                            eventColor = instance.eventColor,
                        )
                        when {
                            instance.hasRrule && editScope == EditScope.THIS_EVENT ->
                                deviceEventWriter.editSingleOccurrence(
                                    masterEventId = instance.eventId,
                                    originalInstanceTime = instance.startTs,
                                    draft = draft,
                                )
                            instance.hasRrule && editScope == EditScope.THIS_AND_FUTURE -> {
                                // Another day: the rule moves with the occurrence (RFC 5545
                                // section 3.8.5.3), or nothing is written. Checked again here,
                                // since the series can change between the drop and the pick.
                                val rule = if (isCrossDayMove(displayEvent, newStartTs)) {
                                    shiftedDeviceRule(displayEvent, newStartTs)
                                } else {
                                    instance.rrule
                                }
                                if (rule == null) {
                                    Result.failure(MoveRefusedException("The repeat rule can't follow this move"))
                                } else {
                                    deviceEventWriter.editThisAndFuture(
                                        masterEventId = instance.eventId,
                                        fromTimeMs = instance.startTs,
                                        draft = draft.copy(rrule = rule),
                                    )
                                }
                            }
                            // Non-recurring event or a modified occurrence: a single row.
                            else -> deviceEventWriter.updateEvent(instance.eventId, draft)
                        }.fold(
                            onSuccess = { MoveSaveOutcome.SAVED },
                            onFailure = { e ->
                                Log.e(TAG, "Failed to reschedule device event", e)
                                if (e is MoveRefusedException) MoveSaveOutcome.CHANGED else MoveSaveOutcome.FAILED
                            },
                        )
                    }
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: MoveRefusedException) {
            Log.w(TAG, "The stored series no longer allows the move", e)
            MoveSaveOutcome.CHANGED
        } catch (e: MoveNotExpressibleException) {
            Log.w(TAG, "The repeat rule can't express the move", e)
            MoveSaveOutcome.CHANGED
        } catch (e: Exception) {
            Log.e(TAG, "Error rescheduling event", e)
            MoveSaveOutcome.FAILED
        }
    }

    /** Shows [move] on the grid and offers Undo for it; nothing is written. */
    private fun stageMove(move: PendingMove) {
        val id = postSnackbar(
            context.getString(R.string.snackbar_event_rescheduled),
            context.getString(R.string.snackbar_action_undo),
        ) { id -> { undoPendingMove(id) } }
        // A move still saving keeps being drawn from the second slot.
        _pendingMove.value?.takeIf { it.state == PendingMove.State.SAVING || it.state == PendingMove.State.SAVED }
            ?.let { _settlingMove.value = it }
        _pendingMove.value = move.copy(snackbarId = id, state = PendingMove.State.PENDING)
    }

    /** Replaces [old] with [new] in whichever slot holds it; returns false when neither does. */
    private fun replaceMove(old: PendingMove, new: PendingMove?): Boolean =
        _pendingMove.compareAndSet(old, new) || _settlingMove.compareAndSet(old, new)

    /** Drops the move behind Undo snackbar [snackbarId] while it is still unsaved. */
    private fun undoPendingMove(snackbarId: Long) {
        _pendingMove.update { move ->
            if (move?.snackbarId == snackbarId && move.state == PendingMove.State.PENDING) null else move
        }
    }

    /**
     * Moves the pending [move] to [targetDate] and [targetStartMinutes], keeping its scope and
     * the occurrence it started from, under a fresh Undo snackbar. A series scope moved to
     * another day is checked first, as the scope sheet checks a drop; the move is
     * [PendingMove.State.HELD] meanwhile. A spot that blocks the scope gets the drop-time
     * message, which saves the first spot.
     */
    private fun retargetPendingMove(move: PendingMove, targetDate: LocalDate, targetStartMinutes: Int) {
        val original = move.original
        val (newStartTs, newEndTs) = droppedTimes(original, targetDate, targetStartMinutes)
        val retargeted = move.copy(
            shown = original.movedTo(newStartTs),
            newStartTs = newStartTs,
            newEndTs = newEndTs,
        )
        val needsCheck = move.scope != EditScope.THIS_EVENT && original.isSeriesOccurrence &&
            (original is DisplayEvent.Room || isCrossDayMove(original, newStartTs))
        if (!needsCheck) {
            stageMove(retargeted)
            return
        }
        val held = move.copy(state = PendingMove.State.HELD)
        _pendingMove.value = held
        withdrawSnackbar(move.snackbarId)
        retargetCheckJob?.cancel()
        retargetCheckJob = viewModelScope.launch {
            val blocked = blockedScopesFor(original, newStartTs)
            if (!_pendingMove.compareAndSet(held, move)) return@launch
            if (move.scope in blocked) {
                showSnackbar(context.getString(R.string.snackbar_reschedule_failed))
            } else {
                stageMove(retargeted)
            }
        }
    }

    /**
     * Returns whether this move rewrites the series [other] belongs to (This and following or
     * All events on a series occurrence), so a copy of [other] read before it is out of date.
     */
    private fun PendingMove.changesSeriesOf(other: DisplayEvent): Boolean =
        scope != EditScope.THIS_EVENT && original.isSeriesOccurrence && original.seriesId == other.seriesId

    /** The series an occurrence belongs to, or the event itself, keyed by its source. */
    private val DisplayEvent.seriesId: String
        get() = when (this) {
            is DisplayEvent.Room -> "room:${event.originalEventId ?: event.id}"
            is DisplayEvent.Device -> "device:${instance.originalId ?: instance.eventId}"
        }

    /** Whether this is an occurrence of a repeating series, not a one-off or a changed one. */
    private val DisplayEvent.isSeriesOccurrence: Boolean
        get() = when (this) {
            is DisplayEvent.Room -> event.rrule != null && event.originalEventId == null
            is DisplayEvent.Device -> instance.hasRrule
        }

    /**
     * Handles a tap on [displayEvent] in a time grid: saves a pending drag, and returns whether
     * to open the event. The moved copy never opens, nor does another copy of a series the move
     * rewrites: what they show isn't what the save writes.
     */
    fun onTimeGridEventTap(displayEvent: DisplayEvent): Boolean {
        val move = _pendingMove.value ?: return true
        savePendingMove()
        return displayEvent != move.shown && !move.changesSeriesOf(displayEvent)
    }

    /** Saves a pending drag when Home stops: the Undo snackbar is no longer seen. */
    fun onHomeStopped() {
        savePendingMove()
    }

    /**
     * Writes the pending move, once: the step to SAVING happens on one state, so a second
     * trigger finds nothing to save. A HELD move saves its first spot and drops the check.
     * Takes its Undo snackbar down first. Writes on [applicationScope], so a cleared ViewModel
     * still finishes the write. A save that writes nothing clears the move at once and the
     * event returns to its stored place; a written one keeps [PendingMove.shown] drawn until
     * [releaseRefreshedMoves] sees the grid's data catch up, or [SAVED_MOVE_REFRESH_TIMEOUT_MS]
     * passes.
     */
    private fun savePendingMove() {
        val move = _pendingMove.value ?: return
        if (move.state != PendingMove.State.PENDING && move.state != PendingMove.State.HELD) return
        val saving = move.copy(state = PendingMove.State.SAVING)
        if (!_pendingMove.compareAndSet(move, saving)) return
        retargetCheckJob?.cancel()
        withdrawSnackbar(move.snackbarId)
        runMoveSave(saving)
    }

    /**
     * Writes [saving] after any earlier drag save, one write at a time in drop order (a later
     * move of the same series reads what an earlier one wrote), and reports a save that wrote
     * nothing by the event's title.
     */
    private fun runMoveSave(saving: PendingMove) {
        val previous = moveSaveJob
        moveSaveJob = applicationScope.launch(Dispatchers.Main.immediate) {
            previous?.join()
            val outcome = writeMove(saving)
            if (outcome != MoveSaveOutcome.SAVED) {
                replaceMove(saving, null)
                val title = saving.original.title.ifBlank { context.getString(R.string.event_untitled) }
                // A Room row that is gone stays gone; a device read can fail on a revoked
                // permission, which a retry after granting it gets past.
                val retryable = outcome == MoveSaveOutcome.FAILED ||
                    (outcome == MoveSaveOutcome.GONE && saving.original is DisplayEvent.Device)
                when {
                    outcome == MoveSaveOutcome.CHANGED ->
                        showSnackbar(context.getString(R.string.snackbar_move_changed_elsewhere, title))
                    retryable -> showMoveFailed(saving, title)
                    else -> showSnackbar(context.getString(R.string.snackbar_move_failed, title))
                }
                return@launch
            }
            val saved = saving.copy(state = PendingMove.State.SAVED)
            replaceMove(saving, saved)
            reloadCurrentView()
            // Only drawing waits on this, so it ends with the ViewModel.
            viewModelScope.launch {
                delay(SAVED_MOVE_REFRESH_TIMEOUT_MS)
                replaceMove(saved, null)
            }
        }
    }

    /** Reports a failed drag save with a Retry that saves it again, re-read included. */
    private fun showMoveFailed(saving: PendingMove, title: String) {
        showSnackbar(
            message = context.getString(R.string.snackbar_move_failed, title),
            actionLabel = context.getString(R.string.action_retry),
        ) {
            // Drawn again while it saves, without displacing a newer move.
            if (!_pendingMove.compareAndSet(null, saving)) _settlingMove.value = saving
            runMoveSave(saving)
        }
    }

    /** Draws [move]'s [PendingMove.shown] in place of its original, when [raw] holds it. */
    private fun withPendingMove(raw: RawWeekEvents, move: PendingMove?): RawWeekEvents {
        if (move == null || raw.error != null) return raw
        val key = move.original.stableKey
        if (raw.events.none { it.stableKey == key }) return raw
        return raw.copy(events = raw.events.map { if (it.stableKey == key) move.shown else it })
    }

    /**
     * Releases each saved move whose original occurrence the grid's data no longer holds, since
     * the data then shows the move itself; until then the original would draw at its old time.
     * Checks in the order [withPendingMove] draws: [settling] against [raw], then [move]
     * against [raw] with [settling] drawn.
     */
    private fun releaseRefreshedMoves(raw: RawWeekEvents, move: PendingMove?, settling: PendingMove?) {
        if (raw.error != null) return
        fun releaseIfRefreshed(candidate: PendingMove?, data: RawWeekEvents) {
            if (candidate?.state != PendingMove.State.SAVED) return
            val key = candidate.original.stableKey
            if (data.events.none { it.stableKey == key }) replaceMove(candidate, null)
        }
        releaseIfRefreshed(settling, raw)
        releaseIfRefreshed(move, withPendingMove(raw, settling))
    }

    /** Saves a move still in its Undo window: the screen is going away. */
    override fun onCleared() {
        savePendingMove()
        super.onCleared()
    }

    /** Exposes [onCleared] to tests; [ViewModel.onCleared] is `protected`. */
    @androidx.annotation.VisibleForTesting
    internal fun onClearedForTest() = onCleared()

    /**
     * Deletes a Room event and reloads the view; a failure, an exception row included, comes
     * back as the Result.
     */
    suspend fun deleteEvent(eventId: Long): Result<Unit> {
        return withContext(ioDispatcher) {
            try {
                eventCoordinator.deleteEvent(eventId)
                Log.d(TAG, "Event deleted: $eventId")

                withContext(kotlinx.coroutines.Dispatchers.Main) {
                    reloadCurrentView()
                }

                Result.success(Unit)
            } catch (e: Exception) {
                Log.e(TAG, "Error deleting event", e)
                Result.failure(e)
            }
        }
    }

    /**
     * Routes the event form's Delete for a Room event by the loaded event's shape, as the quick
     * view's Delete does:
     * - Exception: deletes that occurrence on its master
     *   ([EventCoordinator.deleteSingleOccurrence]); [EventCoordinator.deleteEvent] refuses an
     *   exception.
     * - Recurring master: stages [requestDeleteRoom] and returns success. The form closes and
     *   the scope sheet opens over it through uiState.pendingDelete.
     * - Anything else: deletes the event.
     */
    suspend fun handleRoomEventFormDelete(eventId: Long, occurrenceTs: Long?): Result<Unit> {
        return withContext(ioDispatcher) {
            try {
                val event = eventCoordinator.getEventById(eventId)
                    ?: return@withContext Result.failure(IllegalStateException("Event not found: $eventId"))
                when {
                    event.originalEventId != null -> {
                        val masterId = event.originalEventId
                        val originalInstance = event.originalInstanceTime
                            ?: return@withContext Result.failure(
                                IllegalStateException("Exception event missing originalInstanceTime: $eventId")
                            )
                        eventCoordinator.deleteSingleOccurrence(masterId, originalInstance)
                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                            reloadCurrentView()
                        }
                        Result.success(Unit)
                    }
                    event.rrule != null -> {
                        // The form's occurrenceTs when it was opened on an occurrence, else the
                        // master's start. Always passing the master's start would make the
                        // scope sheet disable THIS_AND_FUTURE and send THIS_EVENT to the first
                        // occurrence.
                        val occ = occurrenceTs ?: event.startTs
                        requestDeleteRoom(
                            event = event,
                            occurrenceTs = occ,
                            masterStartTs = event.startTs,
                            isDetachedException = false,
                            isAllDay = event.isAllDay,
                        )
                        Result.success(Unit)
                    }
                    else -> {
                        eventCoordinator.deleteEvent(eventId)
                        withContext(kotlinx.coroutines.Dispatchers.Main) {
                            reloadCurrentView()
                        }
                        Result.success(Unit)
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error handling form delete: $eventId", e)
                Result.failure(e)
            }
        }
    }

    /**
     * Writes the user's RSVP for a Room event they're attending ([EventCoordinator.replyRsvp]).
     *
     * The coordinator updates the local attendee row's PARTSTAT, so the chip row's Flow shows the
     * new status before the network round trip; the CalDAV PUT is queued as a PendingOperation
     * for PushStrategy. A status with no PARTSTAT is a no-op. A false reply (no attendee row
     * matches, or the event, calendar or account is missing) is only logged; an exception shows
     * a snackbar.
     */
    fun replyRsvp(
        eventId: Long,
        status: org.onekash.kashcal.ui.components.attendees.AttendeeStatus
    ) {
        val partstat = status.toPartstat() ?: return
        viewModelScope.launch {
            try {
                val ok = withContext(ioDispatcher) {
                    eventCoordinator.replyRsvp(eventId, partstat)
                }
                if (!ok) {
                    Log.w(TAG, "RSVP write failed (account/attendee mismatch) for event $eventId")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error writing RSVP for event $eventId", e)
                showSnackbar("RSVP failed: ${e.message}")
            }
        }
    }

    /**
     * Saves the user's reminders on an event they're an attendee of, for the read-only attendee
     * form ([EventCoordinator.saveAttendeeReminders]). Local only, no server PUT. A failure comes
     * back as the Result, which the form shows in its `state.error`.
     */
    suspend fun saveAttendeeReminders(eventId: Long, reminders: List<Int>): Result<Unit> {
        return withContext(ioDispatcher) {
            try {
                eventCoordinator.saveAttendeeReminders(eventId, reminders).map { }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error saving attendee reminders for event $eventId", e)
                Result.failure(e)
            }
        }
    }

    /** Reloads the visible range after events of a subscription were hidden. */
    fun onSubscribedEventsHidden() {
        reloadCurrentView()
    }

    /**
     * Deletes a Room event without waiting, so the quick view can close at once; also the
     * ALL_EVENTS branch of [confirmDelete]. A failure shows a snackbar.
     */
    fun deleteEventOptimistic(eventId: Long) {
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) {
                    eventCoordinator.deleteEvent(eventId)
                }
                Log.d(TAG, "Event deleted (optimistic): $eventId")
                reloadCurrentView()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error deleting event", e)
                showSnackbar("Failed to delete: ${e.message}")
            }
        }
    }

    /**
     * Deletes one occurrence of a Room series without waiting, by adding an EXDATE to the
     * master. A failure shows a snackbar.
     */
    fun deleteSingleOccurrence(masterEventId: Long, occurrenceTimeMs: Long) {
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) {
                    eventCoordinator.deleteSingleOccurrence(masterEventId, occurrenceTimeMs)
                }
                Log.d(TAG, "Occurrence deleted: event=$masterEventId, ts=$occurrenceTimeMs")
                reloadCurrentView()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error deleting occurrence", e)
                showSnackbar("Failed to delete: ${e.message}")
            }
        }
    }

    /**
     * Deletes the occurrences of a Room series from [fromTimeMs] on without waiting, by ending
     * the series with an UNTIL. A failure shows a snackbar.
     */
    fun deleteThisAndFuture(masterEventId: Long, fromTimeMs: Long) {
        viewModelScope.launch {
            try {
                withContext(ioDispatcher) {
                    eventCoordinator.deleteThisAndFuture(masterEventId, fromTimeMs)
                }
                Log.d(TAG, "Future occurrences deleted: event=$masterEventId, from=$fromTimeMs")
                reloadCurrentView()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error deleting future occurrences", e)
                showSnackbar("Failed to delete: ${e.message}")
            }
        }
    }

    // ==================== Device Calendar Write Operations ====================

    /**
     * Deletes a device event row, a one-off or a whole series. Shows a write error on failure
     * and reloads the view on success, as the other device deletes below do.
     */
    suspend fun deleteDeviceEvent(eventId: Long): Result<Unit> {
        return withContext(ioDispatcher) {
            deviceEventWriter.deleteEvent(eventId).also { result ->
                result.onFailure { e ->
                    Log.e(TAG, "Failed to delete device event: $eventId", e)
                    showError(CalendarError.DeviceCalendar.WriteFailed(e.message ?: "Unknown error"))
                }
                result.onSuccess {
                    Log.d(TAG, "Device event deleted: id=$eventId")
                    reloadCurrentView()
                }
            }
        }
    }

    /**
     * Deletes one occurrence of a device series ([DeviceEventWriter.deleteSingleOccurrence]).
     */
    suspend fun deleteDeviceSingleOccurrence(
        masterEventId: Long,
        originalInstanceTime: Long,
        isAllDay: Boolean = false
    ): Result<Unit> {
        return withContext(ioDispatcher) {
            deviceEventWriter.deleteSingleOccurrence(
                masterEventId = masterEventId,
                originalInstanceTime = originalInstanceTime,
                isAllDay = isAllDay
            ).also { result ->
                result.onFailure { e ->
                    Log.e(TAG, "Failed to delete device occurrence: master=$masterEventId", e)
                    showError(CalendarError.DeviceCalendar.WriteFailed(e.message ?: "Unknown error"))
                }
                result.onSuccess {
                    Log.d(TAG, "Device occurrence deleted: master=$masterEventId, ts=$originalInstanceTime")
                    reloadCurrentView()
                }
            }
        }
    }

    /**
     * Routes the event form's Delete for a device event by the stored event's shape, as
     * [handleRoomEventFormDelete] does for Room: an exception deletes its occurrence, a series
     * stages [requestDeleteDevice] at the form's occurrence (or the series start), and anything
     * else is deleted.
     */
    suspend fun handleDeviceEventFormDelete(formState: EventFormState): Result<Unit> {
        val deviceEventId = formState.editingDeviceEventId
            ?: return Result.failure(IllegalStateException("No device event to delete"))
        return withContext(ioDispatcher) {
            try {
                val event = deviceEventReader.getDeviceEvent(deviceEventId)
                    ?: return@withContext Result.failure(
                        IllegalStateException("Device event not found: $deviceEventId")
                    )
                when {
                    // An exception deletes only its occurrence. The master delete would wipe
                    // the whole series.
                    event.originalId != null -> {
                        val masterId = event.originalId
                        val originalInstance = event.originalInstanceTime
                            ?: return@withContext Result.failure(
                                IllegalStateException("Device exception missing originalInstanceTime: $deviceEventId")
                            )
                        deleteDeviceSingleOccurrence(
                            masterEventId = masterId,
                            originalInstanceTime = originalInstance,
                            isAllDay = formState.isAllDay,
                        )
                    }
                    event.rrule != null -> {
                        val occ = formState.editingOccurrenceTs ?: event.startTs
                        requestDeleteDevice(
                            masterEventId = deviceEventId,
                            calendarId = event.calendarId,
                            occurrenceTs = occ,
                            masterStartTs = event.startTs,
                            isDetachedException = false,
                            isAllDay = formState.isAllDay,
                        )
                        Result.success(Unit)
                    }
                    else -> deleteDeviceEvent(deviceEventId)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Error handling device form delete: $deviceEventId", e)
                Result.failure(e)
            }
        }
    }

    /**
     * Deletes the occurrences of a device series from [fromTimeMs] on by ending its RRULE with
     * an UNTIL; at or before the series start, the whole event.
     */
    suspend fun deleteDeviceThisAndFuture(
        masterEventId: Long,
        fromTimeMs: Long,
        isAllDay: Boolean = false
    ): Result<Unit> {
        return withContext(ioDispatcher) {
            deviceEventWriter.deleteThisAndFuture(
                masterEventId = masterEventId,
                fromTimeMs = fromTimeMs,
                isAllDay = isAllDay
            ).also { result ->
                result.onFailure { e ->
                    Log.e(TAG, "Failed to delete device future occurrences: master=$masterEventId", e)
                    showError(CalendarError.DeviceCalendar.WriteFailed(e.message ?: "Unknown error"))
                }
                result.onSuccess {
                    Log.d(TAG, "Device future occurrences deleted: master=$masterEventId, from=$fromTimeMs")
                    reloadCurrentView()
                }
            }
        }
    }

    // ==================== Device Calendar Edit Support ====================

    /**
     * Returns a device event for the edit form, with its reminders, guests and calendar, or null
     * when the event or its calendar is missing. When [occurrenceTs] names an occurrence that
     * has an exception row, that row, with its own reminders and guests, is loaded instead of
     * the master.
     *
     * @param eventId the event, the master for a series
     * @param occurrenceTs the occurrence's original start; null for an edit not opened on one
     * @param isAllDay whether the event is all-day, for the UTC-midnight occurrence match
     */
    suspend fun getDeviceEventForEdit(eventId: Long, occurrenceTs: Long? = null, isAllDay: Boolean = false): DeviceEventEditData? {
        return withContext(ioDispatcher) {
            val data = deviceEventReader.getEventForEdit(eventId, occurrenceTs, isAllDay)
                ?: return@withContext null
            val calendar = data.calendar
            DeviceEventEditData(
                event = data.event,
                reminders = data.reminders,
                calendarName = calendar.displayName,
                calendarColor = calendar.color,
                isWritable = calendar.isWritable,
                attendees = AttendeeUiModel.fromDevice(
                    data.attendees,
                    ownerEmail = calendar.ownerAccount.takeUnless { it.isBlank() },
                ),
            )
        }
    }

    /** Imports a parsed ICS file into a device calendar and returns what it did. */
    suspend fun importIcsToDeviceCalendar(file: IcsImportFile, calendarId: Long): IcsImportResult {
        val result = withContext(ioDispatcher) {
            deviceEventWriter.importIcsFile(file, calendarId)
        }
        // The writer has signalled the device change; the view is reloaded too, as after every
        // other device write, since the caller only refreshes calendars and selects a date.
        if (result.changedAnything) reloadCurrentView()
        return result
    }

    /** Returns what [importIcsToDeviceCalendar] would do in device calendar [calendarId]. */
    suspend fun previewIcsImportOnDevice(file: IcsImportFile, calendarId: Long): List<GroupPlan> =
        withContext(ioDispatcher) { deviceEventReader.previewIcsImport(file, calendarId) }

    /**
     * Saves a device event from the form, picking the writer method for the edit scope the way
     * [saveEvent] picks EventCoordinator's:
     * - "This and future" on an occurrence: split the series there
     * - One occurrence: update its exception row, or save it as a new row
     *   ([DeviceEventWriter.editSingleOccurrence])
     * - A non-recurring event in another calendar: move it
     * - An existing event: update it in place (a whole series for "All events")
     * - Otherwise: create a new event
     *
     * Records the saved tags and reloads the view on success; shows a write error when a writer
     * call or the all-events series check fails. No selected calendar only returns a failure.
     *
     * @return the saved event's ID
     */
    suspend fun saveDeviceEvent(
        formState: org.onekash.kashcal.ui.components.EventFormState,
        scope: EditScope? = null,
    ): Result<Long> {
        return withContext(ioDispatcher) {
            val calendarId = formState.selectedCalendarId
                ?: return@withContext Result.failure(IllegalStateException("No calendar selected"))

            val (startTs, endTs) = formState.toStartEndTs()

            // The user's zone, else the unresolvable zone the event arrived with, else the
            // device zone.
            val timezone = formState.timezone ?: formState.sourceTimezoneId ?: TimezoneUtils.getDeviceTimezone()

            // Guests the user edited, as provider rows; null when the form isn't managing
            // attendees (open-and-save, or a read-only path), so stored rows are left alone.
            // The writer applies them only on create, whole-event update and move. A new
            // occurrence exception or the future half of a split copies the series' guests and
            // organizer instead, and its tags unless the user edited them.
            val deviceAttendeesArg =
                if (formState.attendeesEdited) pickerAttendeesToDevice(formState.attendees) else null

            // Tags the user edited, or null when the tag row wasn't touched, so the stored row
            // keeps its tags, as with deviceAttendeesArg.
            val deviceCategoriesArg =
                if (formState.categoriesEdited) formState.categories else null

            var draft = DeviceEventDraft(
                calendarId = calendarId,
                title = formState.title,
                description = formState.description.ifBlank { null },
                location = formState.location.ifBlank { null },
                startTs = startTs,
                endTs = endTs,
                isAllDay = formState.isAllDay,
                rrule = formState.rrule,
                timezone = timezone,
                reminders = buildDeviceReminders(formState.reminders),
                availability = transpToAvailability(formState.transp),
                eventColor = formState.eventColor,
                attendees = deviceAttendeesArg,
                categories = deviceCategoriesArg,
            )

            val editingEventId = formState.editingDeviceEventId
            // ALL_EVENTS is a master update even when the form was opened on an occurrence.
            val effectiveOccurrenceTs =
                if (scope == EditScope.ALL_EVENTS) null else formState.editingOccurrenceTs

            when {
                // The form was opened on an occurrence, so editingOccurrenceTs
                // carries the split point.
                scope == EditScope.THIS_AND_FUTURE &&
                    editingEventId != null &&
                    formState.editingOccurrenceTs != null ->
                    deviceEventWriter.editThisAndFuture(editingEventId, formState.editingOccurrenceTs, draft)

                editingEventId != null && effectiveOccurrenceTs != null ->
                    deviceEventWriter.editSingleOccurrence(editingEventId, effectiveOccurrenceTs, draft)

                editingEventId != null -> {
                    val existing = deviceEventReader.getDeviceEvent(editingEventId)
                    // "All events" from a form opened on an occurrence: the form
                    // holds that occurrence's date, but the series starts earlier.
                    // Keep the series' own first date so no occurrence before
                    // this one is cut; only a changed clock time moves it. A
                    // changed date isn't offered for a later occurrence (the scope
                    // sheet withholds All events), so it is refused here too.
                    val openedOn = formState.editingOccurrenceTs
                    if (scope == EditScope.ALL_EVENTS && openedOn != null) {
                        if (existing == null) {
                            return@withContext Result.failure<Long>(IllegalStateException("Series not found"))
                                .also { showError(CalendarError.DeviceCalendar.WriteFailed("Series not found")) }
                        }
                        if (!existing.rrule.isNullOrEmpty() && openedOn > existing.startTs) {
                            if (formState.occurrenceDateChanged(openedOn, existing.isAllDay)) {
                                return@withContext Result.failure<Long>(
                                    IllegalStateException("Date change on a later occurrence can't apply to all events")
                                ).also { showError(CalendarError.DeviceCalendar.WriteFailed("Date change on a later occurrence")) }
                            }
                            val (seriesStart, seriesEnd) =
                                formState.startEndAnchoredToSeries(openedOn, existing.startTs, existing.isAllDay, existing.timezone)
                            draft = draft.copy(startTs = seriesStart, endTs = seriesEnd)
                        }
                    }
                    // A calendar change is a move, gated on the stored event being
                    // non-recurring, not on the form's rrule: recurring device moves (with their
                    // exceptions) aren't supported, but a save that adds recurrence while
                    // changing calendar must still move, or the in-place update would silently
                    // drop the calendar change. The form disables the calendar picker while a
                    // device event being edited has a repeat rule.
                    if (existing != null && existing.calendarId != calendarId && existing.rrule == null) {
                        deviceEventWriter.moveEventToCalendar(existing, draft)
                    } else {
                        deviceEventWriter.updateEvent(editingEventId, draft)
                    }
                }

                // A new event always stores the form's tags.
                else -> deviceEventWriter.createEvent(draft.copy(categories = formState.categories))
            }.onSuccess { saved ->
                // The stored tags go into the shared registry, so new names get a suggestion
                // entry and become colorable.
                if (saved.savedTags.isNotEmpty()) eventCoordinator.recordTagUsage(saved.savedTags)
                reloadCurrentView()
            }.onFailure { e ->
                Log.e(TAG, "Failed to save device event", e)
                showError(CalendarError.DeviceCalendar.WriteFailed(e.message ?: "Unknown error"))
            }.map { it.eventId }
        }
    }

    private fun transpToAvailability(transp: String): Int =
        if (transp == "TRANSPARENT") 1 else 0

    /**
     * Returns the form's reminder minutes for the provider, deduplicated and sorted but
     * otherwise unchanged.
     *
     * The form's signed "minutes before start" already matches CalendarContract.Reminders.MINUTES
     * (positive before the start, negative after), so an all-day "9 AM day of" (-540) is
     * stored as MINUTES = -540, with no clamping. Minutes, not the ISO durations Room stores.
     */
    private fun buildDeviceReminders(reminderMinutes: List<Int>): List<Int> {
        return deduplicateAndSortReminders(reminderMinutes)
    }

    /**
     * Returns the form's reminders as ISO 8601 durations (-PT15M for 15 minutes before),
     * deduplicated and sorted, or null when there are none.
     */
    private fun buildRemindersList(reminderMinutes: List<Int>): List<String>? {
        val deduplicated = deduplicateAndSortReminders(reminderMinutes)
        val reminders = deduplicated.map { minutesToIsoDuration(it) }
        return reminders.ifEmpty { null }
    }

    /**
     * Converts signed reminder minutes to an ISO 8601 trigger with
     * [ContactEventUtils.minutesToIsoDuration], which documents the format.
     */
    private fun minutesToIsoDuration(minutes: Int): String =
        ContactEventUtils.minutesToIsoDuration(minutes)

    /**
     * Adds an offline calendar from the event form's calendar picker
     * ([EventCoordinator.createLocalCalendar]) and returns its id. Names are checked against the
     * built-in calendar's translated label, read on each call. Runs on the application scope, so
     * closing the form mid-call can't drop the result of a create Room already saved.
     */
    suspend fun createOfflineCalendar(name: String, color: Int): Result<Long> {
        val builtInName = context.getString(R.string.calendar_local)
        return applicationScope.async(ioDispatcher) { eventCoordinator.createLocalCalendar(name, color, builtInName) }.await()
    }

    /** Returns the local calendar's ID, the fallback target. */
    suspend fun getLocalCalendarId(): Long {
        return withContext(ioDispatcher) {
            eventCoordinator.getLocalCalendarId()
        }
    }

    // ==================== Error Handling ====================

    /**
     * Maps [error] to its [ErrorPresentation] ([ErrorMapper.toPresentation]) and records it in
     * uiState:
     * - Snackbar: sets currentError
     * - Dialog: sets currentError and showErrorDialog
     * - Banner: sets currentError and showErrorBanner
     * - Silent: logs only, no state change
     *
     * For a caught exception: `showError(ErrorMapper.fromException(e))`, as [showExceptionError]
     * does.
     */
    fun showError(error: CalendarError) {
        val presentation = ErrorMapper.toPresentation(error)

        when (presentation) {
            is ErrorPresentation.Snackbar -> {
                _uiState.update {
                    it.copy(
                        currentError = presentation,
                        showErrorDialog = false,
                        showErrorBanner = false
                    )
                }
            }
            is ErrorPresentation.Dialog -> {
                _uiState.update {
                    it.copy(
                        currentError = presentation,
                        showErrorDialog = true,
                        showErrorBanner = false
                    )
                }
            }
            is ErrorPresentation.Banner -> {
                _uiState.update {
                    it.copy(
                        currentError = presentation,
                        showErrorDialog = false,
                        showErrorBanner = true
                    )
                }
            }
            is ErrorPresentation.Silent -> {
                Log.d(TAG, "Silent error: ${presentation.logMessage}")
            }
        }
    }

    /**
     * Runs the action of an error presentation's button, then clears the error. Retry syncs,
     * ForceFullSync forces a full sync, ViewSyncDetails opens Recent changes, OpenUrl
     * queues the URL for HomeScreen to open, and Custom runs its action. OpenSettings also
     * clears the snackbar; the other variants only clear the error.
     */
    fun handleErrorAction(callback: ErrorActionCallback) {
        when (callback) {
            is ErrorActionCallback.Retry -> {
                Log.d(TAG, "Error action: Retry")
                clearError()
                performSync()
            }
            is ErrorActionCallback.OpenSettings -> {
                Log.d(TAG, "Error action: OpenSettings")
                clearError()
                clearSnackbar()
            }
            is ErrorActionCallback.OpenAppSettings -> {
                Log.d(TAG, "Error action: OpenAppSettings")
                clearError()
            }
            is ErrorActionCallback.OpenAppleIdWebsite -> {
                Log.d(TAG, "Error action: OpenAppleIdWebsite")
                clearError()
            }
            is ErrorActionCallback.ReAuthenticate -> {
                Log.d(TAG, "Error action: ReAuthenticate")
                clearError()
            }
            is ErrorActionCallback.ForceFullSync -> {
                Log.d(TAG, "Error action: ForceFullSync")
                clearError()
                forceFullSync()
            }
            is ErrorActionCallback.ViewSyncDetails -> {
                Log.d(TAG, "Error action: ViewSyncDetails")
                clearError()
                openRecentChanges()
            }
            is ErrorActionCallback.Dismiss -> {
                Log.d(TAG, "Error action: Dismiss")
                clearError()
            }
            is ErrorActionCallback.OpenUrl -> {
                Log.d(TAG, "Error action: OpenUrl - ${callback.url}")
                _uiState.update { it.copy(pendingUrlToOpen = callback.url) }
                clearError()
            }
            is ErrorActionCallback.Custom -> {
                Log.d(TAG, "Error action: Custom")
                callback.action()
                clearError()
            }
        }
    }

    /** Clears the current error, after a dismissal or an action. */
    fun clearError() {
        _uiState.update {
            it.copy(
                currentError = null,
                showErrorDialog = false,
                showErrorBanner = false
            )
        }
    }

    /** Clears the pending URL once HomeScreen has opened it. */
    fun clearPendingUrl() {
        _uiState.update { it.copy(pendingUrlToOpen = null) }
    }

    /** Shows the error for an HTTP status code ([ErrorMapper.fromHttpCode]). */
    fun showHttpError(code: Int, message: String? = null) {
        showError(ErrorMapper.fromHttpCode(code, message))
    }

    /** Shows the error for an exception ([ErrorMapper.fromException]). */
    fun showExceptionError(e: Throwable) {
        showError(ErrorMapper.fromException(e))
    }

    // ==================== Helper Functions ====================

    /** Parses a YYYYMMDD day code into (year, month, day), the month 0-indexed as in Calendar. */
    private fun parseDayFormat(dayFormat: Int): Triple<Int, Int, Int> {
        val year = dayFormat / 10000
        val month = (dayFormat % 10000) / 100 - 1
        val day = dayFormat % 100
        return Triple(year, month, day)
    }
}

/**
 * Attendee state [HomeViewModel] hands the chip surfaces (quick view, event form). It lives in
 * the ViewModel layer because it ties the ViewModel's identity resolution to the UI projection;
 * no other layer should construct it.
 */
data class EventAttendeeUiState(
    val models: List<AttendeeUiModel>,
    val isCurrentUserOnList: Boolean
)

/**
 * Maps a device event's attendee rows and the calendar's owner email to the chips'
 * [EventAttendeeUiState]. On the list means the owner email canonically matches a mapped
 * attendee, the device notion of "you".
 *
 * Kept apart from the provider read ([DeviceEventReader.getAttendeesWithOwner]) so it's
 * testable without a ContentResolver, like the Room path's [AttendeeUiModel.fromRoom].
 */
fun deviceAttendeeUiState(
    attendees: List<org.onekash.kashcal.data.calendar_provider.DeviceAttendee>,
    ownerEmail: String?,
): EventAttendeeUiState {
    val models = AttendeeUiModel.fromDevice(attendees, ownerEmail)
    return EventAttendeeUiState(
        models = models,
        isCurrentUserOnList = models.any { it.isYou },
    )
}

/**
 * Converts the attendee picker's Room [org.onekash.kashcal.data.db.entity.Attendee] rows to
 * [org.onekash.kashcal.data.calendar_provider.DeviceAttendee] guest rows for a device save.
 *
 * This seam keeps the device write path apart from the Room and iTIP path: the device repository
 * must never see the Room row's wire fields (scheduleAgent, scheduleStatus, sequence and the
 * like), which mean nothing to `CalendarContract.Attendees`. Each row becomes a
 * `RELATIONSHIP_ATTENDEE` guest with `ATTENDEE_STATUS_NONE`; the repository adds the owner's
 * organizer row. Rows whose address isn't email-shaped (urn:uuid, principal paths) are dropped,
 * since the provider can't store them.
 */
fun pickerAttendeesToDevice(
    attendees: List<org.onekash.kashcal.data.db.entity.Attendee>
): List<org.onekash.kashcal.data.calendar_provider.DeviceAttendee> =
    attendees.mapNotNull { a ->
        val bare = org.onekash.kashcal.util.AddressNormalizer.stripMailto(a.address)
        if (!org.onekash.kashcal.util.AddressNormalizer.isEmailShaped(bare)) return@mapNotNull null
        org.onekash.kashcal.data.calendar_provider.DeviceAttendee(
            id = 0L,
            name = a.displayName,
            email = bare,
            relationship = android.provider.CalendarContract.Attendees.RELATIONSHIP_ATTENDEE,
            status = android.provider.CalendarContract.Attendees.ATTENDEE_STATUS_NONE,
        )
    }

/**
 * Seeds the attendee picker for a device event from its guest list, so an edit diffs against
 * the real set. The organizer is left out: the repository owns that row, and it isn't a
 * removable guest. The result is Room [org.onekash.kashcal.data.db.entity.Attendee] rows because
 * the shared picker works on them, but only the address and display name mean anything; the
 * device save converts them back with [pickerAttendeesToDevice].
 */
fun deviceGuestsToPickerSeed(
    guests: List<AttendeeUiModel>
): List<org.onekash.kashcal.data.db.entity.Attendee> =
    guests.filterNot { it.isOrganizer }.map { g ->
        org.onekash.kashcal.data.db.entity.Attendee(
            eventId = 0L,
            address = g.bareAddress,
            displayName = g.displayName,
        )
    }

/**
 * The event form's attendee-editing context: the calendar's account, which marks "You" and
 * supplies the ORGANIZER, and whether it can send invitations
 * ([HomeViewModel.getFormAttendeeContext]).
 */
data class FormAttendeeContext(
    val account: org.onekash.kashcal.data.db.entity.Account?,
    val isSchedulable: Boolean
)

/** Returns the midnight of [ms]'s [oldZone] date in [newZone]; 0, "no date", stays 0. */
internal fun rezoneMidnight(ms: Long, oldZone: ZoneId, newZone: ZoneId): Long {
    if (ms == 0L) return 0L
    return Instant.ofEpochMilli(ms).atZone(oldZone).toLocalDate()
        .atStartOfDay(newZone).toInstant().toEpochMilli()
}

/**
 * Returns the time-grid page that shows, against [newToday], the date [position] showed
 * against [oldToday]. A day page is told from a week page by its scale
 * ([WeekViewUtils.isSettledDayPage]); a week page is only moved in WEEK, the mode it belongs
 * to.
 */
internal fun rezonePagerPosition(
    position: Int,
    mode: ViewMode,
    firstDayOfWeek: Int,
    oldToday: LocalDate,
    newToday: LocalDate,
): Int {
    if (oldToday == newToday) return position
    return when {
        WeekViewUtils.isSettledDayPage(position) -> WeekViewUtils.dateToPage(
            WeekViewUtils.pageToDate(position, oldToday), newToday
        )
        mode == ViewMode.WEEK -> WeekViewUtils.dateToWeekPage(
            WeekViewUtils.weekPageToStartDate(position, firstDayOfWeek, oldToday),
            firstDayOfWeek,
            newToday,
        )
        else -> position
    }
}

/** Returns the instant in [newZone] at [ms]'s local date and time in [oldZone]; 0 stays 0. */
internal fun rezoneLocalDateTime(ms: Long, oldZone: ZoneId, newZone: ZoneId): Long {
    if (ms == 0L) return 0L
    return Instant.ofEpochMilli(ms).atZone(oldZone).toLocalDateTime()
        .atZone(newZone).toInstant().toEpochMilli()
}

/**
 * Returns [filter] with the dates a picked day or range holds as local midnights moved to the
 * same dates in [newZone]; This week and This month are kept, since they follow today's date.
 */
internal fun rezoneDateFilter(filter: DateFilter, oldZone: ZoneId, newZone: ZoneId): DateFilter =
    when (filter) {
        is DateFilter.SingleDay -> DateFilter.SingleDay(rezoneMidnight(filter.dateMs, oldZone, newZone))
        is DateFilter.CustomRange -> DateFilter.CustomRange(
            rezoneMidnight(filter.startMs, oldZone, newZone),
            rezoneMidnight(filter.endMs, oldZone, newZone),
        )
        else -> filter
    }
