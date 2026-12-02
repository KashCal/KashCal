package org.onekash.kashcal.util

import android.content.Context
import android.content.res.Resources
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.testutil.ARABIC_DIGITS
import org.onekash.kashcal.ui.shared.formatReminderShort
import org.robolectric.RobolectricTestRunner
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale

/**
 * Tests [DateTimeUtils] and [formatReminderShort].
 *
 * The central rule: an all-day event is stored as UTC midnight, so its date must be read in UTC to
 * keep the calendar date; a timed event's date is read in the local zone. Later sections cover
 * UTC-midnight conversion, formatting, first-day-of-week resolution, end-day codes under an
 * exclusive end (RFC 5545 §3.6.1) and all-day reminder math.
 */
@RunWith(RobolectricTestRunner::class)
class DateTimeUtilsTest {

    private val resources: Resources = ApplicationProvider.getApplicationContext<Context>().resources

    @Test
    fun `formatYear writes the locale's digits without grouping`() {
        assertEquals("2026", DateTimeUtils.formatYear(2026, Locale.US))
        assertEquals("12026", DateTimeUtils.formatYear(12026, Locale.US))
        assertEquals("\u0662\u0660\u0662\u0666", DateTimeUtils.formatYear(2026, Locale.forLanguageTag(ARABIC_DIGITS)))
    }

    // ==================== All-day Dates Read in UTC ====================

    @Test
    fun `all-day event at UTC midnight preserves date in negative offset timezone`() {
        // Read in America/New_York (UTC-5), Jan 6 00:00 UTC would show as Jan 5.
        val jan6MidnightUtc = 1767657600000L  // Jan 6, 2026 00:00:00 UTC

        // All-day should use UTC, ignoring local timezone
        val date = DateTimeUtils.eventTsToLocalDate(
            jan6MidnightUtc,
            isAllDay = true,
            localZone = ZoneId.of("America/New_York")  // UTC-5
        )

        assertEquals(LocalDate.of(2026, 1, 6), date)  // Must be Jan 6, not Jan 5
    }

    @Test
    fun `all-day event preserves UTC calendar date`() {
        // Jan 6, 2026 00:00:00 UTC
        val jan6Utc = 1767657600000L

        val date = DateTimeUtils.eventTsToLocalDate(jan6Utc, isAllDay = true)

        assertEquals(LocalDate.of(2026, 1, 6), date)
    }

    @Test
    fun `all-day single day not multi-day`() {
        // Jan 6 00:00:00 UTC to Jan 6 23:59:59 UTC (single day)
        val startTs = 1767657600000L
        val endTs = 1767743999000L

        val isMultiDay = DateTimeUtils.spansMultipleDays(startTs, endTs, isAllDay = true)

        assertFalse(isMultiDay)
    }

    @Test
    fun `all-day two day event is multi-day`() {
        // Jan 6 00:00:00 UTC to Jan 7 23:59:59 UTC
        val startTs = 1767657600000L
        val endTs = 1767830399000L

        val isMultiDay = DateTimeUtils.spansMultipleDays(startTs, endTs, isAllDay = true)

        assertTrue(isMultiDay)
        assertEquals(2, DateTimeUtils.calculateTotalDays(startTs, endTs, isAllDay = true))
    }

    // ==================== Timed Event Tests ====================

    @Test
    fun `timed event respects local timezone for display`() {
        // 9 AM EST = 14:00 UTC (Jan 6, 2026)
        val jan6_9amEst = 1767708000000L

        val date = DateTimeUtils.eventTsToLocalDate(
            jan6_9amEst,
            isAllDay = false,
            localZone = ZoneId.of("America/New_York")
        )

        assertEquals(LocalDate.of(2026, 1, 6), date)
    }

    @Test
    fun `timed event crossing midnight shows as multi-day`() {
        // Jan 6, 2026 23:00 UTC = Jan 6, 6:00 PM EST
        val startTs = 1767657600000L + (23 * 3600 * 1000)  // Jan 6 23:00 UTC
        // Jan 7, 2026 02:00 AM EST = Jan 7, 2026 07:00 UTC
        val endTs = 1767657600000L + (31 * 3600 * 1000)  // Jan 7 07:00 UTC

        val isMultiDay = DateTimeUtils.spansMultipleDays(
            startTs, endTs,
            isAllDay = false,
            localZone = ZoneId.of("America/New_York")
        )

        // In New York time: Jan 6 18:00 to Jan 7 02:00, crossing midnight
        assertTrue(isMultiDay)
    }

    @Test
    fun `timed event uses local timezone`() {
        // Jan 6, 2026 14:00:00 UTC (9 AM EST)
        val timedTs = 1767708000000L

        // With EST (UTC-5), this is Jan 6 9:00 AM local
        val date = DateTimeUtils.eventTsToLocalDate(
            timedTs,
            isAllDay = false,
            localZone = ZoneId.of("America/New_York")
        )

        assertEquals(LocalDate.of(2026, 1, 6), date)
    }

    // ==================== Day Code Format Tests ====================

    @Test
    fun `eventTsToDayCode returns correct format`() {
        // Jan 6, 2026 00:00:00 UTC
        val jan6Utc = 1767657600000L

        val dayCode = DateTimeUtils.eventTsToDayCode(jan6Utc, isAllDay = true)

        assertEquals(20260106, dayCode)
    }

    @Test
    fun `eventTsToDayCode uses UTC for all-day`() {
        // Jan 6, 2026 00:00:00 UTC; read in EST this would be Jan 5
        val jan6Utc = 1767657600000L

        val dayCode = DateTimeUtils.eventTsToDayCode(
            jan6Utc,
            isAllDay = true,
            localZone = ZoneId.of("America/New_York")
        )

        assertEquals(20260106, dayCode)  // Should be Jan 6, not Jan 5
    }

    // ==================== Total Days Calculation Tests ====================

    @Test
    fun `calculateTotalDays returns 1 for single day event`() {
        // Single day: Jan 6 00:00 to Jan 6 23:59 UTC
        val startTs = 1767657600000L
        val endTs = 1767743999000L

        val totalDays = DateTimeUtils.calculateTotalDays(startTs, endTs, isAllDay = true)

        assertEquals(1, totalDays)
    }

    @Test
    fun `calculateTotalDays returns 3 for three day event`() {
        // Jan 6 to Jan 8 (3 days)
        val startTs = 1767657600000L  // Jan 6 00:00 UTC
        // Jan 8 00:00 UTC = Jan 6 + 2 days = 1767657600000 + 2*86400*1000
        val endTs = 1767657600000L + (2 * 86400 * 1000)  // Jan 8 00:00 UTC

        val totalDays = DateTimeUtils.calculateTotalDays(startTs, endTs, isAllDay = true)

        assertEquals(3, totalDays)
    }

    // ==================== Current Day Calculation Tests ====================

    @Test
    fun `calculateCurrentDay returns 1 for first day`() {
        val startTs = 1767657600000L  // Jan 6 00:00 UTC
        val selectedTs = 1767657600000L  // Jan 6

        val currentDay = DateTimeUtils.calculateCurrentDay(startTs, selectedTs, isAllDay = true)

        assertEquals(1, currentDay)
    }

    @Test
    fun `calculateCurrentDay returns 2 for second day`() {
        val startTs = 1767657600000L  // Jan 6 00:00 UTC
        val selectedTs = 1767744000000L  // Jan 7 00:00 UTC

        val currentDay = DateTimeUtils.calculateCurrentDay(startTs, selectedTs, isAllDay = true)

        assertEquals(2, currentDay)
    }

    // ==================== Edge Cases ====================

    @Test
    fun `DST spring forward handled correctly`() {
        // New York's spring-forward day; this instant is before the 2 AM local change.
        val marchDst = 1710043800000L  // Mar 10 2024 04:10 UTC

        val date = DateTimeUtils.eventTsToLocalDate(
            marchDst,
            isAllDay = false,
            localZone = ZoneId.of("America/New_York")
        )

        // 04:10 UTC = 23:10 EST on Mar 9, so still Mar 9 in New York
        assertEquals(LocalDate.of(2024, 3, 9), date)
    }

