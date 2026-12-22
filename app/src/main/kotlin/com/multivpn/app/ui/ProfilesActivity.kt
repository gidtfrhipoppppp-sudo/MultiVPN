@file:OptIn(ExperimentalMaterial3Api::class)

package com.multivpn.app.ui

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.multivpn.app.R
import com.multivpn.app.config.ProfileParser
import com.multivpn.app.config.ProfileProtocol
import com.multivpn.app.config.ProfileStore
import com.multivpn.app.config.VpnProfile
import com.multivpn.app.ui.components.ScreenScaffold
import com.multivpn.app.ui.components.SectionCard
import com.multivpn.app.ui.theme.MultiVpnTheme
import com.multivpn.app.ui.theme.rememberThemeMode
import com.multivpn.app.data.PreferenceHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException

/**
 * Lists imported VPN profiles and imports new ones from links, subscriptions,
 * the clipboard or configuration files. Built with Jetpack Compose.
 */
class ProfilesActivity : AppCompatActivity() {

    private val httpClient = OkHttpClient()
    private val prefs by lazy { PreferenceHelper(this) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val showImportInitially = intent.getBooleanExtra(EXTRA_SHOW_IMPORT, false)
        setContent {
            val themeMode = rememberThemeMode(prefs)
            MultiVpnTheme(themeMode) {
                ProfilesScreen(
                    showImportInitially = showImportInitially,
                    onBack = { finish() }
                )
            }
        }
    }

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

