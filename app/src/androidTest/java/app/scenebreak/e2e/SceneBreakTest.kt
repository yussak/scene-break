package app.scenebreak.e2e

import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.BySelector
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.UiObject2
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class SceneBreakTest {
    private val device = UiDevice.getInstance(InstrumentationRegistry.getInstrumentation())
    private val endButton = By.res(APP, "end_break_button")

    @Before
    fun configureDebugLimit() {
        device.executeShellCommand("cmd appops set $APP GET_USAGE_STATS allow")
        device.executeShellCommand("cmd appops set $APP SYSTEM_ALERT_WINDOW allow")
        device.executeShellCommand("am start -W -n $APP/.MainActivity")
        val addApp = By.res(APP, "target_button")
        requireObject(addApp)
        val target = By.desc("${TARGET_LABEL}を監視する")
        val existing = device.findObject(target)
        if (existing == null) {
            requireObject(addApp).click()
            val search = requireObject(By.res(APP, "app_search"))
            search.click()
            search.text = "e2e target"
            requireObject(By.text(TARGET_LABEL)).click()
            requireObject(By.res(APP, "debug_limit")).click()
        } else {
            if (existing.isChecked) {
                existing.click()
                requireObject(By.desc("${TARGET_LABEL}を監視する").checked(false))
            }
            requireObject(target).click()
        }
        requireObject(By.text("$TARGET_LABEL · 3秒"))
        requireObject(By.res(APP, "monitoring_switch").checked(true))
        assertFalse(device.hasObject(By.res(APP, "monitoring_status")))
    }

    @After
    fun returnToLauncher() {
        device.pressHome()
    }

    // API 29 requires DEX method names without spaces.
    @Test
    @JvmName("searchingForAnAddedAppShowsItsStatusAndKeepsTheLimit")
    fun `searching for an added app shows its status and preserves its limit`() {
        requireObject(By.res(APP, "target_button")).click()
        requireObject(By.res(APP, "app_search")).text = "e2e target"
        val added = By.res(APP, "choice_status").text("追加済み")
        requireObject(added).click()
        device.waitForIdle()
        requireObject(By.text(TARGET_LABEL))
        val search = requireObject(By.res(APP, "app_search"))
        search.click()
        search.text = "e2e target"
        requireObject(added).click()
        device.waitForIdle()
        requireObject(added)
        assertFalse(device.hasObject(By.res(APP, "debug_limit")))
        search.text = "no-such-app-123"
        requireObject(By.res(APP, "app_search_empty"))
        requireObject(By.res(APP, "app_search")).text = "E2E TARGET"
        requireObject(added)
        requireObject(By.res("android", "button2")).click()
        requireObject(By.text("$TARGET_LABEL · 3秒"))
    }

    @Test
    @JvmName("breakAppearsAtTheLimitAndTheFullHoldReturnsToHome")
    fun `the overlay appears at the limit and a full hold returns to the home screen`() {
        val launchedAt = SystemClock.elapsedRealtime()
        openTarget(freshTask = true)
        counter(0).click()
        counter(1)
        checkBeforeLimit(launchedAt)
        requireObject(endButton, 7_000)
        val countdown = By.res(APP, "break_countdown")
        val initialTime = requireObject(countdown).text
        assertTrue(initialTime.matches(Regex("あと [0-5]:[0-5][0-9]")))

        holdEndButton(9_000)
        requireObject(endButton)
        assertNotEquals(initialTime, requireObject(countdown).text)
        holdEndButton(10_500)
        assertTrue("The overlay should disappear after the full hold", device.wait(Until.gone(endButton), UI_TIMEOUT))
        requireObject(By.pkg(device.launcherPackageName))

        openTarget()
        assertBreakStaysHidden(1_000)
        requireObject(endButton, 7_000)
    }

    @Test
    @JvmName("returningFromHomeResumesTheCountdown")
    fun `returning from the home screen resumes the countdown`() {
        val launchedAt = SystemClock.elapsedRealtime()
        openTarget(freshTask = true)
        counter(0)
        checkBeforeLimit(launchedAt)

        assertTrue(device.pressHome())
        requireObject(By.pkg(device.launcherPackageName))
        assertBreakStaysHidden(6_000)
        openTarget()
        requireObject(endButton, 4_000)
    }

    private fun openTarget(freshTask: Boolean = false) {
        val flags = if (freshTask) "0x10008000" else "0x10000000"
        val start = device.executeShellCommand("am start -W -f $flags -n $TARGET_PACKAGE/app.scenebreak.e2e.TargetActivity")
        assertTrue("Could not open the test app: $start", start.contains("Status: ok"))
        requireObject(By.pkg(TARGET_PACKAGE).textStartsWith("Test count: "))
    }

    private fun counter(value: Int): UiObject2 =
        requireObject(By.pkg(TARGET_PACKAGE).text("Test count: $value"))

    private fun holdEndButton(milliseconds: Int) {
        val center = requireObject(endButton).visibleCenter
        device.executeShellCommand("input swipe ${center.x} ${center.y} ${center.x} ${center.y} $milliseconds")
    }

    private fun checkBeforeLimit(launchedAt: Long) {
        // The 3-second limit includes cold start and UI Automator lookup time.
        val elapsed = SystemClock.elapsedRealtime() - launchedAt
        assertTrue("Test setup exceeded the 3-second limit: ${elapsed}ms", elapsed < 3_000)
        assertBreakStaysHidden((1_500 - elapsed).coerceAtLeast(1L))
    }

    private fun assertBreakStaysHidden(milliseconds: Long) {
        assertFalse("The overlay appeared too early", device.wait(Until.hasObject(endButton), milliseconds))
    }

    private fun requireObject(selector: BySelector, timeout: Long = UI_TIMEOUT): UiObject2 {
        val found = device.wait(Until.findObject(selector), timeout)
        assertNotNull("Expected $selector within ${timeout}ms", found)
        return checkNotNull(found)
    }

    private companion object {
        const val APP = "app.scenebreak"
        const val TARGET_PACKAGE = "app.scenebreak.e2e.target"
        const val TARGET_LABEL = "Scene Break E2E Target"
        const val UI_TIMEOUT = 8_000L
    }
}
