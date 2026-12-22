package com.multivpn.app.ui

import android.content.Context
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createEmptyComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multivpn.app.R
import com.multivpn.app.data.PreferenceHelper
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityTest {

    @get:Rule
    val composeRule = createEmptyComposeRule()

    @Test
    fun connectButton_isDisplayed() {
        val context = launchMainActivityContext()
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithText(context.getString(R.string.connect)).assertIsDisplayed()
        }
    }

    @Test
    fun settingsButton_isDisplayed() {
        val context = launchMainActivityContext()
        ActivityScenario.launch(MainActivity::class.java).use {
            composeRule.onNodeWithContentDescription(context.getString(R.string.settings))
                .assertIsDisplayed()
        }
    }

    private fun launchMainActivityContext(): Context {
        // MainActivity redirects to the OOBE flow on first run; mark onboarding
        // complete first so the main screen actually shows.
        val context = ApplicationProvider.getApplicationContext<Context>()
        PreferenceHelper(context).oobeCompleted = true
        return context
    }
}
