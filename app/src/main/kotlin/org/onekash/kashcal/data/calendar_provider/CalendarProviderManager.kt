package org.onekash.kashcal.data.calendar_provider

import android.Manifest
import android.content.ContentResolver
import android.content.Context
import android.content.pm.PackageManager
import android.os.Handler
import android.os.Looper
import android.provider.CalendarContract
import android.util.Log
import androidx.core.content.ContextCompat
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import org.onekash.kashcal.data.preferences.KashCalDataStore
import org.onekash.kashcal.reminder.device.DeviceCalendarChangeWatcher
import org.onekash.kashcal.reminder.device.DeviceCalendarReminderScheduler
import org.onekash.kashcal.widget.WidgetUpdateManager
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Registers and unregisters the CalendarProvider observer and exposes [changeSignal] for
 * device-event re-queries.
 *
 * While the process runs, the observer callback is the one place every device-calendar change
 * arrives, whether KashCal wrote it or another app or sync adapter did, so it also reschedules
 * device reminders and refreshes the home-screen widgets. Keep that fan-out here, so no consumer
 * has to register its own observer. The device-calendar settings hooks ([onEnabled], [onDisabled],
 * [onDeviceCalendarSettingsChanged]) refresh the widgets the same way, since the widgets read those
 * settings and no provider change follows most of them. Changes made while the process is dead
 * reach device reminders through the job [DeviceCalendarChangeWatcher] keeps scheduled, which this
 * class brings in step with the switches.
 *
 * Unlike [org.onekash.kashcal.data.contacts.ContactEventManager], it runs no sync worker and
 * writes nothing to Room.
 */
