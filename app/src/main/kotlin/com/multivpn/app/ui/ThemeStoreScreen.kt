package com.multivpn.app.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.multivpn.app.R
import com.multivpn.app.theme.AppTheme
import com.multivpn.app.theme.ThemeEntry
import com.multivpn.app.theme.ThemeManager
import com.multivpn.app.theme.ThemeRuntime
import com.multivpn.app.theme.ThemeSource
import com.multivpn.app.ui.theme.LocalAppTheme
import com.multivpn.app.ui.theme.resolveAppThemeTokens
import com.multivpn.app.ui.theme.toThemeColor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val MAX_THEME_FILE_CHARS = 128 * 1024

/**
 * Theme marketplace backed by the repository folder store/themes/.
 *
 * - automatically scans bundled assets + local cache + custom imports;
 * - syncs store/themes/index.json and every referenced theme from GitHub;
 * - compact cards preview the theme palette and density tokens live;
 * - actions: Apply, Export JSON, Import (clipboard or file), Material You.
 */
@Composable
fun ThemeStoreContent(
    modifier: Modifier = Modifier,
    onThemeApplied: (AppTheme) -> Unit = {},
    onResetDefault: () -> Unit = {}
) {
    val context = LocalContext.current
    val themeManager = remember { ThemeManager.getInstance(context) }
    val scope = rememberCoroutineScope()
    val pageTokens = LocalAppTheme.current
    val entries = ThemeRuntime.availableThemes
    val currentTheme = ThemeRuntime.currentTheme

    var busy by remember { mutableStateOf(false) }
    var message by remember { mutableStateOf("") }
    var showImportDialog by remember { mutableStateOf(false) }

    val importRaw: (String) -> Unit = { raw ->
        val result = themeManager.importTheme(raw)
        val imported = result.theme
        if (result.isSuccess && imported != null) {
            message = context.getString(R.string.theme_imported, imported.meta.name)
        } else {
            val details = result.errors.joinToString("; ").ifBlank { "?" }
            message = context.getString(R.string.theme_import_error, details)
        }
        showImportDialog = false
    }

    val filePicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val raw = try {
                context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use {
                    it.readText().take(MAX_THEME_FILE_CHARS)
                }
            } catch (e: Exception) {
                null
            }
            if (raw.isNullOrBlank()) {
                message = context.getString(R.string.theme_import_error, "empty file")
            } else {
                importRaw(raw)
            }
        }
    }

    val syncThemes: () -> Unit = {
        if (!busy) {
            busy = true
            message = context.getString(R.string.theme_store_syncing)
            scope.launch {
                try {
                    val result = withContext(Dispatchers.IO) { themeManager.syncFromRepo() }
                    themeManager.loadThemes()
                    message = if (result.updatedFiles > 0) {
                        context.getString(R.string.theme_store_synced, result.count, result.updatedFiles)
                    } else {
                        context.getString(R.string.theme_store_up_to_date, result.count)
                    }
                } catch (e: Exception) {
                    message = context.getString(
                        R.string.theme_store_error,
                        e.message ?: e.javaClass.simpleName
                    )
                } finally {
                    busy = false
                }
            }
        }
    }

    LaunchedEffect(Unit) {
        themeManager.loadThemes()
        if (!themeManager.hasSyncedOnce()) syncThemes()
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
                .padding(bottom = 24.dp)
        ) {
            Text(
                text = stringResource(R.string.themes_title),
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
            Text(
                text = stringResource(R.string.themes_subtitle),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(pageTokens.elementGap))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(pageTokens.elementGap)
            ) {
                Button(
                    onClick = syncThemes,
                    enabled = !busy,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = pageTokens.buttonHeight),
                    shape = RoundedCornerShape(pageTokens.buttonCorner),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    if (busy) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(14.dp),
                            strokeWidth = 2.dp,
                            color = MaterialTheme.colorScheme.onPrimary
                        )
                    } else {
                        Icon(
                            Icons.Default.Refresh,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(
                            if (busy) R.string.theme_store_syncing else R.string.theme_store_sync
                        ),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = { showImportDialog = true },
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = pageTokens.buttonHeight),
                    shape = RoundedCornerShape(pageTokens.buttonCorner),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.theme_import),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            if (currentTheme != null) {
                TextButton(
                    onClick = {
                        themeManager.resetToMaterialYou()
                        onResetDefault()
                        message = context.getString(R.string.theme_reset_done)
                    },
                    contentPadding = PaddingValues(horizontal = 4.dp, vertical = 4.dp)
                ) {
                    Text(stringResource(R.string.theme_use_material_you))
                }
            }
            if (message.isNotBlank()) {
                Text(
                    text = message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(top = 2.dp, bottom = 6.dp)
                )
            }
            Spacer(Modifier.height(4.dp))

            if (entries.isEmpty()) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    shape = RoundedCornerShape(pageTokens.cardCorner),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(pageTokens.borderWidth, MaterialTheme.colorScheme.outlineVariant)
                ) {
                    Text(
                        text = stringResource(R.string.theme_store_empty),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(pageTokens.cardPadding)
                    )
                }
            } else {
                entries.forEach { entry ->
                    ThemeCard(
                        entry = entry,
                        applied = currentTheme?.meta?.id == entry.theme.meta.id,
                        onApply = {
                            themeManager.applyTheme(entry.theme)
                            onThemeApplied(entry.theme)
                            message = context.getString(R.string.theme_applied, entry.theme.meta.name)
                        },
                        onExport = {
                            val json = themeManager.exportTheme(entry.theme)
                            copyToClipboard(context, entry.theme.meta.name, json)
                            message = context.getString(R.string.theme_exported)
                            Toast.makeText(context, R.string.copied_to_clipboard, Toast.LENGTH_SHORT).show()
                        }
                    )
                    Spacer(Modifier.height(pageTokens.elementGap))
                }
            }
        }
    }

    if (showImportDialog) {
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = { Text(stringResource(R.string.theme_import_title)) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.theme_import_hint),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(
                        onClick = {
                            val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                            val clip = clipboard?.primaryClip
                            val text = if (clip != null && clip.itemCount > 0) {
                                clip.getItemAt(0).coerceToText(context)?.toString()
                            } else {
                                null
                            }
                            if (text.isNullOrBlank()) {
                                message = context.getString(R.string.theme_import_error, "clipboard is empty")
                                showImportDialog = false
                            } else {
                                importRaw(text)
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(pageTokens.buttonCorner)
                    ) {
                        Text(stringResource(R.string.theme_import_clipboard))
                    }
                    OutlinedButton(
                        onClick = {
                            showImportDialog = false
                            filePicker.launch(arrayOf("*/*"))
                        },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(pageTokens.buttonCorner)
                    ) {
                        Text(stringResource(R.string.theme_import_file))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text(stringResource(R.string.cancel))
                }
            }
        )
    }
}

