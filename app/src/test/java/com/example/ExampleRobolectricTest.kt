package com.example

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.test.core.app.ApplicationProvider
import com.example.protocol.PairingUriParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class ExampleRobolectricTest {

    @get:Rule
    val composeRule = createAndroidComposeRule<MainActivity>()

    @Test
    fun `app name matches Fam Sound Tracker`() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        val appName = context.getString(R.string.app_name)
        assertEquals("Fam Sound Tracker", appName)
    }

    @Test
    fun `pairing uri parser extracts host port code and os`() {
        val payload = PairingUriParser.parse(
            "famsound://pair?host=192.168.1.24&port=49151&code=482910&name=StudioLaptop&os=Windows"
        )
        assertNotNull(payload)
        assertEquals("192.168.1.24", payload!!.host)
        assertEquals(49151, payload.port)
        assertEquals("482910", payload.pairingCode)
        assertEquals("StudioLaptop", payload.deviceName)
        assertEquals("Windows", payload.osPlatform)
    }

    @Test
    fun `welcome screen navigates to dashboard and volume mixer works`() {
        composeRule.waitForIdle()
        composeRule.onNodeWithTag("welcome_dashboard_button")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        composeRule.waitForIdle()

        // Navigate to Volume Controls tab
        composeRule.onNodeWithTag("nav_tab_volume").assertIsDisplayed().performClick()
        composeRule.waitForIdle()

        // Mute Android speaker and verify MUTED label renders
        composeRule.onNodeWithTag("mixer_android_mute_button").performScrollTo().performClick()
        composeRule.waitForIdle()
        composeRule.onNodeWithText("MUTED").assertIsDisplayed()

        // Reset both volumes back to 85%
        composeRule.onNodeWithTag("reset_volumes_button").performScrollTo().performClick()
        composeRule.waitForIdle()
    }
}
