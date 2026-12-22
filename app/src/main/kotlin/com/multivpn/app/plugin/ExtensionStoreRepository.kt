package com.multivpn.app.plugin

import android.content.Context
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.io.IOException

/**
 * Result of synchronising the catalog with the repository `store/` folder.
 */
data class StoreSyncResult(
    val cores: List<PluginCore>,
    /** Number of store files copied into the local cache during this sync. */
    val updatedFiles: Int,
    val source: String
)

/**
 * Extension store backed by the repository folder `store/` and a local copy
 * inside the app sandbox.
 *
 * Sources, in priority order:
 *  1. bundled assets (`assets/store/`) generated from the repository `store/`
 *     folder at build time by the `syncStoreAssets` Gradle task;
 *  2. local cache copied into `filesDir/extension_store/`;
 *  3. remote repository `store/` (raw GitHub): `index.json` lists extension
 *     descriptor files, each fetched and automatically copied into the local
 *     cache whenever its contents change.
 */
class ExtensionStoreRepository(
    context: Context,
    private val pluginManager: PluginManager,
    private val okHttpClient: OkHttpClient = OkHttpClient()
) {

    private val appContext = context.applicationContext
    private val cacheDir = File(appContext.filesDir, CACHE_DIR)

    @Volatile
    private var cachedCores: List<PluginCore> = emptyList()

    /** Latest catalogue known without touching the network. */
    fun loadLocal(): List<PluginCore> {
        if (cachedCores.isNotEmpty()) return cachedCores
        val cached = readFromDirectory(cacheDir)
        val cores = if (cached.isNotEmpty()) cached else readBundled()
        cachedCores = cores
        return cores
    }

    fun cachedCores(): List<PluginCore> = cachedCores

    /**
     * Fetch `store/index.json` plus every referenced extension descriptor from
     * the repository, compare with the local cache and copy changed files into
     * `filesDir/extension_store/`. Blocking — call from a background thread.
     */
    @Throws(IOException::class)
    fun syncFromRepo(): StoreSyncResult {
        val indexText = fetchText(RAW_BASE + "index.json")
        val files = linkedMapOf<String, String>()
        val cores = parseIndex(indexText) { relativePath ->
            val safe = safeRelativePath(relativePath)
            if (safe.isEmpty()) null else {
                val text = fetchText(RAW_BASE + safe)
                files[safe] = text
                text
            }
        }
        if (cores.isEmpty()) {
            throw IOException("Extension store has no valid extensions")
        }

        var updated = 0
        try {
            cacheDir.mkdirs()
            val indexFile = File(cacheDir, "index.json")
            if (!indexFile.exists() || indexFile.readText() != indexText) {
                indexFile.writeText(indexText)
                updated++
            }
            for ((relativePath, text) in files) {
                val target = File(cacheDir, relativePath)
                if (!target.exists() || target.readText() != text) {
                    target.parentFile?.mkdirs()
                    target.writeText(text)
                    updated++
                }
            }
        } catch (e: Exception) {
            // A cache write failure must not hide a successful catalogue fetch.
            Timber.w(e, "Could not update extension store cache")
        }

        cachedCores = cores
        return StoreSyncResult(cores, updated, "repository")
    }

    /** Status snapshot for catalogue extensions plus custom user binaries. */
    fun statuses(): List<CoreStatus> {
        val catalogue = cachedCores.map { core ->
            CoreStatus(
                core = core,
                state = pluginManager.state(core.id),
                binaryPath = pluginManager.binaryPath(core.id),
                message = null,
                installedVersion = pluginManager.installedVersion(core.id)
            )
        }
        val custom = pluginManager.customCores().map { info ->
            CoreStatus(
                core = PluginCore(
                    id = info.id,
                    displayName = info.displayName,
                    description = "Custom user-installed core",
                    downloadUrl = "",
                    fileName = info.binaryName,
                    archiveFormat = ArchiveFormat.TAR_GZ,
                    binaryName = info.binaryName,
                    version = "",
                    architecture = ""
                ),
                state = if (info.binaryPath.isNotEmpty()) CoreState.INSTALLED else CoreState.NOT_INSTALLED,
                binaryPath = info.binaryPath.ifEmpty { null },
                message = null,
                installedVersion = ""
            )
        }
        return catalogue + custom
    }

    /** Path of the remote index, useful for diagnostics / UI hints. */
    fun remoteIndexUrl(): String = RAW_BASE + "index.json"

    // ---------------------------------------------------------------- sources

    private fun readBundled(): List<PluginCore> = try {
        val assets = appContext.assets
        val indexText = assets.open("store/index.json").bufferedReader(Charsets.UTF_8).use { it.readText() }
        parseIndex(indexText) { relativePath ->
            val safe = safeRelativePath(relativePath)
            if (safe.isEmpty()) null else {
                assets.open("store/$safe").bufferedReader(Charsets.UTF_8).use { it.readText() }
            }
        }
    } catch (e: Exception) {
        Timber.w(e, "Bundled extension store is unavailable")
        emptyList()
    }

    private fun readFromDirectory(dir: File): List<PluginCore> {
        val indexFile = File(dir, "index.json")
        if (!indexFile.isFile) return emptyList()
        return try {
            parseIndex(indexFile.readText()) { relativePath ->
                val safe = safeRelativePath(relativePath)
                val file = File(dir, safe)
                if (safe.isNotEmpty() && file.isFile) file.readText() else null
            }
        } catch (e: Exception) {
            Timber.w(e, "Cached extension store is unreadable")
            emptyList()
        }
    }

    private fun parseIndex(
        indexText: String,
        readFile: (String) -> String?
    ): List<PluginCore> {
        val root = JSONObject(indexText)
        val array: JSONArray = root.optJSONArray("extensions")
            ?: root.optJSONArray("plugins")
            ?: JSONArray()
        val cores = mutableListOf<PluginCore>()
        for (i in 0 until array.length()) {
            val item = array.optJSONObject(i) ?: continue
            val relativePath = item.optString("file", "")
            val descriptor = if (relativePath.isNotBlank()) {
                val text = readFile(relativePath)
                if (text.isNullOrBlank()) null else try {
                    JSONObject(text)
                } catch (e: Exception) {
                    Timber.w(e, "Invalid extension descriptor $relativePath")
                    null
                }
            } else {
                item
            }
            if (descriptor != null) {
                parseCore(descriptor)?.let { core ->
                    if (cores.none { it.id.equals(core.id, ignoreCase = true) }) cores.add(core)
                }
            }
        }
        return cores
    }

    private fun parseCore(item: JSONObject): PluginCore? {
        val id = item.optString("id", item.optString("name", "").lowercase().replace(' ', '-'))
        if (id.isBlank()) return null
        val format = when (item.optString("archiveFormat", "tar.gz").lowercase()) {
            "zip" -> ArchiveFormat.ZIP
            "gz" -> ArchiveFormat.GZ
            else -> ArchiveFormat.TAR_GZ
        }
        return PluginCore(
            id = id,
            displayName = item.optString("name", item.optString("displayName", id)),
            description = item.optString("description", ""),
            downloadUrl = item.optString("downloadUrl", ""),
            fileName = item.optString("fileName", id),
            archiveFormat = format,
            binaryName = item.optString("binaryName", id),
            version = item.optString("version", ""),
            architecture = item.optString("architecture", ""),
            sha256 = item.optString("sha256", "")
        )
    }

    private fun fetchText(url: String): String {
        val request = Request.Builder()
            .url(url)
            .header("User-Agent", "MultiVPN/1.1")
            .header("Cache-Control", "no-cache")
            .build()
        okHttpClient.newCall(request).execute().use { response ->
            if (!response.isSuccessful) {
                throw IOException("HTTP ${response.code} for $url")
            }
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
        const val CACHE_DIR = "extension_store"
        const val RAW_BASE =
            "https://raw.githubusercontent.com/$REPO_OWNER/$REPO_NAME/$STORE_BRANCH/$STORE_FOLDER/"
    }
}