@Composable
private fun ThemeCard(
    entry: ThemeEntry,
    applied: Boolean,
    onApply: () -> Unit,
    onExport: () -> Unit
) {
    val theme = entry.theme
    val tokens = remember(theme) { resolveAppThemeTokens(theme) }
    val background = theme.colors.bgPrimary.toThemeColor()
    val card = theme.colors.bgCard.toThemeColor(Color(0xFF181C24))
    val hover = theme.colors.bgHover.toThemeColor(Color(0xFF222733))
    val textPrimary = theme.colors.textPrimary.toThemeColor(Color(0xFFF3F4F6))
    val textSecondary = theme.colors.textSecondary.toThemeColor(Color(0xFF9CA3AF))
    val accent = theme.colors.accentPrimary.toThemeColor(Color(0xFF3B82F6))
    val accentText = theme.colors.accentText.toThemeColor(Color.White)
    val border = theme.colors.border.toThemeColor(Color(0xFF262B36))
    val swatches = listOf(
        theme.colors.bgPrimary, theme.colors.bgSecondary, theme.colors.bgCard,
        theme.colors.bgHover, theme.colors.accentPrimary, theme.colors.textPrimary,
        theme.colors.statusConnected, theme.colors.statusError
    )

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(tokens.cardCorner),
        colors = CardDefaults.cardColors(containerColor = card),
        border = BorderStroke(tokens.borderWidth.coerceAtLeast(1.dp), border)
    ) {
        Column(modifier = Modifier.padding(tokens.cardPadding)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            text = theme.meta.name,
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = textPrimary,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false)
                        )
                        if (applied) {
                            Spacer(Modifier.width(6.dp))
                            Surface(
                                shape = RoundedCornerShape(50),
                                color = accent
                            ) {
                                Text(
                                    text = stringResource(R.string.theme_current),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accentText,
                                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                )
                            }
                        }
                    }
                    Text(
                        text = "${theme.meta.author} • v${theme.meta.version}",
                        style = MaterialTheme.typography.bodySmall,
                        color = textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                Spacer(Modifier.width(6.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = hover
                ) {
                    Text(
                        text = stringResource(sourceLabel(entry.source)),
                        style = MaterialTheme.typography.labelSmall,
                        color = textSecondary,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
            if (theme.meta.description.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(
                    text = theme.meta.description,
                    style = MaterialTheme.typography.bodySmall,
                    color = textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Spacer(Modifier.height(8.dp))
            // Palette preview strip.
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                swatches.forEach { hex ->
                    Surface(
                        modifier = Modifier
                            .weight(1f)
                            .height(12.dp),
                        shape = RoundedCornerShape(4.dp),
                        color = hex.toThemeColor(card)
                    ) {}
                }
            }
            Spacer(Modifier.height(8.dp))
            // Live density preview: actual theme button height and base font size.
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                Surface(
                    shape = RoundedCornerShape(tokens.buttonCorner),
                    color = accent,
                    modifier = Modifier
                        .height(tokens.buttonHeight.coerceIn(32.dp, 44.dp))
                        .width(54.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Text(
                            text = "Aa",
                            color = accentText,
                            fontSize = tokens.fontSizeBase,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1
                        )
                    }
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = stringResource(
                            R.string.theme_density_line,
                            theme.density.scale,
                            theme.density.buttonHeight,
                            theme.density.cardPadding,
                            theme.density.fontSizeBase
                        ),
                        style = MaterialTheme.typography.bodySmall,
                        color = textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = stringResource(
                            R.string.theme_effects_line,
                            theme.shapeAndEffects.borderRadiusCard,
                            theme.shapeAndEffects.cardBlur
                        ),
                        style = MaterialTheme.typography.labelSmall,
                        color = textSecondary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(tokens.elementGap)
            ) {
                Button(
                    onClick = onApply,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = tokens.buttonHeight),
                    shape = RoundedCornerShape(tokens.buttonCorner),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = accent,
                        contentColor = accentText
                    ),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.theme_apply),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                OutlinedButton(
                    onClick = onExport,
                    modifier = Modifier
                        .weight(1f)
                        .heightIn(min = tokens.buttonHeight),
                    shape = RoundedCornerShape(tokens.buttonCorner),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = textPrimary),
                    contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = stringResource(R.string.theme_export),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
        }
    }
}

private fun sourceLabel(source: ThemeSource): Int = when (source) {
    ThemeSource.BUNDLED -> R.string.theme_source_bundled
    ThemeSource.CACHE -> R.string.theme_source_cache
    ThemeSource.CUSTOM -> R.string.theme_source_custom
}

private fun copyToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager ?: return
    clipboard.setPrimaryClip(ClipData.newPlainText(label, text))
}