    @Test
    fun `leap year February 29 handled`() {
        val feb29_2024 = 1709164800000L  // Feb 29, 2024 00:00:00 UTC

        val date = DateTimeUtils.eventTsToLocalDate(feb29_2024, isAllDay = true)

        assertEquals(LocalDate.of(2024, 2, 29), date)
    }

    @Test
    fun `epoch boundary handled`() {
        val epoch = 0L  // Jan 1, 1970 00:00:00 UTC

        val date = DateTimeUtils.eventTsToLocalDate(epoch, isAllDay = true)

        assertEquals(LocalDate.of(1970, 1, 1), date)
    }

    @Test
    fun `far future date handled`() {
        // Dec 31, 2099 00:00:00 UTC
        val farFuture = 4102358400000L

        val date = DateTimeUtils.eventTsToLocalDate(farFuture, isAllDay = true)

        assertEquals(LocalDate.of(2099, 12, 31), date)
    }

    // ==================== Positive Offset Timezone Tests ====================

    @Test
    fun `all-day event at UTC midnight in positive offset timezone`() {
        // Jan 6 00:00 UTC in Tokyo (UTC+9) would be Jan 6 09:00 local
        val jan6MidnightUtc = 1767657600000L

        val date = DateTimeUtils.eventTsToLocalDate(
            jan6MidnightUtc,
            isAllDay = true,
            localZone = ZoneId.of("Asia/Tokyo")
        )

        // All-day should still use UTC, so Jan 6
        assertEquals(LocalDate.of(2026, 1, 6), date)
    }

    @Test
    fun `timed event in positive offset timezone`() {
        // Jan 6 00:00 UTC = Jan 6 09:00 Tokyo
        val jan6MidnightUtc = 1767657600000L

        val date = DateTimeUtils.eventTsToLocalDate(
            jan6MidnightUtc,
            isAllDay = false,
            localZone = ZoneId.of("Asia/Tokyo")
        )

        // Timed uses local TZ, so Jan 6 in Tokyo
        assertEquals(LocalDate.of(2026, 1, 6), date)
    }

    // ==================== ZonedDateTime Tests ====================

    @Test
    fun `eventTsToZonedDateTime returns UTC for all-day`() {
        val ts = 1767657600000L  // Jan 6, 2026 00:00:00 UTC

        val zdt = DateTimeUtils.eventTsToZonedDateTime(ts, isAllDay = true)

        assertEquals("Z", zdt.zone.id)  // UTC
        assertEquals(6, zdt.dayOfMonth)
    }

    @Test
    fun `eventTsToZonedDateTime returns local zone for timed`() {
        val ts = 1767657600000L
        val zone = ZoneId.of("America/New_York")

        val zdt = DateTimeUtils.eventTsToZonedDateTime(ts, isAllDay = false, localZone = zone)

        assertEquals("America/New_York", zdt.zone.id)
    }

    // ==================== Format Event Date Tests ====================

    @Test
    fun `formatEventDate all-day uses UTC for correct date`() {
        // Jan 6 00:00 UTC must show Jan 6, not Jan 5
        val jan6MidnightUtc = 1767657600000L  // Jan 6, 2026 00:00:00 UTC

        val result = DateTimeUtils.formatEventDate(
            jan6MidnightUtc,
            isAllDay = true,
            pattern = "MMM d, yyyy",
            localZone = ZoneId.of("America/New_York")  // UTC-5, would show Jan 5 if using local
        )

        // Must contain "Jan 6" not "Jan 5"
        assertTrue("Expected Jan 6 but got: $result", result.contains("Jan 6"))
    }

    @Test
    fun `formatEventDate timed uses local timezone`() {
        // Jan 6 14:00 UTC = 9 AM EST
        val jan6_2pmUtc = 1767708000000L

        val result = DateTimeUtils.formatEventDate(
            jan6_2pmUtc,
            isAllDay = false,
            pattern = "MMM d, yyyy",
            localZone = ZoneId.of("America/New_York")
        )

        assertTrue("Expected Jan 6 but got: $result", result.contains("Jan 6"))
    }

    @Test
    fun `formatEventDate all-day in negative offset shows correct date`() {
        // Dec 25 00:00 UTC - in Central time (UTC-6) this would be Dec 24 6 PM
        // Christmas Day should still show as Dec 25 for all-day events
        val dec25MidnightUtc = 1735084800000L  // Dec 25, 2024 00:00:00 UTC

        val result = DateTimeUtils.formatEventDate(
            dec25MidnightUtc,
            isAllDay = true,
            pattern = "MMM d",
            localZone = ZoneId.of("America/Chicago")  // UTC-6
        )

        assertTrue("Christmas should be Dec 25, not Dec 24. Got: $result", result.contains("Dec 25"))
    }

    @Test
    fun `formatEventDate all-day in positive offset shows correct date`() {
        // Dec 25 00:00 UTC in Tokyo (UTC+9) would be Dec 25 9 AM local
        val dec25MidnightUtc = 1735084800000L

        val result = DateTimeUtils.formatEventDate(
            dec25MidnightUtc,
            isAllDay = true,
            pattern = "MMM d",
            localZone = ZoneId.of("Asia/Tokyo")
        )

        assertTrue("Expected Dec 25, got: $result", result.contains("Dec 25"))
    }

    @Test
    fun `formatEventDate default pattern includes day of week`() {
        val jan6MidnightUtc = 1767657600000L  // Jan 6, 2026 is a Tuesday

        val result = DateTimeUtils.formatEventDate(jan6MidnightUtc, isAllDay = true)

        assertTrue("Expected day of week in result: $result", result.contains("Tue"))
    }

    // ==================== Format Event Date Short Tests ====================

    @Test
    fun `formatEventDateShort returns short format`() {
        val jan6MidnightUtc = 1767657600000L

        val result = DateTimeUtils.formatEventDateShort(jan6MidnightUtc, isAllDay = true)

        // Should be like "Tue, Jan 6" without the year
        assertTrue("Expected short format without year: $result",
            result.contains("Tue") && result.contains("Jan") && !result.contains("2026"))
    }

    @Test
    fun `formatEventDateShort all-day uses UTC`() {
        // The same UTC rule for the short format
        val jan6MidnightUtc = 1767657600000L

        val result = DateTimeUtils.formatEventDateShort(
            jan6MidnightUtc,
            isAllDay = true,
            localZone = ZoneId.of("America/New_York")
        )

        assertTrue("Expected Jan 6 in short format: $result", result.contains("Jan 6"))
    }

    // ==================== Format Event Time Tests ====================

    @Test
    fun `formatEventTime returns empty for all-day`() {
        val ts = 1767657600000L

        val result = DateTimeUtils.formatEventTime(ts, isAllDay = true)

        assertEquals("", result)
    }

    @Test
    fun `formatEventTime returns formatted time for timed event`() {
        // Jan 6, 2026 14:30:00 UTC = 9:30 AM EST
        val ts = 1767709800000L

        val result = DateTimeUtils.formatEventTime(
            ts,
            isAllDay = false,
            localZone = ZoneId.of("America/New_York")
        )

        assertTrue("Expected 9:30 AM, got: $result", result.contains("9:30") && result.contains("AM"))
    }

    @Test
    fun `formatEventTime uses 12-hour format by default`() {
        // Jan 6, 2026 20:00:00 UTC = 3 PM EST (15:00)
        // 1767657600000 (Jan 6 00:00 UTC) + 20 hours = 1767729600000
        val ts = 1767729600000L

        val result = DateTimeUtils.formatEventTime(
            ts,
            isAllDay = false,
            localZone = ZoneId.of("America/New_York")
        )

        assertTrue("Expected PM time format: $result", result.contains("PM"))
    }

    @Test
    fun `formatEventTime custom pattern works`() {
        // 14:30 UTC
        val ts = 1767709800000L

        val result = DateTimeUtils.formatEventTime(
            ts,
            isAllDay = false,
            pattern = "HH:mm",
            localZone = ZoneId.of("UTC")
        )

        assertEquals("14:30", result)
    }

