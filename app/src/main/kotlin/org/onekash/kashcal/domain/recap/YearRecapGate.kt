package org.onekash.kashcal.domain.recap

import android.content.Intent
import java.time.LocalDate
import java.time.Month

/**
 * Decides when the year recap is offered (YearRecapGateTest).
 *
 * The recap runs from 1 December to 31 January every year. The launch sheet opens once per recap
 * year on a plain launcher open when the year is full enough; the drawer row stays for anyone
 * with an event that year. The year shown is stored when the sheet is closed from either place,
 * so [isNew] and [shouldShowAtLaunch] read the same value.
 */
object YearRecapGate {

    /** Timed events a year needs before the recap opens at launch. */
    const val LAUNCH_MIN_TIMED_EVENTS = 50

    /** Distinct days with timed events a year needs before the recap opens at launch. */
    const val LAUNCH_MIN_TIMED_DAYS = 60

    /**
     * Returns the year the recap covers on [today]: the same year in December, the year before
     * in January, and null in every other month.
     */
    fun recapYearFor(today: LocalDate): Int? = when (today.month) {
        Month.DECEMBER -> today.year
        Month.JANUARY -> today.year - 1
        else -> null
    }

    /** Returns whether a year is full enough to open the recap at launch. */
    fun meetsLaunchThreshold(timedEvents: Int, distinctTimedDays: Int): Boolean =
        timedEvents >= LAUNCH_MIN_TIMED_EVENTS && distinctTimedDays >= LAUNCH_MIN_TIMED_DAYS

    /**
     * Returns whether the recap opens at launch: a recap year exists, it hasn't been shown, the
     * app was opened from the launcher and the year passes [meetsLaunchThreshold].
     */
    fun shouldShowAtLaunch(
        recapYear: Int?,
        lastShownYear: Int,
        plainLauncherOpen: Boolean,
        meetsThreshold: Boolean,
    ): Boolean = recapYear != null && recapYear > lastShownYear && plainLauncherOpen && meetsThreshold

    /** Returns whether the drawer offers the recap: a recap year with at least one event. */
    fun drawerRowVisible(recapYear: Int?, eventCount: Int): Boolean =
        recapYear != null && eventCount > 0

    /** Returns whether the drawer row carries its "New" badge: the year hasn't been shown. */
    fun isNew(recapYear: Int, lastShownYear: Int): Boolean = recapYear > lastShownYear

    /**
     * Returns whether an intent is a plain open from the launcher. Widgets start the activity
     * with no action, shortcuts with VIEW and notifications with their own action, so any of
     * those goes straight to what the user asked for.
     */
    fun isPlainLauncherOpen(action: String?, categories: Set<String>?): Boolean =
        action == Intent.ACTION_MAIN && categories?.contains(Intent.CATEGORY_LAUNCHER) == true

    /**
     * Returns whether the recap sheet is drawn: it is open and neither onboarding, What's New nor
     * App lock holds the screen. A What's New that arrives later hides the recap without closing
     * it, so the year isn't stored and the recap comes back once What's New is dismissed.
     */
    fun sheetVisible(
        open: Boolean,
        onboardingShowing: Boolean,
        whatsNewShowing: Boolean,
        locked: Boolean,
    ): Boolean = open && !onboardingShowing && !whatsNewShowing && !locked
}
