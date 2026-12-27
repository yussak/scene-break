package app.catpause.e2e

import android.os.SystemClock
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.UiDevice
import app.catpause.presentation.BreakOverlayController
import org.junit.Test

class NatureScreens {
    @Test fun capture() {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val device = UiDevice.getInstance(instrumentation)
        device.executeShellCommand("cmd appops set app.catpause SYSTEM_ALERT_WINDOW allow")
        device.executeShellCommand("mkdir -p /data/local/tmp/nature")
        device.pressHome()
        val overlay = BreakOverlayController(instrumentation.targetContext, false, true)
        try {
            repeat(9) { i ->
                instrumentation.runOnMainSync {
                    overlay.focusMode = false
                    overlay.show(300000L, 300000L + i) {}
                }
                SystemClock.sleep(750)
                device.executeShellCommand("screencap -p /data/local/tmp/nature/normal$i.png")
                instrumentation.runOnMainSync { overlay.focusMode = true }
                SystemClock.sleep(400)
                device.executeShellCommand("screencap -p /data/local/tmp/nature/focus$i.png")
            }
        } finally {
            instrumentation.runOnMainSync { overlay.hide() }
        }
    }
}
