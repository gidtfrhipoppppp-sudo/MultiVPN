package com.multivpn.app.ui

import android.Manifest
import android.app.AlertDialog
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.net.Uri
import android.net.VpnService
import android.os.Build

import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.card.MaterialCardView
import com.google.android.material.switchmaterial.SwitchMaterial
import com.multivpn.app.R
import com.multivpn.app.config.ProfileProtocol
import com.multivpn.app.config.ProfileStore
import com.multivpn.app.plugin.CoreState
import com.multivpn.app.plugin.CoreStatus
import com.multivpn.app.plugin.PluginCore
import com.multivpn.app.plugin.ServerBinaryException
import com.multivpn.app.vpn.MultiVpnService
import com.multivpn.app.vpn.VpnState
import com.multivpn.app.plugin.PluginManager
import com.multivpn.app.data.PreferenceHelper
import com.multivpn.app.plugin.PluginRepository
import dagger.hilt.android.AndroidEntryPoint
import timber.log.Timber
import java.util.concurrent.Executors

/**
 * Main activity for the MultiVPN application
 */
@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

    private val executor = Executors.newSingleThreadExecutor()
    private val pluginManager by lazy { PluginManager(filesDir) }
    private val pluginRepository by lazy { PluginRepository(pluginManager) }

    private lateinit var vpnToggleButton: Button
    private lateinit var settingsIconButton: android.widget.ImageButton
    private lateinit var connectionsButton: Button
    private lateinit var addCustomPluginButton: Button
    private lateinit var addonRecyclerView: RecyclerView
    private lateinit var statusLabel: TextView
    private lateinit var statusDetail: TextView
    private lateinit var statusDetailsButton: TextView
    private lateinit var logTextView: TextView
    private lateinit var autoConnectCheckBox: SwitchMaterial
    private lateinit var killSwitchCheckBox: SwitchMaterial
    private lateinit var profileNameText: TextView
    private lateinit var profileDetailText: TextView
    private lateinit var profilesButton: Button
    private lateinit var importConfigButton: Button

    private val pluginAdapter by lazy {
        PluginListAdapter(
            items = emptyList(),
            selectedId = "",
            onDownload = { core -> downloadCore(core) },
            onConfigure = { core -> openCoreSettings(core) },
            onSelect = { core -> selectCore(core) }
        )
    }

    private var vpnActive = false
    private var pendingCoreName: String? = null
    private var vpnStateReceiverRegistered = false
    private var selectedCoreId: String? = null
    private var vpnBinaryPath: String? = null
    private var vpnCoreId: String? = null
    private var vpnPrepareIntent: Intent? = null
    private var currentStatusDetail: String = ""

    private val pickBinaryLauncher =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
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
        setContentView(R.layout.activity_main)

        val prefs = PreferenceHelper(this)
        if (!prefs.oobeCompleted) {
            startActivity(Intent(this, OobeActivity::class.java))
            finish()
            return
        }

        vpnToggleButton = findViewById(R.id.vpn_toggle_button)
        settingsIconButton = findViewById(R.id.settingsIconButton)
        connectionsButton = findViewById(R.id.connections_button)
        addCustomPluginButton = findViewById(R.id.addCustomPluginButton)
        addonRecyclerView = findViewById(R.id.addonListView)
        statusLabel = findViewById(R.id.statusLabel)
        statusDetail = findViewById(R.id.statusDetail)
        statusDetailsButton = findViewById(R.id.statusDetailsButton)
        logTextView = findViewById(R.id.logTextView)
        autoConnectCheckBox = findViewById(R.id.autoConnectCheckBox)
        killSwitchCheckBox = findViewById(R.id.killSwitchCheckBox)
        profileNameText = findViewById(R.id.profileNameText)
        profileDetailText = findViewById(R.id.profileDetailText)
        profilesButton = findViewById(R.id.profiles_button)
        importConfigButton = findViewById(R.id.importConfigButton)

        setupUI()
        requestNotificationPermissionIfNeeded()
        loadPluginCatalog()
        registerVpnStateReceiver()
        applyVpnState(VpnState.state, VpnState.detail)
    }

    private fun setupUI() {
        updateStatus(R.string.vpn_disconnected, getString(R.string.status_detail_idle))

        vpnToggleButton.setOnClickListener {
            toggleVpnState()
        }

        settingsIconButton.setOnClickListener {
            navigateToSettings()
        }
        statusDetailsButton.setOnClickListener { showStatusDetails() }
        statusDetail.setOnClickListener { showStatusDetails() }

        connectionsButton.setOnClickListener {
            startActivity(Intent(this, ConnectionStatsActivity::class.java))
        }

        addCustomPluginButton.setOnClickListener {
            pickBinaryLauncher.launch(arrayOf("*/*"))
        }

        profilesButton.setOnClickListener {
            startActivity(Intent(this, ProfilesActivity::class.java))
        }
        importConfigButton.setOnClickListener {
            startActivity(
                Intent(this, ProfilesActivity::class.java)
                    .putExtra(ProfilesActivity.EXTRA_SHOW_IMPORT, true)
            )
        }
        refreshProfileCard()

        val prefs = PreferenceHelper(this)
        autoConnectCheckBox.isChecked = prefs.autoConnect
        killSwitchCheckBox.isChecked = prefs.killSwitch

        autoConnectCheckBox.setOnCheckedChangeListener { _, isChecked ->
            prefs.autoConnect = isChecked
            Timber.d("Auto-connect set to $isChecked")
        }
        killSwitchCheckBox.setOnCheckedChangeListener { _, isChecked ->
            prefs.killSwitch = isChecked
            Timber.d("Kill switch set to $isChecked")
        }
    }

    private fun loadPluginCatalog() {
        addonRecyclerView.layoutManager = LinearLayoutManager(this)
        addonRecyclerView.adapter = pluginAdapter

        val manifestUrl =
            "https://raw.githubusercontent.com/gidtfrhipoppppp-sudo/MultiVPN/main/Plugins/manifest.json"
        appendLog("Loading core catalogue from repository...")
        pluginRepository.fetchCatalog(manifestUrl) { result ->
            result.onSuccess { cores ->
                appendLog("Loaded ${cores.size} core(s): ${cores.joinToString { it.displayName }}")
                runOnUiThread { updateCoreList() }
            }.onFailure { error ->
                appendLog("Could not load catalogue: ${error.message}")
            }
        }
    }

    private fun downloadCore(core: PluginCore) {
        appendLog("Downloading ${core.displayName} ${core.version}...")
        pluginAdapter.setBusy(core.id, CoreState.DOWNLOADING)

        executor.execute {
            try {
                pluginManager.downloadAndInstall(
                    context = this,
                    core = core,
                    onProgress = { line -> runOnUiThread { appendLog(line) } },
                    onComplete = { result ->
                        runOnUiThread {
                            result.onSuccess { path ->
                                appendLog("${core.displayName} ready: $path")
                                val prefs = PreferenceHelper(this)
                                if (prefs.activeCoreId.isBlank()) prefs.activeCoreId = core.id
                            }.onFailure { error ->
                                appendLog("Install failed for ${core.displayName}: ${error.message}")
                            }
                            updateCoreList()
                        }
                    }
                )
            } catch (e: Exception) {
                Timber.e(e, "Download failed for ${core.displayName}")
                runOnUiThread {
                    appendLog("Download failed for ${core.displayName}: ${e.message}")
                    updateCoreList()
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
                result.onSuccess { path ->
                    appendLog("$displayName installed: $path")
                    updateCoreList()
                }.onFailure { error ->
                    if (error is ServerBinaryException) {
                        AlertDialog.Builder(this)
                            .setTitle(R.string.server_binary_title)
                            .setMessage(R.string.server_binary_message)
                            .setPositiveButton(android.R.string.ok, null)
                            .show()
                        appendLog("Rejected: ${error.message}")
                    } else {
                        appendLog("Install failed: ${error.message}")
                    }
                    updateCoreList()
                }
            }
        }
    }

    private fun toggleVpnState() {
        if (vpnActive) {
            stopVpn()
            return
        }

        // Pick the installed core the service can actually run as a local
        // proxy, in preference order; custom binaries are inferred by name.
        val prefs = PreferenceHelper(this)
        val statuses = pluginRepository.statuses()
        val activeCoreId = prefs.activeCoreId
        val isUsable: (CoreStatus) -> Boolean = {
            it.state == CoreState.INSTALLED && !it.binaryPath.isNullOrEmpty()
        }
        val preferredIds = listOf("sing-box", "xray", "clash")
        val installed = statuses.firstOrNull {
            activeCoreId.isNotBlank() && it.core.id.equals(activeCoreId, ignoreCase = true) && isUsable(it)
        } ?: preferredIds.firstNotNullOfOrNull { preferredId ->
            statuses.firstOrNull { it.core.id.equals(preferredId, ignoreCase = true) && isUsable(it) }
        } ?: statuses.firstOrNull { isUsable(it) }
        if (installed == null) {
            appendLog("No core installed. Download a core (sing-box/Xray/Clash) first.")
            AlertDialog.Builder(this)
                .setTitle(R.string.dialog_no_core_title)
                .setMessage(R.string.dialog_no_core_message)
                .setPositiveButton(android.R.string.ok, null)
                .show()
            return
        }

        selectedCoreId = installed.core.id
        pendingCoreName = installed.core.displayName
        val binaryPath = installed.binaryPath!!
        val coreId = inferCoreId(installed.core)
        appendLog("Starting ${installed.core.displayName} ($coreId)...")

        val prepareIntent = VpnService.prepare(this)
        if (prepareIntent != null) {
            vpnPrepareIntent = prepareIntent
            vpnBinaryPath = binaryPath
            vpnCoreId = coreId
            startActivityForResult(prepareIntent, REQ_VPN_PERMISSION)
        } else {
            // Already authorised — start the service directly.
            startVpnService(binaryPath, coreId)
        }
    }

    /** Map a catalogue/custom core to the CLI dialect the service drives. */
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
        setVpnButtonActive(true)
        updateStatus(
            R.string.status_connecting,
            pendingCoreName?.let { getString(R.string.status_detail_core, it) }
                ?: getString(R.string.status_detail_idle),
            R.color.primary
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
        setVpnButtonActive(false)
        updateStatus(R.string.vpn_disconnected, getString(R.string.status_detail_idle))
        appendLog("VPN service stopped")
    }

    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == REQ_VPN_PERMISSION) {
            if (resultCode == RESULT_OK && vpnBinaryPath != null) {
                startVpnService(vpnBinaryPath!!, vpnCoreId)
            } else {
                appendLog("VPN permission denied")
                updateStatus(R.string.vpn_disconnected, getString(R.string.status_detail_idle))
            }
            vpnBinaryPath = null
            vpnCoreId = null
            vpnPrepareIntent = null
            pendingCoreName = null
        }
    }

    private fun navigateToSettings() {
        startActivity(Intent(this, SettingsActivity::class.java))
        Timber.d("Navigate to settings")
    }

    override fun onResume() {
        super.onResume()
        if (::profileNameText.isInitialized) {
            refreshProfileCard()
            updateCoreList()
        }
    }

    private fun refreshProfileCard() {
        val store = ProfileStore(this)
        val profile = store.activeProfile()
        if (profile == null) {
            profileNameText.setText(R.string.config_none)
            profileDetailText.setText(R.string.config_none_hint)
        } else {
            profileNameText.text = profile.name
            profileDetailText.text = if (profile.protocol == ProfileProtocol.RAW) {
                getString(R.string.profile_raw_detail, rawConfigFormat(profile.rawConfig))
            } else {
                "${profile.protocol.id.uppercase()} • ${profile.endpoint}"
            }
        }
    }

    private fun updateCoreList() {
        val prefs = PreferenceHelper(this)
        var activeId = prefs.activeCoreId
        val statuses = pluginRepository.statuses()
        if (activeId.isBlank()) {
            val firstInstalled = statuses.firstOrNull {
                it.state == CoreState.INSTALLED && !it.binaryPath.isNullOrEmpty()
            }
            if (firstInstalled != null) {
                activeId = firstInstalled.core.id
                prefs.activeCoreId = activeId
            }
        }
        pluginAdapter.update(statuses, activeId)
    }

    private fun selectCore(core: PluginCore) {
        PreferenceHelper(this).activeCoreId = core.id
        pluginAdapter.update(pluginRepository.statuses(), core.id)
        appendLog("Active core: ${core.displayName}")
    }

    private fun openCoreSettings(core: PluginCore) {
        startActivity(
            Intent(this, CoreSettingsActivity::class.java)
                .putExtra(CoreSettingsActivity.EXTRA_CORE_ID, core.id)
                .putExtra(CoreSettingsActivity.EXTRA_CORE_NAME, core.displayName)
        )
    }

    private fun updateStatus(
        labelRes: Int,
        detail: String,
        accentRes: Int = R.color.text_primary
    ) {
        currentStatusDetail = detail
        statusLabel.setText(labelRes)
        statusLabel.setTextColor(ContextCompat.getColor(this, accentRes))
        statusDetail.text = detail
        val isLong = detail.length > 110 || detail.count { it == '\n' } >= 3
        statusDetailsButton.visibility = if (isLong) View.VISIBLE else View.GONE
    }

    private fun showStatusDetails() {
        if (currentStatusDetail.isBlank()) return
        AlertDialog.Builder(this)
            .setTitle(R.string.status_details_title)
            .setMessage(currentStatusDetail)
            .setPositiveButton(android.R.string.ok, null)
            .show()
    }

    private fun rawConfigFormat(raw: String): String =
        if (raw.trimStart().startsWith("{")) "JSON" else "YAML"

    private fun setVpnButtonActive(active: Boolean) {
        vpnToggleButton.setText(if (active) R.string.disconnect else R.string.connect)
        vpnToggleButton.backgroundTintList = ColorStateList.valueOf(
            ContextCompat.getColor(this, if (active) R.color.error else R.color.primary)
        )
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
                setVpnButtonActive(true)
                updateStatus(
                    R.string.vpn_connected,
                    detail.ifBlank { getString(R.string.status_detail_idle) },
                    R.color.success
                )
            }
            VpnState.CONNECTING -> {
                vpnActive = true
                setVpnButtonActive(true)
                updateStatus(
                    R.string.status_connecting,
                    detail.ifBlank { getString(R.string.status_detail_idle) },
                    R.color.primary
                )
            }
            VpnState.ERROR -> {
                vpnActive = false
                setVpnButtonActive(false)
                updateStatus(
                    R.string.vpn_disconnected,
                    detail.ifBlank { getString(R.string.status_detail_idle) },
                    R.color.error
                )
            }
            else -> {
                vpnActive = false
                setVpnButtonActive(false)
                updateStatus(R.string.vpn_disconnected, getString(R.string.status_detail_idle))
            }
        }
    }

    private fun appendLog(message: String) {
        val current = logTextView.text.toString()
        val combined = if (current.isEmpty()) message else "$current\n$message"
        // Keep only the tail so a long download/core session cannot grow the
        // TextView (and its layout pass) without bound.
        logTextView.text =
            if (combined.length > MAX_LOG_CHARS) combined.takeLast(MAX_LOG_CHARS) else combined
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

    override fun onDestroy() {
        super.onDestroy()
        if (vpnStateReceiverRegistered) {
            unregisterReceiver(vpnStateReceiver)
            vpnStateReceiverRegistered = false
        }
        // Only tear the tunnel down when the activity is really going away;
        // a rotation must not disconnect an active VPN.
        if (vpnActive && isFinishing) stopVpn()
        pluginRepository.shutdown()
        executor.shutdownNow()
        Timber.d("MainActivity destroyed")
    }

    companion object {
        private const val REQ_VPN_PERMISSION = 1001
        private const val REQ_NOTIFICATION_PERMISSION = 1002
        private const val MAX_LOG_CHARS = 20000
    }
}

