package com.bruhascended.organiso.settings

import android.content.Intent
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import com.bruhascended.organiso.R
import com.bruhascended.organiso.SettingsActivity
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Changes no settings: opens a Settings sub-screen and presses the system Back button. */
@RunWith(AndroidJUnit4::class)
class SettingsBackDeviceTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val device = UiDevice.getInstance(instrumentation)

    private fun shows(text: Int) = device.wait(Until.hasObject(By.text(context.getString(text))), 5000)

    @Test fun backFromASubScreenReturnsToTheSettingsList() {
        val settings = instrumentation.startActivitySync(
            Intent(context, SettingsActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        )
        try {
            assertTrue("Settings list", shows(R.string.message_settings))
            device.findObject(By.text(context.getString(R.string.message_settings))).click()
            assertTrue("Messages screen", shows(R.string.auto_copy_otp))
            if (InstrumentationRegistry.getArguments().getString("hold") == "true") Thread.sleep(8000)
            device.pressBack()
            assertTrue("Back must return to the Settings list", shows(R.string.message_settings))
            assertFalse("Back must not leave Settings", settings.isFinishing)
        } finally {
            settings.finish()
        }
    }
}
