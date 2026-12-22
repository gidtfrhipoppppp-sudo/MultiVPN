@file:OptIn(ExperimentalMaterial3Api::class)

package com.multivpn.app.ui

import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.multivpn.app.R
import com.multivpn.app.data.PreferenceHelper
import com.multivpn.app.network.ConnectionEntry
import com.multivpn.app.network.ConnectionTrackerHolder
import com.multivpn.app.ui.components.ScreenScaffold
import com.multivpn.app.ui.components.SectionCard
import com.multivpn.app.ui.components.formatBytes
import com.multivpn.app.ui.theme.MultiVpnTheme
import com.multivpn.app.ui.theme.rememberThemeMode
import kotlinx.coroutines.delay

class ConnectionStatsActivity : AppCompatActivity() {

    private val prefs by lazy { PreferenceHelper(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val themeMode = rememberThemeMode(prefs)
            MultiVpnTheme(themeMode) {
                StatsScreen(onBack = { finish() })
            }
        }
    }

    @Composable
    private fun StatsScreen(onBack: () -> Unit) {
        var entries by remember { mutableStateOf<List<ConnectionEntry>>(emptyList()) }

        LaunchedEffect(Unit) {
            while (true) {
                entries = try {
                    ConnectionTrackerHolder.tracker.snapshot()
                } catch (e: Exception) {
                    emptyList()
                }
                delay(REFRESH_INTERVAL_MS)
            }
        }

        val domainEntries = entries.filter { it.domain != TUNNEL_TOTAL_LABEL }
        val totalsFrom = domainEntries.ifEmpty { entries }
        val totalTx = totalsFrom.sumOf { it.uploadedBytes }
        val totalRx = totalsFrom.sumOf { it.downloadedBytes }
        val summary = if (entries.isEmpty()) {
            stringResource(R.string.stats_no_data)
        } else {
            val label = if (domainEntries.isNotEmpty()) {
                "${domainEntries.size} ${stringResource(R.string.stats_domains)}"
            } else {
                stringResource(R.string.tunnel_total)
            }
            stringResource(
                R.string.stats_summary_line,
                label,
                formatBytes(totalTx),
                formatBytes(totalRx)
            )
        }

        ScreenScaffold(
            title = stringResource(R.string.connection_stats),
            onBack = onBack,
            actions = {
                TextButton(
                    onClick = {
                        ConnectionTrackerHolder.tracker.reset()
                        entries = try {
                            ConnectionTrackerHolder.tracker.snapshot()
                        } catch (e: Exception) {
                            emptyList()
                        }
                    }
                ) {
                    Text(stringResource(R.string.reset_stats))
                }
            }
        ) { padding ->
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding),
                contentPadding = PaddingValues(horizontal = 20.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    SectionCard(title = stringResource(R.string.connection_summary)) {
                        Text(
                            text = summary,
                            style = MaterialTheme.typography.bodyLarge,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        if (entries.isEmpty()) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = stringResource(R.string.stats_empty),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
                items(entries) { entry ->
                    StatCard(entry)
                }
            }
        }
    }

    @Composable
    private fun StatCard(entry: ConnectionEntry) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(20.dp),
            colors = CardDefaults.cardColors(
                containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
            ),
            border = BorderStroke(
                width = 1.dp,
                color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
            )
        ) {
            Column(modifier = Modifier.padding(14.dp)) {
                Text(
                    text = if (entry.domain == TUNNEL_TOTAL_LABEL) {
                        stringResource(R.string.tunnel_total)
                    } else {
                        entry.domain
                    },
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                    Text(
                        text = "↑ ${formatBytes(entry.uploadedBytes)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = "↓ ${formatBytes(entry.downloadedBytes)}",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.tertiary
                    )
                    Text(
                        text = stringResource(R.string.connection_count, entry.connectionCount),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }

    companion object {
        private const val REFRESH_INTERVAL_MS = 1000L
        private const val TUNNEL_TOTAL_LABEL = "Tunnel total"
    }
}
