package com.multivpn.app.theme

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.multivpn.app.data.PreferenceHelper
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.io.IOException

enum class ThemeSource(val id: String) {
    BUNDLED("bundled"),
    CACHE("cache"),
    CUSTOM("custom")
}

data class ThemeEntry(
    val theme: AppTheme,
    val source: ThemeSource
)

data class ThemeSyncResult(
    val count: Int,
    val updatedFiles: Int,
    val source: String
)

data class ThemeImportResult(
    val theme: AppTheme?,
    val errors: List<String> = emptyList(),
    val warnings: List<String> = emptyList()
) {
    val isSuccess: Boolean get() = theme != null
}

/**
 * Compose-observable runtime state shared by all screens. ThemeManager updates
 * it whenever a theme is restored, applied, imported or synced from store/.
 */
object ThemeRuntime {
    val fallbackTheme: AppTheme = ThemeDefaults.theme("material-you", "Material You")

    var currentTheme by mutableStateOf<AppTheme?>(null)
    var availableThemes by mutableStateOf<List<ThemeEntry>>(emptyList())
    var cssVariables by mutableStateOf(ThemeCss.rootVariables(fallbackTheme))
    var themeColorMeta by mutableStateOf(ThemeCss.themeColorMeta(fallbackTheme))
}

/**
 * Central theme engine for MultiVPN.
 *
 * Themes live in the repository folder `store/themes/`. They are bundled into
 * assets at build time (syncStoreAssets), cached in filesDir/theme_store by
 * remote sync and can be imported as custom themes into filesDir/custom_themes.
 *
 * On native Android, applying a theme:
 *   - provides the JSON tokens to Compose via [ThemeRuntime.currentTheme],
 *   - updates system bar colours from `colors.bgPrimary` (the native analog of
 *     `<meta name="theme-color">`),
 *   - regenerates CSS variables for `:root` and the theme-color meta tag,
 *   - writes a standalone Html theme bridge document for WebView compatibility.
 */
class ThemeManager private constructor(context: Context) {

    private val appContext = context.applicationContext
    private val prefs = PreferenceHelper(appContext)
    private val httpClient = OkHttpClient()
    private val cacheDir = File(appContext.filesDir, CACHE_DIR)
    private val customDir = File(appContext.filesDir, CUSTOM_DIR)
    private val bridgeFile = File(appContext.filesDir, BRIDGE_FILE)
    private val syncLock = Any()

    @Volatile
    private var syncedOnce = false

    init {
        restoreSelectedTheme()
        loadThemes()
    }

    fun hasSyncedOnce(): Boolean = syncedOnce

    /** Restore the persisted custom theme (or Material You when none is selected). */
    fun restoreSelectedTheme() {
        val saved = prefs.selectedThemeJson
        if (saved.isBlank()) {
            publish(null, persist = false)
            return
        }
        val parsed = ThemeParser.parse(saved)
        if (parsed.isValid) {
            publish(parsed.theme, persist = false)
        } else {
            Timber.w("Saved theme is invalid; falling back to Material You")
            publish(null, persist = false)
        }
    }

    /**
     * Auto-scan every theme JSON file in bundled assets, sync cache and custom
     * imports. Later sources override earlier ones by theme id. The catalog
     * index.json file is intentionally skipped because it is not a theme.
     */
    fun loadThemes(): List<ThemeEntry> {
        val list = collectThemes()
        ThemeRuntime.availableThemes = list
        return list
    }

    /** Pure scan (no Compose state writes) so it is safe on IO threads. */
    private fun collectThemes(): List<ThemeEntry> {
        val merged = linkedMapOf<String, ThemeEntry>()

        scanAssetThemes().forEach { merged[it.theme.meta.id] = it }
        scanDirectory(cacheDir, ThemeSource.CACHE).forEach { merged[it.theme.meta.id] = it }
        scanDirectory(customDir, ThemeSource.CUSTOM).forEach { merged[it.theme.meta.id] = it }

        return merged.values.toList()
    }