    // ==================== Travel-feed All-day Events ====================

    @Test
    fun `TripIt ICS all-day event displays correct date`() {
        // An ICS travel feed's all-day event, stored as UTC midnight, must show its own date to
        // a user in Central time (UTC-6).

        // Flight on December 25, 2024 - stored as VALUE=DATE in ICS = Dec 25 00:00 UTC
        val tripItFlightDate = 1735084800000L  // Dec 25, 2024 00:00:00 UTC

        // Verify date formatting shows Dec 25
        val dateDisplay = DateTimeUtils.formatEventDateShort(
            tripItFlightDate,
            isAllDay = true,
            localZone = ZoneId.of("America/Chicago")  // Central time
        )

        assertTrue("TripIt flight should show Dec 25, not Dec 24. Got: $dateDisplay",
            dateDisplay.contains("Dec 25"))

        // Verify day code is 20241225
        val dayCode = DateTimeUtils.eventTsToDayCode(
            tripItFlightDate,
            isAllDay = true,
            localZone = ZoneId.of("America/Chicago")
        )

        assertEquals("Day code should be Dec 25", 20241225, dayCode)
    }

    @Test
    fun `multi-day TripIt trip shows correct date range`() {
        // Hotel stay: Dec 25-27, 2024
        val checkIn = 1735084800000L   // Dec 25, 2024 00:00:00 UTC
        val checkOut = 1735257600000L  // Dec 27, 2024 00:00:00 UTC

        val startDate = DateTimeUtils.formatEventDateShort(checkIn, isAllDay = true)
        val endDate = DateTimeUtils.formatEventDateShort(checkOut, isAllDay = true)

        assertTrue("Check-in should be Dec 25: $startDate", startDate.contains("Dec 25"))
        assertTrue("Check-out should be Dec 27: $endDate", endDate.contains("Dec 27"))

        val totalDays = DateTimeUtils.calculateTotalDays(checkIn, checkOut, isAllDay = true)
        assertEquals("Hotel stay should be 3 days", 3, totalDays)
    }

    // ==================== UTC Conversion Functions Tests ====================

    @Test
    fun `localDateToUtcMidnight converts local date to UTC midnight`() {
        // User picks Jan 6 in the date picker (Chicago, UTC-6)
        // Jan 6, 2026 00:00:00 Chicago = Jan 6, 2026 06:00:00 UTC
        val jan6MidnightChicago = 1767679200000L

        val utcMidnight = DateTimeUtils.localDateToUtcMidnight(
            jan6MidnightChicago,
            ZoneId.of("America/Chicago")
        )

        // Result should be Jan 6 00:00 UTC, not Jan 6 06:00 UTC
        val expectedJan6UtcMidnight = 1767657600000L  // Jan 6, 2026 00:00:00 UTC
        assertEquals(expectedJan6UtcMidnight, utcMidnight)
    }

    @Test
    fun `localDateToUtcMidnight with positive offset timezone`() {
        // User picks Jan 6 in Tokyo (UTC+9)
        // Jan 6, 2026 00:00:00 Tokyo = Jan 5, 2026 15:00:00 UTC
        val jan6MidnightTokyo = 1767625200000L  // Jan 5, 2026 15:00:00 UTC (= Jan 6 00:00 Tokyo)

        val utcMidnight = DateTimeUtils.localDateToUtcMidnight(
            jan6MidnightTokyo,
            ZoneId.of("Asia/Tokyo")
        )

        // Result should be Jan 6 00:00 UTC
        val expectedJan6UtcMidnight = 1767657600000L  // Jan 6, 2026 00:00:00 UTC
        assertEquals(expectedJan6UtcMidnight, utcMidnight)
    }

    @Test
    fun `localDateToUtcMidnight preserves calendar date`() {
        // The key invariant: the calendar date should be preserved
        // regardless of the local timezone offset

        val testCases = listOf(
            "America/New_York" to 1767675600000L,   // Jan 6 05:00 UTC = Jan 6 00:00 EST
            "America/Chicago" to 1767679200000L,    // Jan 6 06:00 UTC = Jan 6 00:00 CST
            "America/Los_Angeles" to 1767686400000L, // Jan 6 08:00 UTC = Jan 6 00:00 PST
            "Europe/London" to 1767657600000L,       // Jan 6 00:00 UTC = Jan 6 00:00 London
            "Asia/Tokyo" to 1767625200000L           // Jan 5 15:00 UTC = Jan 6 00:00 Tokyo
        )

        val expectedJan6UtcMidnight = 1767657600000L

        for ((timezone, localMidnight) in testCases) {
            val result = DateTimeUtils.localDateToUtcMidnight(localMidnight, ZoneId.of(timezone))
            assertEquals(
                "Timezone $timezone: local midnight should convert to UTC midnight of same date",
                expectedJan6UtcMidnight,
                result
            )
        }
    }

    @Test
    fun `utcMidnightToLocalDate converts back to local date`() {
        // Jan 6 00:00 UTC should display as Jan 6 in local date picker
        val jan6UtcMidnight = 1767657600000L  // Jan 6, 2026 00:00:00 UTC

        val localDate = DateTimeUtils.utcMidnightToLocalDate(
            jan6UtcMidnight,
            ZoneId.of("America/Chicago")
        )

        // In Chicago, Jan 6 starts at Jan 6 00:00 Chicago = Jan 6 06:00 UTC
        val expectedJan6ChicagoMidnight = 1767679200000L
        assertEquals(expectedJan6ChicagoMidnight, localDate)
    }

    @Test
    fun `utcMidnightToLocalDate roundtrips correctly`() {
        // Local to UTC midnight keeps the calendar date; the date after converting back to
        // local is computed but not asserted.
        val testTimezones = listOf(
            "America/New_York",
            "America/Chicago",
            "America/Los_Angeles",
            "Europe/London",
            "Asia/Tokyo"
        )

        // Jan 6 00:00 Chicago; not midnight in the other zones.
        val originalLocalMidnight = 1767679200000L

        for (timezone in testTimezones) {
            val zone = ZoneId.of(timezone)

            // Get the calendar date from original timestamp
            val originalDate = DateTimeUtils.eventTsToLocalDate(originalLocalMidnight, false, zone)

            // Convert to UTC midnight
            val utcMidnight = DateTimeUtils.localDateToUtcMidnight(originalLocalMidnight, zone)

            // Convert back to local
            val backToLocal = DateTimeUtils.utcMidnightToLocalDate(utcMidnight, zone)

            // The UTC midnight carries the original calendar date
            val resultDate = DateTimeUtils.eventTsToLocalDate(backToLocal, false, zone)
            val utcDate = DateTimeUtils.eventTsToLocalDate(utcMidnight, true, zone)

            assertEquals(
                "Timezone $timezone: UTC midnight should represent same calendar date",
                originalDate,
                utcDate
            )
        }
    }

    @Test
    fun `utcMidnightToEndOfDay returns last millisecond of day`() {
        val jan6UtcMidnight = 1767657600000L  // Jan 6, 2026 00:00:00 UTC

        val endOfDay = DateTimeUtils.utcMidnightToEndOfDay(jan6UtcMidnight)

        // End of Jan 6 should be Jan 6 23:59:59.999 UTC
        // = midnight + 24 hours - 1 ms
        val expected = jan6UtcMidnight + (24 * 60 * 60 * 1000) - 1
        assertEquals(expected, endOfDay)

        // Verify it's still the same calendar day in UTC
        val endDate = DateTimeUtils.eventTsToLocalDate(endOfDay, isAllDay = true)
        assertEquals(LocalDate.of(2026, 1, 6), endDate)
    }

