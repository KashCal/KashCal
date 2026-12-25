package org.onekash.kashcal.data.contacts

import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import android.os.LocaleList
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.db.entity.Event
import org.onekash.kashcal.testutil.resolveProjectRoot
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.Locale

/**
 * Tests the birthday and anniversary titles with a count in every language the app has, against
 * `contact_event_titles.tsv`: per language folder, the two titles with `{name}` and `{n}`, then
 * the ordinal of each of [counts]. A new language needs its row there.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ContactEventTitleLocaleTest {

    private val counts = (1..23) + listOf(30, 33, 102, 111)
    private val newYear2030 = ContactEventUtils.getEventTimestamp(1, 1, 2030)

    private val folders = File(resolveProjectRoot(), "app/src/main/res").listFiles().orEmpty()
        .filter { it.name.startsWith("values-") && File(it, "strings.xml").exists() }
        .map { it.name.removePrefix("values-") }.sorted()

    private fun resources(languageTag: String): Resources {
        val context: Context = ApplicationProvider.getApplicationContext()
        val config = Configuration(context.resources.configuration)
        config.setLocales(LocaleList(Locale.forLanguageTag(languageTag)))
        return context.createConfigurationContext(config).resources
    }

    /** `pt-rBR` to `pt-BR`; `in`, the folder name of Indonesian, is read as `id`. */
    private fun tagOf(folder: String) = folder.replace("-r", "-")

    private fun titles(resources: Resources, count: Int) = listOf(
        ContactEventUtils.formatBirthdayTitle("Ann", 2030 - count, newYear2030, resources),
        ContactEventUtils.formatAnniversaryTitle("Ann", 2030 - count, newYear2030, resources),
    )

    @Test
    fun `every language gives its expected titles`() {
        val expected = checkNotNull(javaClass.classLoader?.getResourceAsStream("contact_event_titles.tsv"))
            .bufferedReader().readLines().filterNot { it.startsWith("#") || it.isBlank() }
            .map { it.split("\t") }
            .associate { row ->
                row[0] to row.drop(3).map { n -> row.subList(1, 3).map { it.replace("{name}", "Ann").replace("{n}", n) } }
            }
        assertEquals("languages in the table", folders, expected.keys.sorted())

        val wrong = folders.flatMap { folder ->
            val resources = resources(tagOf(folder))
            val rows = expected.getValue(folder)
            assertEquals("ordinals of $folder", counts.size, rows.size)
            counts.zip(rows).mapNotNull { (count, row) ->
                titles(resources, count).takeIf { it != row }?.let { "$folder $count: got $it, expected $row" }
            }
        }
        assertEquals(wrong.joinToString("\n"), 0, wrong.size)
    }

    @Test
    fun `no title repeats its ordinal's marker beside the ordinal`() {
        val repeated = folders.flatMap { folder ->
            val resources = resources(tagOf(folder))
            val ordinal = ContactEventUtils.formatOrdinal(30, resources)
            // A longer word may start with the marker's letters, as Telugu "anniversary" does.
            val before = ordinal.takeWhile { !it.isDigit() }.trim()
            val after = ordinal.takeLastWhile { !it.isDigit() }.trim()
            titles(resources, 30).filter { title ->
                val left = title.substringBefore(ordinal).trimEnd()
                val right = title.substringAfter(ordinal).trimStart()
                (before.isNotEmpty() && left.endsWith(before, ignoreCase = true)) ||
                    (after.isNotEmpty() && Regex("${Regex.escape(after)}(?![\\p{L}\\p{M}])").matchesAt(right, 0))
            }
        }
        assertEquals(emptyList<String>(), repeated)
    }

    @Test
    fun `only English uses the English endings`() {
        val english = listOf("1st", "2nd", "3rd", "4th")
        val wrong = folders.filterNot { it.startsWith("en") }.filter { folder ->
            val resources = resources(tagOf(folder))
            (1..4).map { ContactEventUtils.formatOrdinal(it, resources) } == english
        }
        assertEquals(emptyList<String>(), wrong)
    }

    @Test
    fun `a phone in a language the app lacks shows correct English titles`() {
        for (tag in listOf("fa", "ur", "mt")) {
            assertTrue(tag, folders.none { it.startsWith(tag) })
            val resources = resources(tag)
            assertEquals(
                tag,
                listOf("Ann's 1st Birthday", "Ann's 2nd Birthday", "Ann's 11th Birthday", "Ann's 21st Birthday", "Ann's 30th Birthday"),
                listOf(1, 2, 11, 21, 30).map { titles(resources, it).first() },
            )
        }
    }

    @Test
    fun `a February 29 birthday on February 28 has the usual title and no note`() {
        val born = ContactEventUtils.getStartTimestamp(2, 29, 1992)
        val event = Event(
            id = 1, uid = "u", calendarId = 1, title = "Ann", startTs = born, endTs = born, dtstamp = 0L,
            caldavUrl = ContactEventType.BIRTHDAY.getCaldavUrl("ann", 2, 29),
            description = ContactEventUtils.encodeEventYear(1992),
        )
        val feb28 = ContactEventUtils.getEventTimestamp(2, 28, 2027)
        assertTrue(ContactEventUtils.isLeapDayShownEarly(event, feb28))
        assertEquals("Ann's 35th Birthday", ContactEventTitleFormatter.format(event, feb28, resources("en-US")))
    }
}
