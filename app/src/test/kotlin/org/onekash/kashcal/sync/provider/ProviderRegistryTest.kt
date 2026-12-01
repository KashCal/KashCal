package org.onekash.kashcal.sync.provider

import io.mockk.mockk
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.onekash.kashcal.data.db.entity.Account
import org.onekash.kashcal.domain.model.AccountProvider
import org.onekash.kashcal.sync.carddav.CardDavQuirks
import org.onekash.kashcal.sync.carddav.DefaultCardDavQuirks
import org.onekash.kashcal.sync.carddav.ICloudCardDavQuirks
import org.onekash.kashcal.sync.carddav.ZohoCardDavQuirks
import org.onekash.kashcal.sync.provider.caldav.CalDavCredentialProvider
import org.onekash.kashcal.sync.provider.icloud.ICloudCredentialProvider
import org.onekash.kashcal.sync.provider.icloud.ICloudQuirks
import org.onekash.kashcal.sync.quirks.DefaultQuirks

/**
 * Tests [ProviderRegistry]:
 * - getQuirks per provider, null for CALDAV
 * - getQuirksForAccount, including [DefaultQuirks] from a CALDAV account's homeSetUrl
 * - getCardDavQuirksForAccount, including the pinned Zoho and iCloud contacts hosts
 * - getCredentialProvider per provider
 */
class ProviderRegistryTest {

    private lateinit var icloudQuirks: ICloudQuirks
    private lateinit var icloudCredentials: ICloudCredentialProvider
    private lateinit var caldavCredentials: CalDavCredentialProvider
    private lateinit var registry: ProviderRegistry

    @Before
    fun setup() {
        icloudQuirks = mockk(relaxed = true)
        icloudCredentials = mockk(relaxed = true)
        caldavCredentials = mockk(relaxed = true)
        registry = ProviderRegistry(icloudQuirks, icloudCredentials, caldavCredentials)
    }

    // ==================== getQuirks Tests ====================

    @Test
    fun `getQuirks returns ICloudQuirks for ICLOUD provider`() {
        val quirks = registry.getQuirks(AccountProvider.ICLOUD)

        assertNotNull(quirks)
        assertEquals(icloudQuirks, quirks)
    }

    @Test
    fun `getQuirks returns null for LOCAL provider`() {
        val quirks = registry.getQuirks(AccountProvider.LOCAL)

        assertNull(quirks)
    }

    @Test
    fun `getQuirks returns null for ICS provider`() {
        val quirks = registry.getQuirks(AccountProvider.ICS)

        assertNull(quirks)
    }

    @Test
    fun `getQuirks returns null for CONTACTS provider`() {
        val quirks = registry.getQuirks(AccountProvider.CONTACTS)

        assertNull(quirks)
    }

    @Test
    fun `getQuirks returns null for CALDAV provider - use getQuirksForAccount instead`() {
        // DefaultQuirks needs the server URL from the Account, which getQuirksForAccount has.
        val quirks = registry.getQuirks(AccountProvider.CALDAV)

        assertNull(quirks)
    }

    // ==================== getQuirksForAccount Tests ====================

    @Test
    fun `getQuirksForAccount returns ICloudQuirks for ICLOUD account`() {
        val account = createAccount(provider = AccountProvider.ICLOUD)

        val quirks = registry.getQuirksForAccount(account)

        assertNotNull(quirks)
        assertEquals(icloudQuirks, quirks)
    }

    @Test
    fun `getQuirksForAccount returns DefaultQuirks for CALDAV account`() {
        val account = createAccount(
            provider = AccountProvider.CALDAV,
            homeSetUrl = "https://nextcloud.example.com/remote.php/dav/calendars/user/"
        )

        val quirks = registry.getQuirksForAccount(account)

        assertNotNull(quirks)
        assertTrue(quirks is DefaultQuirks)
        assertEquals("https://nextcloud.example.com/remote.php/dav/calendars/user/", quirks?.baseUrl)
    }

    @Test(expected = IllegalStateException::class)
    fun `getQuirksForAccount throws for CALDAV account without homeSetUrl`() {
        val account = createAccount(
            provider = AccountProvider.CALDAV,
            homeSetUrl = null
        )

        registry.getQuirksForAccount(account)
    }

    @Test
    fun `getQuirksForAccount returns null for LOCAL account`() {
        val account = createAccount(provider = AccountProvider.LOCAL)

        val quirks = registry.getQuirksForAccount(account)

        assertNull(quirks)
    }

    @Test
    fun `getQuirksForAccount returns null for ICS account`() {
        val account = createAccount(provider = AccountProvider.ICS)

        val quirks = registry.getQuirksForAccount(account)

        assertNull(quirks)
    }

    // ==================== getCardDavQuirksForAccount Tests ====================

    @Test
    fun `getCardDavQuirksForAccount returns ICloudCardDavQuirks for ICLOUD account`() {
        val account = createAccount(provider = AccountProvider.ICLOUD)

        val quirks = registry.getCardDavQuirksForAccount(account)

        assertTrue(quirks is ICloudCardDavQuirks)
    }

