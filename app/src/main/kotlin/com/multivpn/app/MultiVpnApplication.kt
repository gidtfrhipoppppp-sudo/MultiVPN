package com.multivpn.app

import android.app.Application
import androidx.appcompat.app.AppCompatDelegate
import com.multivpn.app.data.PreferenceHelper
import com.multivpn.app.network.ConnectionTrackerHolder
import dagger.hilt.android.HiltAndroidApp
import timber.log.Timber

/**
 * Application class for MultiVPN
 */
@HiltAndroidApp
class MultiVpnApplication : Application() {

    override fun onCreate() {
        super.onCreate()

        // Initialize Timber for logging
        Timber.plant(Timber.DebugTree())
        Timber.d("MultiVPN Application created")

        // Re-apply the persisted theme preference (SettingsActivity only
        // applied it live, so it was lost on process restart).
        val darkTheme = try {
            PreferenceHelper(this).darkTheme
        } catch (e: Exception) {
            Timber.w(e, "Failed to read theme preference")
            false
        }
        AppCompatDelegate.setDefaultNightMode(
            if (darkTheme) AppCompatDelegate.MODE_NIGHT_YES else AppCompatDelegate.MODE_NIGHT_NO
        )

        ConnectionTrackerHolder.init(this)
    }
}
