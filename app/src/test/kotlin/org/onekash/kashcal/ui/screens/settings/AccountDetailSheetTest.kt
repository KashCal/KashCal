package org.onekash.kashcal.ui.screens.settings

import android.content.Context
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.core.app.ApplicationProvider
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.onekash.kashcal.R
import org.onekash.kashcal.domain.model.AccountProvider
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.util.Locale

/**
 * Contract for the account detail sheet's contact-sync affordance.
 *
 * CardDAV contact sync is a beta feature, so the Contacts toggle carries a "Beta" badge inline
 * after its label, with no subtitle and no info button. The badge must appear only for
 * CardDAV-capable providers: the whole toggle is gated on [AccountProvider.supportsCardDAV], so a
 * local account shows neither toggle nor badge.
 *
 * Runs under Robolectric; run the class in isolation given the repo's
 * multi-class native-crash flake.
 */
@OptIn(ExperimentalMaterial3Api::class)
@RunWith(RobolectricTestRunner::class)
@Config(manifest = Config.NONE, sdk = [34], qualifiers = "w360dp-h9999dp-mdpi")
class AccountDetailSheetTest {

    @get:Rule
    val composeTestRule = createComposeRule()

    private val context: Context get() = ApplicationProvider.getApplicationContext()

    private fun str(resId: Int) = context.getString(resId)

    private var originalLocale: Locale? = null

    @Before
    fun pinLocale() {
        originalLocale = Locale.getDefault()
        Locale.setDefault(Locale.US)
    }

    @After
    fun restoreLocale() {
        originalLocale?.let { Locale.setDefault(it) }
    }

    @Test
    fun `CardDAV account shows a Beta badge on the contacts toggle`() {
        renderSheet(AccountProvider.CALDAV)
        composeTestRule.onNodeWithText(str(R.string.account_detail_sync_contacts)).assertIsDisplayed()
        composeTestRule.onNodeWithText(str(R.string.badge_beta)).assertIsDisplayed()
    }

    /**
     * The sync switches show only their labels, and the contacts switch has no ⓘ button.
     *
     * Contact sync is two-way: every sync pushes device edits and deletions (deletions first)
     * before pulling. An info text calling it "read-only, server to phone only" would be false,
     * and a user believing it could lose their server-side contacts. So the absence is
     * asserted: any explanation added later has to be written knowing the sync is two-way.
     */
    @Test
    fun `the sync switches show only their labels and the contacts switch has no info button`() {
        renderSheet(AccountProvider.CALDAV)
        composeTestRule.onNodeWithText(str(R.string.account_detail_sync_calendar)).assertIsDisplayed()
        composeTestRule.onNodeWithText("Sync this account's calendars").assertDoesNotExist()
        composeTestRule.onNodeWithText("Sync this account's contacts").assertDoesNotExist()
        val cd = str(R.string.cd_about_setting).format(str(R.string.account_detail_sync_contacts))
        composeTestRule.onNodeWithContentDescription(cd).assertDoesNotExist()
    }

    @Test
    fun `non-CardDAV account shows neither the contacts toggle nor a Beta badge`() {
        renderSheet(AccountProvider.LOCAL)
        composeTestRule.onNodeWithText(str(R.string.account_detail_sync_contacts)).assertDoesNotExist()
        composeTestRule.onNodeWithText(str(R.string.badge_beta)).assertDoesNotExist()
    }

    @Test
    fun `an account that needs sign in offers Sign in again instead of Change Password`() {
        var signInAgainTaps = 0
        renderSheet(AccountProvider.CALDAV, needsSignIn = true, onSignInAgain = { signInAgainTaps++ })

        composeTestRule.onNodeWithText(str(R.string.account_detail_sign_in_again_subtitle)).assertIsDisplayed()
        composeTestRule.onNodeWithText(str(R.string.account_detail_change_password)).assertDoesNotExist()
        composeTestRule.onNodeWithText(str(R.string.account_detail_sign_in_again)).assertIsDisplayed().performClick()
        assertEquals(1, signInAgainTaps)
        composeTestRule.onNodeWithText(str(R.string.account_detail_sign_out)).assertIsDisplayed()
    }

    @Test
    fun `an account with credentials keeps Change Password and no Sign in again`() {
        var changePasswordTaps = 0
        renderSheet(AccountProvider.CALDAV, onChangePassword = { changePasswordTaps++ })

        composeTestRule.onNodeWithText(str(R.string.account_detail_sign_in_again)).assertDoesNotExist()
        composeTestRule.onNodeWithText(str(R.string.account_detail_sign_in_again_subtitle)).assertDoesNotExist()
        composeTestRule.onNodeWithText(str(R.string.account_detail_change_password)).assertIsDisplayed().performClick()
        assertEquals(1, changePasswordTaps)
    }

    private fun renderSheet(
        provider: AccountProvider,
        needsSignIn: Boolean = false,
        onChangePassword: () -> Unit = {},
        onSignInAgain: () -> Unit = {},
    ) {
        composeTestRule.setContent {
            MaterialTheme {
                AccountDetailSheet(
                    sheetState = rememberModalBottomSheetState(),
                    account = model(provider).copy(needsSignIn = needsSignIn),
                    syncStatus = AccountDetailSyncStatus.Idle,
                    discoverStatus = AccountDetailDiscoverStatus.Idle,
                    onRename = {},
                    onSyncNow = {},
                    onToggleEnabled = {},
                    onToggleContactSync = {},
                    contactSyncPermissionNeeded = false,
                    contactSyncConfirmation = null,
                    onDismissContactSyncConfirmation = {},
                    onGrantContactsPermission = {},
                    onDiscoverCalendars = {},
                    onChangePassword = onChangePassword,
                    onSignInAgain = onSignInAgain,
                    onSignOut = {},
                    onDismiss = {},
                )
            }
        }
    }

    private fun model(provider: AccountProvider) = AccountDetailUiModel(
        accountId = 1L,
        provider = provider,
        displayName = "Test account",
        email = "u***@example.test",
        principalUrl = null,
        calendarCount = 2,
        isEnabled = true,
        contactSyncEnabled = false,
        contactCount = 0,
        lastSuccessfulSyncAt = null,
        consecutiveSyncFailures = 0,
    )
}
