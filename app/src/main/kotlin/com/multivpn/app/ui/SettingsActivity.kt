@file:OptIn(ExperimentalMaterial3Api::class)

package com.multivpn.app.ui

import android.content.Intent
import android.os.Bundle
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.multivpn.app.R
import com.multivpn.app.data.ExperienceLevel
import com.multivpn.app.data.PreferenceHelper
import com.multivpn.app.plugin.PluginManager
import com.multivpn.app.ui.components.ChoiceRow
import com.multivpn.app.ui.components.LabeledDropdown
import com.multivpn.app.ui.components.ScreenScaffold
import com.multivpn.app.ui.components.SectionCard
import com.multivpn.app.ui.components.SwitchRow
import com.multivpn.app.ui.theme.MultiVpnTheme

class SettingsActivity : AppCompatActivity() {

    private val prefs by lazy { PreferenceHelper(this) }
    private val themeModes = listOf("system", "light", "dark")
    private val splitModes = listOf("off", "bypass", "only")

    private var resumeTick by mutableStateOf(0)

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            var themeMode by remember { mutableStateOf(prefs.themeMode) }
            MultiVpnTheme(themeMode) {
                SettingsScreen(
                    themeMode = themeMode,
                    onThemeChange = { mode ->
                        themeMode = mode
                        prefs.themeMode = mode
                        AppCompatDelegate.setDefaultNightMode(
                            when (mode) {
                                "light" -> AppCompatDelegate.MODE_NIGHT_NO
                                "dark" -> AppCompatDelegate.MODE_NIGHT_YES
                                else -> AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM
                            }
                        )
                    },
                    onBack = { finish() }
                )
            }
        }
    }

    override fun onResume() {
        super.onResume()
        resumeTick++
    }

    private data class CoreOptions(
        val labels: List<String>,
        val ids: List<String>,
        val selectedIndex: Int
    )

    private fun buildCoreOptions(): CoreOptions {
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
        return CoreOptions(labels, ids, ids.indexOf(current).coerceAtLeast(0))
    }

    private fun levelLabel(level: ExperienceLevel): String = when (level) {
        ExperienceLevel.BASIC -> getString(R.string.level_basic_title)
        ExperienceLevel.INTERMEDIATE -> getString(R.string.level_intermediate_title)
        ExperienceLevel.PROFESSIONAL -> getString(R.string.level_professional_title)
    }

    private fun levelDescription(level: ExperienceLevel): String = when (level) {
        ExperienceLevel.BASIC -> getString(R.string.level_basic_desc)
        ExperienceLevel.INTERMEDIATE -> getString(R.string.level_intermediate_desc)
        ExperienceLevel.PROFESSIONAL -> getString(R.string.level_professional_desc)
    }

    @Composable
    private fun SettingsScreen(
        themeMode: String,
        onThemeChange: (String) -> Unit,
        onBack: () -> Unit
    ) {
        var level by remember { mutableStateOf(prefs.experienceLevel) }
        var killSwitch by remember { mutableStateOf(prefs.killSwitch) }
        var autoStart by remember { mutableStateOf(prefs.autoStart) }
        var notifications by remember { mutableStateOf(prefs.notifications) }
        var debugMode by remember { mutableStateOf(prefs.debugMode) }
        var bypassLan by remember { mutableStateOf(prefs.bypassLan) }
        var dns by remember { mutableStateOf(prefs.dns) }
        var mtu by remember { mutableStateOf(prefs.mtu.toString()) }
        var limit by remember { mutableStateOf(prefs.dataLimitMb.toString()) }
        var customConfig by remember { mutableStateOf(prefs.customConfig) }
        var splitModeIndex by remember {
            mutableStateOf(splitModes.indexOf(prefs.splitTunnelMode).coerceAtLeast(0))
        }
        val coreOptions = remember { buildCoreOptions() }
        var coreIndex by remember { mutableStateOf(coreOptions.selectedIndex) }
        var showResetDialog by remember { mutableStateOf(false) }

        val levelLabels = listOf(
            getString(R.string.level_basic_title),
            getString(R.string.level_intermediate_title),
            getString(R.string.level_professional_title)
        )
        val themeLabels = stringArrayResource(R.array.theme_modes).toList()
        val splitLabels = stringArrayResource(R.array.split_tunnel_modes).toList()
        val themeIndex = themeModes.indexOf(themeMode).coerceAtLeast(0)
        val selectedAppCount = remember(resumeTick) {
            prefs.perAppPackages.split(",").count { it.trim().isNotEmpty() }
        }
        val appPicker = rememberLauncherForActivityResult(
            ActivityResultContracts.StartActivityForResult()
        ) { resumeTick++ }

        ScreenScaffold(
            title = stringResource(R.string.settings),
            onBack = onBack
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                SectionCard(title = stringResource(R.string.settings_level)) {
                    ChoiceRow(
                        options = levelLabels,
                        selectedIndex = level.order,
                        onSelect = { index ->
                            val newLevel = ExperienceLevel.fromOrder(index)
                            level = newLevel
                            prefs.experienceLevel = newLevel
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = levelDescription(level),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                Spacer(Modifier.height(12.dp))

                SectionCard(title = stringResource(R.string.section_appearance)) {
                    Text(
                        text = stringResource(R.string.settings_theme),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    ChoiceRow(
                        options = themeLabels,
                        selectedIndex = themeIndex,
                        onSelect = { index ->
                            onThemeChange(themeModes.getOrElse(index) { "system" })
                        }
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.theme_dynamic_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(8.dp))
                    SwitchRow(
                        title = stringResource(R.string.setting_kill_switch),
                        checked = killSwitch,
                        onCheckedChange = { killSwitch = it }
                    )
                }

                if (level.order >= ExperienceLevel.INTERMEDIATE.order) {
                    Spacer(Modifier.height(12.dp))
                    SectionCard(title = stringResource(R.string.section_connection)) {
                        SwitchRow(
                            title = stringResource(R.string.setting_auto_start),
                            checked = autoStart,
                            onCheckedChange = { autoStart = it }
                        )
                        SwitchRow(
                            title = stringResource(R.string.setting_notifications),
                            checked = notifications,
                            onCheckedChange = { notifications = it }
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = dns,
                            onValueChange = { dns = it },
                            label = { Text(stringResource(R.string.hint_dns)) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = mtu,
                            onValueChange = { mtu = it },
                            label = { Text(stringResource(R.string.hint_mtu)) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(8.dp))
                        OutlinedTextField(
                            value = limit,
                            onValueChange = { limit = it },
                            label = { Text(stringResource(R.string.hint_data_limit)) },
                            singleLine = true,
                            shape = RoundedCornerShape(14.dp),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(12.dp))
                        LabeledDropdown(
                            label = stringResource(R.string.settings_core),
                            options = coreOptions.labels,
                            selectedIndex = coreIndex.coerceIn(0, (coreOptions.labels.size - 1).coerceAtLeast(0)),
                            onSelect = { coreIndex = it }
                        )
                    }
                }

                if (level.order >= ExperienceLevel.PROFESSIONAL.order) {
                    Spacer(Modifier.height(12.dp))
                    SectionCard(title = stringResource(R.string.section_advanced)) {
                        SwitchRow(
                            title = stringResource(R.string.setting_debug_mode),
                            checked = debugMode,
                            onCheckedChange = { debugMode = it }
                        )
                        SwitchRow(
                            title = stringResource(R.string.setting_bypass_lan),
                            checked = bypassLan,
                            onCheckedChange = { bypassLan = it }
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = stringResource(R.string.settings_split_tunnel),
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = stringResource(R.string.split_tunnel_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(8.dp))
                        LabeledDropdown(
                            label = "",
                            options = splitLabels,
                            selectedIndex = splitModeIndex.coerceIn(0, (splitLabels.size - 1).coerceAtLeast(0)),
                            onSelect = { splitModeIndex = it }
                        )
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                text = stringResource(R.string.apps_selected, selectedAppCount),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurface,
                                modifier = Modifier.weight(1f)
                            )
                            Spacer(Modifier.width(8.dp))
                            OutlinedButton(
                                onClick = {
                                    appPicker.launch(
                                        Intent(this@SettingsActivity, SplitTunnelActivity::class.java)
                                    )
                                },
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Text(stringResource(R.string.choose_apps))
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Text(
                            text = stringResource(R.string.setting_custom_config),
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        OutlinedTextField(
                            value = customConfig,
                            onValueChange = { customConfig = it },
                            label = { Text(stringResource(R.string.hint_custom_config)) },
                            minLines = 4,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                }

                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = {
                        prefs.killSwitch = killSwitch
                        prefs.autoStart = autoStart
                        prefs.notifications = notifications
                        prefs.debugMode = debugMode
                        prefs.bypassLan = bypassLan
                        prefs.dns = dns.trim()
                        prefs.mtu = (mtu.toIntOrNull() ?: 1400).coerceIn(576, 1500)
                        prefs.dataLimitMb = (limit.toIntOrNull() ?: 0).coerceAtLeast(0)
                        prefs.customConfig = customConfig
                        prefs.activeCoreId = coreOptions.ids.getOrElse(coreIndex) { "" }
                        prefs.splitTunnelMode = splitModes.getOrElse(splitModeIndex) { "bypass" }
                        Toast.makeText(this@SettingsActivity, R.string.settings_saved, Toast.LENGTH_SHORT).show()
                        finish()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Text(stringResource(R.string.save))
                }
                Spacer(Modifier.height(10.dp))
                OutlinedButton(
                    onClick = { openSystemVpnSettings() },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp),
                    shape = RoundedCornerShape(16.dp)
                ) {
                    Text(stringResource(R.string.system_vpn_settings))
                }
                Spacer(Modifier.height(6.dp))
                TextButton(
                    onClick = { showResetDialog = true },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = stringResource(R.string.reset_settings),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        if (showResetDialog) {
            AlertDialog(
                onDismissRequest = { showResetDialog = false },
                title = { Text(stringResource(R.string.reset_settings)) },
                text = { Text(stringResource(R.string.reset_settings_confirm)) },
                confirmButton = {
                    TextButton(
                        onClick = {
                            showResetDialog = false
                            prefs.resetSettings()
                            AppCompatDelegate.setDefaultNightMode(AppCompatDelegate.MODE_NIGHT_FOLLOW_SYSTEM)
                            Toast.makeText(this@SettingsActivity, R.string.settings_reset, Toast.LENGTH_SHORT).show()
                            finish()
                        }
                    ) {
                        Text(stringResource(R.string.reset), color = MaterialTheme.colorScheme.error)
                    }
                },
                dismissButton = {
                    TextButton(onClick = { showResetDialog = false }) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            )
        }
    }

    private fun openSystemVpnSettings() {
        try {
            startActivity(Intent(Settings.ACTION_VPN_SETTINGS))
        } catch (e: Exception) {
            startActivity(Intent(Settings.ACTION_SETTINGS))
        }
    }
}
