package org.onekash.kashcal.baselineprofile

import androidx.benchmark.macro.MacrobenchmarkScope
import androidx.benchmark.macro.junit4.BaselineProfileRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

/**
 * Records the app's baseline and startup profiles; CONTRIBUTING.md says how and when to run it.
 *
 * The journeys check for the home toolbar and each drawer item they use, and fail with its
 * label if one never appears, so a run that misses a screen fails instead of overwriting the
 * committed profiles with a smaller one; dismissing the onboarding sheet is optional. The
 * labels are the English values of the string resources named in the companion, so the
 * device needs an English locale.
 */
@RunWith(AndroidJUnit4::class)
class BaselineProfileGenerator {

    @get:Rule
    val rule = BaselineProfileRule()

    private val args = InstrumentationRegistry.getArguments()

    // 15 and 3 are BaselineProfileRule.collect's own defaults.
    private val maxIterations = intArg(ARG_MAX_ITERATIONS, default = 15)
    private val stableIterations = intArg(ARG_STABLE_ITERATIONS, default = 3)

    /**
     * Completes first-run setup before each test's iterations, so no journey records the
     * onboarding sheet. The sheet appears only after the home view loads its startup state, so
     * the wait starts at the toolbar; on a device past onboarding it waits out the full timeout.
     */
    @Before
    fun finishOnboarding() {
        val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
        device.launchToToolbar()
        device.wait(Until.findObject(By.text(USE_OFFLINE)), ONBOARDING_TIMEOUT_MS)?.click()
        check(device.wait(Until.gone(By.text(USE_OFFLINE)), UI_TIMEOUT_MS)) {
            "Onboarding sheet ('$USE_OFFLINE', onboarding_use_offline) did not close"
        }
    }

    /** Cold-starts the app from the launcher into the home view; also feeds the startup profile. */
    @Test
    fun startup() = rule.collect(
        packageName = PACKAGE_NAME,
        maxIterations = maxIterations,
        stableIterations = stableIterations,
        includeInStartupProfile = true,
    ) {
        pressHome()
        device.launchToToolbar()
    }

    /**
     * Switches to the week view and back to the month view, the default, so a device on the
     * default keeps it. Ends by leaving the app with Back.
     */
    @Test
    fun switchViews() = rule.collect(
        packageName = PACKAGE_NAME,
        maxIterations = maxIterations,
        stableIterations = stableIterations,
    ) {
        pressHome()
        device.launchToToolbar()
        openDrawerAndPick(WEEK)
        openDrawerAndPick(MONTH)
        device.pressBack()
        device.waitForIdle()
    }

    private fun intArg(name: String, default: Int): Int {
        val value = args.getString(name) ?: return default
        return requireNotNull(value.toIntOrNull()?.takeIf { it > 0 }) {
            "Instrumentation argument $name must be a positive integer, got '$value'"
        }
    }

    /**
     * Launches the app and waits for the home toolbar. A plain am start, because
     * startActivityAndWait() gives up on a slow software-rendered emulator before the first
     * frame is reported.
     */
    private fun UiDevice.launchToToolbar() {
        executeShellCommand(LAUNCH_COMMAND)
        check(wait(Until.hasObject(By.desc(OPEN_DRAWER)), UI_TIMEOUT_MS)) {
            "Home toolbar ('$OPEN_DRAWER', cd_open_drawer) never appeared"
        }
    }

    private fun MacrobenchmarkScope.openDrawerAndPick(label: String) {
        val drawerButton = checkNotNull(device.findObject(By.desc(OPEN_DRAWER))) {
            "Home toolbar ('$OPEN_DRAWER', cd_open_drawer) missing before picking '$label'"
        }
        drawerButton.click()
        val item = checkNotNull(device.wait(Until.findObject(By.text(label)), UI_TIMEOUT_MS)) {
            "Drawer item '$label' never appeared"
        }
        item.click()
        check(device.wait(Until.gone(By.text(label)), UI_TIMEOUT_MS)) {
            "Drawer did not close after picking '$label'"
        }
        device.waitForIdle()
    }

    private companion object {
        const val PACKAGE_NAME = "org.onekash.kashcal"

        // Resolves whichever app-icon alias is enabled.
        const val LAUNCH_COMMAND =
            "am start -a android.intent.action.MAIN -c android.intent.category.LAUNCHER " +
                "-p $PACKAGE_NAME"

        const val OPEN_DRAWER = "Open drawer" // cd_open_drawer
        const val USE_OFFLINE = "Use offline calendar" // onboarding_use_offline
        const val WEEK = "Week" // view_week
        const val MONTH = "Month" // view_month

        const val ARG_MAX_ITERATIONS = "kashcal.profile.maxIterations"
        const val ARG_STABLE_ITERATIONS = "kashcal.profile.stableIterations"

        const val UI_TIMEOUT_MS = 90_000L
        const val ONBOARDING_TIMEOUT_MS = 30_000L
    }
}
