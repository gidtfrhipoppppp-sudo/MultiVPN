package com.multivpn.app.ui

import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.ArrayAdapter
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import com.multivpn.app.R
import com.multivpn.app.data.ExperienceLevel
import com.multivpn.app.data.PreferenceHelper
import com.multivpn.app.databinding.ActivitySettingsBinding
import com.multivpn.app.plugin.PluginManager

class SettingsActivity : AppCompatActivity() {

    private lateinit var binding: ActivitySettingsBinding
    private val prefs by lazy { PreferenceHelper(this) }

    private val themeModes = listOf("system", "light", "dark")
    private val splitModes = listOf("off", "bypass", "only")
    private var coreIds: List<String> = listOf("")

    private val appPicker =
        registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
            updateSplitSummary()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivitySettingsBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.settings)
        binding.toolbar.setNavigationOnClickListener { finish() }

        applyLevelVisibility()
        loadPreferences()
        bindListeners()
    }

    /**
     * Show settings sections based on the chosen experience level.
     * BASIC -> only the basic card.
     * INTERMEDIATE -> basic + intermediate cards.
     * PROFESSIONAL -> all cards.
     */
    private fun applyLevelVisibility() {
        val level = prefs.experienceLevel
        binding.levelBadgeText.text = "${getString(R.string.level_label)}: ${levelLabel(level)}"

        binding.basicSection.visibility = View.VISIBLE
        binding.intermediateSection.visibility =
            if (level.order >= ExperienceLevel.INTERMEDIATE.order) View.VISIBLE else View.GONE
        binding.professionalSection.visibility =
            if (level.order >= ExperienceLevel.PROFESSIONAL.order) View.VISIBLE else View.GONE
    }

    private fun levelLabel(level: ExperienceLevel): String = when (level) {
        ExperienceLevel.BASIC -> getString(R.string.level_basic_title)
        ExperienceLevel.INTERMEDIATE -> getString(R.string.level_intermediate_title)
        ExperienceLevel.PROFESSIONAL -> getString(R.string.level_professional_title)
    }

    private fun loadPreferences() {
        binding.levelSpinner.setSelection(prefs.experienceLevel.order.coerceIn(0, 2))
        binding.themeSpinner.setSelection(
            themeModes.indexOf(prefs.themeMode).coerceAtLeast(0)
        )
        binding.killSwitchSwitch.isChecked = prefs.killSwitch
        binding.autoStartSwitch.isChecked = prefs.autoStart
        binding.notificationsSwitch.isChecked = prefs.notifications
        binding.debugModeSwitch.isChecked = prefs.debugMode
        binding.bypassLanSwitch.isChecked = prefs.bypassLan
        binding.dnsEdit.setText(prefs.dns)
        binding.mtuEdit.setText(prefs.mtu.toString())
        binding.limitEdit.setText(prefs.dataLimitMb.toString())
        binding.customConfigEdit.setText(prefs.customConfig)
        binding.splitTunnelSpinner.setSelection(
            splitModes.indexOf(prefs.splitTunnelMode).coerceAtLeast(0)
        )
        populateCoreSpinner()
        updateSplitSummary()
    }

    private fun populateCoreSpinner() {
        val manager = PluginManager(filesDir)
        val installed = mutableListOf<Pair<String, String>>()
        listOf(
            "sing-box" to "sing-box",
            "xray" to "Xray",
            "clash" to "mihomo (Clash)"
        ).forEach { (id, name) ->
            if (manager.isInstalled(id)) installed.add(id to name)
        }
        manager.customCores().forEach { installed.add(it.id to it.displayName) }

        val labels = mutableListOf(getString(R.string.core_auto))
        val ids = mutableListOf("")
        installed.forEach { (id, name) ->
            labels.add(name)
            ids.add(id)
        }
        val current = prefs.activeCoreId
        if (current.isNotBlank() && current !in ids) {
            labels.add(current)
            ids.add(current)
        }
        coreIds = ids

        binding.coreSpinner.adapter = ArrayAdapter(
            this,
            android.R.layout.simple_spinner_item,
            labels
        ).apply {
            setDropDownViewResource(android.R.layout.simple_spinner_dropdown_item)
        }
        binding.coreSpinner.setSelection(ids.indexOf(current).coerceAtLeast(0))
    }

    private fun bindListeners() {
        binding.levelSpinner.setOnItemSelectedListener(
            SimpleItemSelectedListener { position ->
                val newLevel = ExperienceLevel.fromOrder(position)
                if (prefs.experienceLevel != newLevel) {
                    prefs.experienceLevel = newLevel
                }
                applyLevelVisibility()
            }
        )
        binding.themeSpinner.setOnItemSelectedListener(
            SimpleItemSelectedListener { position ->
                val mode = themeModes.getOrElse(position) { "system" }
                prefs.themeMode = mode
                AppCompatDelegate.setDefaultNightMode(
                    when (mode) {
                        "light" -> AppCompatDelegate.MODE_NIGHT_NO
                        "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                        else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                    }
                )
            }
        )
        binding.killSwitchSwitch.setOnCheckedChangeListener { _, checked -> prefs.killSwitch = checked }
        binding.autoStartSwitch.setOnCheckedChangeListener { _, checked -> prefs.autoStart = checked }
        binding.notificationsSwitch.setOnCheckedChangeListener { _, checked -> prefs.notifications = checked }
        binding.debugModeSwitch.setOnCheckedChangeListener { _, checked -> prefs.debugMode = checked }
        binding.bypassLanSwitch.setOnCheckedChangeListener { _, checked -> prefs.bypassLan = checked }
        binding.chooseAppsButton.setOnClickListener {
            appPicker.launch(Intent(this, SplitTunnelActivity::class.java))
        }
        binding.systemVpnSettingsButton.setOnClickListener { openSystemVpnSettings() }
        binding.resetSettingsButton.setOnClickListener { confirmReset() }
        binding.saveButton.setOnClickListener { save() }
    }

    private fun updateSplitSummary() {
        val count = prefs.perAppPackages
            .split(",")
            .map { it.trim() }
            .count { it.isNotEmpty() }
        binding.splitTunnelSummary.text = getString(R.string.apps_selected, count)
    }

    private fun openSystemVpnSettings() {
        try {
            startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }

    private fun confirmReset() {
        AlertDialog.Builder(this)
            .setTitle(R.string.reset_settings)
            .setMessage(R.string.reset_settings_confirm)
            .setPositiveButton(R.string.reset) { _, _ ->
                prefs.resetSettings()
                AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
                Toast.makeText(this, R.string.settings_reset, Toast.LENGTH_SHORT).show()
                finish()
            }
            .setNegativeButton(android.R.string.cancel, null)
            .show()
    }

    private fun save() {
        prefs.dns = binding.dnsEdit.text.toString().trim()
        prefs.mtu = (binding.mtuEdit.text.toString().toIntOrNull() ?: 1400)
            .coerceIn(576, 1500)
        prefs.dataLimitMb = (binding.limitEdit.text.toString().toIntOrNull() ?: 0)
            .coerceAtLeast(0)
        prefs.customConfig = binding.customConfigEdit.text.toString()
        prefs.activeCoreId = coreIds.getOrElse(binding.coreSpinner.selectedItemPosition) { "" }
        prefs.splitTunnelMode = splitModes.getOrElse(binding.splitTunnelSpinner.selectedItemPosition) {
            "bypass"
        }
        Toast.makeText(this, R.string.settings_saved, Toast.LENGTH_SHORT).show()
        finish()
    }

    /** Minimal adapter listener: Spinner has no SAM interface. */
    private class SimpleItemSelectedListener(
        private val onSelected: (Int) -> Unit
    ) : android.widget.AdapterView.OnItemSelectedListener {
        override fun onItemSelected(
            parent: android.widget.AdapterView<*>?,
            view: View?,
            position: Int,
            id: Long
        ) = onSelected(position)

        override fun onNothingSelected(parent: android.widget.AdapterView<*>?) = Unit
    }
}
