package com.multivpn.app.ui

import android.os.Bundle
import android.view.View
import android.widget.Toast
import androidx.appcompat.app.AppCompatActivity
import com.multivpn.app.R
import com.multivpn.app.data.CoreSettings
import com.multivpn.app.data.PreferenceHelper
import com.multivpn.app.databinding.ActivityCoreSettingsBinding

/**
 * Per-core settings: local proxy port, log level, DNS, Clash routing mode and
 * a per-core custom config override. Stored separately for every core id.
 */
class CoreSettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivityCoreSettingsBinding
    private lateinit var prefs: PreferenceHelper
    private var coreId: String = "sing-box"

    private val logLevels = listOf("debug", "info", "warning", "error")
    private val modes = listOf("rule", "global", "direct")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityCoreSettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.core_settings_title)
        binding.toolbar.setNavigationOnClickListener { finish() }

        prefs = PreferenceHelper(this)
        coreId = intent.getStringExtra(EXTRA_CORE_ID) ?: "sing-box"
        val coreName = intent.getStringExtra(EXTRA_CORE_NAME) ?: coreId
        binding.coreNameText.text = coreName

        val settings = prefs.coreSettings(coreId)
        binding.portEdit.setText(settings.port.toString())
        binding.logLevelSpinner.setSelection(
            logLevels.indexOf(settings.logLevel.lowercase()).coerceAtLeast(0)
        )
        binding.dnsEdit.setText(settings.dns)
        binding.customConfigEdit.setText(settings.customConfig)

        val isClash = coreId.lowercase() in setOf("clash", "mihomo")
        binding.modeContainer.visibility = if (isClash) View.VISIBLE else View.GONE
        binding.modeSpinner.setSelection(
            modes.indexOf(settings.mode.lowercase()).coerceAtLeast(0)
        )

        binding.saveButton.setOnClickListener { save() }
    }

    private fun save() {
        val port = binding.portEdit.text?.toString()?.trim()?.toIntOrNull()
            ?.coerceIn(1024, 65535) ?: 10808
        val logLevel = logLevels.getOrElse(binding.logLevelSpinner.selectedItemPosition) { "info" }
        val mode = modes.getOrElse(binding.modeSpinner.selectedItemPosition) { "rule" }
        val dns = binding.dnsEdit.text?.toString()?.trim().orEmpty()
        val customConfig = binding.customConfigEdit.text?.toString().orEmpty()

        prefs.saveCoreSettings(
            coreId,
            CoreSettings(
                port = port,
                logLevel = logLevel,
                dns = dns,
                mode = mode,
                customConfig = customConfig
            )
        )
        Toast.makeText(this, R.string.saved, Toast.LENGTH_SHORT).show()
        finish()
    }

    companion object {
        const val EXTRA_CORE_ID = "core_id"
        const val EXTRA_CORE_NAME = "core_name"
    }
}
