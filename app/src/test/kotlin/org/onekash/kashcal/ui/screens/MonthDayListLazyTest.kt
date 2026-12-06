package org.onekash.kashcal.ui.screens

import androidx.compose.runtime.MutableState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import kotlinx.collections.immutable.persistentListOf
import kotlinx.collections.immutable.persistentMapOf
import kotlinx.collections.immutable.toImmutableList
import kotlinx.collections.immutable.toPersistentSet
import org.junit.After
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.db.entity.Calendar
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.data.db.entity.Occurrence
import org.onekash.kashcal.domain.model.DisplayEvent
import org.onekash.kashcal.ui.theme.KashCalTheme
import org.onekash.kashcal.ui.viewmodels.HomeUiState
import org.onekash.kashcal.ui.viewmodels.ViewMode
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate
import java.time.ZoneOffset
import java.util.TimeZone

/**
 * The Month view's list of the selected day composes only the cards on screen, so a day holding
 * thousands of events (#468: an import that stacked them on one day froze the app on every
 * launch) costs a screenful of cards, and every event is still reachable by scrolling.
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], qualifiers = "en-w360dp-h640dp-xxhdpi")
class MonthDayListLazyTest {

    @get:Rule
    val rule = createComposeRule()

    private val originalZone: TimeZone = TimeZone.getDefault()
    private val calendar = Calendar(
        id = 1, accountId = 1, caldavUrl = "local://imported", displayName = "Imported", color = 0xFF3F7FD9.toInt(),
    )
    private val today: LocalDate = LocalDate.now(ZoneOffset.UTC)
    private val todayCode = today.year * 10000 + today.monthValue * 100 + today.dayOfMonth

    @Before
    fun pinZone() = TimeZone.setDefault(TimeZone.getTimeZone("UTC"))

    @After
    fun restoreZone() = TimeZone.setDefault(originalZone)

    /** [count] one-hour events on today, a minute apart, titled "Event 0" upward. */
    private fun events(count: Int): List<DisplayEvent> = (0 until count).map { i -> event(i, i * 60_000L) }

    /** Event [i], titled "Event [i]", starting [offsetMs] after today's midnight. */
    private fun event(i: Int, offsetMs: Long): DisplayEvent {
        val id = i + 1L
        val start = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli() + offsetMs
        val end = start + 3_600_000L
        val event = Event(
            id = id, uid = "e$id@example.test", calendarId = 1, title = "Event $i",
            startTs = start, endTs = end, dtstamp = start, timezone = "UTC",
        )
        val occurrence = Occurrence(
            id = id, eventId = id, calendarId = 1, startTs = start, endTs = end,
            startDay = todayCode, endDay = todayCode,
        )
        return DisplayEvent.Room(event, occurrence, calendar)
    }

    private fun showMonth(events: List<DisplayEvent>) {
        val holder = mutableStateOf(events)
        showMonth(holder)
    }

    private fun showMonth(events: MutableState<List<DisplayEvent>>) {
        fun state(list: List<DisplayEvent>) = HomeUiState(
            viewMode = ViewMode.MONTH,
            viewingYear = today.year,
            viewingMonth = today.monthValue - 1,
            selectedDate = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
            calendars = persistentListOf(calendar),
            dayEventsCache = persistentMapOf(todayCode to list.toImmutableList()),
            loadedDayCodes = (-3..3).map { todayCode + it }.toPersistentSet(),
            cacheRangeCenter = today.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
        )
        rule.setContent {
            KashCalTheme {
                HomeScreen(
                    uiState = state(events.value),
                    onDateSelected = {},
                    onGoToToday = {},
                    onSetViewingMonth = { _, _ -> },
                    onClearNavigateToToday = {},
                    onClearNavigateToMonth = {},
                )
            }
        }
        rule.waitForIdle()
    }

    private fun composedEventTitles(): Int = rule.onAllNodes(
        SemanticsMatcher("event title") { node ->
            node.config.getOrNull(SemanticsProperties.Text)?.any { it.text.startsWith("Event ") } == true
        },
        useUnmergedTree = true,
    ).fetchSemanticsNodes().size

    @Test
    fun `a day with hundreds of events composes only a screenful of cards`() {
        showMonth(events(300))

        val composed = composedEventTitles()
        assertTrue("composed $composed of 300 event cards", composed in 1..40)
    }

    @Test
    fun `every event of a crowded day can be scrolled to`() {
        showMonth(events(300))

        rule.onNodeWithText("Event 0", useUnmergedTree = true).assertIsDisplayed()
        // Found by its row count: a card would stop matching once it scrolls out of the lazy
        // list, and HomeScreen holds other scrollers (the pagers, the closed drawer).
        rule.onNode(
            SemanticsMatcher("the day's list of 300") { node ->
                node.config.getOrNull(SemanticsProperties.CollectionInfo)?.rowCount == 300
            }
        ).performScrollToNode(hasText("Event 299"))
        rule.onNodeWithText("Event 299", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `an event added before the first card shows at the top`() {
        val hour = 3_600_000L
        // Taller than the viewport, so the list could keep its old first card on top.
        val list = mutableStateOf((0 until 20).map { event(100 + it, 10 * hour + it * 60_000L) })
        showMonth(list)
        rule.onNodeWithText("Event 100", useUnmergedTree = true).assertIsDisplayed()

        list.value = listOf(event(8, 8 * hour)) + list.value
        rule.waitForIdle()

        rule.onNodeWithText("Event 8", useUnmergedTree = true).assertIsDisplayed()
    }

    @Test
    fun `the same occurrence listed twice draws two cards instead of crashing`() {
        val twice = event(7, 7 * 3_600_000L)
        showMonth(listOf(twice, twice))

        assertTrue(
            "two cards for the repeated occurrence",
            rule.onAllNodesWithText("Event 7", useUnmergedTree = true).fetchSemanticsNodes().size == 2,
        )
    }
}