@Singleton
class CalendarProviderManager @Inject constructor(
    @ApplicationContext private val context: Context,
    private val dataStore: KashCalDataStore,
    private val deviceCalendarReminderScheduler: DeviceCalendarReminderScheduler,
    private val widgetUpdateManager: WidgetUpdateManager,
    private val changeWatcher: DeviceCalendarChangeWatcher,
) {
    companion object {
        private const val TAG = "CalProviderManager"

        /** How long the observer waits for a burst of provider changes to settle. */
        internal const val OBSERVER_DEBOUNCE_MS = 3000L
    }

    private val contentResolver: ContentResolver = context.contentResolver
    private val handler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var observer: CalendarProviderObserver? = null

    private val _changeSignal = MutableStateFlow(0)

    /**
     * Increments when CalendarProvider data changes. DisplayEventRepository's flows combine it
     * with Room flows and re-query device events on each change.
     */
    val changeSignal: StateFlow<Int> = _changeSignal.asStateFlow()

    /**
     * Runs at every process start. When device calendars are on, registers the observer,
     * re-picks the next device reminder (which arms one for a change made while the process was
     * dead) and then replaces the calendar-change job ([DeviceCalendarChangeWatcher.refresh]).
     * The observer, registered first, sees changes between the two. If READ_CALENDAR was revoked
     * since, switches the feature off instead. When device calendars are off, cancels a leftover
     * calendar-change job. A failing re-pick still leaves the job scheduled.
     */
    fun initialize() {
        scope.launch {
            val enabled = dataStore.deviceCalendarsEnabled.first()
            if (enabled) {
                if (!hasPermission()) {
                    Log.w(TAG, "READ_CALENDAR permission revoked, auto-disabling device calendars")
                    dataStore.setDeviceCalendarsEnabled(false)
                    changeWatcher.refresh()
                    return@launch
                }
                Log.d(TAG, "Device calendars enabled on startup, registering observer")
                registerObserver()
                repickNextReminder("at startup")
                changeWatcher.refresh()
            } else {
                changeWatcher.refresh()
            }
        }
    }

    /**
     * Starts observing, re-picks the next device reminder, schedules the calendar-change job,
     * re-queries and refreshes the widgets once device calendars are switched on. The re-pick
     * re-arms the reminder that [onDisabled] cancelled. Without READ_CALENDAR it switches the
     * feature back off instead of observing, and the re-pick arms nothing.
     *
     * The re-pick and the job reconcile run in that order in one coroutine: a failing re-pick
     * still reconciles the job, a hanging one delays it.
     */
    fun onEnabled() = enable(widgetReason = "device_calendars_enabled")

    private fun enable(widgetReason: String) {
        registerObserver()
        _changeSignal.value++
        scope.launch {
            repickNextReminder("after enabling")
            changeWatcher.reconcile()
        }
        refreshWidgets(widgetReason)
    }

    /**
     * Refreshes the widgets in [scope], which outlives the screen that changed the setting, so
     * leaving it doesn't cancel the refresh. A separate launch keeps a slow widget update from
     * delaying the reminder work.
     */
    private fun refreshWidgets(reason: String) {
        scope.launch { widgetUpdateManager.updateAllWidgets(reason = reason) }
    }

    /** Re-picks the next device reminder, logging a failure ([whenText] names the caller). */
    private suspend fun repickNextReminder(whenText: String) {
        try {
            deviceCalendarReminderScheduler.scheduleNextReminder()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e(TAG, "Couldn't re-pick the next device reminder $whenText", e)
        }
    }

    /**
     * Stops observing, cancels the pending device reminder alarm and the calendar-change job,
     * re-queries and refreshes the widgets once device calendars are switched off, by the user or
     * by a settings restore ([applyDeviceCalendarsSetting]). The caller stores the switch first:
     * the job is cancelled because the stored setting reads off. Device events disappear because
     * DisplayEventRepository checks the enabled preference.
     */
    fun onDisabled() {
        unregisterObserver()
        deviceCalendarReminderScheduler.cancelPendingAlarm()
        _changeSignal.value++  // Re-query so device events leave the UI
        scope.launch { changeWatcher.reconcile() }
        refreshWidgets("device_calendars_disabled")
    }

    /**
     * Bumps [changeSignal] so device-event views re-query now.
     *
     * Call it right after the app writes to CalendarProvider, or when a settings change needs a
     * re-query while device calendars are off. The observer is debounced to coalesce bursts of
     * external edits, so waiting for it would leave the UI stale for the debounce window;
     * changes the app doesn't originate still wait for it. It never starts or stops observing
     * and runs no permission check.
     */
    fun notifyDeviceCalendarChanged() {
        _changeSignal.value++
    }

    /**
     * Re-queries device events and refreshes the widgets after a KashCal setting changed which are
     * shown (a calendar ticked or unticked, declined events shown or hidden). The caller stores the
     * setting first: the widgets read it when they redraw.
     *
     * When device calendars are on it runs the [onEnabled] steps, so a stored "on" that isn't
     * observed yet is healed and the next device reminder is re-picked (a newly ticked calendar's
     * reminder is armed without waiting for the provider write to reach the observer). When they
     * are off it only re-queries and refreshes: the provider is observed only while the feature is
     * on.
     */
    suspend fun onDeviceCalendarSettingsChanged() {
        if (dataStore.deviceCalendarsEnabled.first()) {
            enable(widgetReason = "device_calendar_settings_changed")
        } else {
            notifyDeviceCalendarChanged()
            refreshWidgets("device_calendar_settings_changed")
        }
    }

    /**
     * Makes observing match the stored device-calendars switch after something other than the
     * switch changed it (restoring a settings backup): on runs [onEnabled], off [onDisabled].
     * Safe when already in step: it then re-queries, and re-picks the next device reminder when on
     * or cancels the pending alarm again when off, both harmless.
     */
    suspend fun applyDeviceCalendarsSetting() {
        if (dataStore.deviceCalendarsEnabled.first()) onEnabled() else onDisabled()
    }

    /**
     * Cancels the pending device reminder alarm and the calendar-change job after device calendar
     * reminders were switched off and stored; keeps observing, since device events still show.
     */
    suspend fun onRemindersDisabled() {
        deviceCalendarReminderScheduler.cancelPendingAlarm()
        changeWatcher.reconcile()
    }

    /**
     * Schedules the calendar-change job and the next device reminder after device calendar
     * reminders were switched on and stored.
     */
    suspend fun onRemindersEnabled() {
        changeWatcher.reconcile()
        deviceCalendarReminderScheduler.scheduleNextReminder()
    }

    private fun hasPermission(): Boolean =
        ContextCompat.checkSelfPermission(context, Manifest.permission.READ_CALENDAR) ==
            PackageManager.PERMISSION_GRANTED

    private fun registerObserver() {
        if (observer != null) {
            Log.d(TAG, "Observer already registered")
            return
        }

        if (!hasPermission()) {
            Log.w(TAG, "READ_CALENDAR permission revoked, auto-disabling device calendars")
            scope.launch { dataStore.setDeviceCalendarsEnabled(false) }
            return
        }

        observer = CalendarProviderObserver(
            handler = handler,
            scope = scope,
            debounceMs = OBSERVER_DEBOUNCE_MS
        ) {
            _changeSignal.value++
            scope.launch {
                deviceCalendarReminderScheduler.scheduleNextReminder()
            }
            // Widgets show device events too. A separate launch keeps a slow widget update from
            // delaying the reminder reschedule; the debounce keeps a sync adapter's burst of
            // writes down to one refresh.
            scope.launch {
                widgetUpdateManager.updateAllWidgets(reason = "device_calendar_changed")
            }
        }

        try {
            contentResolver.registerContentObserver(
                CalendarContract.Events.CONTENT_URI,
                true, // notifyForDescendants
                observer!!
            )
            Log.i(TAG, "Registered calendar provider observer")
        } catch (e: SecurityException) {
            Log.w(TAG, "SecurityException registering observer, auto-disabling device calendars", e)
            observer = null
            scope.launch { dataStore.setDeviceCalendarsEnabled(false) }
        }
    }

    private fun unregisterObserver() {
        observer?.let {
            it.cancelPending()
            contentResolver.unregisterContentObserver(it)
            observer = null
            Log.i(TAG, "Unregistered calendar provider observer")
        }
    }
}