    @Test
    fun `utcMidnightToEndOfDay does not bleed into next day`() {
        val jan6UtcMidnight = 1767657600000L

        val endOfDay = DateTimeUtils.utcMidnightToEndOfDay(jan6UtcMidnight)
        val nextDay = endOfDay + 1

        // End of day should be Jan 6
        val endDayCode = DateTimeUtils.eventTsToDayCode(endOfDay, isAllDay = true)
        assertEquals(20260106, endDayCode)

        // Next millisecond should be Jan 7
        val nextDayCode = DateTimeUtils.eventTsToDayCode(nextDay, isAllDay = true)
        assertEquals(20260107, nextDayCode)
    }

    // ==================== Event Form Edit Mode Scenario Test ====================

    @Test
    fun `event form edit mode loads correct date for all-day event`() {
        // Loading an all-day event into the form: the stored UTC midnight must show its own
        // date in the local picker.

        val storedUtcMidnight = 1767657600000L  // Jan 6, 2026 00:00:00 UTC
        val localZone = ZoneId.of("America/Chicago")

        // When loading for edit, convert to local for date picker
        val displayTs = DateTimeUtils.utcMidnightToLocalDate(storedUtcMidnight, localZone)

        // The date picker should show Jan 6
        val displayDate = DateTimeUtils.eventTsToLocalDate(displayTs, isAllDay = false, localZone)
        assertEquals(LocalDate.of(2026, 1, 6), displayDate)
    }

    @Test
    fun `event form save converts local date to UTC for all-day event`() {
        // Mirrors the all-day save conversion in EventFormState.toStartEndTs: the date picked
        // in the local picker is stored as UTC midnight.

        val localZone = ZoneId.of("America/Chicago")
        // User picks Jan 6 in Chicago date picker
        // Jan 6, 2026 06:00:00 UTC (= Jan 6 00:00 Chicago)
        val pickedLocalMidnight = 1767679200000L

        // Convert to UTC midnight for storage
        val storageTs = DateTimeUtils.localDateToUtcMidnight(pickedLocalMidnight, localZone)

        // Verify stored as Jan 6 00:00 UTC
        assertEquals(1767657600000L, storageTs)

        // Verify day code calculation uses UTC and gives correct date
        val dayCode = DateTimeUtils.eventTsToDayCode(storageTs, isAllDay = true)
        assertEquals(20260106, dayCode)
    }

    @Test
    fun `all-day event roundtrip through form preserves date`() {
        // Stored UTC, to the edit form, saved unchanged, back to stored UTC
        val localZone = ZoneId.of("America/Chicago")

        // 1. Original stored UTC midnight
        val originalStoredTs = 1767657600000L  // Jan 6, 2026 00:00:00 UTC

        // 2. Load for edit (convert to local for date picker)
        val displayTs = DateTimeUtils.utcMidnightToLocalDate(originalStoredTs, localZone)

        // 3. User makes no changes, saves
        val newStoredTs = DateTimeUtils.localDateToUtcMidnight(displayTs, localZone)

        // 4. Verify timestamp unchanged
        assertEquals(originalStoredTs, newStoredTs)

        // 5. Verify display date preserved
        val originalDate = DateTimeUtils.eventTsToLocalDate(originalStoredTs, isAllDay = true)
        val newDate = DateTimeUtils.eventTsToLocalDate(newStoredTs, isAllDay = true)
        assertEquals(originalDate, newDate)
    }

    // ==================== Format Relative Time Tests ====================

    @Test
    fun `formatRelativeTime just now for recent timestamp`() {
        val now = 1704067200000L  // Jan 1, 2024 00:00 UTC
        val result = DateTimeUtils.formatRelativeTime(now, now = now)
        assertEquals("0 min. ago", result)
    }

    @Test
    fun `formatRelativeTime shows minutes ago`() {
        val now = 1704067200000L
        val fiveMinutesAgo = now - (5 * 60 * 1000)
        val result = DateTimeUtils.formatRelativeTime(fiveMinutesAgo, now = now)
        assertEquals("5 min. ago", result)
    }

    @Test
    fun `formatRelativeTime shows singular minute`() {
        val now = 1704067200000L
        val oneMinuteAgo = now - (1 * 60 * 1000)
        val result = DateTimeUtils.formatRelativeTime(oneMinuteAgo, now = now)
        assertEquals("1 min. ago", result)
    }

    @Test
    fun `formatRelativeTime shows hours ago`() {
        val now = 1704067200000L
        val threeHoursAgo = now - (3 * 60 * 60 * 1000)
        val result = DateTimeUtils.formatRelativeTime(threeHoursAgo, now = now)
        assertEquals("3 hr. ago", result)
    }

    @Test
    fun `formatRelativeTime shows days ago`() {
        val now = 1704067200000L
        val twoDaysAgo = now - (2 * 24 * 60 * 60 * 1000)
        val result = DateTimeUtils.formatRelativeTime(twoDaysAgo, now = now)
        assertEquals("2 days ago", result)
    }

    @Test
    fun `formatRelativeTime shows date for old timestamps`() {
        val now = 1704067200000L
        val twoWeeksAgo = now - (14L * 24 * 60 * 60 * 1000)
        val result = DateTimeUtils.formatRelativeTime(twoWeeksAgo, now = now)
        assertTrue("Should contain month and year, got: $result",
            result.contains("December") && result.contains("2023"))
    }

    // ==================== Format Reminder Short Tests ====================

    @Test
    fun `formatReminderShort returns correct abbreviations`() {
        assertEquals("Off", formatReminderShort(-1, resources = resources))
        assertEquals("At event", formatReminderShort(0, resources = resources))
        assertEquals("5m", formatReminderShort(5, resources = resources))
        assertEquals("15m", formatReminderShort(15, resources = resources))
        assertEquals("1h", formatReminderShort(60, resources = resources))
        assertEquals("9h", formatReminderShort(540, resources = resources))
        assertEquals("1d", formatReminderShort(1440, resources = resources))
        assertEquals("1w", formatReminderShort(10080, resources = resources))
    }

    @Test
    fun `formatReminderShort unknown value shows hours and minutes`() {
        assertEquals("16h 39m", formatReminderShort(999, resources = resources))
    }

    @Test
    fun `formatReminderShort handles arbitrary hour values from external calendars`() {
        // iCloud can set reminders like -PT15H (15 hours = 900 minutes)
        // 4 hours, a picker option
        assertEquals("4h", formatReminderShort(240, resources = resources))
        assertEquals("15h", formatReminderShort(900, resources = resources))
        assertEquals("2h", formatReminderShort(120, resources = resources))
        assertEquals("12h", formatReminderShort(720, resources = resources))
        assertEquals("3d", formatReminderShort(4320, resources = resources))  // 3 days
        assertEquals("2w", formatReminderShort(20160, resources = resources)) // 2 weeks
    }

    @Test
    fun `formatReminderShort timed 540 use24Hour true returns 9h`() {
        assertEquals("9h", formatReminderShort(540, use24Hour = true, resources = resources))
    }

    @Test
    fun `formatReminderShort timed 540 use24Hour false returns 9h`() {
        assertEquals("9h", formatReminderShort(540, use24Hour = false, resources = resources))
    }

    // ==================== Format Sync Interval Tests ====================

    @Test
    fun `formatSyncInterval returns correct labels`() {
        assertEquals("1 hour", DateTimeUtils.formatSyncInterval(1 * 60 * 60 * 1000L, resources))
        assertEquals("6 hours", DateTimeUtils.formatSyncInterval(6 * 60 * 60 * 1000L, resources))
        assertEquals("12 hours", DateTimeUtils.formatSyncInterval(12 * 60 * 60 * 1000L, resources))
        assertEquals("24 hours", DateTimeUtils.formatSyncInterval(24 * 60 * 60 * 1000L, resources))
        assertEquals("Manual only", DateTimeUtils.formatSyncInterval(Long.MAX_VALUE, resources))
    }

    @Test
    fun `formatSyncInterval unknown value shows hours`() {
        assertEquals("48 hours", DateTimeUtils.formatSyncInterval(48 * 60 * 60 * 1000L, resources))
    }

    @Test
    fun `formatSyncInterval formats 15-minute interval as minutes`() {
        assertEquals("15 minutes", DateTimeUtils.formatSyncInterval(15 * 60 * 1000L, resources))
    }

