package org.onekash.kashcal.domain.meeting

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.time.Duration.Companion.minutes

class JoinWindowTest {

    private val start = 1_800_000_000_000L
    private val end = start + 30.minutes.inWholeMilliseconds
    private val lead = 10.minutes.inWholeMilliseconds

    private fun open(now: Long, allDay: Boolean = false, declined: Boolean = false, cancelled: Boolean = false) =
        JoinWindow.isOpen(start, end, now, allDay, declined, cancelled)

    @Test
    fun `lead is ten minutes`() {
        assertEquals(10.minutes, JoinWindow.LEAD)
    }

    @Test
    fun `opens exactly ten minutes before the start`() {
        assertFalse(open(start - lead - 1))
        assertTrue(open(start - lead))
    }

    @Test
    fun `stays open through the scheduled end`() {
        assertTrue(open(start))
        assertTrue(open(end))
        assertFalse(open(end + 1))
    }

    @Test
    fun `never open for all day, declined or cancelled events`() {
        assertFalse(open(start, allDay = true))
        assertFalse(open(start, declined = true))
        assertFalse(open(start, cancelled = true))
    }
}
