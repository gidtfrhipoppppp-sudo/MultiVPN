@file:OptIn(ExperimentalMaterial3Api::class)

package com.multivpn.app.ui

import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Bundle
import androidx.activity.compose.setContent
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.graphics.drawable.toBitmap
import com.multivpn.app.R
import com.multivpn.app.data.PreferenceHelper
import com.multivpn.app.ui.components.ScreenScaffold
import com.multivpn.app.ui.theme.MultiVpnTheme
import com.multivpn.app.ui.theme.rememberThemeMode
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Picks the applications used by split tunneling and saves their package names
 * to [PreferenceHelper.perAppPackages].
 */
class SplitTunnelActivity : AppCompatActivity() {

    private val prefs by lazy { PreferenceHelper(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val themeMode = rememberThemeMode(prefs)
            MultiVpnTheme(themeMode) {
                SplitTunnelScreen(onBack = { finish() })
            }
        }
    }

    data class AppEntry(
        val packageName: String,
        val label: String,
        val icon: Drawable
    )

    @Composable
    private fun SplitTunnelScreen(onBack: () -> Unit) {
        val initialSelected = remember {
            prefs.perAppPackages
                .split(",")
                .map { it.trim() }
                .filter { it.isNotEmpty() }
                .toSet()
        }
        val selected = remember {
            mutableStateListOf<String>().apply { addAll(initialSelected) }
        }
        var allApps by remember { mutableStateOf<List<AppEntry>>(emptyList()) }
        var loading by remember { mutableStateOf(true) }
        var query by remember { mutableStateOf("") }

        LaunchedEffect(Unit) {
            val apps = withContext(Dispatchers.IO) {
                val pm = packageManager
                val found = linkedMapOf<String, AppEntry>()
                try {
                    val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
                    pm.queryIntentActivities(intent, 0).forEach { info ->
                        val pkg = info.activityInfo.packageName
                        if (pkg == packageName || found.containsKey(pkg)) return@forEach
                        found[pkg] = AppEntry(
                            packageName = pkg,
                            label = info.loadLabel(pm).toString(),
                            icon = info.loadIcon(pm)
                        )
                    }
                } catch (e: Exception) {
                    // Fall through to the empty list; the UI shows a hint.
                }

                // Keep selected packages that are not launchable (e.g. services).
                initialSelected.filterNot { found.containsKey(it) }.forEach { pkg ->
                    try {
                        val info = pm.getApplicationInfo(pkg, 0)
                        found[pkg] = AppEntry(
                            packageName = pkg,
                            label = pm.getApplicationLabel(info).toString(),
                            icon = pm.getApplicationIcon(info)
                        )
                    } catch (e: PackageManager.NameNotFoundException) {
                        // App was uninstalled since the list was saved.
                    }
                }
                found.values.sortedBy { it.label.lowercase() }
            }
            allApps = apps
            loading = false
        }

        val filtered = remember(allApps, query) {
            if (query.isBlank()) allApps else allApps.filter {
                it.label.contains(query, ignoreCase = true) ||
                    it.packageName.contains(query, ignoreCase = true)
            }
        }

        ScreenScaffold(
            title = stringResource(R.string.split_tunnel_title),
            onBack = onBack
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .padding(horizontal = 20.dp)
            ) {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    placeholder = { Text(stringResource(R.string.search_apps)) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    singleLine = true,
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(
                        onClick = {
                            filtered.forEach { entry ->
                                if (entry.packageName !in selected) selected.add(entry.packageName)
                            }
                        }
                    ) {
                        Text(stringResource(R.string.select_all))
                    }
                    TextButton(onClick = { selected.clear() }) {
                        Text(stringResource(R.string.clear_selection))
                    }
                    Spacer(Modifier.weight(1f))
                    Text(
                        text = stringResource(R.string.apps_selected, selected.size),
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                when {
                    loading -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                                CircularProgressIndicator()
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    text = stringResource(R.string.apps_loading),
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }
                    }
                    filtered.isEmpty() -> {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                text = stringResource(R.string.apps_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    else -> {
                        LazyColumn(modifier = Modifier.weight(1f)) {
                            items(filtered, key = { it.packageName }) { entry ->
                                AppRow(
                                    entry = entry,
                                    checked = entry.packageName in selected,
                                    onToggle = { checked ->
                                        if (checked) {
                                            if (entry.packageName !in selected) selected.add(entry.packageName)
                                        } else {
                                            selected.remove(entry.packageName)
                                        }
                                    }
                                )
                            }
                        }
                    }
                }

                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        prefs.perAppPackages = selected.joinToString(",")
                        setResult(RESULT_OK)
                        finish()
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(52.dp),
                    shape = RoundedCornerShape(18.dp)
                ) {
                    Text(stringResource(R.string.save_selection))
                }
                Spacer(Modifier.height(12.dp))
            }
        }
    }

    @Composable
    private fun AppRow(
        entry: AppEntry,
        checked: Boolean,
        onToggle: (Boolean) -> Unit
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .clickable { onToggle(!checked) }
                .padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            val bitmap = remember(entry.icon) {
                runCatching { entry.icon.toBitmap(96, 96).asImageBitmap() }.getOrNull()
            }
            if (bitmap != null) {
                Image(
                    bitmap = bitmap,
                    contentDescription = null,
                    modifier = Modifier
                        .size(40.dp)
                        .clip(RoundedCornerShape(10.dp))
                )
            } else {
                Box(
                    modifier = Modifier
                        .size(40.dp)
                        .background(
                            MaterialTheme.colorScheme.secondaryContainer,
                            RoundedCornerShape(10.dp)
                        )
                )
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp)
            ) {
                Text(
                    text = entry.label,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = entry.packageName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Checkbox(checked = checked, onCheckedChange = onToggle)
        }
    }
}