    @Test
    fun `getCardDavQuirksForAccount pins the contacts host for a Zoho CALDAV account`() {
        // A Zoho account is a generic CALDAV account whose homeSetUrl is on the calendar host
        // (calendar.zoho.com), but Zoho serves contacts from contacts.zoho.com. Detection uses
        // the server host, never the login email, which can be a custom or Gmail address.
        val account = createAccount(
            provider = AccountProvider.CALDAV,
            email = "someone@gmail.com",
            homeSetUrl = "https://calendar.zoho.com/caldav/123/calendars/",
        )

        val quirks = registry.getCardDavQuirksForAccount(account)

        assertTrue("Zoho home host must pin the contacts host", quirks is ZohoCardDavQuirks)
        assertEquals("https://contacts.zoho.com", quirks?.baseUrl)
    }

    @Test
    fun `getCardDavQuirksForAccount pins a Zoho host that carries an explicit port`() {
        // The host match must ignore any :port. A port left on the host would fail the
        // .zoho.com suffix and misroute to generic discovery, which seeds from the login
        // email and falls back to the calendar host.
        val account = createAccount(
            provider = AccountProvider.CALDAV,
            homeSetUrl = "https://calendar.zoho.com:443/caldav/123/calendars/",
        )

        val quirks = registry.getCardDavQuirksForAccount(account)

        assertTrue("A ported Zoho host must still pin the contacts host", quirks is ZohoCardDavQuirks)
        assertEquals("https://contacts.zoho.com", quirks?.baseUrl)
    }

    @Test
    fun `getCardDavQuirksForAccount does not pin regional Zoho hosts (untested gap falls through to generic)`() {
        // Regional Zoho contacts hosts (contacts.zoho.eu, .in, .com.cn) aren't verified, so a
        // regional home host goes to generic discovery instead of an unconfirmed pinned host.
        val account = createAccount(
            provider = AccountProvider.CALDAV,
            homeSetUrl = "https://calendar.zoho.eu/caldav/123/calendars/",
        )

        val quirks = registry.getCardDavQuirksForAccount(account)

        assertTrue("Regional Zoho must stay generic, not pinned", quirks is DefaultCardDavQuirks)
        assertTrue(quirks !is ZohoCardDavQuirks)
    }

    @Test
    fun `getCardDavQuirksForAccount pins the iCloud contacts host for a CALDAV account on an iCloud partition host`() {
        // An iCloud account added through the CalDAV form stores the home iCloud reports, which
        // is on a numbered partition host. iCloud's contacts are found only from
        // contacts.icloud.com, and the Apple ID's email domain can be any domain, so DNS can't
        // find that host.
        val account = createAccount(
            provider = AccountProvider.CALDAV,
            email = "someone@example.test",
            homeSetUrl = "https://p54-caldav.icloud.com/123456789/calendars/",
        )

        assertPinnedToICloudContacts(registry.getCardDavQuirksForAccount(account))
    }

    @Test
    fun `getCardDavQuirksForAccount pins the iCloud contacts host for a CALDAV account on the canonical iCloud host`() {
        val account = createAccount(
            provider = AccountProvider.CALDAV,
            homeSetUrl = "https://caldav.icloud.com/123456789/calendars/",
        )

        assertPinnedToICloudContacts(registry.getCardDavQuirksForAccount(account))
    }

    @Test
    fun `getCardDavQuirksForAccount pins an upper-case iCloud host`() {
        val account = createAccount(
            provider = AccountProvider.CALDAV,
            homeSetUrl = "https://P54-CALDAV.ICLOUD.COM/123456789/calendars/",
        )

        assertPinnedToICloudContacts(registry.getCardDavQuirksForAccount(account))
    }

    @Test
    fun `getCardDavQuirksForAccount pins an iCloud host that carries an explicit port`() {
        val account = createAccount(
            provider = AccountProvider.CALDAV,
            homeSetUrl = "https://p54-caldav.icloud.com:443/123456789/calendars/",
        )

        assertPinnedToICloudContacts(registry.getCardDavQuirksForAccount(account))
    }

    @Test
    fun `getCardDavQuirksForAccount keeps look-alike iCloud hosts generic`() {
        val lookAlikes = mapOf(
            "https://p180-caldav.notcloud.com/123456789/calendars/" to "https://p180-caldav.notcloud.com",
            "https://caldav.icloud.com.evil.test/123456789/calendars/" to "https://caldav.icloud.com.evil.test",
            "https://dav.example.test/caldav.icloud.com/calendars/" to "https://dav.example.test",
        )
        for ((home, base) in lookAlikes) {
            val quirks = registry.getCardDavQuirksForAccount(
                createAccount(provider = AccountProvider.CALDAV, homeSetUrl = home)
            )
            assertGeneric(home, quirks)
            assertEquals(home, base, quirks?.baseUrl)
        }
    }

