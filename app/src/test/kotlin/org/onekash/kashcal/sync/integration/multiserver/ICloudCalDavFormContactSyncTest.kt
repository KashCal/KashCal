package org.onekash.kashcal.sync.integration.multiserver

import android.content.Context
import androidx.test.core.app.ApplicationProvider
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.data.credential.FakeCredentialManager
import org.onekash.kashcal.data.db.KashCalDatabase
import org.onekash.kashcal.data.repository.AccountRepositoryImpl
import org.onekash.kashcal.data.repository.CalendarRepositoryImpl
import org.onekash.kashcal.network.dns.SrvResolver
import org.onekash.kashcal.network.dns.SrvResult
import org.onekash.kashcal.network.dns.TxtResolver
import org.onekash.kashcal.network.dns.TxtResult
import org.onekash.kashcal.sync.carddav.CardDavHostResolver
import org.onekash.kashcal.sync.carddav.OkHttpCardDavClientFactory
import org.onekash.kashcal.sync.client.OkHttpCalDavClientFactory
import org.onekash.kashcal.sync.contacts.ContactPhotoFetcher
import org.onekash.kashcal.sync.contacts.ContactPullResult
import org.onekash.kashcal.sync.contacts.ContactPullStrategy
import org.onekash.kashcal.sync.contacts.ContactPushStrategy
import org.onekash.kashcal.sync.contacts.FakeContactsProviderRepository
import org.onekash.kashcal.sync.discovery.DiscoveryResult
import org.onekash.kashcal.sync.provider.ProviderRegistry
import org.onekash.kashcal.sync.provider.caldav.CalDavAccountDiscoveryService
import org.onekash.kashcal.sync.provider.caldav.CalDavCredentialProvider
import org.onekash.kashcal.sync.provider.icloud.ICloudCredentialProvider
import org.onekash.kashcal.sync.provider.icloud.ICloudQuirks
import org.onekash.kashcal.testutil.TestDatabases
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Live on the iCloud test account: an Apple ID added through the generic CalDAV form with
 * `https://caldav.icloud.com` syncs its contacts, whatever its email domain.
 *
 * The account is signed in the way the CalDAV form does it, its contacts base URL is chosen
 * by the same rule as `ContactSyncWorker` (provider quirks, then DNS SRV on the email domain
 * when the quirks allow it), and the real [ContactPullStrategy] pulls into a fake contacts
 * provider. The email is on a domain with no `_carddavs` SRV record, as most Apple IDs are,
 * so DNS can't find iCloud's contacts host. Read-only on the server.
 *
 * Run:
 *   ./gradlew :app:testDebugUnitTest -Pintegration --tests '*ICloudCalDavFormContactSyncTest*'
 */
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [33])
class ICloudCalDavFormContactSyncTest {

    private val username = CalDavTestServerLoader.property("ICLOUD_USERNAME")
    private val password = CalDavTestServerLoader.property("ICLOUD_APP_PASSWORD")
    private val db: KashCalDatabase = TestDatabases.inMemory(ApplicationProvider.getApplicationContext<Context>())
        .allowMainThreadQueries().build()

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `an Apple ID added through the CalDAV form syncs its contacts`() = runBlocking<Unit> {
        assumeTrue("iCloud credentials not configured", username != null && password != null)
        val credentialManager = FakeCredentialManager()
        val accountRepository = AccountRepositoryImpl(
            accountsDao = db.accountsDao(), addressBookDao = db.addressBookDao(), calendarsDao = db.calendarsDao(),
            eventsDao = db.eventsDao(), pendingOperationsDao = db.pendingOperationsDao(),
            credentialManager = credentialManager,
            reminderScheduler = mockk(relaxed = true), workManager = mockk(relaxed = true),
            contactSystemAccountRegistrar = mockk(relaxed = true), contactsProviderRepository = mockk(relaxed = true),
        )
        val discovery = CalDavAccountDiscoveryService(
            OkHttpCalDavClientFactory(), accountRepository, CalendarRepositoryImpl(db.calendarsDao()),
        )

        val found = discovery.discoverCalendars("https://caldav.icloud.com", username!!, password!!, false)
        assertTrue("CalDAV sign-in did not find calendars: ${found.javaClass.simpleName}",
            found is DiscoveryResult.CalendarsFound)
        found as DiscoveryResult.CalendarsFound
        val created = discovery.createAccountWithSelectedCalendars(
            serverUrl = found.serverUrl, username = username, password = password, trustInsecure = false,
            principalUrl = found.principalUrl, calendarHomeUrl = found.calendarHomeUrl,
            selectedCalendars = found.calendars,
        )
        assertTrue("CalDAV account was not created: ${created.javaClass.simpleName}",
            created is DiscoveryResult.Success)
        // An email domain without a _carddavs SRV record, like most Apple IDs.
        val account = db.accountsDao().getById((created as DiscoveryResult.Success).account.id)!!
            .copy(email = "someone@example.test")

        val registry = ProviderRegistry(
            ICloudQuirks(),
            ICloudCredentialProvider(credentialManager, accountRepository),
            CalDavCredentialProvider(credentialManager, accountRepository),
        )
        val quirks = registry.getCardDavQuirksForAccount(account)
        assertTrue("An iCloud-hosted CalDAV account must have CardDAV quirks", quirks != null)
        val noSrv = object : SrvResolver {
            override suspend fun resolve(service: String, proto: String, domain: String) = SrvResult.NoRecords
        }
        val noTxt = object : TxtResolver {
            override suspend fun resolvePath(service: String, proto: String, domain: String) = TxtResult.NoPath
        }
        // OkHttp's public-suffix list doesn't load under Robolectric; this stub never reaches it.
        val resolver = CardDavHostResolver(noSrv, noTxt) { url -> url.host }
        val baseUrl = if (quirks!!.discoverHostViaDns) {
            resolver.resolveBaseUrl(account.email.substringAfterLast('@'), quirks.baseUrl)
        } else {
            quirks.baseUrl
        }

        // The worker's credential lookup.
        val credentials = registry.getCredentialProvider(account.provider)!!.getCredentials(account.id)
        assertTrue("The CalDAV account must have stored credentials", credentials != null)
        val client = OkHttpCardDavClientFactory().createClient(credentials!!, quirks)
        val contacts = FakeContactsProviderRepository()
        val result = ContactPullStrategy(
            db.addressBookDao(), contacts, ContactPhotoFetcher(contacts), ContactPushStrategy(contacts),
        ).sync(account, baseUrl, client)

        val outcome = when (result) {
            is ContactPullResult.Error -> "Error(${result.code})"
            else -> result.javaClass.simpleName
        }
        assertTrue("Contact sync must succeed, got $outcome", result is ContactPullResult.Success)
        assertFalse(
            "Contact sync must store an address book",
            db.addressBookDao().getByAccountIdOnce(account.id).isEmpty(),
        )
    }
}
