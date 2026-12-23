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
import android.os.Handler
import android.os.Looper
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.List
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.core.view.WindowCompat
import com.multivpn.app.R
import com.multivpn.app.config.ProfileProtocol
import com.multivpn.app.config.ProfileStore
import com.multivpn.app.core.CoreAdapter
import com.multivpn.app.core.CoreAdapterRegistry
import com.multivpn.app.core.CoreRuntime
import com.multivpn.app.data.ExperienceLevel
import com.multivpn.app.data.PreferenceHelper
import com.multivpn.app.network.ConnectionTrackerHolder
import com.multivpn.app.network.NetworkDiagnostics
import com.multivpn.app.network.NetworkProbe
import com.multivpn.app.plugin.CoreState
import com.multivpn.app.plugin.CoreStatus
import com.multivpn.app.plugin.PluginCore
import com.multivpn.app.plugin.ServerBinaryException
import com.multivpn.app.theme.AppTheme
import com.multivpn.app.theme.ThemeManager
import com.multivpn.app.theme.ThemeRuntime
import com.multivpn.app.ui.components.LabeledDropdown
import com.multivpn.app.ui.components.SectionCard
import com.multivpn.app.ui.components.StatusTone
import com.multivpn.app.ui.components.TrafficChart
import com.multivpn.app.ui.components.statusToneColor
import com.multivpn.app.ui.theme.LocalAppTheme
import com.multivpn.app.ui.theme.MultiVpnTheme
import com.multivpn.app.ui.theme.rememberThemeMode
import com.multivpn.app.vpn.MultiVpnService
import com.multivpn.app.vpn.VpnState
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.util.concurrent.Executors

private enum class MainTab { HOME, CORES, THEMES, TOOLS, SETTINGS }

private data class NavItem(val tab: MainTab, val labelRes: Int, val icon: ImageVector)

private const val WIDE_LAYOUT_BREAKPOINT_DP = 768