    @Test
    fun `getCardDavQuirksForAccount keeps an iCloud name in the userinfo generic`() {
        // The URI host is evil.test; the iCloud name sits in the userinfo, so it must not pin.
        val home = "https://caldav.icloud.com@evil.test/calendars/"

        assertGeneric(home, registry.getCardDavQuirksForAccount(
            createAccount(provider = AccountProvider.CALDAV, homeSetUrl = home)
        ))
    }

    @Test
    fun `getCardDavQuirksForAccount keeps a home on the iCloud contacts host generic`() {
        // contacts.icloud.com is not an iCloud CalDAV host. The generic quirks it gets share
        // the pinned quirks' base URL, so the type and the DNS flag tell them apart.
        val home = "https://contacts.icloud.com/123456789/calendars/"
        val quirks = registry.getCardDavQuirksForAccount(
            createAccount(provider = AccountProvider.CALDAV, homeSetUrl = home)
        )

        assertGeneric(home, quirks)
        assertEquals("https://contacts.icloud.com", quirks?.baseUrl)
    }

    @Test
    fun `getQuirksForAccount keeps generic calendar quirks for a CALDAV account on an iCloud host`() {
        // Only the contacts host is pinned; calendar sync for these accounts stays generic.
        val account = createAccount(
            provider = AccountProvider.CALDAV,
            homeSetUrl = "https://p54-caldav.icloud.com/123456789/calendars/",
        )

        val quirks = registry.getQuirksForAccount(account)

        assertTrue(quirks is DefaultQuirks)
        assertEquals("https://p54-caldav.icloud.com/123456789/calendars/", quirks?.baseUrl)
    }

    @Test
    fun `getCardDavQuirksForAccount returns generic quirks for a CALDAV account on an unpinned host`() {
        val account = createAccount(
            provider = AccountProvider.CALDAV,
            homeSetUrl = "https://nextcloud.example.com/remote.php/dav/",
        )

        val quirks = registry.getCardDavQuirksForAccount(account)

        assertTrue(quirks is DefaultCardDavQuirks)
        assertTrue(quirks !is ZohoCardDavQuirks)
        assertTrue(quirks !is ICloudCardDavQuirks)
        assertEquals("https://nextcloud.example.com", quirks?.baseUrl)
    }

    private fun assertPinnedToICloudContacts(quirks: CardDavQuirks?) {
        assertTrue("iCloud CalDAV home must pin the iCloud contacts host", quirks is ICloudCardDavQuirks)
        assertEquals("https://contacts.icloud.com", quirks?.baseUrl)
        assertFalse("The pinned host must not be looked up in DNS", quirks!!.discoverHostViaDns)
    }

    private fun assertGeneric(home: String, quirks: CardDavQuirks?) {
        assertTrue(home, quirks is DefaultCardDavQuirks)
        assertTrue(home, quirks !is ICloudCardDavQuirks)
        assertTrue(home, quirks!!.discoverHostViaDns)
    }

    @Test
    fun `getCardDavQuirksForAccount returns null for a CALDAV account with no home host`() {
        val account = createAccount(provider = AccountProvider.CALDAV, homeSetUrl = null)

        assertNull(registry.getCardDavQuirksForAccount(account))
    }

    @Test
    fun `getCardDavQuirksForAccount returns null for LOCAL account`() {
        assertNull(registry.getCardDavQuirksForAccount(createAccount(provider = AccountProvider.LOCAL)))
    }

    // ==================== getCredentialProvider Tests ====================

    @Test
    fun `getCredentialProvider returns ICloudCredentialProvider for ICLOUD provider`() {
        val credentials = registry.getCredentialProvider(AccountProvider.ICLOUD)

        assertNotNull(credentials)
        assertEquals(icloudCredentials, credentials)
    }

    @Test
    fun `getCredentialProvider returns null for LOCAL provider`() {
        val credentials = registry.getCredentialProvider(AccountProvider.LOCAL)

        assertNull(credentials)
    }

    @Test
    fun `getCredentialProvider returns null for ICS provider`() {
        val credentials = registry.getCredentialProvider(AccountProvider.ICS)

        assertNull(credentials)
    }

    @Test
    fun `getCredentialProvider returns null for CONTACTS provider`() {
        val credentials = registry.getCredentialProvider(AccountProvider.CONTACTS)

        assertNull(credentials)
    }

    @Test
    fun `getCredentialProvider returns CalDavCredentialProvider for CALDAV provider`() {
        val credentials = registry.getCredentialProvider(AccountProvider.CALDAV)

        assertNotNull(credentials)
        assertEquals(caldavCredentials, credentials)
    }

    // ==================== Helper Methods ====================

    private fun createAccount(
        provider: AccountProvider,
        homeSetUrl: String? = null,
        email: String = "test@example.com"
    ): Account {
        return Account(
            id = 1L,
            provider = provider,
            email = email,
            displayName = "Test Account",
            principalUrl = null,
            homeSetUrl = homeSetUrl,
            isEnabled = true
        )
    }
}