    fun entryFor(id: String): ThemeEntry? =
        ThemeRuntime.availableThemes.firstOrNull { it.theme.meta.id.equals(id, ignoreCase = true) }

    /**
     * Synchronise `store/themes/` from the repository (raw GitHub): index.json
     * lists theme files, each is downloaded, validated and copied into the
     * local theme cache. Blocking — call from a background thread.
     */
    @Throws(IOException::class)
    fun syncFromRepo(): ThemeSyncResult = synchronized(syncLock) {
        val indexText = fetchText(RAW_BASE + "index.json")
        val root = try {
            JSONObject(indexText)
        } catch (e: Exception) {
            throw IOException("Theme index is not valid JSON", e)
        }
        val array: JSONArray = root.optJSONArray("themes")
            ?: throw IOException("Theme index has no 'themes' array")
        if (array.length() == 0) throw IOException("Theme index is empty")

        val validFiles = linkedMapOf<String, String>()
        for (i in 0 until array.length()) {
            val item = array.opt(i)
            val relativePath = when (item) {
                is JSONObject -> item.optString("file", "")
                is String -> item
                else -> ""
            }
            val safe = safeRelativePath(relativePath)
            if (safe.isEmpty()) {
                Timber.w("Skipping theme entry with invalid file path at index $i")
                continue
            }
            val text = fetchText(RAW_BASE + safe)
            val parsed = ThemeParser.parse(text)
            if (!parsed.isValid) {
                Timber.w("Skipping invalid theme $safe: ${parsed.errors.joinToString("; ")}")
                continue
            }
            validFiles[safe] = text
        }
        if (validFiles.isEmpty()) throw IOException("Theme catalog has no valid themes")

        var updated = 0
        try {
            cacheDir.mkdirs()
            val indexFile = File(cacheDir, "index.json")
            if (!indexFile.exists() || indexFile.readText() != indexText) {
                indexFile.writeText(indexText)
                updated++
            }
            for ((relativePath, text) in validFiles) {
                val target = File(cacheDir, relativePath)
                if (!target.exists() || target.readText() != text) {
                    target.parentFile?.mkdirs()
                    target.writeText(text)
                    updated++
                }
            }
        } catch (e: Exception) {
            Timber.w(e, "Could not update theme cache")
        }

        val themes = collectThemes()
        syncedOnce = true
        return ThemeSyncResult(themes.size, updated, "repository")
    }

    /** Apply a theme: update native tokens, CSS variables, meta and system bar. */
    fun applyTheme(theme: AppTheme) {
        publish(theme, persist = true)
    }

    fun applyThemeById(id: String): Boolean {
        val entry = entryFor(id) ?: return false
        applyTheme(entry.theme)
        return true
    }

    /** Reset to Material You dynamic colours (no JSON theme applied). */
    fun resetToMaterialYou() {
        publish(null, persist = true)
    }

    /**
     * Parse and validate an imported theme document (clipboard or file), save
     * it as a custom theme and rescan the catalog. The caller can then apply it.
     */
    fun importTheme(raw: String): ThemeImportResult {
        val parsed = ThemeParser.parse(raw)
        val theme = parsed.theme
        if (!parsed.isValid) {
            return ThemeImportResult(null, parsed.errors, parsed.warnings)
        }
        return try {
            customDir.mkdirs()
            val target = File(customDir, "${theme.meta.id}.json")
            target.writeText(ThemeParser.exportJson(theme))
            loadThemes()
            ThemeImportResult(theme, emptyList(), parsed.warnings)
        } catch (e: Exception) {
            ThemeImportResult(null, listOf(e.message ?: "Could not save theme"), parsed.warnings)
        }
    }

    fun exportTheme(theme: AppTheme): String = ThemeParser.exportJson(theme)

    fun cssVariables(theme: AppTheme): String = ThemeCss.rootVariables(theme)

    fun themeColorMeta(theme: AppTheme): String = ThemeCss.themeColorMeta(theme)

