package com.multivpn.app.ui

import android.content.Context
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.espresso.Espresso.onView
import androidx.test.espresso.assertion.ViewAssertions.matches
import androidx.test.espresso.matcher.ViewMatchers.isDisplayed
import androidx.test.espresso.matcher.ViewMatchers.withId
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.multivpn.app.R
import com.multivpn.app.data.PreferenceHelper
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityTest {

    @Test
    fun vpnToggleButton_isDisplayed() {
        launchMainActivity().use {
            onView(withId(R.id.vpn_toggle_button)).check(matches(isDisplayed()))
        }
    }

    @Test
    fun settingsButton_isDisplayed() {
        launchMainActivity().use {
            onView(withId(R.id.settings_button)).check(matches(isDisplayed()))
        }
    }

    private fun launchMainActivity(): ActivityScenario<MainActivity> {
        // MainActivity redirects to the OOBE flow on first run; mark onboarding
        // complete first so the main screen (and its buttons) actually shows.
        val context = ApplicationProvider.getApplicationContext<Context>()
        PreferenceHelper(context).oobeCompleted = true
        return ActivityScenario.launch(MainActivity::class.java)
    }
}
