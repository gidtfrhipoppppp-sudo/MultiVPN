package com.multivpn.app.ui

import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringArrayResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.multivpn.app.R
import com.multivpn.app.core.CoreAdapterRegistry
import com.multivpn.app.data.CoreSettings
import com.multivpn.app.data.PreferenceHelper
import com.multivpn.app.network.ConnectionEntry
import com.multivpn.app.network.ConnectionTrackerHolder
import com.multivpn.app.ui.components.LabeledDropdown
import com.multivpn.app.ui.components.SectionCard
import com.multivpn.app.ui.components.SwitchRow
import com.multivpn.app.ui.components.formatBytes
import com.multivpn.app.ui.theme.LocalAppTheme
import kotlinx.coroutines.delay
import org.json.JSONObject

private const val TUNNEL_TOTAL_LABEL = "Tunnel total"
private val SPLIT_MODES = listOf("off", "bypass", "only")
private val ROUTING_MODES = listOf("rule", "global", "direct")

/**
 * Pro experience tier tools: live core logs, routing/split-tunneling/domain
 * rule editor, manual JSON config editor and detailed connection statistics.
 */
@Composable
fun ProToolsContent(
    logText: String,
    onLog: (String) -> Unit,
    onClearLog: () -> Unit,
    modifier: Modifier = Modifier
) {
    val context = LocalContext.current
    val prefs = remember { PreferenceHelper(context) }
    val tokens = LocalAppTheme.current
    val activeCoreId = remember { prefs.activeCoreId.ifBlank { "sing-box" } }
    val activeAdapter = remember(activeCoreId) { CoreAdapterRegistry.adapterForId(activeCoreId) }
    val activeCoreName = activeAdapter?.displayName ?: activeCoreId

    // Routing / split tunneling state
    var splitModeIndex by remember {
        mutableStateOf(SPLIT_MODES.indexOf(prefs.splitTunnelMode).coerceIn(0, SPLIT_MODES.size - 1))
    }
    var routingModeIndex by remember {
        mutableStateOf(ROUTING_MODES.indexOf(prefs.coreSettings(activeCoreId).mode).coerceIn(0, ROUTING_MODES.size - 1))
    }
    var bypassLan by remember { mutableStateOf(prefs.bypassLan) }
    var domainRules by remember { mutableStateOf(prefs.domainRules) }
    var selectedAppCount by remember {
        mutableStateOf(prefs.perAppPackages.split(",").count { it.trim().isNotEmpty() })
    }

    // Manual config state
    var configText by remember { mutableStateOf(prefs.customConfig) }
    var configError by remember { mutableStateOf<String?>(null) }

    // Detailed connection statistics
    var entries by remember { mutableStateOf<List<ConnectionEntry>>(emptyList()) }
    LaunchedEffect(Unit) {
        while (true) {
            entries = try {
                ConnectionTrackerHolder.tracker.snapshot()
            } catch (e: Exception) {
                emptyList()
            }
            delay(2000L)
        }
    }

    val splitLabels = stringArrayResource(R.array.split_tunnel_modes).toList()
    val routingLabels = stringArrayResource(R.array.core_modes).toList()
    val logScroll = rememberScrollState()
    LaunchedEffect(logText) {
        try {
            logScroll.scrollTo(logScroll.maxValue)
        } catch (_: Exception) {
            // Best-effort auto-scroll.
        }
    }

    Box(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
    ) {
        Column(
            modifier = Modifier
                .align(Alignment.TopCenter)
                .widthIn(max = 960.dp)
                .fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 14.dp)
                .padding(bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(tokens.elementGap)
        ) {
            Text(
                text = stringResource(R.string.pro_tools_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = stringResource(R.string.pro_tools_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // ------------------------------------------------------ live logs
            SectionCard(title = stringResource(R.string.pro_live_logs)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = stringResource(R.string.pro_live_logs_hint),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(
                        onClick = onClearLog,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(stringResource(R.string.pro_clear_logs))
                    }
                }
                Spacer(Modifier.height(6.dp))
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(160.dp)
                        .verticalScroll(logScroll)
                ) {
                    Text(
                        text = if (logText.isBlank()) stringResource(R.string.log_empty) else logText,
                        fontFamily = FontFamily.Monospace,
                        fontSize = tokens.fontSizeMono,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            // ------------------------------------ routing / split / domains
            SectionCard(title = stringResource(R.string.pro_routing_title)) {
                Text(
                    text = stringResource(R.string.pro_routing_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(8.dp))
                LabeledDropdown(
                    label = stringResource(R.string.pro_routing_mode),
                    options = routingLabels,
                    selectedIndex = routingModeIndex.coerceIn(0, (routingLabels.size - 1).coerceAtLeast(0)),
                    onSelect = { routingModeIndex = it }
                )
                Spacer(Modifier.height(8.dp))
                LabeledDropdown(
                    label = stringResource(R.string.settings_split_tunnel),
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
                    OutlinedButton(
                        onClick = {
                            context.startActivity(Intent(context, SplitTunnelActivity::class.java))
                        },
                        shape = RoundedCornerShape(tokens.buttonCorner),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(stringResource(R.string.choose_apps))
                    }
                }
                Spacer(Modifier.height(4.dp))
                SwitchRow(
                    title = stringResource(R.string.setting_bypass_lan),
                    checked = bypassLan,
                    onCheckedChange = { bypassLan = it }
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = domainRules,
                    onValueChange = { domainRules = it },
                    label = { Text(stringResource(R.string.pro_domain_rules)) },
                    placeholder = { Text(stringResource(R.string.pro_domain_rules_hint)) },
                    minLines = 3,
                    shape = RoundedCornerShape(tokens.buttonCorner),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        prefs.splitTunnelMode = SPLIT_MODES.getOrElse(splitModeIndex) { "off" }
                        prefs.bypassLan = bypassLan
                        prefs.domainRules = domainRules
                        val previous = prefs.coreSettings(activeCoreId)
                        prefs.saveCoreSettings(
                            activeCoreId,
                            CoreSettings(
                                port = previous.port,
                                logLevel = previous.logLevel,
                                dns = previous.dns,
                                mode = ROUTING_MODES.getOrElse(routingModeIndex) { "rule" },
                                customConfig = previous.customConfig
                            )
                        )
                        Toast.makeText(context, R.string.settings_saved, Toast.LENGTH_SHORT).show()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = tokens.buttonHeight),
                    shape = RoundedCornerShape(tokens.buttonCorner)
                ) {
                    Text(stringResource(R.string.pro_save_routing))
                }
            }

            // ------------------------------------------- manual JSON config
            SectionCard(title = stringResource(R.string.pro_manual_config_title)) {
                Text(
                    text = stringResource(R.string.pro_manual_config_core, activeCoreName),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(6.dp))
                OutlinedTextField(
                    value = configText,
                    onValueChange = {
                        configText = it
                        configError = null
                    },
                    label = { Text(stringResource(R.string.hint_custom_config)) },
                    supportingText = {
                        val error = configError
                        if (error != null) {
                            Text(error, color = MaterialTheme.colorScheme.error)
                        } else {
                            Text(stringResource(R.string.pro_manual_config_hint))
                        }
                    },
                    isError = configError != null,
                    minLines = 6,
                    shape = RoundedCornerShape(tokens.buttonCorner),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(tokens.elementGap)) {
                    Button(
                        onClick = {
                            val trimmed = configText.trim()
                            val isYamlCore = activeAdapter?.configFormat?.name == "YAML"
                            val validationError = if (trimmed.isNotEmpty() && !isYamlCore) {
                                try {
                                    JSONObject(trimmed)
                                    null
                                } catch (e: Exception) {
                                    e.message ?: "Invalid JSON"
                                }
                            } else {
                                null
                            }
                            if (validationError != null) {
                                configError = validationError
                            } else {
                                configError = null
                                prefs.customConfig = configText
                                onLog("Manual JSON config saved for $activeCoreName")
                                Toast.makeText(context, R.string.settings_saved, Toast.LENGTH_SHORT).show()
                            }
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = tokens.buttonHeight),
                        shape = RoundedCornerShape(tokens.buttonCorner)
                    ) {
                        Text(stringResource(R.string.save), maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    OutlinedButton(
                        onClick = {
                            context.startActivity(
                                Intent(context, CoreSettingsActivity::class.java)
                                    .putExtra(CoreSettingsActivity.EXTRA_CORE_ID, activeCoreId)
                                    .putExtra(CoreSettingsActivity.EXTRA_CORE_NAME, activeCoreName)
                            )
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = tokens.buttonHeight),
                        shape = RoundedCornerShape(tokens.buttonCorner),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            stringResource(R.string.plugin_configure),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // ------------------------------------------ detailed statistics
            SectionCard(title = stringResource(R.string.pro_detailed_stats)) {
                val domainEntries = entries.filter { it.domain != TUNNEL_TOTAL_LABEL }
                val totalsFrom = domainEntries.ifEmpty { entries }
                val totalTx = totalsFrom.sumOf { it.uploadedBytes }
                val totalRx = totalsFrom.sumOf { it.downloadedBytes }
                Text(
                    text = stringResource(
                        R.string.pro_stats_summary,
                        formatBytes(totalTx),
                        formatBytes(totalRx),
                        domainEntries.size
                    ),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurface
                )
                Spacer(Modifier.height(6.dp))
                if (entries.isEmpty()) {
                    Text(
                        text = stringResource(R.string.stats_empty),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                } else {
                    entries.sortedByDescending { it.uploadedBytes + it.downloadedBytes }
                        .take(5)
                        .forEach { entry ->
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = if (entry.domain == TUNNEL_TOTAL_LABEL) {
                                            stringResource(R.string.tunnel_total)
                                        } else {
                                            entry.domain
                                        },
                                        style = MaterialTheme.typography.bodyMedium,
                                        color = MaterialTheme.colorScheme.onSurface,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(
                                        text = stringResource(
                                            R.string.stats_summary_line,
                                            stringResource(R.string.connection_count, entry.connectionCount),
                                            formatBytes(entry.uploadedBytes),
                                            formatBytes(entry.downloadedBytes)
                                        ),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                }
                            }
                        }
                }
                Spacer(Modifier.height(8.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(tokens.elementGap)) {
                    OutlinedButton(
                        onClick = {
                            context.startActivity(Intent(context, ConnectionStatsActivity::class.java))
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = tokens.buttonHeight),
                        shape = RoundedCornerShape(tokens.buttonCorner),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            stringResource(R.string.view_details),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    OutlinedButton(
                        onClick = {
                            ConnectionTrackerHolder.tracker.reset()
                            entries = try {
                                ConnectionTrackerHolder.tracker.snapshot()
                            } catch (e: Exception) {
                                emptyList()
                            }
                            onLog("Connection statistics reset")
                        },
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = tokens.buttonHeight),
                        shape = RoundedCornerShape(tokens.buttonCorner),
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            stringResource(R.string.reset_stats),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                }
            }

            // Keep selected app count fresh when returning from SplitTunnelActivity.
            LaunchedEffect(Unit) {
                selectedAppCount = prefs.perAppPackages.split(",").count { it.trim().isNotEmpty() }
            }
        }
    }
}