    private fun fetchSubscriptionProfiles(url: String, fallbackName: String): List<VpnProfile> {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "MultiVPN/1.1")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code}")
            val body = response.body?.string() ?: throw IOException("Empty response")
            return ProfileParser.parseSubscription(body, fallbackName)
        }
    }

    private fun readProfileFileText(uri: Uri): Pair<String, String>? {
        return try {
            val fallbackName = uri.lastPathSegment
                ?.substringAfterLast('/')
                ?.substringBeforeLast('.')
                ?: ""
            val text = contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                it.readText().take(MAX_CONFIG_CHARS)
            }
            if (text.isNullOrBlank()) null else text to fallbackName
        } catch (e: Exception) {
            null
        }
    }

    @Composable
    private fun ProfilesScreen(
        showImportInitially: Boolean,
        onBack: () -> Unit
    ) {
        val context = this
        val store = remember(context) { ProfileStore(context) }
        var profiles by remember { mutableStateOf(store.load()) }
        var activeId by remember { mutableStateOf(store.activeProfileId) }
        var showImportDialog by remember { mutableStateOf(showImportInitially) }
        var importText by remember { mutableStateOf("") }
        var importError by remember { mutableStateOf<String?>(null) }
        var importing by remember { mutableStateOf(false) }
        val scope = rememberCoroutineScope()

        val reload: () -> Unit = {
            profiles = store.load()
            activeId = store.activeProfileId
        }

        val saveProfiles: (List<VpnProfile>) -> Unit = { list ->
            store.addAll(list)
            if (store.activeProfileId.isBlank()) {
                store.load().firstOrNull()?.let { store.activeProfileId = it.id }
            }
            reload()
            Toast.makeText(context, getString(R.string.import_success, list.size), Toast.LENGTH_SHORT).show()
            showImportDialog = false
            importText = ""
            importError = null
        }

        val submitText: (String, String) -> Unit = submit@{ rawText, fallbackName ->
            val trimmed = rawText.trim()
            if (trimmed.isEmpty()) {
                importError = getString(R.string.import_empty_error)
                return@submit
            }
            val parsed = localizeNames(ProfileParser.parseSubscription(trimmed, fallbackName))
            if (parsed.isNotEmpty()) {
                saveProfiles(parsed)
                return@submit
            }
            if (trimmed.startsWith("http://", ignoreCase = true) ||
                trimmed.startsWith("https://", ignoreCase = true)
            ) {
                val subscriptionName = fallbackName.ifBlank {
                    try {
                        Uri.parse(trimmed).host ?: getString(R.string.profiles_default_subscription)
                    } catch (e: Exception) {
                        getString(R.string.profiles_default_subscription)
                    }
                }
                scope.launch {
                    importing = true
                    importError = null
                    val result = withContext(Dispatchers.IO) {
                        runCatching { fetchSubscriptionProfiles(trimmed, subscriptionName) }
                    }
                    importing = false
                    result.onSuccess { fetched ->
                        val localized = localizeNames(fetched)
                        if (localized.isEmpty()) {
                            importError = getString(R.string.import_empty_error)
                        } else {
                            saveProfiles(localized)
                        }
                    }.onFailure { error ->
                        importError = getString(
                            R.string.import_subscription_error,
                            error.message ?: ""
                        )
                    }
                }
            } else {
                importError = getString(R.string.import_empty_error)
            }
        }

        val filePicker = rememberLauncherForActivityResult(
            ActivityResultContracts.OpenDocument()
        ) { uri: Uri? ->
            if (uri != null) {
                val loaded = readProfileFileText(uri)
                if (loaded == null) {
                    importError = getString(R.string.import_empty_error)
                } else {
                    submitText(loaded.first, loaded.second)
                }
            }
        }

        LaunchedEffect(showImportDialog) {
            if (showImportDialog && importText.isBlank()) {
                try {
                    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                    val clip = clipboard?.primaryClip?.getItemAt(0)
                        ?.coerceToText(context)?.toString().orEmpty()
                    if (clip.isNotBlank() &&
                        (clip.contains("://") || ProfileParser.looksLikeRawConfig(clip)) &&
                        clip.length <= MAX_CLIPBOARD_PREFILL
                    ) {
                        importText = clip
                    }
                } catch (e: Exception) {
                    // Clipboard access is best-effort.
                }
            }
        }

        ScreenScaffold(
            title = stringResource(R.string.profiles_title),
            onBack = onBack,
            actions = {
                TextButton(onClick = { showImportDialog = true }) {
                    Icon(Icons.Default.Add, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text(stringResource(R.string.import_config))
                }
            }
        ) { padding ->
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(padding)
                    .verticalScroll(rememberScrollState())
                    .padding(horizontal = 20.dp)
                    .padding(bottom = 24.dp)
            ) {
                Text(
                    text = stringResource(R.string.profiles_count, profiles.size),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(10.dp))
                if (profiles.isEmpty()) {
                    SectionCard {
                        Text(
                            text = stringResource(R.string.profiles_empty),
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(12.dp))
                        Button(
                            onClick = { showImportDialog = true },
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(16.dp)
                        ) {
                            Text(stringResource(R.string.import_action))
                        }
                    }
                } else {
                    profiles.forEach { profile ->
                        ProfileCard(
                            profile = profile,
                            isActive = profile.id == activeId,
                            onSelect = {
                                store.activeProfileId = profile.id
                                reload()
                                Toast.makeText(
                                    context,
                                    getString(R.string.profile_selected),
                                    Toast.LENGTH_SHORT
                                ).show()
                            },
                            onDelete = {
                                store.delete(profile.id)
                                reload()
                            }
                        )
                        Spacer(Modifier.height(10.dp))
                    }
                }
            }
        }

        if (showImportDialog) {
            AlertDialog(
                onDismissRequest = { if (!importing) showImportDialog = false },
                title = { Text(stringResource(R.string.import_title)) },
                text = {
                    Column {
                        OutlinedTextField(
                            value = importText,
                            onValueChange = {
                                importText = it
                                importError = null
                            },
                            label = { Text(stringResource(R.string.import_hint)) },
                            minLines = 4,
                            enabled = !importing,
                            shape = RoundedCornerShape(14.dp),
                            modifier = Modifier.fillMaxWidth()
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            text = stringResource(R.string.import_formats_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        if (importError != null) {
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = importError.orEmpty(),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                        Spacer(Modifier.height(8.dp))
                        OutlinedButton(
                            onClick = { filePicker.launch(arrayOf("*/*")) },
                            enabled = !importing,
                            modifier = Modifier.fillMaxWidth(),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Text(stringResource(R.string.import_from_file))
                        }
                    }
                },
                confirmButton = {
                    TextButton(
                        onClick = { submitText(importText, "") },
                        enabled = !importing
                    ) {
                        if (importing) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(16.dp),
                                strokeWidth = 2.dp
                            )
                        } else {
                            Text(stringResource(R.string.import_action))
                        }
                    }
                },
                dismissButton = {
                    TextButton(
                        onClick = { showImportDialog = false },
                        enabled = !importing
                    ) {
                        Text(stringResource(R.string.cancel))
                    }
                }
            )
        }
    }

    @Composable
    private fun ProfileCard(
        profile: VpnProfile,
        isActive: Boolean,
        onSelect: () -> Unit,
        onDelete: () -> Unit
    ) {
        val rawFormat = if (profile.rawConfig.trimStart().startsWith("{")) "JSON" else "YAML"
        val detail = if (profile.protocol == ProfileProtocol.RAW) {
            stringResource(R.string.profile_raw_detail, rawFormat)
        } else {
            "${profile.protocol.id.uppercase()} • ${profile.endpoint}"
        }
        Card(
            modifier = Modifier
                .fillMaxWidth()
                .clickable(onClick = onSelect),
            shape = RoundedCornerShape(22.dp),
            colors = CardDefaults.cardColors(
                containerColor = if (isActive) {
                    MaterialTheme.colorScheme.secondaryContainer
                } else {
                    MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.45f)
                }
            ),
            border = BorderStroke(
                width = if (isActive) 2.dp else 1.dp,
                color = if (isActive) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)
                }
            )
        ) {
            Row(
                modifier = Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Surface(
                    shape = CircleShape,
                    color = if (isActive) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.primaryContainer
                    },
                    modifier = Modifier.size(42.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = profile.protocol.id.take(3).uppercase(),
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.Bold,
                            color = if (isActive) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onPrimaryContainer
                            }
                        )
                    }
                }
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .padding(horizontal = 12.dp)
                ) {
                    Text(
                        text = profile.name,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = if (isActive) {
                            MaterialTheme.colorScheme.onSecondaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = detail,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    if (isActive) {
                        Text(
                            text = stringResource(R.string.profile_active),
                            style = MaterialTheme.typography.labelSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                    }
                }
                IconButton(onClick = onDelete) {
                    Icon(
                        imageVector = Icons.Default.Delete,
                        contentDescription = stringResource(R.string.delete),
                        tint = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    }

    companion object {
        const val EXTRA_SHOW_IMPORT = "show_import"
        private const val MAX_CLIPBOARD_PREFILL = 20_000
        private const val MAX_CONFIG_CHARS = 1_000_000
    }
}