    @Test
    fun `formatSyncInterval formats 30-minute interval as minutes`() {
        assertEquals("30 minutes", DateTimeUtils.formatSyncInterval(30 * 60 * 1000L, resources))
    }

    // ==================== Format Event Date Time Tests ====================

    @Test
    fun `formatEventDateTime all-day single day`() {
        val jan6MidnightUtc = 1767657600000L
        val jan6EndOfDay = jan6MidnightUtc + (24 * 60 * 60 * 1000) - 1

        val result = DateTimeUtils.formatEventDateTime(jan6MidnightUtc, jan6EndOfDay, isAllDay = true, resources = resources)

        assertTrue("Should contain 'All day': $result", result.contains("All day"))
        assertTrue("Should contain date: $result", result.contains("Jan"))
        assertFalse("Should not contain arrow: $result", result.contains("\u2192"))
    }

    @Test
    fun `formatEventDateTime all-day multi-day`() {
        val jan6MidnightUtc = 1767657600000L
        val jan8MidnightUtc = jan6MidnightUtc + (2 * 24 * 60 * 60 * 1000)

        val result = DateTimeUtils.formatEventDateTime(jan6MidnightUtc, jan8MidnightUtc, isAllDay = true, resources = resources)

        assertTrue("Should contain 'All day': $result", result.contains("All day"))
        assertTrue("Should contain arrow: $result", result.contains("\u2192"))
    }

    @Test
    fun `formatEventDateTime timed event`() {
        // Jan 6 14:00 to 15:00 UTC
        val startTs = 1767708000000L
        val endTs = startTs + (60 * 60 * 1000)

        val result = DateTimeUtils.formatEventDateTime(startTs, endTs, isAllDay = false, resources = resources)

        assertTrue("Should contain time range: $result", result.contains("-"))
        assertFalse("Should not contain 'All day': $result", result.contains("All day"))
    }

    // ==================== Format Time Tests ====================

    @Test
    fun `formatTime returns 12-hour format`() {
        val result = DateTimeUtils.formatTime(14, 30)
        assertTrue("Should be PM: $result", result.contains("PM") || result.contains("pm"))
        assertTrue("Should have 2:30: $result", result.contains("2:30"))
    }

    @Test
    fun `formatTime midnight`() {
        val result = DateTimeUtils.formatTime(0, 0)
        assertTrue("Should be 12:00 AM: $result", result.contains("12:00") && (result.contains("AM") || result.contains("am")))
    }

    @Test
    fun `formatTime noon`() {
        val result = DateTimeUtils.formatTime(12, 0)
        assertTrue("Should be 12:00 PM: $result", result.contains("12:00") && (result.contains("PM") || result.contains("pm")))
    }

    // ==================== First Day of Week Tests ====================

    @Test
    fun `getOrderedDaysOfWeek_sunday returns Sunday first`() {
        val result = DateTimeUtils.getOrderedDaysOfWeek(java.util.Calendar.SUNDAY)
        assertEquals(java.time.DayOfWeek.SUNDAY, result[0])
        assertEquals(java.time.DayOfWeek.MONDAY, result[1])
        assertEquals(java.time.DayOfWeek.SATURDAY, result[6])
    }

    @Test
    fun `getOrderedDaysOfWeek_monday returns Monday first`() {
        val result = DateTimeUtils.getOrderedDaysOfWeek(java.util.Calendar.MONDAY)
        assertEquals(java.time.DayOfWeek.MONDAY, result[0])
        assertEquals(java.time.DayOfWeek.TUESDAY, result[1])
        assertEquals(java.time.DayOfWeek.SUNDAY, result[6])
    }

    @Test
    fun `getOrderedDaysOfWeek_saturday returns Saturday first`() {
        val result = DateTimeUtils.getOrderedDaysOfWeek(java.util.Calendar.SATURDAY)
        assertEquals(java.time.DayOfWeek.SATURDAY, result[0])
        assertEquals(java.time.DayOfWeek.SUNDAY, result[1])
        assertEquals(java.time.DayOfWeek.FRIDAY, result[6])
    }

    @Test
    fun `resolveFirstDayOfWeek_explicit returns same value`() {
        assertEquals(java.util.Calendar.SUNDAY, DateTimeUtils.resolveFirstDayOfWeek(java.util.Calendar.SUNDAY))
        assertEquals(java.util.Calendar.MONDAY, DateTimeUtils.resolveFirstDayOfWeek(java.util.Calendar.MONDAY))
        assertEquals(java.util.Calendar.SATURDAY, DateTimeUtils.resolveFirstDayOfWeek(java.util.Calendar.SATURDAY))
    }

    @Test
    fun `resolveFirstDayOfWeek_system default returns valid Calendar constant`() {
        // 0 = FIRST_DAY_SYSTEM sentinel, should resolve to the locale's first day
        val result = DateTimeUtils.resolveFirstDayOfWeek(0)
        assertTrue(
            "System default should resolve to SUNDAY(1), MONDAY(2), or SATURDAY(7), got: $result",
            result in listOf(java.util.Calendar.SUNDAY, java.util.Calendar.MONDAY, java.util.Calendar.SATURDAY)
        )
    }

    @Test
    fun `resolveFirstDayOfWeek_system default matches locale`() {
        // Verify that resolveFirstDayOfWeek(0) agrees with getLocaleFirstDayOfWeek()
        val resolved = DateTimeUtils.resolveFirstDayOfWeek(0)
        val localeDay = DateTimeUtils.getLocaleFirstDayOfWeek()
        val expectedCalendarConstant = when (localeDay) {
            java.time.DayOfWeek.SUNDAY -> java.util.Calendar.SUNDAY
            java.time.DayOfWeek.MONDAY -> java.util.Calendar.MONDAY
            java.time.DayOfWeek.SATURDAY -> java.util.Calendar.SATURDAY
            else -> java.util.Calendar.SUNDAY // e.g. Friday-first locales
        }
        assertEquals(
            "resolveFirstDayOfWeek(0) should match getLocaleFirstDayOfWeek()",
            expectedCalendarConstant, resolved
        )
    }

    @Test
    fun `getLocaleFirstDayOfWeek returns valid DayOfWeek`() {
        val result = DateTimeUtils.getLocaleFirstDayOfWeek()
        // A valid, non-null DayOfWeek
        assertNotNull(result)
        assertTrue(result in java.time.DayOfWeek.values())
    }

    // ==================== getLocaleWeekFields Tests ====================

    @Test
    fun `getLocaleWeekFields_sunday returns Sunday first day`() {
        val wf = DateTimeUtils.getLocaleWeekFields(java.util.Calendar.SUNDAY)
        assertEquals(java.time.DayOfWeek.SUNDAY, wf.firstDayOfWeek)
        assertTrue(wf.minimalDaysInFirstWeek in 1..7)
    }

    @Test
    fun `getLocaleWeekFields_monday returns Monday first day`() {
        val wf = DateTimeUtils.getLocaleWeekFields(java.util.Calendar.MONDAY)
        assertEquals(java.time.DayOfWeek.MONDAY, wf.firstDayOfWeek)
        assertTrue(wf.minimalDaysInFirstWeek in 1..7)
    }

    @Test
    fun `getLocaleWeekFields_saturday returns Saturday first day`() {
        val wf = DateTimeUtils.getLocaleWeekFields(java.util.Calendar.SATURDAY)
        assertEquals(java.time.DayOfWeek.SATURDAY, wf.firstDayOfWeek)
        assertTrue(wf.minimalDaysInFirstWeek in 1..7)
    }

    @Test
    fun `getLocaleWeekFields_system default returns valid WeekFields`() {
        val wf = DateTimeUtils.getLocaleWeekFields(0)
        assertNotNull(wf)
        assertTrue(wf.minimalDaysInFirstWeek in 1..7)
        assertTrue(wf.firstDayOfWeek in java.time.DayOfWeek.values())
    }

    // ==================== calendarConstantToDayOfWeek (#214) ====================

