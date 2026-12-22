package com.multivpn.app.ui

import android.app.AlertDialog
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.TextView
import android.widget.Toast
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.recyclerview.widget.LinearLayoutManager
import androidx.recyclerview.widget.RecyclerView
import com.google.android.material.button.MaterialButton
import com.google.android.material.card.MaterialCardView
import com.google.android.material.textfield.TextInputEditText
import com.multivpn.app.R
import com.multivpn.app.config.ProfileParser
import com.multivpn.app.config.ProfileProtocol
import com.multivpn.app.config.ProfileStore
import com.multivpn.app.config.VpnProfile
import com.multivpn.app.databinding.ActivityProfilesBinding
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.util.concurrent.Executors

/**
 * Lists imported VPN profiles (VLESS/VMess/Trojan/Shadowsocks/SOCKS/raw
 * configs), lets the user activate or delete them, and imports new ones from
 * the clipboard, a file, or a subscription URL.
 */
class ProfilesActivity : AppCompatActivity() {

    private lateinit var binding: ActivityProfilesBinding
    private lateinit var store: ProfileStore
    private lateinit var adapter: ProfileAdapter
    private val executor = Executors.newSingleThreadExecutor()
    private val httpClient = OkHttpClient()

    private val filePicker =
        registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
            if (uri != null) readProfileFile(uri)
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        binding = ActivityProfilesBinding.inflate(layoutInflater)
        setContentView(binding.root)

        setSupportActionBar(binding.toolbar)
        supportActionBar?.setDisplayHomeAsUpEnabled(true)
        supportActionBar?.title = getString(R.string.profiles_title)
        binding.toolbar.setNavigationOnClickListener { finish() }

        store = ProfileStore(this)
        adapter = ProfileAdapter(
            items = emptyList(),
            activeId = "",
            onSelect = { profile -> selectProfile(profile) },
            onDelete = { profile -> deleteProfile(profile) }
        )
        binding.profilesRecyclerView.layoutManager = LinearLayoutManager(this)
        binding.profilesRecyclerView.adapter = adapter
        binding.importButton.setOnClickListener { showImportDialog() }

        if (intent.getBooleanExtra(EXTRA_SHOW_IMPORT, false)) {
            showImportDialog()
        }
        refresh()
    }

    override fun onResume() {
        super.onResume()
        if (::store.isInitialized) refresh()
    }

    private fun refresh() {
        val profiles = store.load()
        val activeId = store.activeProfileId
        adapter.update(profiles, activeId)
        binding.profileCountText.text = getString(R.string.profiles_count, profiles.size)
        binding.emptyStateText.visibility = if (profiles.isEmpty()) View.VISIBLE else View.GONE
        binding.profilesRecyclerView.visibility = if (profiles.isEmpty()) View.GONE else View.VISIBLE
    }

    private fun selectProfile(profile: VpnProfile) {
        store.activeProfileId = profile.id
        refresh()
        Toast.makeText(this, R.string.profile_selected, Toast.LENGTH_SHORT).show()
    }

    private fun deleteProfile(profile: VpnProfile) {
        store.delete(profile.id)
        refresh()
    }

    private fun showImportDialog() {
        val view = layoutInflater.inflate(R.layout.dialog_import_profile, null)
        val edit = view.findViewById<TextInputEditText>(R.id.importEdit)

        // Pre-fill from clipboard when it already looks like a link/config.
        try {
            val clipboard = getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            val clip = clipboard?.primaryClip?.getItemAt(0)?.coerceToText(this)?.toString().orEmpty()
            if (clip.isNotBlank() &&
                (clip.contains("://") || ProfileParser.looksLikeRawConfig(clip)) &&
                clip.length <= MAX_CLIPBOARD_PREFILL
            ) {
                edit.setText(clip)
                edit.setSelection(edit.text?.length ?: 0)
            }
        } catch (e: Exception) {
            // Clipboard access is best-effort.
        }

        val dialog = AlertDialog.Builder(this)
            .setTitle(R.string.import_title)
            .setView(view)
            .setPositiveButton(R.string.import_action, null)
            .setNegativeButton(android.R.string.cancel, null)
            .setNeutralButton(R.string.import_from_file, null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val text = edit.text?.toString().orEmpty()
                if (text.isBlank()) {
                    edit.error = getString(R.string.import_empty_error)
                    return@setOnClickListener
                }
                dialog.dismiss()
                importText(text)
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                dialog.dismiss()
                filePicker.launch(arrayOf("*/*"))
            }
        }
        dialog.show()
    }

    private fun importText(text: String, fallbackName: String = "") {
        val trimmed = text.trim()
        if (trimmed.isEmpty()) {
            toast(getString(R.string.import_empty_error))
            return
        }
        val parsed = localizeNames(ProfileParser.parseSubscription(trimmed, fallbackName))
        if (parsed.isNotEmpty()) {
            saveProfiles(parsed)
            return
        }
        if (trimmed.startsWith("http://", ignoreCase = true) ||
            trimmed.startsWith("https://", ignoreCase = true)
        ) {
            fetchSubscription(trimmed)
        } else {
            toast(getString(R.string.import_empty_error))
        }
    }

    private fun fetchSubscription(url: String) {
        toast(getString(R.string.import_subscription_loading))
        val fallbackName = try {
            Uri.parse(url).host ?: "Подписка"
        } catch (e: Exception) {
            "Подписка"
        }
        executor.execute {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "MultiVPN/1.0")
                    .build()
                httpClient.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
                    val body = response.body?.string()
                        ?: throw IOException("Empty response")
                    val profiles = localizeNames(ProfileParser.parseSubscription(body, fallbackName))
                    runOnUiThread {
                        if (isFinishing || isDestroyed) return@runOnUiThread
                        if (profiles.isEmpty()) {
                            toast(getString(R.string.import_empty_error))
                        } else {
                            saveProfiles(profiles)
                        }
                    }
                }
            } catch (e: Exception) {
                runOnUiThread {
                    if (!isFinishing && !isDestroyed) {
                        toast(getString(R.string.import_subscription_error, e.message ?: ""))
                    }
                }
            }
        }
    }

    private fun readProfileFile(uri: Uri) {
        try {
            val fallbackName = uri.lastPathSegment
                ?.substringAfterLast('/')
                ?.substringBeforeLast('.')
                ?: ""
            val text = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText().take(MAX_CONFIG_CHARS)
            }
            if (text.isNullOrBlank()) {
                toast(getString(R.string.import_empty_error))
                return
            }
            importText(text, fallbackName)
        } catch (e: Exception) {
            toast(getString(R.string.import_empty_error))
        }
    }

    /**
     * ProfileParser is context-free and uses neutral English default names;
     * translate those defaults before they are persisted for this locale.
     */
    private fun localizeNames(profiles: List<VpnProfile>): List<VpnProfile> = profiles.map { profile ->
        val localized = when {
            profile.name == "Imported JSON" -> getString(R.string.imported_json_name)
            profile.name == "Imported YAML" -> getString(R.string.imported_yaml_name)
            profile.name.startsWith("Profile ") -> {
                val index = profile.name.removePrefix("Profile ").toIntOrNull() ?: 1
                getString(R.string.profile_default_name, index)
            }
            else -> profile.name
        }
        profile.copy(name = localized)
    }

    private fun saveProfiles(profiles: List<VpnProfile>) {
        store.addAll(profiles)
        if (store.activeProfileId.isBlank()) {
            store.load().firstOrNull()?.let { store.activeProfileId = it.id }
        }
        refresh()
        toast(getString(R.string.import_success, profiles.size))
    }

    private fun toast(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }

    override fun onDestroy() {
        super.onDestroy()
        executor.shutdownNow()
    }

    companion object {
        const val EXTRA_SHOW_IMPORT = "show_import"
        private const val MAX_CLIPBOARD_PREFILL = 20_000
        private const val MAX_CONFIG_CHARS = 1_000_000
    }
}