/**
 * Main screen: responsive Compose shell with a sidebar at >=768dp and bottom
 * navigation below, JSON theme marketplace, core-agnostic adapter selector
 * and Basic / Standard / Pro experience tiers.
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private val mainHandler = Handler(Looper.getMainLooper())
    private val executor = Executors.newSingleThreadExecutor()
    private val themeManager by lazy { ThemeManager.getInstance(this) }
    private val coreRuntime by lazy { CoreRuntime(this) }
    private val prefs by lazy { PreferenceHelper(this) }
    private val profileStore by lazy { ProfileStore(this) }
    private val diagnostics by lazy { NetworkDiagnostics() }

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
    private var profileLabels by mutableStateOf<List<String>>(emptyList())
    private var profileIds by mutableStateOf<List<String>>(emptyList())
    private var activeProfileId by mutableStateOf("")
    private var experienceLevel by mutableStateOf(ExperienceLevel.BASIC)
    private var showNoCoreDialog by mutableStateOf(false)
    private var showServerBinaryDialog by mutableStateOf(false)
    private var showToolNotTunnelDialog by mutableStateOf(false)

    private var vpnStateReceiverRegistered = false
    private var switchingCore = false
    private var pendingCoreName: String? = null
    private var vpnBinaryPath: String? = null
    private var vpnCoreId: String? = null

    private val vpnPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        val binaryPath = vpnBinaryPath
        val coreId = vpnCoreId
        if (result.resultCode == RESULT_OK && binaryPath != null) {
            startVpnService(binaryPath, coreId)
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

    private val pickCoreBinaryLauncher = registerForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) installCustomBinary(uri)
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

        // Draw behind system bars and apply safe-area padding in the shell.
        WindowCompat.setDecorFitsSystemWindows(window, false)
        themeManager.restoreSelectedTheme()

        experienceLevel = prefs.experienceLevel
        statusTitle = getString(R.string.vpn_disconnected)
        statusDetail = getString(R.string.status_detail_idle)
        activeCoreId = prefs.activeCoreId
        refreshProfileCard()
        registerVpnStateReceiver()
        applyVpnState(VpnState.state, VpnState.detail)
        requestNotificationPermissionIfNeeded()

        setContent {
            val themeMode = rememberThemeMode(prefs)
            MultiVpnTheme(themeMode) {
                MainShell()
            }
        }
        loadStore()
    }

    // ------------------------------------------------------------ responsive shell

    @Composable
    private fun MainShell() {
        var selectedTabName by rememberSaveable { mutableStateOf(MainTab.HOME.name) }
        val level = experienceLevel
        val tabs = remember(level) {
            buildList {
                add(MainTab.HOME)
                if (level.order >= ExperienceLevel.STANDARD.order) add(MainTab.CORES)
                add(MainTab.THEMES)
                if (level.order >= ExperienceLevel.PRO.order) add(MainTab.TOOLS)
            }
        }
        val currentTab = tabs.firstOrNull { it.name == selectedTabName } ?: MainTab.HOME
        val selectTab: (MainTab) -> Unit = { tab ->
            if (tab == MainTab.SETTINGS) {
                startActivity(Intent(this@MainActivity, SettingsActivity::class.java))
            } else {
                selectedTabName = tab.name
            }
        }
        val openCores: () -> Unit = { selectedTabName = MainTab.CORES.name }
        val openTools: () -> Unit = { selectedTabName = MainTab.TOOLS.name }

        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .safeDrawingPadding()
        ) {
            BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                val wideLayout = maxWidth >= WIDE_LAYOUT_BREAKPOINT_DP.dp
                if (wideLayout) {
                    Row(modifier = Modifier.fillMaxSize()) {
                        Sidebar(
                            tabs = tabs,
                            currentTab = currentTab,
                            level = level,
                            onSelect = selectTab
                        )
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight()
                        ) {
                            TabContent(
                                tab = currentTab,
                                openCores = openCores,
                                openTools = openTools
                            )
                        }
                    }
                } else {
                    Column(modifier = Modifier.fillMaxSize()) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxWidth()
                        ) {
                            TabContent(
                                tab = currentTab,
                                openCores = openCores,
                                openTools = openTools
                            )
                        }
                        BottomNav(
                            tabs = tabs,
                            currentTab = currentTab,
                            onSelect = selectTab
                        )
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
        if (showToolNotTunnelDialog) {
            AlertDialog(
                onDismissRequest = { showToolNotTunnelDialog = false },
                title = { Text(stringResource(R.string.dialog_tool_not_tunnel_title)) },
                text = { Text(stringResource(R.string.dialog_tool_not_tunnel_message)) },
                confirmButton = {
                    TextButton(onClick = { showToolNotTunnelDialog = false }) {
                        Text(stringResource(R.string.ok))
                    }
                }
            )
        }
    }

    @Composable
    private fun TabContent(tab: MainTab, openCores: () -> Unit, openTools: () -> Unit) {
        when (tab) {
            MainTab.HOME -> HomeScreen(openCores = openCores, openTools = openTools)
            MainTab.CORES -> CoresScreen()
            MainTab.THEMES -> ThemeStoreContent(
                modifier = Modifier.fillMaxSize(),
                onThemeApplied = { theme -> appendLog(getString(R.string.log_theme_applied, theme.meta.name)) },
                onResetDefault = { appendLog(getString(R.string.log_theme_reset)) }
            )
            MainTab.TOOLS -> ProToolsContent(
                logText = logText,
                onLog = { line -> appendLog(line) },
                onClearLog = { logText = "" },
                modifier = Modifier.fillMaxSize()
            )
            MainTab.SETTINGS -> HomeScreen(openCores = openCores, openTools = openTools)
        }
    }

    private fun navItems(tabs: List<MainTab>): List<NavItem> = buildList {
        tabs.forEach { tab ->
            when (tab) {
                MainTab.HOME -> add(NavItem(tab, R.string.nav_home, Icons.Default.Home))
                MainTab.CORES -> add(NavItem(tab, R.string.nav_cores, Icons.Default.List))
                MainTab.THEMES -> add(NavItem(tab, R.string.nav_themes, Icons.Default.Star))
                MainTab.TOOLS -> add(NavItem(tab, R.string.nav_tools, Icons.Default.Build))
                else -> Unit
            }
        }
        add(NavItem(MainTab.SETTINGS, R.string.settings, Icons.Default.Settings))
    }

    @Composable
    private fun Sidebar(
        tabs: List<MainTab>,
        currentTab: MainTab,
        level: ExperienceLevel,
        onSelect: (MainTab) -> Unit
    ) {
        val tokens = LocalAppTheme.current
        val collapsed = tokens.sidebarCollapsed
        val items = navItems(tabs)
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier
                .width(if (collapsed) 80.dp else 224.dp)
                .fillMaxHeight()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxHeight()
                    .padding(horizontal = 10.dp, vertical = 14.dp)
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                painter = painterResource(R.drawable.ic_shield),
                                contentDescription = stringResource(R.string.app_name),
                                tint = MaterialTheme.colorScheme.onPrimaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    if (!collapsed) {
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text(
                                text = stringResource(R.string.app_name),
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                                color = MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                text = stringResource(R.string.app_tagline),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                Spacer(Modifier.height(18.dp))
                items.forEach { item ->
                    val selected = currentTab == item.tab
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(tokens.buttonCorner))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.16f)
                                else Color.Transparent
                            )
                            .clickable { onSelect(item.tab) }
                            .heightIn(min = 44.dp)
                            .padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = stringResource(item.labelRes),
                            tint = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                        if (!collapsed) {
                            Spacer(Modifier.width(10.dp))
                            Text(
                                text = stringResource(item.labelRes),
                                style = MaterialTheme.typography.bodyMedium,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                                color = if (selected) MaterialTheme.colorScheme.primary
                                else MaterialTheme.colorScheme.onSurface,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                }
                Spacer(Modifier.weight(1f))
                Surface(
                    shape = RoundedCornerShape(tokens.cardCorner),
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(10.dp)) {
                        if (!collapsed) {
                            Text(
                                text = stringResource(R.string.sidebar_tier_label),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        Text(
                            text = stringResource(levelTitleRes(level)),
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        if (!collapsed) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = ThemeRuntime.currentTheme?.meta?.name ?: stringResource(R.string.theme_material_you),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
            }
        }
    }

    @Composable
    private fun BottomNav(
        tabs: List<MainTab>,
        currentTab: MainTab,
        onSelect: (MainTab) -> Unit
    ) {
        val tokens = LocalAppTheme.current
        val items = navItems(tabs)
        Surface(
            color = MaterialTheme.colorScheme.surfaceVariant,
            tonalElevation = 0.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 4.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                items.forEach { item ->
                    val selected = currentTab == item.tab
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .heightIn(min = 54.dp)
                            .clip(RoundedCornerShape(tokens.buttonCorner))
                            .background(
                                if (selected) MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                else Color.Transparent
                            )
                            .clickable { onSelect(item.tab) }
                            .padding(horizontal = 2.dp, vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center
                    ) {
                        Icon(
                            imageVector = item.icon,
                            contentDescription = stringResource(item.labelRes),
                            tint = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(21.dp)
                        )
                        Spacer(Modifier.height(2.dp))
                        Text(
                            text = stringResource(item.labelRes),
                            fontSize = 10.sp,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            color = if (selected) MaterialTheme.colorScheme.primary
                            else MaterialTheme.colorScheme.onSurfaceVariant,
                            fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal
                        )
                    }
                }
            }
        }
    }

    // ------------------------------------------------------------ home

    @Composable
    private fun HomeScreen(openCores: () -> Unit, openTools: () -> Unit) {
        val tokens = LocalAppTheme.current
        val level = experienceLevel
        var probe by remember { mutableStateOf(NetworkProbe()) }
        var probeLoading by remember { mutableStateOf(false) }

        LaunchedEffect(level, vpnActive) {
            if (level.order >= ExperienceLevel.STANDARD.order) {
                while (true) {
                    probeLoading = true
                    val result = try {
                        withContext(Dispatchers.IO) { diagnostics.probe() }
                    } catch (e: Exception) {
                        NetworkProbe()
                    }
                    probe = result
                    probeLoading = false
                    delay(10_000L)
                }
            }
        }

        Box(
            modifier = Modifier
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
                HomeHeader(level)
                ConnectionCard(showProLink = level.order >= ExperienceLevel.PRO.order, onOpenTools = openTools)
                ProfileCard(onOpenProfiles = {
                    startActivity(Intent(this@MainActivity, ProfilesActivity::class.java))
                }, onImport = {
                    startActivity(
                        Intent(this@MainActivity, ProfilesActivity::class.java)
                            .putExtra(ProfilesActivity.EXTRA_SHOW_IMPORT, true)
                    )
                })

                if (level.order >= ExperienceLevel.STANDARD.order) {
                    NetworkCard(probe = probe, loading = probeLoading, vpnActive = vpnActive)
                    CoreSelectorCard(onOpenCores = openCores)
                    if (tokens.showSpeedGraph) {
                        SectionCard(title = stringResource(R.string.tunnel_activity)) {
                            TrafficChart()
                        }
                    }
                }

                if (level.order >= ExperienceLevel.PRO.order) {
                    ProPreviewCard(onOpenTools = openTools)
                }
            }
        }
    }

    @Composable
    private fun HomeHeader(level: ExperienceLevel) {
        val themeName = ThemeRuntime.currentTheme?.meta?.name
            ?: stringResource(R.string.theme_material_you)
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
                modifier = Modifier.size(40.dp)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        painter = painterResource(R.drawable.ic_shield),
                        contentDescription = stringResource(R.string.app_name),
                        tint = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier.size(22.dp)
                    )
                }
            }
            Column(
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 10.dp)
            ) {
                Text(
                    text = stringResource(R.string.app_name),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onBackground,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = stringResource(R.string.home_subtitle),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Column(horizontalAlignment = Alignment.End) {
                Surface(
                    shape = RoundedCornerShape(50),
                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                ) {
                    Text(
                        text = stringResource(levelTitleRes(level)),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
                Spacer(Modifier.height(2.dp))
                Text(
                    text = themeName,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }
    }

    @Composable
    private fun ConnectionCard(showProLink: Boolean, onOpenTools: () -> Unit) {
        val tokens = LocalAppTheme.current
        var showDetails by remember { mutableStateOf(false) }
        SectionCard {
            if (tokens.connectButtonPosition == "top-bar") {
                ConnectButton()
                Spacer(Modifier.height(tokens.elementGap))
            }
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
            Spacer(Modifier.height(4.dp))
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
                    onClick = { showDetails = true },
                    contentPadding = PaddingValues(horizontal = 0.dp, vertical = 2.dp)
                ) {
                    Text(stringResource(R.string.status_details))
                }
            }
            if (tokens.connectButtonPosition != "top-bar") {
                Spacer(Modifier.height(tokens.elementGap))
                ConnectButton()
            }
            if (showProLink) {
                Spacer(Modifier.height(tokens.elementGap))
                OutlinedButton(
                    onClick = onOpenTools,
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = tokens.buttonHeight),
                    shape = RoundedCornerShape(tokens.buttonCorner),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(stringResource(R.string.pro_open_tools))
                }
            }
        }
        if (showDetails) {
            AlertDialog(
                onDismissRequest = { showDetails = false },
                title = { Text(stringResource(R.string.status_details_title)) },
                text = { Text(statusDetail) },
                confirmButton = {
                    TextButton(onClick = { showDetails = false }) {
                        Text(stringResource(R.string.ok))
                    }
                }
            )
        }
    }

    @Composable
    private fun ConnectButton() {
        val tokens = LocalAppTheme.current
        Button(
            onClick = { toggleVpnState() },
            modifier = Modifier
                .fillMaxWidth()
                .height(tokens.connectButtonSize.coerceIn(56.dp, 72.dp)),
            shape = RoundedCornerShape(tokens.cardCorner),
            colors = ButtonDefaults.buttonColors(
                containerColor = if (vpnActive) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                contentColor = if (vpnActive) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onPrimary
            ),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Icon(
                imageVector = Icons.Default.Lock,
                contentDescription = null,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(8.dp))
            Text(
                text = stringResource(if (vpnActive) R.string.disconnect else R.string.connect),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1
            )
        }
    }

    @Composable
    private fun ProfileCard(onOpenProfiles: () -> Unit, onImport: () -> Unit) {
        val tokens = LocalAppTheme.current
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
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (profileLabels.size > 1) {
                Spacer(Modifier.height(tokens.elementGap))
                LabeledDropdown(
                    label = stringResource(R.string.profile_choose),
                    options = profileLabels,
                    selectedIndex = profileIds.indexOf(activeProfileId).coerceIn(0, (profileLabels.size - 1).coerceAtLeast(0)),
                    onSelect = { index ->
                        profileIds.getOrNull(index)?.let { selectProfile(it) }
                    }
                )
            }
            Spacer(Modifier.height(tokens.elementGap))
            Row(horizontalArrangement = Arrangement.spacedBy(tokens.elementGap)) {
                OutlinedButton(
                    onClick = onOpenProfiles,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = tokens.buttonHeight),
                    shape = RoundedCornerShape(tokens.buttonCorner),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        stringResource(R.string.profiles),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Button(
                    onClick = onImport,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = tokens.buttonHeight),
                    shape = RoundedCornerShape(tokens.buttonCorner),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        stringResource(R.string.import_config),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }

    @Composable
    private fun NetworkCard(probe: NetworkProbe, loading: Boolean, vpnActive: Boolean) {
        val tokens = LocalAppTheme.current
        SectionCard(title = stringResource(R.string.network_status_title)) {
            Row(horizontalArrangement = Arrangement.spacedBy(tokens.elementGap)) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.network_current_ip),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = probe.ip ?: "—",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(R.string.network_ping),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Text(
                        text = probe.pingMs?.let { "$it ms" } ?: "—",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1
                    )
                }
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = when {
                    loading && probe.ip == null -> stringResource(R.string.network_checking)
                    vpnActive -> stringResource(R.string.network_via_tunnel)
                    else -> stringResource(R.string.network_direct)
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }

    @Composable
    private fun CoreSelectorCard(onOpenCores: () -> Unit) {
        val tokens = LocalAppTheme.current
        val adapters = CoreAdapterRegistry.adapters
        val notInstalledSuffix = stringResource(R.string.core_not_installed_suffix)
        val labels = adapters.map { adapter ->
            val installed = coreStatuses.firstOrNull {
                coreRuntime.isUsable(it) && coreRuntime.adapterFor(it.core).id == adapter.id
            } != null
            adapter.displayName + if (installed) "" else " $notInstalledSuffix"
        }
        val activeStatus = coreStatuses.firstOrNull {
            it.core.id.equals(activeCoreId, ignoreCase = true) && coreRuntime.isUsable(it)
        }
        val activeAdapterId = activeStatus?.let { coreRuntime.adapterFor(it.core).id }
            ?: CoreAdapterRegistry.adapterForId(activeCoreId)?.id
            ?: ""
        val selectedIndex = adapters.indexOfFirst { it.id == activeAdapterId }.coerceAtLeast(0)

        SectionCard(title = stringResource(R.string.active_core_title)) {
            LabeledDropdown(
                label = stringResource(R.string.active_core_label),
                options = labels,
                selectedIndex = selectedIndex,
                onSelect = { index ->
                    adapters.getOrNull(index)?.let { adapter ->
                        val installed = coreStatuses.firstOrNull { status ->
                            coreRuntime.isUsable(status) && coreRuntime.adapterFor(status.core).id == adapter.id
                        }
                        if (installed == null) {
                            appendLog(getString(R.string.log_core_not_installed, adapter.displayName))
                            onOpenCores()
                        } else {
                            selectCore(installed.core)
                        }
                    }
                }
            )
            Spacer(Modifier.height(6.dp))
            val activeText = if (activeStatus != null) {
                val adapter = coreRuntime.adapterFor(activeStatus.core)
                stringResource(R.string.active_core_installed, activeStatus.core.displayName, adapter.displayName)
            } else {
                stringResource(R.string.active_core_none)
            }
            Text(
                text = activeText,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(tokens.elementGap))
            OutlinedButton(
                onClick = onOpenCores,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = tokens.buttonHeight),
                shape = RoundedCornerShape(tokens.buttonCorner),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(stringResource(R.string.manage_cores))
            }
        }
    }

    @Composable
    private fun ProPreviewCard(onOpenTools: () -> Unit) {
        val tokens = LocalAppTheme.current
        SectionCard(title = stringResource(R.string.pro_preview_title)) {
            Text(
                text = stringResource(R.string.pro_preview_hint),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(6.dp))
            val rawPreview = logText.lines().takeLast(4).joinToString("\n")
            val previewText = if (rawPreview.isBlank()) stringResource(R.string.log_empty) else rawPreview
            Surface(
                shape = RoundedCornerShape(tokens.buttonCorner),
                color = MaterialTheme.colorScheme.background
            ) {
                Text(
                    text = previewText,
                    fontFamily = FontFamily.Monospace,
                    fontSize = tokens.fontSizeMono,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(10.dp),
                    maxLines = 4,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(tokens.elementGap))
            Button(
                onClick = onOpenTools,
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = tokens.buttonHeight),
                shape = RoundedCornerShape(tokens.buttonCorner),
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(stringResource(R.string.pro_open_tools))
            }
        }
    }

    // ------------------------------------------------------------ cores / store

    @Composable
    private fun CoresScreen() {
        val tokens = LocalAppTheme.current
        Box(
            modifier = Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
        ) {
            Column(
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .widthIn(max = 960.dp)
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 14.dp)
                    .padding(bottom = 24.dp)
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = stringResource(R.string.extension_store_title),
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = stringResource(R.string.extension_store_subtitle),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    TextButton(
                        onClick = { loadStore() },
                        enabled = !storeSyncing,
                        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        if (storeSyncing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Icon(
                                imageVector = Icons.Default.Refresh,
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
                Spacer(Modifier.height(tokens.elementGap))
                if (coreStatuses.isEmpty()) {
                    SectionCard {
                        Text(
                            text = stringResource(R.string.plugin_placeholder),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                } else {
                    coreStatuses.forEach { status ->
                        CoreCard(
                            status = status,
                            selected = activeCoreId.equals(status.core.id, ignoreCase = true),
                            onDownload = { downloadCore(status.core) },
                            onConfigure = { openCoreSettings(status.core) },
                            onSelect = { selectCore(status.core) }
                        )
                        Spacer(Modifier.height(tokens.elementGap))
                    }
                }
                OutlinedButton(
                    onClick = { pickCoreBinaryLauncher.launch(arrayOf("*/*")) },
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = tokens.buttonHeight),
                    shape = RoundedCornerShape(tokens.buttonCorner),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(stringResource(R.string.add_custom_plugin))
                }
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
        val tokens = LocalAppTheme.current
        val core = status.core
        val installed = status.state == CoreState.INSTALLED || status.state == CoreState.ENABLED
        val updateAvailable = installed &&
            core.version.isNotBlank() &&
            (status.installedVersion.isNullOrBlank() || status.installedVersion != core.version)
        val busy = status.state == CoreState.DOWNLOADING || status.state == CoreState.INSTALLING
        val adapter = remember(core) { coreRuntime.adapterFor(core) }

        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onSelect),
            shape = RoundedCornerShape(tokens.cardCorner),
            colors = CardDefaults.cardColors(
                containerColor = if (selected) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surface
            ),
            border = BorderStroke(
                width = if (selected) 2.dp else tokens.borderWidth,
                color = if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant
            )
        ) {
            Column(modifier = Modifier.padding(tokens.cardPadding)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primaryContainer,
                        modifier = Modifier.size(38.dp)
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
                            .padding(horizontal = 10.dp)
                    ) {
                        Text(
                            text = "${core.displayName} ${core.version}".trim(),
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = if (selected) MaterialTheme.colorScheme.onSecondaryContainer
                            else MaterialTheme.colorScheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        Text(
                            text = "${adapter.displayName} • ${core.architecture.ifBlank { adapter.configFormat.name }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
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
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                    }
                }
                Spacer(Modifier.height(6.dp))
                Text(
                    text = core.description.ifBlank { core.architecture },
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(8.dp))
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
                            contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                        ) {
                            Text(stringResource(R.string.plugin_configure))
                        }
                        Spacer(Modifier.width(4.dp))
                    }
                    Button(
                        onClick = onDownload,
                        enabled = !busy,
                        shape = RoundedCornerShape(tokens.buttonCorner),
                        contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                    ) {
                        Text(
                            text = stringResource(
                                when {
                                    busy -> R.string.plugin_state_downloading
                                    updateAvailable -> R.string.action_update
                                    installed -> R.string.action_reinstall
                                    else -> R.string.action_download
                                }
                            ),
                            maxLines = 1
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

    private fun levelTitleRes(level: ExperienceLevel): Int = when (level) {
        ExperienceLevel.BASIC -> R.string.level_basic_title
        ExperienceLevel.STANDARD -> R.string.level_standard_title
        ExperienceLevel.PRO -> R.string.level_pro_title
    }

    // ------------------------------------------------------------ store sync

    private fun loadStore() {
        if (storeSyncing) return
        storeSyncing = true
        storeStatus = getString(R.string.extension_store_syncing)

        executor.execute {
            val local = try {
                coreRuntime.loadLocalCores()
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
                val result = coreRuntime.syncFromRepo()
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
                    storeStatus = if (coreRuntime.cachedCores().isEmpty()) {
                        getString(R.string.extension_store_error, message)
                    } else {
                        getString(R.string.extension_store_up_to_date, coreRuntime.cachedCores().size)
                    }
                    appendLog(storeStatus)
                }
            }
        }
    }

    private fun syncStatuses() {
        val statuses = try {
            coreRuntime.statuses()
        } catch (e: Exception) {
            Timber.w(e, "Failed to read core statuses")
            emptyList()
        }
        activeCoreId = coreRuntime.activeCoreId()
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
                coreRuntime.pluginManager.downloadAndInstall(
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
                    coreRuntime.pluginManager.installCustomBinary(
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
        val adapter = coreRuntime.adapterFor(core)
        coreRuntime.selectCore(core.id)
        activeCoreId = core.id
        syncStatuses()
        appendLog(getString(R.string.log_active_core, core.displayName, adapter.displayName))

        if (vpnActive) {
            if (!adapter.providesTunnel) {
                appendLog(getString(R.string.log_tool_not_tunnel, adapter.displayName))
                showToolNotTunnelDialog = true
            } else if (adapter.supportsHotSwitch) {
                hotSwitchToSelectedCore()
            }
        }
    }

    /** Hot-switch: disconnect the running core, then reconnect with the new one. */
    private fun hotSwitchToSelectedCore() {
        val target = coreRuntime.preferredTunnelStatus(coreStatuses) ?: return
        if (!switchingCore) {
            switchingCore = true
            appendLog(getString(R.string.log_hot_switch, target.core.displayName))
            startService(
                Intent(this, MultiVpnService::class.java).apply {
                    action = MultiVpnService.ACTION_DISCONNECT
                }
            )
            mainHandler.postDelayed({
                if (switchingCore && !isFinishing && !isDestroyed) {
                    switchingCore = false
                    val fresh = try {
                        coreRuntime.preferredTunnelStatus(coreRuntime.statuses())
                    } catch (e: Exception) {
                        null
                    }
                    val binaryPath = fresh?.binaryPath
                    if (fresh != null && !binaryPath.isNullOrEmpty()) {
                        val runtimeId = coreRuntime.runtimeCoreId(fresh.core)
                        pendingCoreName = fresh.core.displayName
                        appendLog(getString(R.string.log_hot_switch_start, fresh.core.displayName, runtimeId))
                        startVpnService(binaryPath, runtimeId)
                    } else {
                        appendLog("Hot-switch failed: no installed tunnel core")
                    }
                }
            }, 900L)
        }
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
        switchingCore = false
        if (vpnActive) {
            stopVpn()
            return
        }

        val statuses = try {
            coreRuntime.statuses()
        } catch (e: Exception) {
            emptyList()
        }
        activeCoreId = coreRuntime.activeCoreId()
        coreStatuses = statuses

        val activeStatus = coreRuntime.activeStatus(statuses)
        val activeAdapter = activeStatus?.let { coreRuntime.adapterFor(it.core) }
        if (activeStatus != null && activeAdapter != null && !activeAdapter.providesTunnel) {
            appendLog(getString(R.string.log_tool_not_tunnel, activeAdapter.displayName))
            showToolNotTunnelDialog = true
            return
        }

        val selected = coreRuntime.preferredTunnelStatus(statuses)
        if (selected == null) {
            appendLog("No core installed. Download a core (sing-box/Xray/Clash) first.")
            showNoCoreDialog = true
            return
        }
        val binaryPath = selected.binaryPath
        if (binaryPath.isNullOrEmpty()) {
            appendLog("Selected core has no binary path")
            showNoCoreDialog = true
            return
        }
        val adapter = coreRuntime.adapterFor(selected.core)
        if (!adapter.providesTunnel) {
            appendLog(getString(R.string.log_tool_not_tunnel, adapter.displayName))
            showToolNotTunnelDialog = true
            return
        }

        pendingCoreName = selected.core.displayName
        val coreId = coreRuntime.runtimeCoreId(selected.core)
        appendLog("Starting ${selected.core.displayName} ($coreId)...")

        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            vpnBinaryPath = binaryPath
            vpnCoreId = coreId
            vpnPermissionLauncher.launch(prepareIntent)
        } else {
            startVpnService(binaryPath, coreId)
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
        ContextCompat.registerReceiver(
            this,
            vpnStateReceiver,
            IntentFilter(VpnState.ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED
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
        val profiles = profileStore.load()
        profileIds = profiles.map { it.id }
        profileLabels = profiles.map { it.name }
        val profile = profiles.firstOrNull { it.id == profileStore.activeProfileId }
            ?: profiles.firstOrNull()
        activeProfileId = profile?.id.orEmpty()
        if (profile == null) {
            profileName = getString(R.string.config_none)
            profileDetail = getString(R.string.config_none_hint)
        } else {
            if (profileStore.activeProfileId.isBlank()) {
                profileStore.activeProfileId = profile.id
            }
            profileName = profile.name
            profileDetail = if (profile.protocol == ProfileProtocol.RAW) {
                getString(R.string.profile_raw_detail, rawConfigFormat(profile.rawConfig))
            } else {
                "${profile.protocol.id.uppercase()} • ${profile.endpoint}"
            }
        }
    }

    private fun selectProfile(id: String) {
        val profile = profileStore.load().firstOrNull { it.id == id } ?: return
        profileStore.activeProfileId = id
        refreshProfileCard()
        appendLog("Profile selected: ${profile.name}")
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
            experienceLevel = prefs.experienceLevel
            refreshProfileCard()
            syncStatuses()
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        switchingCore = false
        mainHandler.removeCallbacksAndMessages(null)
        if (vpnStateReceiverRegistered) {
            unregisterReceiver(vpnStateReceiver)
            vpnStateReceiverRegistered = false
        }
        if (vpnActive && isFinishing) stopVpn()
        executor.shutdownNow()
        Timber.d("MainActivity destroyed")
    }

    companion object {
        private const val REQ_NOTIFICATION_PERMISSION = 1002
        private const val MAX_LOG_CHARS = 20_000
    }
}