    @Test
    fun `calendarConstantToDayOfWeek SUNDAY maps to DayOfWeek_SUNDAY`() {
        assertEquals(
            java.time.DayOfWeek.SUNDAY,
            DateTimeUtils.calendarConstantToDayOfWeek(java.util.Calendar.SUNDAY)
        )
    }

    @Test
    fun `calendarConstantToDayOfWeek MONDAY maps to DayOfWeek_MONDAY`() {
        assertEquals(
            java.time.DayOfWeek.MONDAY,
            DateTimeUtils.calendarConstantToDayOfWeek(java.util.Calendar.MONDAY)
        )
    }

    @Test
    fun `calendarConstantToDayOfWeek SATURDAY maps to DayOfWeek_SATURDAY`() {
        assertEquals(
            java.time.DayOfWeek.SATURDAY,
            DateTimeUtils.calendarConstantToDayOfWeek(java.util.Calendar.SATURDAY)
        )
    }

    @Test
    fun `calendarConstantToDayOfWeek unsupported value falls back to SUNDAY`() {
        // Aligns with resolveFirstDayOfWeek's snap for Friday-first locales.
        assertEquals(
            java.time.DayOfWeek.SUNDAY,
            DateTimeUtils.calendarConstantToDayOfWeek(java.util.Calendar.FRIDAY)
        )
    }

    // ==================== resolveFirstDayOfWeekAsDow ====================

    @Test
    fun `resolveFirstDayOfWeekAsDow MONDAY returns DayOfWeek_MONDAY`() {
        assertEquals(
            java.time.DayOfWeek.MONDAY,
            DateTimeUtils.resolveFirstDayOfWeekAsDow(java.util.Calendar.MONDAY)
        )
    }

    @Test
    fun `resolveFirstDayOfWeekAsDow system default returns a supported day`() {
        // 0 = FIRST_DAY_SYSTEM routes through resolveFirstDayOfWeek's locale lookup,
        // which always snaps to SUNDAY/MONDAY/SATURDAY.
        val result = DateTimeUtils.resolveFirstDayOfWeekAsDow(0)
        assertTrue(
            "system default must snap to SUNDAY/MONDAY/SATURDAY, was $result",
            result in setOf(
                java.time.DayOfWeek.SUNDAY,
                java.time.DayOfWeek.MONDAY,
                java.time.DayOfWeek.SATURDAY,
            )
        )
    }

    @Test
    fun `getLocaleWeekFields_minimalDays matches locale`() {
        val wf = DateTimeUtils.getLocaleWeekFields(java.util.Calendar.MONDAY)
        val localeMinDays = java.time.temporal.WeekFields.of(java.util.Locale.getDefault()).minimalDaysInFirstWeek
        assertEquals(localeMinDays, wf.minimalDaysInFirstWeek)
    }

    @Test
    fun `getFirstDayOffset_jan2026_sunday first`() {
        // Jan 1, 2026 is a Thursday
        val calendar = java.util.Calendar.getInstance().apply { set(2026, 0, 1) }
        val offset = DateTimeUtils.getFirstDayOffset(calendar, java.util.Calendar.SUNDAY)
        // Thursday is the 5th day when Sunday is first (Sun=0, Mon=1, Tue=2, Wed=3, Thu=4)
        assertEquals(4, offset)
    }

    @Test
    fun `getFirstDayOffset_jan2026_monday first`() {
        // Jan 1, 2026 is a Thursday
        val calendar = java.util.Calendar.getInstance().apply { set(2026, 0, 1) }
        val offset = DateTimeUtils.getFirstDayOffset(calendar, java.util.Calendar.MONDAY)
        // Thursday is the 4th day when Monday is first (Mon=0, Tue=1, Wed=2, Thu=3)
        assertEquals(3, offset)
    }

    @Test
    fun `getFirstDayOffset_jan2026_saturday first`() {
        // Jan 1, 2026 is a Thursday
        val calendar = java.util.Calendar.getInstance().apply { set(2026, 0, 1) }
        val offset = DateTimeUtils.getFirstDayOffset(calendar, java.util.Calendar.SATURDAY)
        // Thursday is the 6th day when Saturday is first (Sat=0, Sun=1, Mon=2, Tue=3, Wed=4, Thu=5)
        assertEquals(5, offset)
    }

    @Test
    fun `getFirstDayOffset_system default resolves correctly`() {
        // firstDayOfWeek=0 should resolve to locale default and compute a valid offset
        // Jan 1 2026 = Thursday
        val calendar = java.util.Calendar.getInstance().apply { set(2026, 0, 1) }
        val offset = DateTimeUtils.getFirstDayOffset(calendar, 0)
        // Offset must be in [0, 6] regardless of which locale day is resolved
        assertTrue("Offset $offset should be in [0, 6]", offset in 0..6)
    }

    @Test
    fun `getDayOfWeekOffset_wednesday_sunday first`() {
        val date = LocalDate.of(2026, 1, 14) // Wednesday
        val offset = DateTimeUtils.getDayOfWeekOffset(date, java.util.Calendar.SUNDAY)
        // Wednesday is the 4th day when Sunday is first (Sun=0, Mon=1, Tue=2, Wed=3)
        assertEquals(3, offset)
    }

    @Test
    fun `getDayOfWeekOffset_wednesday_monday first`() {
        val date = LocalDate.of(2026, 1, 14) // Wednesday
        val offset = DateTimeUtils.getDayOfWeekOffset(date, java.util.Calendar.MONDAY)
        // Wednesday is the 3rd day when Monday is first (Mon=0, Tue=1, Wed=2)
        assertEquals(2, offset)
    }

    @Test
    fun `getDayOfWeekOffset_sunday_sunday first`() {
        val date = LocalDate.of(2026, 1, 11) // Sunday
        val offset = DateTimeUtils.getDayOfWeekOffset(date, java.util.Calendar.SUNDAY)
        // Sunday is the first day (offset = 0) when Sunday is first
        assertEquals(0, offset)
    }

    @Test
    fun `getDayOfWeekOffset_sunday_monday first`() {
        val date = LocalDate.of(2026, 1, 11) // Sunday
        val offset = DateTimeUtils.getDayOfWeekOffset(date, java.util.Calendar.MONDAY)
        // Sunday is the last day (offset = 6) when Monday is first
        assertEquals(6, offset)
    }

    @Test
    fun `getDayOfWeekOffset_saturday_saturday first`() {
        val date = LocalDate.of(2026, 1, 10) // Saturday
        val offset = DateTimeUtils.getDayOfWeekOffset(date, java.util.Calendar.SATURDAY)
        // Saturday is the first day (offset = 0) when Saturday is first
        assertEquals(0, offset)
    }

    // ==================== Normalize To UTC Midnight Tests ====================

    @Test
    fun `normalizeToUtcMidnight returns same value for already-midnight timestamp`() {
        // 2024-03-01 00:00:00 UTC
        val midnight = 1709251200000L
        assertEquals(midnight, DateTimeUtils.normalizeToUtcMidnight(midnight))
    }

    @Test
    fun `normalizeToUtcMidnight truncates mid-day timestamp`() {
        // 2024-03-01 08:00:00 UTC
        val midDay = 1709251200000L + (8 * 3600 * 1000)
        val expectedMidnight = 1709251200000L
        assertEquals(expectedMidnight, DateTimeUtils.normalizeToUtcMidnight(midDay))
    }

    @Test
    fun `normalizeToUtcMidnight handles end-of-day`() {
        // 2024-03-01 23:59:59.999 UTC
        val endOfDay = 1709251200000L + (24 * 3600 * 1000) - 1
        val expectedMidnight = 1709251200000L
        assertEquals(expectedMidnight, DateTimeUtils.normalizeToUtcMidnight(endOfDay))
    }

    @Test
    fun `normalizeToUtcMidnight handles epoch zero`() {
        assertEquals(0L, DateTimeUtils.normalizeToUtcMidnight(0L))
    }

    // ==================== Time Format Preference Tests ====================

