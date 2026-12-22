@file:OptIn(ExperimentalMaterial3Api::class)

package com.multivpn.app.ui

import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.multivpn.app.R
import com.multivpn.app.data.CoreSettings
import com.multivpn.app.data.PreferenceHelper
import com.multivpn.app.ui.components.LabeledDropdown
import com.multivpn.app.ui.components.ScreenScaffold
import com.multivpn.app.ui.components.SectionCard
import com.multivpn.app.ui.theme.MultiVpnTheme
import com.multivpn.app.ui.theme.rememberThemeMode

/**
 * Per-core settings: local proxy port, log level, DNS, Clash routing mode and
 * a per-core custom config override. Stored separately for every core id.
 */
class CoreSettingsActivity : AppCompatActivity() {

    private val prefs by lazy { PreferenceHelper(this) }
    private var coreId: String = "sing-box"
    private var coreName: String = "sing-box"

    private val logLevels = listOf("debug", "info", "warning", "error")
    private val modes = listOf("rule", "global", "direct")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        coreId = intent.getStringExtra(EXTRA_CORE_ID) ?: "sing-box"
        coreName = intent.getStringExtra(EXTRA_CORE_NAME) ?: coreId

        setContent {
            val themeMode = rememberThemeMode(prefs)
            MultiVpnTheme(themeMode) {
                CoreSettingsScreen()
            }
        }
    }

    @Composable
    private fun CoreSettingsScreen() {
        val settings = remember { prefs.coreSettings(coreId) }
        var port by remember { mutableStateOf(settings.port.toString()) }
        var logLevelIndex by remember {
            mutableStateOf(logLevels.indexOf(settings.logLevel.lowercase()).coerceAtLeast(0))
        }
        var dns by remember { mutableStateOf(settings.dns) }
        var modeIndex by remember {
            mutableStateOf(modes.indexOf(settings.mode.lowercase()).coerceAtLeast(0))
        }
        var customConfig by remember { mutableStateOf(settings.customConfig) }

        val logLevelLabels = stringArrayResource(R.array.log_levels).toList()
        val modeLabels = stringArrayResource(R.array.core_modes).toList()
        val isClash = coreId.lowercase() in setOf("clash", "mihomo")

        ScreenScaffold(
            title = stringResource(R.string.core_settings_title),
            onBack = { finish() }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 28.dp)
            ) {
                Text(
                    text = coreName,
                    style = MaterialTheme.typography.headlineSmall,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(12.dp))

                SectionCard {
                    OutlinedTextField(
                        value = port,
                        onValueChange = { port = it },
                        label = { Text(stringResource(R.string.core_settings_port)) },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Spacer(Modifier.height(10.dp))
                    LabeledDropdown(
                        label = stringResource(R.string.core_settings_log_level),
                        options = logLevelLabels,
                        selectedIndex = logLevelIndex.coerceIn(0, (logLevelLabels.size - 1).coerceAtLeast(0)),
                        onSelect = { logLevelIndex = it }
                    )
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = dns,
                        onValueChange = { dns = it },
                        label = { Text(stringResource(R.string.core_settings_dns)) },
                        singleLine = true,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                    if (isClash) {
                        Spacer(Modifier.height(10.dp))
                        LabeledDropdown(
                            label = stringResource(R.string.core_settings_mode),
                            options = modeLabels,
                            selectedIndex = modeIndex.coerceIn(0, (modeLabels.size - 1).coerceAtLeast(0)),
                            onSelect = { modeIndex = it }
                        )
                    }
                    Spacer(Modifier.height(14.dp))
                    Text(
                        text = stringResource(R.string.core_settings_custom),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    OutlinedTextField(
                        value = customConfig,
                        onValueChange = { customConfig = it },
                        label = { Text(stringResource(R.string.core_settings_custom_hint)) },
                        minLines = 5,
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                Spacer(Modifier.height(20.dp))
                Button(
                    onClick = {
                        val parsedPort = port.trim().toIntOrNull()
                            ?.coerceIn(1024, 65535) ?: 10808
                        prefs.saveCoreSettings(
                            coreId,
                            CoreSettings(
                                port = parsedPort,
                                logLevel = logLevels.getOrElse(logLevelIndex) { "info" },
                                dns = dns.trim(),
                                mode = modes.getOrElse(modeIndex) { "rule" },
                                customConfig = customConfig
                            )
                        )
                        Toast.makeText(this@CoreSettingsActivity, R.string.saved, Toast.LENGTH_SHORT).show()
                        finish()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Text(stringResource(R.string.save))
                }
            }
        }
    }

    companion object {
        const val EXTRA_CORE_ID = "core_id"
        const val EXTRA_CORE_NAME = "core_name"
    }
}