    private fun publish(theme: AppTheme?, persist: Boolean) {
        ThemeRuntime.currentTheme = theme
        val cssTheme = theme ?: ThemeRuntime.fallbackTheme
        ThemeRuntime.cssVariables = ThemeCss.rootVariables(cssTheme)
        ThemeRuntime.themeColorMeta = ThemeCss.themeColorMeta(cssTheme)
        if (persist) {
            prefs.selectedThemeId = theme?.meta?.id.orEmpty()
            prefs.selectedThemeJson = theme?.let { ThemeParser.exportJson(it) }.orEmpty()
        }
        writeBridge(cssTheme)
    }

    private fun writeBridge(theme: AppTheme) {
        try {
            bridgeFile.parentFile?.mkdirs()
            bridgeFile.writeText(ThemeCss.bridgeDocument(theme))
        } catch (e: Exception) {
            Timber.w(e, "Could not write theme bridge document")
        }
    }

    private fun scanAssetThemes(): List<ThemeEntry> {
        val result = mutableListOf<ThemeEntry>()
        try {
            val assets = appContext.assets
            val files = assets.list(ASSET_THEME_DIR) ?: emptyArray()
            for (name in files.sorted()) {
                if (!name.endsWith(".json", ignoreCase = true) || name.equals("index.json", ignoreCase = true)) continue
                try {
                    val raw = assets.open("$ASSET_THEME_DIR/$name").bufferedReader(Charsets.UTF_8).use { it.readText() }
                    parseEntry(raw, ThemeSource.BUNDLED, "assets/$ASSET_THEME_DIR/$name")?.let { result.add(it) }
                } catch (e: Exception) {
                    Timber.w(e, "Could not read bundled theme $name")
                }
            }
        } catch (e: Exception) {
            Timber.w(e, "Bundled themes are unavailable")
        }
        return result
    }

    private fun scanDirectory(dir: File, source: ThemeSource): List<ThemeEntry> {
        if (!dir.isDirectory) return emptyList()
        val result = mutableListOf<ThemeEntry>()
        dir.listFiles()
            ?.filter { it.isFile && it.extension.equals("json", ignoreCase = true) && !it.name.equals("index.json", ignoreCase = true) }
            ?.sortedBy { it.name }
            ?.forEach { file ->
                try {
                    parseEntry(file.readText(), source, file.name)?.let { result.add(it) }
                } catch (e: Exception) {
                    Timber.w(e, "Could not read theme ${file.name}")
                }
            }
        return result
    }

    private fun parseEntry(raw: String, source: ThemeSource, label: String): ThemeEntry? {
        val parsed = ThemeParser.parse(raw)
        if (!parsed.isValid) {
            Timber.w("Ignoring invalid theme %s: %s", label, parsed.errors.joinToString("; "))
            return null
        }
        return ThemeEntry(parsed.theme, source)
    }

    private fun fetchText(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "MultiVPN/1.1")
            .header("Cache-Control", "no-cache")
            .build()
        httpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) throw IOException("HTTP ${response.code} for $url")
            return response.body?.string() ?: throw IOException("Empty response for $url")
        }
    }

    private fun safeRelativePath(path: String): String =
        path.replace('\\', '/')
            .trimStart('/')
            .split('/')
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .joinToString("/")

    companion object {
        const val REPO_OWNER = "gidtfrhipoppppp-sudo"
        const val REPO_NAME = "MultiVPN"
        const val STORE_BRANCH = "main"
        const val STORE_FOLDER = "store"
        const val THEMES_FOLDER = "themes"
        const val ASSET_THEME_DIR = "store/themes"
        const val CACHE_DIR = "theme_store"
        const val CUSTOM_DIR = "custom_themes"
        const val BRIDGE_FILE = "theme_bridge/current-theme.html"
        const val RAW_BASE =
            "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$STORE_BRANCH/$STORE_FOLDER/$THEMES_FOLDER/"

        @Volatile
        private var instance: ThemeManager? = null

        fun getInstance(context: Context): ThemeManager =
            instance ?: synchronized(this) {
                instance ?: ThemeManager(context.applicationContext).also { instance = it }
            }
    }
}