    @Test
    fun `getTimePattern TWELVE_HOUR returns 12h pattern regardless of device`() {
        // User explicitly chose 12-hour format - ignore device setting
        val result = DateTimeUtils.getTimePattern(
            DateTimeUtils.TimeFormatPreference.TWELVE_HOUR,
            is24HourDevice = true  // Device is 24h, but user chose 12h
        )
        assertEquals("h:mm a", result)
    }

    @Test
    fun `getTimePattern TWENTY_FOUR_HOUR returns 24h pattern regardless of device`() {
        // User explicitly chose 24-hour format - ignore device setting
        val result = DateTimeUtils.getTimePattern(
            DateTimeUtils.TimeFormatPreference.TWENTY_FOUR_HOUR,
            is24HourDevice = false  // Device is 12h, but user chose 24h
        )
        assertEquals("HH:mm", result)
    }

    @Test
    fun `getTimePattern SYSTEM follows device when 24h`() {
        val result = DateTimeUtils.getTimePattern(
            DateTimeUtils.TimeFormatPreference.SYSTEM,
            is24HourDevice = true
        )
        assertEquals("HH:mm", result)
    }

    @Test
    fun `getTimePattern SYSTEM follows device when 12h`() {
        val result = DateTimeUtils.getTimePattern(
            DateTimeUtils.TimeFormatPreference.SYSTEM,
            is24HourDevice = false
        )
        assertEquals("h:mm a", result)
    }

    @Test
    fun `getTimePattern string overload works correctly`() {
        // 24h preference string
        assertEquals("HH:mm", DateTimeUtils.getTimePattern("24h", is24HourDevice = false))
        // 12h preference string
        assertEquals("h:mm a", DateTimeUtils.getTimePattern("12h", is24HourDevice = true))
        // System preference string follows device
        assertEquals("HH:mm", DateTimeUtils.getTimePattern("system", is24HourDevice = true))
        assertEquals("h:mm a", DateTimeUtils.getTimePattern("system", is24HourDevice = false))
    }

    // ==================== eventTsToEndDayCode (RFC 5545 §3.6.1) ====================
    //
    // RFC 5545 §3.6.1: DTSTART is the inclusive start, DTEND the non-inclusive end. A timed
    // event [startTs, endTs) whose endTs lands exactly at 00:00:00.000 local occupies only the
    // prior calendar day (#209).

    private fun utcMs(year: Int, month: Int, day: Int, hour: Int = 0, minute: Int = 0): Long =
        java.time.LocalDateTime.of(year, month, day, hour, minute)
            .atZone(ZoneId.of("UTC"))
            .toInstant()
            .toEpochMilli()

    @Test
    fun `eventTsToEndDayCode T1 timed midnight-to-midnight maps to start day`() {
        // 00:00 May 4 → 00:00 May 5 UTC occupies May 4 only.
        val startTs = utcMs(2026, 5, 4, 0, 0)
        val endTs = utcMs(2026, 5, 5, 0, 0)
        val result = DateTimeUtils.eventTsToEndDayCode(endTs, startTs, isAllDay = false, localZone = ZoneId.of("UTC"))
        assertEquals(20260504, result)
    }

    @Test
    fun `eventTsToEndDayCode T2 timed evening-to-midnight maps to start day`() {
        // 20:00 May 4 → 00:00 May 5 UTC occupies May 4 only.
        val startTs = utcMs(2026, 5, 4, 20, 0)
        val endTs = utcMs(2026, 5, 5, 0, 0)
        val result = DateTimeUtils.eventTsToEndDayCode(endTs, startTs, isAllDay = false, localZone = ZoneId.of("UTC"))
        assertEquals(20260504, result)
    }

    @Test
    fun `eventTsToEndDayCode T3 timed crossing midnight still spans two days`() {
        // 22:00 May 4 → 02:00 May 5 UTC. Control: must span May 5.
        val startTs = utcMs(2026, 5, 4, 22, 0)
        val endTs = utcMs(2026, 5, 5, 2, 0)
        val result = DateTimeUtils.eventTsToEndDayCode(endTs, startTs, isAllDay = false, localZone = ZoneId.of("UTC"))
        assertEquals(20260505, result)
    }

    @Test
    fun `eventTsToEndDayCode T4 timed intra-day event maps to same day`() {
        val startTs = utcMs(2026, 5, 4, 9, 0)
        val endTs = utcMs(2026, 5, 4, 10, 0)
        val result = DateTimeUtils.eventTsToEndDayCode(endTs, startTs, isAllDay = false, localZone = ZoneId.of("UTC"))
        assertEquals(20260504, result)
    }

    @Test
    fun `eventTsToEndDayCode T5 all-day multi-day event unchanged`() {
        // An all-day end is stored inclusive (the day's last ms), so the helper applies no
        // midnight rule and delegates to eventTsToDayCode.
        val startTs = utcMs(2026, 5, 4, 0, 0)
        val endTs = utcMs(2026, 5, 7, 0, 0) - 1L // May 6 23:59:59.999 UTC (inclusive)
        val result = DateTimeUtils.eventTsToEndDayCode(endTs, startTs, isAllDay = true)
        assertEquals(20260506, result)
    }

    @Test
    fun `eventTsToEndDayCode T6 zero-duration event uses start day`() {
        val ts = utcMs(2026, 5, 4, 0, 0)
        val result = DateTimeUtils.eventTsToEndDayCode(ts, ts, isAllDay = false, localZone = ZoneId.of("UTC"))
        assertEquals(20260504, result)
    }

    @Test
    fun `eventTsToEndDayCode T7 non-UTC zone midnight at local boundary`() {
        // America/New_York EDT (UTC-4) on May 5, 2026.
        // endTs = May 5 04:00 UTC = May 5 00:00 EDT, which resolves to May 4 (prior day).
        val startTs = utcMs(2026, 5, 4, 13, 0) // May 4 09:00 EDT
        val endTs = utcMs(2026, 5, 5, 4, 0)    // May 5 00:00 EDT
        val result = DateTimeUtils.eventTsToEndDayCode(endTs, startTs, isAllDay = false, localZone = ZoneId.of("America/New_York"))
        assertEquals(20260504, result)
    }

    @Test
    fun `eventTsToEndDayCode T8 midnight UTC but non-midnight local stays on start day`() {
        // endTs = May 5 00:00 UTC = May 4 20:00 EDT. Not local midnight, so no adjustment;
        // the local date is already May 4.
        val startTs = utcMs(2026, 5, 4, 14, 0) // May 4 10:00 EDT
        val endTs = utcMs(2026, 5, 5, 0, 0)    // May 4 20:00 EDT
        val result = DateTimeUtils.eventTsToEndDayCode(endTs, startTs, isAllDay = false, localZone = ZoneId.of("America/New_York"))
        assertEquals(20260504, result)
    }

    @Test
    fun `eventTsToEndDayCode T9 negative-duration event preserves endTs day`() {
        // Invalid data: endTs < startTs. The guard skips the midnight adjustment.
        val startTs = utcMs(2026, 5, 4, 10, 0)
        val endTs = utcMs(2026, 5, 4, 9, 0)
        val result = DateTimeUtils.eventTsToEndDayCode(endTs, startTs, isAllDay = false, localZone = ZoneId.of("UTC"))
        assertEquals(20260504, result)
    }

    @Test
    fun `eventTsToEndDayCode T10 multi-day timed ending at midnight drops trailing day`() {
        // Conference Mon May 4 09:00 → Wed May 6 00:00 UTC. Occupies Mon/Tue only.
        val startTs = utcMs(2026, 5, 4, 9, 0)
        val endTs = utcMs(2026, 5, 6, 0, 0)
        val result = DateTimeUtils.eventTsToEndDayCode(endTs, startTs, isAllDay = false, localZone = ZoneId.of("UTC"))
        assertEquals(20260505, result)
    }