/**
 * Adapter rendering the downloadable cores list with per-core state and a
 * download/install button.
 */
private class PluginListAdapter(
    private var items: List<CoreStatus>,
    private var selectedId: String,
    private val onDownload: (PluginCore) -> Unit,
    private val onConfigure: (PluginCore) -> Unit,
    private val onSelect: (PluginCore) -> Unit
) : RecyclerView.Adapter<PluginListAdapter.PluginHolder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): PluginHolder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_plugin, parent, false)
        return PluginHolder(view)
    }

    override fun onBindViewHolder(holder: PluginHolder, position: Int) {
        holder.bind(items[position], selectedId, onDownload, onConfigure, onSelect)
    }

    override fun getItemCount(): Int = items.size

    fun update(newItems: List<CoreStatus>, newSelectedId: String) {
        items = newItems
        selectedId = newSelectedId
        notifyDataSetChanged()
    }

    fun setBusy(id: String, state: CoreState) {
        val index = items.indexOfFirst { it.core.id == id }
        if (index >= 0) {
            items = items.toMutableList().also {
                it[index] = it[index].copy(state = state)
            }
            notifyItemChanged(index)
        }
    }

    class PluginHolder(view: View) : RecyclerView.ViewHolder(view) {
        private val card: MaterialCardView = view as MaterialCardView
        private val badge: TextView = view.findViewById(R.id.coreBadgeText)
        private val name: TextView = view.findViewById(R.id.coreNameText)
        private val description: TextView = view.findViewById(R.id.coreDescriptionText)
        private val stateText: TextView = view.findViewById(R.id.coreStateText)
        private val button: Button = view.findViewById(R.id.downloadButton)
        private val configureButton: Button = view.findViewById(R.id.configureButton)

        fun bind(
            status: CoreStatus,
            selectedId: String,
            onDownload: (PluginCore) -> Unit,
            onConfigure: (PluginCore) -> Unit,
            onSelect: (PluginCore) -> Unit
        ) {
            val core = status.core
            val context = itemView.context
            val selected = selectedId.isNotBlank() && selectedId.equals(core.id, ignoreCase = true)
            badge.text = core.displayName.trim().firstOrNull()?.uppercase() ?: "?"
            name.text = "${core.displayName} ${core.version}".trim()
            description.text = core.description.ifBlank { core.architecture }
            val stateLabel = describe(context, status.state)
            stateText.text = if (selected) {
                "$stateLabel • ${context.getString(R.string.plugin_selected)}"
            } else {
                stateLabel
            }
            val density = context.resources.displayMetrics.density
            card.strokeWidth = ((if (selected) 2f else 1f) * density).toInt()
            card.strokeColor = ContextCompat.getColor(
                context,
                if (selected) R.color.primary else R.color.card_stroke
            )
            card.setOnClickListener { onSelect(core) }
            configureButton.visibility =
                if (status.state == CoreState.INSTALLED || status.state == CoreState.ENABLED) {
                    View.VISIBLE
                } else {
                    View.GONE
                }
            configureButton.setOnClickListener { onConfigure(core) }
            button.isEnabled = status.state != CoreState.DOWNLOADING && status.state != CoreState.INSTALLING
            button.text = context.getString(
                when (status.state) {
                    CoreState.DOWNLOADING, CoreState.INSTALLING -> R.string.plugin_state_downloading
                    CoreState.INSTALLED, CoreState.ENABLED -> R.string.action_reinstall
                    CoreState.NOT_INSTALLED, CoreState.ERROR -> R.string.action_download
                }
            )
            button.setOnClickListener { onDownload(core) }
        }

        private fun describe(context: android.content.Context, state: CoreState): String =
            context.getString(
                when (state) {
                    CoreState.NOT_INSTALLED -> R.string.plugin_state_not_installed
                    CoreState.DOWNLOADING -> R.string.plugin_state_downloading
                    CoreState.INSTALLING -> R.string.plugin_state_installing
                    CoreState.INSTALLED -> R.string.plugin_state_installed
                    CoreState.ENABLED -> R.string.plugin_state_enabled
                    CoreState.ERROR -> R.string.plugin_state_error
                }
            )
    }
}