private class ProfileAdapter(
    private var items: List<VpnProfile>,
    private var activeId: String,
    private val onSelect: (VpnProfile) -> Unit,
    private val onDelete: (VpnProfile) -> Unit
) : RecyclerView.Adapter<ProfileAdapter.Holder>() {

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): Holder {
        val view = LayoutInflater.from(parent.context)
            .inflate(R.layout.item_profile, parent, false)
        return Holder(view)
    }

    override fun onBindViewHolder(holder: Holder, position: Int) {
        holder.bind(items[position], activeId, onSelect, onDelete)
    }

    override fun getItemCount(): Int = items.size

    fun update(newItems: List<VpnProfile>, newActiveId: String) {
        items = newItems
        activeId = newActiveId
        notifyDataSetChanged()
    }

    class Holder(view: View) : RecyclerView.ViewHolder(view) {
        private val card: MaterialCardView = view as MaterialCardView
        private val badge: TextView = view.findViewById(R.id.protocolBadgeText)
        private val name: TextView = view.findViewById(R.id.profileNameText)
        private val endpoint: TextView = view.findViewById(R.id.profileEndpointText)
        private val active: TextView = view.findViewById(R.id.profileActiveText)
        private val delete: MaterialButton = view.findViewById(R.id.deleteProfileButton)

        fun bind(
            profile: VpnProfile,
            activeId: String,
            onSelect: (VpnProfile) -> Unit,
            onDelete: (VpnProfile) -> Unit
        ) {
            badge.text = profile.protocol.id.take(3).uppercase()
            name.text = profile.name
            endpoint.text = if (profile.protocol == ProfileProtocol.RAW) {
                val format = if (profile.rawConfig.trimStart().startsWith("{")) "JSON" else "YAML"
                itemView.context.getString(R.string.profile_raw_detail, format)
            } else {
                "${profile.protocol.id.uppercase()} • ${profile.endpoint}"
            }
            val isActive = profile.id == activeId
            active.visibility = if (isActive) View.VISIBLE else View.GONE
            card.strokeWidth = if (isActive) (2 * card.resources.displayMetrics.density).toInt() else 1
            card.setOnClickListener { onSelect(profile) }
            delete.setOnClickListener { onDelete(profile) }
        }
    }
}
