package org.onekash.kashcal.ui.viewmodels

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.onekash.kashcal.domain.recap.YearRecap
import org.onekash.kashcal.domain.recap.YearRecapGate
import org.onekash.kashcal.domain.recap.YearRecapSource
import java.time.LocalDate
import java.time.ZoneId
import javax.inject.Inject

/** The drawer row offering the year recap, with its "New" badge. */
data class YearRecapRow(val year: Int, val isNew: Boolean)

/**
 * The year recap's state.
 *
 * @param open the sheet should show; whether it is drawn now is
 *   [YearRecapGate.sheetVisible], which also weighs onboarding, What's New and App lock.
 */
data class YearRecapUiState(
    val recap: YearRecap? = null,
    val open: Boolean = false,
    val drawerRow: YearRecapRow? = null,
)

/**
 * Decides whether the year recap opens at launch, keeps the drawer row current and records the
 * year when the sheet closes (YearRecapViewModelTest). Activity-scoped, like the hub sheets'
 * ViewModels, so a rotation keeps the open sheet.
 */
@HiltViewModel
class YearRecapViewModel(
    private val source: YearRecapSource,
    private val workDispatcher: CoroutineDispatcher,
    private val todayProvider: () -> LocalDate,
    private val zoneProvider: () -> ZoneId,
) : ViewModel() {

    @Inject
    constructor(source: YearRecapSource) : this(
        source = source,
        workDispatcher = Dispatchers.Default,
        todayProvider = { LocalDate.now() },
        zoneProvider = { ZoneId.systemDefault() },
    )

    private val _uiState = MutableStateFlow(YearRecapUiState())
    val uiState: StateFlow<YearRecapUiState> = _uiState.asStateFlow()

    private var started = false
    private var loadStartedFor: LocalDate? = null

    // A load that read the shown year before dismiss stored it must not bring the badge back.
    private var dismissedYear = 0

    /**
     * Loads the recap once per ViewModel and opens the sheet when
     * [YearRecapGate.shouldShowAtLaunch] holds. Later calls (rotation, a recreated activity)
     * change nothing.
     */
    fun start(plainLauncherOpen: Boolean) {
        if (started) return
        started = true
        launchLoad(plainLauncherOpen)
    }

    /**
     * Reloads when the date has changed since the last load started, or when today's load
     * failed, so the drawer row follows the window. Never opens the sheet.
     */
    fun refresh() {
        if (!started || todayProvider() == loadStartedFor) return
        launchLoad(plainLauncherOpen = false)
    }

    // Marks the day before launching, so a refresh right after start (onStart follows onCreate)
    // finds today's load already running on any dispatcher and doesn't start a second one.
    private fun launchLoad(plainLauncherOpen: Boolean) {
        val today = todayProvider()
        loadStartedFor = today
        viewModelScope.launch { load(today, plainLauncherOpen) }
    }

    /** Opens the sheet from the drawer row. */
    fun openFromDrawer() {
        if (_uiState.value.recap != null) _uiState.update { it.copy(open = true) }
    }

    /**
     * Closes the sheet and records its year. A ModalBottomSheet can request dismissal more than
     * once during its exit animation; a second call finds the sheet closed and does nothing.
     */
    fun dismiss() {
        val state = _uiState.value
        val recap = state.recap ?: return
        if (!state.open) return
        dismissedYear = recap.year
        _uiState.update { s -> s.copy(open = false, drawerRow = s.drawerRow?.copy(isNew = false)) }
        viewModelScope.launch {
            try {
                source.markShown(recap.year)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e(TAG, "Failed to record the year recap as shown", e)
            }
        }
    }

    private suspend fun load(today: LocalDate, plainLauncherOpen: Boolean) {
        val (recap, lastShown) = try {
            withContext(workDispatcher) {
                val shown = source.lastShownYear()
                source.load(today, zoneProvider()) to shown
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            // Keeps what is shown, an open sheet included; the next refresh today tries again.
            // A newer load may have marked a later day meanwhile: leave its mark.
            Log.e(TAG, "Year recap state failed to load", e)
            if (loadStartedFor == today) loadStartedFor = null
            return
        }
        if (recap == null) {
            _uiState.value = YearRecapUiState()
            return
        }
        val row = if (YearRecapGate.drawerRowVisible(recap.year, recap.eventCount)) {
            YearRecapRow(recap.year, YearRecapGate.isNew(recap.year, maxOf(lastShown, dismissedYear)))
        } else {
            null
        }
        val openAtLaunch = YearRecapGate.shouldShowAtLaunch(
            recapYear = recap.year,
            lastShownYear = lastShown,
            plainLauncherOpen = plainLauncherOpen,
            meetsThreshold = YearRecapGate.meetsLaunchThreshold(recap.timedEventCount, recap.distinctTimedDays),
        )
        _uiState.update { YearRecapUiState(recap, open = openAtLaunch || it.open, drawerRow = row) }
    }

    private companion object {
        const val TAG = "YearRecapViewModel"
    }
}