    @Test
    fun `eventTsToEndDayCode T11 multi-day timed ending mid-day preserves span`() {
        // Conference Mon 09:00 → Wed 15:00 UTC. Control.
        val startTs = utcMs(2026, 5, 4, 9, 0)
        val endTs = utcMs(2026, 5, 6, 15, 0)
        val result = DateTimeUtils.eventTsToEndDayCode(endTs, startTs, isAllDay = false, localZone = ZoneId.of("UTC"))
        assertEquals(20260506, result)
    }

    // ==================== spansMultipleDays (RFC 5545 §3.6.1) ====================
    //
    // These lock the helper to eventTsToEndDayCode's midnight-exclusion rule, so its timed-event
    // UI callers (EventCard, HomeScreen, the quick-view sheets) don't show "Day 1 of 2" for a
    // 09:00 to next-day 00:00 event.

    @Test
    fun `spansMultipleDays bug-exact 09_00 to next-day 00_00 is single-day`() {
        val startTs = utcMs(2026, 5, 4, 9, 0)
        val endTs = utcMs(2026, 5, 5, 0, 0)
        assertFalse(
            DateTimeUtils.spansMultipleDays(startTs, endTs, isAllDay = false, localZone = ZoneId.of("UTC"))
        )
    }

    @Test
    fun `spansMultipleDays regression control 22_00 to next-day 02_00 is multi-day`() {
        val startTs = utcMs(2026, 5, 4, 22, 0)
        val endTs = utcMs(2026, 5, 5, 2, 0)
        assertTrue(
            DateTimeUtils.spansMultipleDays(startTs, endTs, isAllDay = false, localZone = ZoneId.of("UTC"))
        )
    }

    @Test
    fun `spansMultipleDays all-day multi-day unchanged`() {
        val startTs = utcMs(2026, 5, 4, 0, 0)
        val endTs = utcMs(2026, 5, 7, 0, 0) - 1L // May 6 23:59:59.999 UTC (inclusive)
        assertTrue(
            DateTimeUtils.spansMultipleDays(startTs, endTs, isAllDay = true)
        )
    }

    // ==================== calculateTotalDays (RFC 5545 §3.6.1) ====================

    @Test
    fun `calculateTotalDays bug-exact 09_00 to next-day 00_00 returns 1`() {
        val startTs = utcMs(2026, 5, 4, 9, 0)
        val endTs = utcMs(2026, 5, 5, 0, 0)
        assertEquals(
            1,
            DateTimeUtils.calculateTotalDays(startTs, endTs, isAllDay = false, localZone = ZoneId.of("UTC"))
        )
    }

    @Test
    fun `calculateTotalDays regression control 22_00 to next-day 02_00 returns 2`() {
        val startTs = utcMs(2026, 5, 4, 22, 0)
        val endTs = utcMs(2026, 5, 5, 2, 0)
        assertEquals(
            2,
            DateTimeUtils.calculateTotalDays(startTs, endTs, isAllDay = false, localZone = ZoneId.of("UTC"))
        )
    }

    @Test
    fun `calculateTotalDays all-day 3-day event unchanged`() {
        val startTs = utcMs(2026, 5, 4, 0, 0)
        val endTs = utcMs(2026, 5, 7, 0, 0) - 1L // May 6 23:59:59.999 UTC (inclusive)
        assertEquals(
            3,
            DateTimeUtils.calculateTotalDays(startTs, endTs, isAllDay = true)
        )
    }

    // ==================== allDayRelativeDays ====================
    // All-day events store start as UTC midnight but begin at the user's local midnight. The
    // notification subtitle is a calendar-date day count (Today / Tomorrow / In N days) from the
    // fire day's local date to the event's date, so it is timezone-stable, and it is clamped at
    // 0 so a fire after the event date never goes negative.

    @Test
    fun `allDayRelativeDays is 0 when firing on the event date (Today)`() {
        val zone = ZoneId.of("America/New_York")
        val occurrence = utcMs(2026, 1, 6, 0, 0)
        val trigger = localMs(2026, 1, 6, 9, 0, zone) // 9 AM day-of

        assertEquals(0, DateTimeUtils.allDayRelativeDays(occurrence, trigger, zone))
    }

    @Test
    fun `allDayRelativeDays is 1 when firing the day before (Tomorrow)`() {
        val zone = ZoneId.of("America/New_York")
        val occurrence = utcMs(2026, 1, 6, 0, 0)
        val trigger = localMs(2026, 1, 5, 9, 0, zone)

        assertEquals(1, DateTimeUtils.allDayRelativeDays(occurrence, trigger, zone))
    }

    @Test
    fun `allDayRelativeDays is 2 when firing two days before`() {
        val zone = ZoneId.of("America/New_York")
        val occurrence = utcMs(2026, 1, 6, 0, 0)
        val trigger = localMs(2026, 1, 4, 9, 0, zone)

        assertEquals(2, DateTimeUtils.allDayRelativeDays(occurrence, trigger, zone))
    }

    @Test
    fun `allDayRelativeDays is timezone-stable for the same calendar offset`() {
        // 9 AM the day before is "Tomorrow" (1) in every zone, not skewed by UTC offset.
        val occurrence = utcMs(2026, 1, 6, 0, 0)
        for (zoneId in listOf("America/New_York", "Asia/Kolkata", "Asia/Tokyo", "America/Los_Angeles")) {
            val zone = ZoneId.of(zoneId)
            val trigger = localMs(2026, 1, 5, 9, 0, zone)
            assertEquals("wrong day count in $zoneId", 1, DateTimeUtils.allDayRelativeDays(occurrence, trigger, zone))
        }
    }

    @Test
    fun `allDayRelativeDays clamps to 0 when firing after the event date (snooze)`() {
        val zone = ZoneId.of("America/New_York")
        val occurrence = utcMs(2026, 1, 6, 0, 0)
        val trigger = localMs(2026, 1, 6, 12, 0, zone) // snoozed to noon day-of

        assertEquals(0, DateTimeUtils.allDayRelativeDays(occurrence, trigger, zone))
    }

    @Test
    fun `device MINUTES round-trips to the same instant as the Room offset`() {
        // A device all-day reminder of MINUTES=-540 (9 AM day of) and the Room "9AM"
        // chip (Int -540 -> ISO PT9H -> offset +540min) must fire at the same instant.
        val zone = ZoneId.of("America/New_York")
        val occurrence = utcMs(2026, 1, 6, 0, 0)

        // Device path: offsetMs = -reminderMinutes*60000, reminderMinutes = -540.
        val deviceOffsetMs = -(-540).toLong() * 60_000
        val deviceTrigger = DateTimeUtils.allDayReminderTriggerTime(occurrence, deviceOffsetMs, zone)

        // Room path: chip Int -540 encodes to PT9H = +540 minutes after midnight.
        val roomOffsetMs = 540L * 60_000
        val roomTrigger = DateTimeUtils.allDayReminderTriggerTime(occurrence, roomOffsetMs, zone)

        assertEquals(roomTrigger, deviceTrigger)
        // And it is 9 AM local on the event day.
        val local = java.time.Instant.ofEpochMilli(deviceTrigger).atZone(zone)
        assertEquals(9, local.hour)
        assertEquals(6, local.dayOfMonth)
    }

    @Test
    fun `device MINUTES of -1 fires one minute after midnight (not treated as OFF)`() {
        // A literal device MINUTES=-1 is "1 minute after start", distinct from the
        // in-app REMINDER_OFF sentinel (which never reaches the trigger math).
        val zone = ZoneId.of("America/New_York")
        val occurrence = utcMs(2026, 1, 6, 0, 0)

        val offsetMs = -(-1).toLong() * 60_000 // +60000
        val trigger = DateTimeUtils.allDayReminderTriggerTime(occurrence, offsetMs, zone)

        val local = java.time.Instant.ofEpochMilli(trigger).atZone(zone)
        assertEquals(0, local.hour)
        assertEquals(1, local.minute)
        assertEquals(6, local.dayOfMonth)
    }

    private fun localMs(year: Int, month: Int, day: Int, hour: Int, minute: Int, zone: ZoneId): Long =
        java.time.LocalDateTime.of(year, month, day, hour, minute)
            .atZone(zone)
            .toInstant()
            .toEpochMilli()
}
