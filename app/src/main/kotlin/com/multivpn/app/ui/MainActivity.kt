@file:OptIn(ExperimentalMaterial3Api::class)

package com.multivpn.app.ui

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.net.Uri
import android.net.VpnService
import android.os.Build
import android.os.Bundle
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.multivpn.app.R
import com.multivpn.app.config.ProfileProtocol
import com.multivpn.app.config.ProfileStore
import com.multivpn.app.data.PreferenceHelper
import com.multivpn.app.network.ConnectionTrackerHolder
import com.multivpn.app.plugin.CoreState
import com.multivpn.app.plugin.CoreStatus
import com.multivpn.app.plugin.ExtensionStoreRepository
import com.multivpn.app.plugin.PluginCore
import com.multivpn.app.plugin.PluginManager
import com.multivpn.app.plugin.ServerBinaryException
import com.multivpn.app.ui.components.SectionCard
import com.multivpn.app.ui.components.StatusTone
import com.multivpn.app.ui.components.SwitchRow
import com.multivpn.app.ui.components.statusToneColor
import com.multivpn.app.ui.theme.MultiVpnTheme
import com.multivpn.app.ui.theme.rememberThemeMode
import com.multivpn.app.vpn.MultiVpnService
import com.multivpn.app.vpn.VpnState
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.delay
import timber.log.Timber
import java.util.concurrent.Executors
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow

/**
 * Main screen, built with Jetpack Compose and Material You theming.
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private val executor = Executors.newSingleThreadExecutor()
    private val pluginManager by lazy { PluginManager(filesDir) }
    private val storeRepository by lazy { ExtensionStoreRepository(applicationContext, pluginManager) }
    private val prefs by lazy { PreferenceHelper(this) }

    private var vpnActive by mutableStateOf(false)
    private var statusTitle by mutableStateOf("")
    private var statusDetail by mutableStateOf("")
    private var statusTone by mutableStateOf(StatusTone.NEUTRAL)
    private var logText by mutableStateOf("")
    private var coreStatuses by mutableStateOf<List<CoreStatus>>(emptyList())
    private var activeCoreId by mutableStateOf("")
    private var storeSyncing by mutableStateOf(false)
    private var storeStatus by mutableStateOf("")
    private var profileName by mutableStateOf("")
    private var profileDetail by mutableStateOf("")
    private var autoConnect by mutableStateOf(false)
    private var killSwitch by mutableStateOf(false)
    private var showNoCoreDialog by mutableStateOf(false)
    private var showServerBinaryDialog by mutableStateOf(false)

    private var vpnStateReceiverRegistered = false
    private var pendingCoreName: String? = null
    private var vpnBinaryPath: String? = null
    private var vpnCoreId: String? = null

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == RESULT_OK && vpnBinaryPath != null) {
            startVpnService(vpnBinaryPath!!, vpnCoreId)
        } else {
            appendLog("VPN permission denied")
            updateStatus(
                R.string.vpn_disconnected,
                getString(R.string.status_detail_idle),
                StatusTone.NEUTRAL
            )
        }
        vpnBinaryPath = null
        vpnCoreId = null
        pendingCoreName = null
    }

    private val vpnStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            if (intent?.action != VpnState.ACTION) return
            applyVpnState(
                intent.getStringExtra(VpnState.EXTRA_STATE) ?: VpnState.DISCONNECTED,
                intent.getStringExtra(VpnState.EXTRA_DETAIL).orEmpty()
            )
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        if (!prefs.oobeCompleted) {
            startActivity(Intent(this, OobeActivity::class.java))
            finish()
            return
        }

        statusTitle = getString(R.string.vpn_disconnected)
        statusDetail = getString(R.string.status_detail_idle)
        autoConnect = prefs.autoConnect
        killSwitch = prefs.killSwitch
        activeCoreId = prefs.activeCoreId
        refreshProfileCard()
        registerVpnStateReceiver()
        applyVpnState(VpnState.state, VpnState.detail)
        requestNotificationPermissionIfNeeded()

        setContent {
            val themeMode = rememberThemeMode(prefs)
            MultiVpnTheme(themeMode) {
                MainContent()
            }
        }
        loadStore()
    }

    @Composable
    private fun MainContent() {
        var showStatusDialog by remember { mutableStateOf(false) }
        val pickBinaryLauncher = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri: Uri? ->
            if (uri != null) installCustomBinary(uri)
        }

        Scaffold(containerColor = MaterialTheme.colorScheme.background) { innerPadding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(innerPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(bottom = 32.dp)
            ) {
                MainHeader(
                    onOpenSettings = {
                        startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
                    }
                )

                Column(modifier = Modifier.padding(horizontal = 20.dp)) {
                    // Connection card
                    SectionCard {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            val toneColor = statusToneColor(statusTone)
                            Box(
                                modifier = Modifier
                                    .size(10.dp)
                                    .background(toneColor, CircleShape)
                            )
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = statusTitle,
                                style = MaterialTheme.typography.titleLarge,
                                fontWeight = FontWeight.SemiBold,
                                color = toneColor
                            )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = statusDetail,
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                        val isLong = statusDetail.length > 110 || statusDetail.count { it == '\n' } >= 3
                        if (isLong) {
                            TextButton(
                                onClick = { showStatusDialog = true },
                                contentPadding = PaddingValues(horizontal = 0.dp, vertical = 4.dp)
                            ) {
                                Text(stringResource(R.string.status_details))
                            }
                        }
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { toggleVpnState() },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(56.dp),
                            shape = RoundedCornerShape(20.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = if (vpnActive) {
                                    MaterialTheme.colorScheme.error
                                } else {
                                    MaterialTheme.colorScheme.primary
                                },
                                contentColor = if (vpnActive) {
                                    MaterialTheme.colorScheme.onError
                                } else {
                                    MaterialTheme.colorScheme.onPrimary
                                }
                            )
                        ) {
                            Icon(Icons.Default.Lock, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text(
                                text = stringResource(
                                    if (vpnActive) R.string.disconnect else R.string.connect
                                ),
                                style = MaterialTheme.typography.titleMedium
                            )
                        }
                        Spacer(Modifier.height(10.dp))
                        OutlinedButton(
                            onClick = {
                                startActivity(Intent(this@MainActivity, ConnectionStatsActivity::class.java))
                            },
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text(stringResource(R.string.connections))
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Profile card
                    SectionCard(title = stringResource(R.string.config_section_title)) {
                        Text(
                            text = profileName,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Spacer(Modifier.height(3.dp))
                        Text(
                            text = profileDetail,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = {
                                    startActivity(Intent(this@MainActivity, ProfilesActivity::class.java))
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Text(stringResource(R.string.profiles))
                            }
                            Button(
                                onClick = {
                                    startActivity(
                                        Intent(this@MainActivity, ProfilesActivity::class.java)
                                            .putExtra(ProfilesActivity.EXTRA_SHOW_IMPORT, true)
                                    )
                                },
                                modifier = Modifier
                                    .weight(1f)
                                    .height(48.dp),
                                shape = RoundedCornerShape(16.dp)
                            ) {
                                Text(stringResource(R.string.import_config))
                            }
                        }
                    }

                    Spacer(Modifier.height(14.dp))

                    // Real traffic graph
                    SectionCard(title = stringResource(R.string.tunnel_activity)) {
                        TrafficChart(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(176.dp)
                        )
                    }

                    Spacer(Modifier.height(22.dp))

                    // Extension store (repository store/ folder)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = stringResource(R.string.extension_store_title),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.SemiBold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.extension_store_subtitle),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        TextButton(
                            onClick = { loadStore() },
                            enabled = !storeSyncing
                        ) {
                            if (storeSyncing) {
                                CircularProgressIndicator(
                                    modifier = Modifier.size(16.dp),
                                    strokeWidth = 2.dp
                                )
                            } else {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                            }
                            Spacer(Modifier.width(6.dp))
                            Text(
                                stringResource(
                                    if (storeSyncing) R.string.extension_store_syncing
                                    else R.string.extension_store_sync
                                )
                            )
                        }
                    }
                    if (storeStatus.isNotBlank()) {
                        Text(
                            text = storeStatus,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 2.dp, bottom = 8.dp)
                        )
                    }
                    if (coreStatuses.isEmpty()) {
                        Text(
                            text = stringResource(R.string.plugin_placeholder),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 8.dp)
                        )
                    }
                    coreStatuses.forEach { status ->
                        CoreCard(
                            status = status,
                            selected = activeCoreId.equals(status.core.id, ignoreCase = true),
                            onDownload = { downloadCore(status.core) },
                            onConfigure = { openCoreSettings(status.core) },
                            onSelect = { selectCore(status.core) }
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                    OutlinedButton(
                        onClick = { pickBinaryLauncher.launch(arrayOf("*/*")) },
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(48.dp),
                        shape = RoundedCornerShape(16.dp)
                    ) {
                        Icon(Icons.Default.Add, contentDescription = null)
                        Spacer(Modifier.width(8.dp))
                        Text(stringResource(R.string.add_custom_plugin))
                    }

                    Spacer(Modifier.height(14.dp))

                    // Quick options
                    SectionCard(title = stringResource(R.string.quick_options)) {
                        SwitchRow(
                            title = stringResource(R.string.setting_auto_connect),
                            checked = autoConnect,
                            onCheckedChange = { checked ->
                                autoConnect = checked
                                prefs.autoConnect = checked
                                Timber.d("Auto-connect set to $checked")
                            }
                        )
                        SwitchRow(
                            title = stringResource(R.string.setting_kill_switch),
                            checked = killSwitch,
                            onCheckedChange = { checked ->
                                killSwitch = checked
                                prefs.killSwitch = checked
                                Timber.d("Kill switch set to $checked")
                            }
                        )
                    }

                    Spacer(Modifier.height(14.dp))

                    // Log card
                    SectionCard(title = stringResource(R.string.log_title)) {
                        val logScroll = rememberScrollState()
                        LaunchedEffect(logText) {
                            try {
                                logScroll.scrollTo(logScroll.maxValue)
                            } catch (_: Exception) {
                                // Best-effort auto-scroll.
                            }
                        }
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(130.dp)
                                .verticalScroll(logScroll)
                        ) {
                            Text(
                                text = if (logText.isBlank()) {
                                    stringResource(R.string.log_empty)
                                } else {
                                    logText
                                },
                                fontFamily = FontFamily.Monospace,
                                fontSize = 12.sp,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }
        }

        if (showNoCoreDialog) {
            AlertDialog(
                onDismissRequest = { showNoCoreDialog = false },
                title = { Text(stringResource(R.string.dialog_no_core_title)) },
                text = { Text(stringResource(R.string.dialog_no_core_message)) },
                confirmButton = {
                    TextButton(onClick = { showNoCoreDialog = false }) {
                        Text(stringResource(R.string.ok))
                    }
                }
            )
        }
        if (showStatusDialog) {
            AlertDialog(
                onDismissRequest = { showStatusDialog = false },
                title = { Text(stringResource(R.string.status_details_title)) },
                text = { Text(statusDetail) },
                confirmButton = {
                    TextButton(onClick = { showStatusDialog = false }) {
                        Text(stringResource(R.string.ok))
                    }
                }
            )
        }
        if (showServerBinaryDialog) {
            AlertDialog(
                onDismissRequest = { showServerBinaryDialog = false },
                title = { Text(stringResource(R.string.server_binary_title)) },
                text = { Text(stringResource(R.string.server_binary_message)) },
                confirmButton = {
                    TextButton(onClick = { showServerBinaryDialog = false }) {
                        Text(stringResource(R.string.ok))
                    }
                }
            )
        }
    }

    @Composable
    private fun MainHeader(onOpenSettings: () -> Unit) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(start = 20.dp, end = 12.dp, top = 14.dp, bottom = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(46.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.ic_shield),
                        contentDescription = stringResource(R.string.app_name),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(26.dp)
                    )
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(start = 12.dp)
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = stringResource(R.string.app_tagline),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            IconButton(onClick = onOpenSettings) {
                Icon(
                    imageVector = Icons.Default.Settings,
                    contentDescription = stringResource(R.string.settings)
                )
            }
        }
    }

    @Composable
    private fun CoreCard(
        status: CoreStatus,
        selected: Boolean,
        onDownload: () -> Unit,
        onConfigure: () -> Unit,
        onSelect: () -> Unit
    ) {
        val core = status.core
        val installed = status.state == CoreState.INSTALLED || status.state == CoreState.ENABLED
        val updateAvailable = installed &&
            core.version.isNotBlank() &&
            (status.installedVersion.isNullOrBlank() || status.installedVersion != core.version)
        val busy = status.state == CoreState.DOWNLOADING || status.state == CoreState.INSTALLING

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onSelect),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (selected) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                }
            ),
            border = BorderStroke(
                width = if (selected) 2.dp else 1.dp,
                color = if (selected) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                }
            )
        ) {
            Column(modifier = Modifier.padding(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(42.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Text(
                                text = core.displayName.trim().firstOrNull()?.uppercase() ?: "?",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onPrimaryContainer
                            )
                        }
                    }
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .padding(horizontal = 12.dp)
                    ) {
                        Text(
                            text = "${core.displayName} ${core.version}".trim(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) {
                                MaterialTheme.colorScheme.onSecondaryContainer
                            } else {
                                MaterialTheme.colorScheme.onSurface
                            }
                        )
                        if (core.architecture.isNotBlank()) {
                            Text(
                                text = core.architecture,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    if (selected) {
                        Surface(
                            shape = RoundedCornerShape(50),
                            color = MaterialTheme.colorScheme.primary
                        ) {
                            Text(
                                text = stringResource(R.string.plugin_selected),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    text = core.description.ifBlank { core.architecture },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = coreStateLabel(status.state),
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (updateAvailable) {
                            Text(
                                text = stringResource(R.string.update_available),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.tertiary,
                                fontWeight = FontWeight.SemiBold
                            )
                        }
                    }
                    if (installed) {
                        TextButton(
                            onClick = onConfigure,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                        ) {
                            Text(stringResource(R.string.plugin_configure))
                        }
                        Spacer(Modifier.width(4.dp))
                    }
                    Button(
                        onClick = onDownload,
                        enabled = !busy,
                        shape = RoundedCornerShape(14.dp),
                        contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                    ) {
                        Text(
                            text = stringResource(
                                when {
                                    busy -> R.string.plugin_state_downloading
                                    updateAvailable -> R.string.action_update
                                    installed -> R.string.action_reinstall
                                    else -> R.string.action_download
                                }
                            )
                        )
                    }
                }
            }
        }
    }

    @Composable
    private fun coreStateLabel(state: CoreState): String = stringResource(
        when (state) {
            CoreState.NOT_INSTALLED -> R.string.plugin_state_not_installed
            CoreState.DOWNLOADING -> R.string.plugin_state_downloading
            CoreState.INSTALLING -> R.string.plugin_state_installing
            CoreState.INSTALLED -> R.string.plugin_state_installed
            CoreState.ENABLED -> R.string.plugin_state_enabled
            CoreState.ERROR -> R.string.plugin_state_error
        }
    )

    @Composable
    private fun TrafficChart(modifier: Modifier = Modifier) {
        val downSamples = remember { mutableStateListOf<Float>() }
        val upSamples = remember { mutableStateListOf<Float>() }
        var currentDown by remember { mutableStateOf(0f) }
        var currentUp by remember { mutableStateOf(0f) }
        var scaleMax by remember { mutableStateOf(1024f) }

        LaunchedEffect(Unit) {
            var lastTx = -1L
            var lastRx = -1L
            var lastTime = 0L
            while (true) {
                val now = System.currentTimeMillis()
                val totals = try {
                    ConnectionTrackerHolder.tracker.currentTotals()
                } catch (e: Exception) {
                    null
                }
                if (totals == null) {
                    lastTx = -1L
                    lastRx = -1L
                    lastTime = now
                    currentDown = 0f
                    currentUp = 0f
                    pushSample(downSamples, 0f)
                    pushSample(upSamples, 0f)
                } else {
                    val (tx, rx) = totals
                    if (lastTx < 0L || lastRx < 0L || tx < lastTx || rx < lastRx || lastTime == 0L) {
                        lastTx = tx
                        lastRx = rx
                        lastTime = now
                        currentDown = 0f
                        currentUp = 0f
                        pushSample(downSamples, 0f)
                        pushSample(upSamples, 0f)
                    } else {
                        val dt = ((now - lastTime).coerceAtLeast(100L)) / 1000f
                        currentDown = ((rx - lastRx) / dt).coerceAtLeast(0f)
                        currentUp = ((tx - lastTx) / dt).coerceAtLeast(0f)
                        lastTx = tx
                        lastRx = rx
                        lastTime = now
                        pushSample(downSamples, currentDown)
                        pushSample(upSamples, currentUp)
                    }
                }
                val observed = max(
                    downSamples.maxOrNull() ?: 0f,
                    upSamples.maxOrNull() ?: 0f
                )
                scaleMax = niceCeil(max(observed, 1024f))
                delay(500L)
            }
        }

        val surfaceColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f)
        val gridColor = MaterialTheme.colorScheme.outlineVariant
        val downColor = MaterialTheme.colorScheme.primary
        val upColor = MaterialTheme.colorScheme.tertiary
        val labelColor = MaterialTheme.colorScheme.onSurfaceVariant
        val idleLabel = stringResource(R.string.graph_idle)

        Canvas(modifier = modifier) {
            val w = size.width
            val h = size.height
            if (w <= 0f || h <= 0f) return@Canvas

            drawRoundRect(
                color = surfaceColor,
                cornerRadius = CornerRadius(20.dp.toPx(), 20.dp.toPx())
            )

            val padLeft = 14.dp.toPx()
            val padRight = 14.dp.toPx()
            val padTop = 38.dp.toPx()
            val padBottom = 22.dp.toPx()
            val left = padLeft
            val right = w - padRight
            val top = padTop
            val bottom = h - padBottom
            val chartWidth = right - left
            val chartHeight = bottom - top

            for (i in 0..4) {
                val y = top + chartHeight * i / 4f
                drawLine(
                    color = gridColor,
                    start = Offset(left, y),
                    end = Offset(right, y),
                    strokeWidth = 1.dp.toPx()
                )
            }
            for (i in 0..6) {
                val x = left + chartWidth * i / 6f
                drawLine(
                    color = gridColor,
                    start = Offset(x, top),
                    end = Offset(x, bottom),
                    strokeWidth = 1.dp.toPx()
                )
            }

            val native = drawContext.canvas.nativeCanvas
            val labelSize = 12.sp.toPx()
            val smallSize = 10.5.sp.toPx()
            val downPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = downColor.toArgb()
                textSize = labelSize
            }
            val upPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = upColor.toArgb()
                textSize = labelSize
            }
            val mutedPaint = android.graphics.Paint(android.graphics.Paint.ANTI_ALIAS_FLAG).apply {
                color = labelColor.toArgb()
                textSize = smallSize
            }

            val downText = "↓ ${formatSpeed(currentDown)}"
            val upText = "↑ ${formatSpeed(currentUp)}"
            native.drawText(downText, left, 22.dp.toPx(), downPaint)
            val downWidth = downPaint.measureText(downText)
            native.drawText(upText, left + downWidth + 14.dp.toPx(), 22.dp.toPx(), upPaint)
            val scaleText = formatSpeed(scaleMax)
            native.drawText(scaleText, right - mutedPaint.measureText(scaleText), 22.dp.toPx(), mutedPaint)

            if (downSamples.size < 2) {
                val idleWidth = mutedPaint.measureText(idleLabel)
                native.drawText(idleLabel, (w - idleWidth) / 2f, (top + bottom) / 2f, mutedPaint)
                return@Canvas
            }

            fun valueToY(value: Float): Float =
                bottom - (value / scaleMax).coerceIn(0f, 1f) * chartHeight

            fun buildLine(samples: List<Float>): Path {
                val path = Path()
                val step = chartWidth / (MAX_SAMPLES - 1).toFloat()
                val startIndex = MAX_SAMPLES - samples.size
                var prevX = left
                var prevY = bottom
                samples.forEachIndexed { index, value ->
                    val x = left + (startIndex + index) * step
                    val y = valueToY(value)
                    if (index == 0) {
                        path.moveTo(x, y)
                    } else {
                        val midX = (prevX + x) / 2f
                        path.cubicTo(midX, prevY, midX, y, x, y)
                    }
                    prevX = x
                    prevY = y
                }
                return path
            }

            fun areaPath(line: Path, samples: List<Float>): Path {
                val area = Path()
                area.addPath(line)
                val step = chartWidth / (MAX_SAMPLES - 1).toFloat()
                val startIndex = MAX_SAMPLES - samples.size
                area.lineTo(left + (startIndex + samples.size - 1) * step, bottom)
                area.lineTo(left + startIndex * step, bottom)
                area.close()
                return area
            }

            val downPath = buildLine(downSamples)
            val upPath = buildLine(upSamples)
            drawPath(
                path = areaPath(upPath, upSamples),
                brush = Brush.verticalGradient(
                    colors = listOf(upColor.copy(alpha = 0.28f), Color.Transparent),
                    startY = top,
                    endY = bottom
                )
            )
            drawPath(
                path = areaPath(downPath, downSamples),
                brush = Brush.verticalGradient(
                    colors = listOf(downColor.copy(alpha = 0.32f), Color.Transparent),
                    startY = top,
                    endY = bottom
                )
            )
            val lineStroke = Stroke(
                width = 2.4.dp.toPx(),
                cap = StrokeCap.Round,
                join = StrokeJoin.Round
            )
            drawPath(path = upPath, color = upColor, style = lineStroke)
            drawPath(path = downPath, color = downColor, style = lineStroke)

            drawCircle(
                color = upColor,
                radius = 3.2.dp.toPx(),
                center = Offset(right, valueToY(upSamples.last()))
            )
            drawCircle(
                color = downColor,
                radius = 3.2.dp.toPx(),
                center = Offset(right, valueToY(downSamples.last()))
            )

            val allZero = downSamples.all { it == 0f } && upSamples.all { it == 0f }
            if (allZero) {
                val idleWidth = mutedPaint.measureText(idleLabel)
                native.drawText(idleLabel, (w - idleWidth) / 2f, (top + bottom) / 2f, mutedPaint)
            }
        }
    }

    // ------------------------------------------------------------ store sync

    private fun loadStore() {
        if (storeSyncing) return
        storeSyncing = true
        storeStatus = getString(R.string.extension_store_syncing)

        executor.execute {
            val local = try {
                storeRepository.loadLocal()
            } catch (e: Exception) {
                Timber.w(e, "Failed to load local store")
                emptyList()
            }
            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                syncStatuses()
                if (local.isNotEmpty()) {
                    appendLog(getString(R.string.extension_store_local_loaded, local.size))
                }
            }
            try {
                val result = storeRepository.syncFromRepo()
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    storeSyncing = false
                    syncStatuses()
                    storeStatus = if (result.updatedFiles > 0) {
                        getString(R.string.extension_store_updated, result.cores.size, result.updatedFiles)
                    } else {
                        getString(R.string.extension_store_up_to_date, result.cores.size)
                    }
                    appendLog(storeStatus)
                }
            } catch (e: Exception) {
                Timber.w(e, "Extension store sync failed")
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    storeSyncing = false
                    syncStatuses()
                    val message = e.message ?: e.javaClass.simpleName
                    storeStatus = if (storeRepository.cachedCores().isEmpty()) {
                        getString(R.string.extension_store_error, message)
                    } else {
                        getString(R.string.extension_store_up_to_date, storeRepository.cachedCores().size)
                    }
                    appendLog(storeStatus)
                }
            }
        }
    }

    private fun syncStatuses() {
        var active = prefs.activeCoreId
        val statuses = try {
            storeRepository.statuses()
        } catch (e: Exception) {
            Timber.w(e, "Failed to read core statuses")
            emptyList()
        }
        if (active.isBlank()) {
            val firstInstalled = statuses.firstOrNull {
                it.state == CoreState.INSTALLED && !it.binaryPath.isNullOrEmpty()
            }
            if (firstInstalled != null) {
                active = firstInstalled.core.id
                prefs.activeCoreId = active
            }
        }
        activeCoreId = active
        coreStatuses = statuses
    }

    // ------------------------------------------------------------ core actions

    private fun downloadCore(core: PluginCore) {
        appendLog("Downloading ${core.displayName} ${core.version}...")
        coreStatuses = coreStatuses.map {
            if (it.core.id == core.id) it.copy(state = CoreState.DOWNLOADING) else it
        }

        executor.execute {
            try {
                pluginManager.downloadAndInstall(
                    context = this,
                    core = core,
                    onProgress = { line -> runOnUiThread { appendLog(line) } },
                    onComplete = { result ->
                        runOnUiThread {
                            if (isFinishing || isDestroyed) return@runOnUiThread
                            result.onSuccess { path ->
                                appendLog("${core.displayName} ready: $path")
                                if (prefs.activeCoreId.isBlank()) prefs.activeCoreId = core.id
                            }.onFailure { error ->
                                appendLog("Install failed for ${core.displayName}: ${error.message}")
                            }
                            syncStatuses()
                        }
                    }
                )
            } catch (e: Exception) {
                Timber.e(e, "Download failed for ${core.displayName}")
                runOnUiThread {
                    if (isFinishing || isDestroyed) return@runOnUiThread
                    appendLog("Download failed for ${core.displayName}: ${e.message}")
                    syncStatuses()
                }
            }
        }
    }

    private fun installCustomBinary(uri: Uri) {
        val sourceName = uri.lastPathSegment ?: uri.toString()
        val displayName = sourceName.substringAfterLast('/').ifBlank { "Custom core" }
        val binaryName = displayName
            .removeSuffix(".gz")
            .removeSuffix(".tar")
            .removeSuffix(".zip")
            .substringBeforeLast('.', displayName)
            .ifBlank { displayName }
        val id = "custom-" + System.currentTimeMillis()

        appendLog("Installing custom plugin: $displayName")
        executor.execute {
            val result = try {
                contentResolver.openInputStream(uri)?.use { stream ->
                    pluginManager.installCustomBinary(
                        id = id,
                        displayName = displayName,
                        binaryName = binaryName,
                        sourceName = sourceName,
                        input = stream,
                        onProgress = { line -> runOnUiThread { appendLog(line) } }
                    )
                } ?: Result.failure(java.io.IOException("Could not open selected file"))
            } catch (e: Exception) {
                Result.failure<String>(e)
            }

            runOnUiThread {
                if (isFinishing || isDestroyed) return@runOnUiThread
                result.onSuccess { path ->
                    appendLog("$displayName installed: $path")
                }.onFailure { error ->
                    if (error is ServerBinaryException) {
                        showServerBinaryDialog = true
                        appendLog("Rejected: ${error.message}")
                    } else {
                        appendLog("Install failed: ${error.message}")
                    }
                }
                syncStatuses()
            }
        }
    }

    private fun selectCore(core: PluginCore) {
        prefs.activeCoreId = core.id
        syncStatuses()
        appendLog("Active core: ${core.displayName}")
    }

    private fun openCoreSettings(core: PluginCore) {
        startActivity(
            Intent(this, CoreSettingsActivity::class.java)
                .putExtra(CoreSettingsActivity.EXTRA_CORE_ID, core.id)
                .putExtra(CoreSettingsActivity.EXTRA_CORE_NAME, core.displayName)
        )
    }

    // ------------------------------------------------------------ VPN actions

    private fun toggleVpnState() {
        if (vpnActive) {
            stopVpn()
            return
        }

        val statuses = storeRepository.statuses()
        val activeCoreIdPref = prefs.activeCoreId
        val isUsable: (CoreStatus) -> Boolean = {
            it.state == CoreState.INSTALLED && !it.binaryPath.isNullOrEmpty()
        }
        val preferredIds = listOf("sing-box", "xray", "clash")
        val installed = statuses.firstOrNull {
            activeCoreIdPref.isNotBlank() &&
                it.core.id.equals(activeCoreIdPref, ignoreCase = true) &&
                isUsable(it)
        } ?: preferredIds.firstNotNullOfOrNull { preferredId ->
            statuses.firstOrNull {
                it.core.id.equals(preferredId, ignoreCase = true) && isUsable(it)
            }
        } ?: statuses.firstOrNull { isUsable(it) }
        if (installed == null) {
            appendLog("No core installed. Download a core (sing-box/Xray/Clash) first.")
            showNoCoreDialog = true
            return
        }

        pendingCoreName = installed.core.displayName
        val binaryPath = installed.binaryPath!!
        val coreId = inferCoreId(installed.core)
        appendLog("Starting ${installed.core.displayName} ($coreId)...")

        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            vpnBinaryPath = binaryPath
            vpnCoreId = coreId
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            startVpnService(binaryPath, coreId)
        }
    }

    private fun inferCoreId(core: PluginCore): String {
        val id = core.id.lowercase()
        if (id in setOf("sing-box", "xray", "clash", "mihomo")) return id
        val haystack = "${core.binaryName} ${core.displayName}".lowercase()
        return when {
            haystack.contains("mihomo") || haystack.contains("clash") -> "clash"
            haystack.contains("xray") -> "xray"
            else -> "sing-box"
        }
    }

    private fun startVpnService(binaryPath: String, coreId: String?) {
        val serviceIntent = Intent(this, MultiVpnService::class.java).apply {
            action = MultiVpnService.ACTION_CONNECT
            putExtra(MultiVpnService.EXTRA_BINARY_PATH, binaryPath)
            putExtra(MultiVpnService.EXTRA_CORE_ID, coreId)
        }
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(serviceIntent)
        } else {
            startService(serviceIntent)
        }
        vpnActive = true
        updateStatus(
            R.string.status_connecting,
            pendingCoreName?.let { getString(R.string.status_detail_core, it) }
                ?: getString(R.string.status_detail_idle),
            StatusTone.CONNECTING
        )
        appendLog("VPN service started")
    }

    private fun stopVpn() {
        val serviceIntent = Intent(this, MultiVpnService::class.java).apply {
            action = MultiVpnService.ACTION_DISCONNECT
        }
        startService(serviceIntent)
        vpnActive = false
        pendingCoreName = null
        updateStatus(
            R.string.vpn_disconnected,
            getString(R.string.status_detail_idle),
            StatusTone.NEUTRAL
        )
        appendLog("VPN service stopped")
    }

    private fun updateStatus(labelRes: Int, detail: String, tone: StatusTone) {
        statusTitle = getString(labelRes)
        statusDetail = detail
        statusTone = tone
    }

    private fun registerVpnStateReceiver() {
        if (vpnStateReceiverRegistered) return
        androidx.core.content.ContextCompat.registerReceiver(
            this,
            vpnStateReceiver,
            IntentFilter(VpnState.ACTION),
            androidx.core.content.ContextCompat.RECEIVER_NOT_EXPORTED
        )
        vpnStateReceiverRegistered = true
    }

    private fun applyVpnState(state: String, detail: String) {
        when (state) {
            VpnState.CONNECTED -> {
                vpnActive = true
                updateStatus(
                    R.string.vpn_connected,
                    detail.ifBlank { getString(R.string.status_detail_idle) },
                    StatusTone.CONNECTED
                )
            }
            VpnState.CONNECTING -> {
                vpnActive = true
                updateStatus(
                    R.string.status_connecting,
                    detail.ifBlank { getString(R.string.status_detail_idle) },
                    StatusTone.CONNECTING
                )
            }
            VpnState.ERROR -> {
                vpnActive = false
                updateStatus(
                    R.string.vpn_disconnected,
                    detail.ifBlank { getString(R.string.status_detail_idle) },
                    StatusTone.ERROR
                )
            }
            else -> {
                vpnActive = false
                updateStatus(
                    R.string.vpn_disconnected,
                    getString(R.string.status_detail_idle),
                    StatusTone.NEUTRAL
                )
            }
        }
    }

    private fun refreshProfileCard() {
        val profile = ProfileStore(this).activeProfile()
        if (profile == null) {
            profileName = getString(R.string.config_none)
            profileDetail = getString(R.string.config_none_hint)
        } else {
            profileName = profile.name
            profileDetail = if (profile.protocol == ProfileProtocol.RAW) {
                getString(R.string.profile_raw_detail, rawConfigFormat(profile.rawConfig))
            } else {
                "${profile.protocol.id.uppercase()} • ${profile.endpoint}"
            }
        }
    }

    private fun rawConfigFormat(raw: String): String =
        if (raw.trimStart().startsWith("{")) "JSON" else "YAML"

    private fun appendLog(message: String) {
        val combined = if (logText.isEmpty()) message else "$logText\n$message"
        logText = if (combined.length > MAX_LOG_CHARS) combined.takeLast(MAX_LOG_CHARS) else combined
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(
                arrayOf(Manifest.permission.POST_NOTIFICATIONS),
                REQ_NOTIFICATION_PERMISSION
            )
        }
    }

    override fun onResume() {
        super.onResume()
        if (prefs.oobeCompleted) {
            refreshProfileCard()
            syncStatuses()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        if (vpnStateReceiverRegistered) {
            unregisterReceiver(vpnStateReceiver)
            vpnStateReceiverRegistered = false
        }
        if (vpnActive && isFinishing) stopVpn()
        executor.shutdownNow()
        Timber.d("MainActivity destroyed")
    }

    private fun pushSample(samples: MutableList<Float>, value: Float) {
        samples.add(value)
        while (samples.size > MAX_SAMPLES) samples.removeAt(0)
    }

    private fun niceCeil(value: Float): Float {
        if (value <= 0f) return 1f
        val exponent = log10(value.toDouble()).toInt()
        val base = 10.0.pow(exponent)
        val fraction = value / base
        val nice = when {
            fraction <= 1.0 -> 1.0
            fraction <= 2.0 -> 2.0
            fraction <= 5.0 -> 5.0
            else -> 10.0
        }
        return (nice * base).toFloat()
    }

    private fun formatSpeed(bytesPerSec: Float): String {
        val value = bytesPerSec.toDouble()
        return when {
            value < 1024 -> "${value.toInt()} B/s"
            value < 1024 * 1024 -> String.format("%.1f KB/s", value / 1024)
            value < 1024 * 1024 * 1024 -> String.format("%.1f MB/s", value / (1024 * 1024))
            else -> String.format("%.1f GB/s", value / (1024 * 1024 * 1024))
        }
    }

    companion object {
        private const val REQ_NOTIFICATION_PERMISSION = 1002
        private const val MAX_LOG_CHARS = 20_000
        private const val MAX_SAMPLES = 60
    }
}
