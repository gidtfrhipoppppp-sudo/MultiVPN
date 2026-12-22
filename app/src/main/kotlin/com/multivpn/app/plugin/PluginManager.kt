package com.multivpn.app.plugin

import android.content.Context
import android.system.Os
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import timber.log.Timber
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.ConcurrentHashMap
import java.util.zip.GZIPInputStream
import java.util.zip.ZipInputStream

/**
 * Downloads, extracts and tracks VPN core binaries.
 *
 * Each core lives under {@code filesDir/cores/<id>/<binaryName>} once installed.
 * Install state is persisted as a small JSON sidecar per core so the list of
 * installed cores survives process restarts.
 */
class PluginManager(
    private val storageDir: File,
    private val okHttpClient: OkHttpClient = OkHttpClient()
) {

    private val states = ConcurrentHashMap<String, CoreState>()
    private val binaryPaths = ConcurrentHashMap<String, String>()
    private val versions = ConcurrentHashMap<String, String>()

    init {
        if (!storageDir.exists()) {
            storageDir.mkdirs()
        }
        loadPersistedCores()
    }

    /** Directory that holds a single core's binary. */
    private fun coreDir(id: String): File = File(storageDir, id.lowercase())

    /** Path to the extracted binary for a core, or null if not installed. */
    fun binaryPath(id: String): String? = binaryPaths[id.lowercase()]

    /** True if the binary file exists on disk. */
    fun isInstalled(id: String): Boolean =
        binaryPath(id)?.let { File(it).exists() } == true

    /** Version of the currently installed core, or empty when unknown. */
    fun installedVersion(id: String): String = versions[id.lowercase()] ?: ""

    /** Runtime state used to render the UI badge. */
    fun state(id: String): CoreState = states[id.lowercase()] ?: CoreState.NOT_INSTALLED

    /**
     * Download the core archive from its downloadUrl, extract the binary,
     * make it executable and persist the install state.
     *
     * @param core the core to install
     * @param onProgress invoked on the main thread with a status line
     * @param onComplete invoked on the main thread with the binary path on success
     *                  or an error message on failure
     */
    fun downloadAndInstall(
        context: Context,
        core: PluginCore,
        onProgress: (String) -> Unit,
        onComplete: (Result<String>) -> Unit
    ) {
        val id = core.id.lowercase()
        states[id] = CoreState.DOWNLOADING
        onProgress("Downloading ${core.displayName}...")
        try {
            val request = Request.Builder().url(core.downloadUrl).build()
            okHttpClient.newCall(request).execute().use { response ->
                if (!response.isSuccessful) {
                    throw IOException("Download failed: HTTP ${response.code}")
                }
                val body = response.body ?: throw IOException("Empty response body")
                val dir = coreDir(id).apply { mkdirs() }
                val archive = File(dir, core.fileName)
                onProgress("Saving ${core.fileName}...")

                body.byteStream().use { input ->
                    FileOutputStream(archive).use { output ->
                        input.copyTo(output)
                    }
                }

                if (core.sha256.isNotBlank()) {
                    onProgress("Verifying ${core.fileName} checksum...")
                    verifySha256(archive, core.sha256)
                }

                states[id] = CoreState.INSTALLING
                onProgress("Extracting ${core.binaryName}...")

                val binary = extractBinary(core, archive, dir)
                makeExecutable(binary)
                binaryPaths[id] = binary.absolutePath
                states[id] = CoreState.INSTALLED
                versions[id] = core.version
                persistCore(id, binary.absolutePath, core.version, core.displayName)

                onProgress("${core.displayName} installed at ${binary.absolutePath}")
                onComplete(Result.success(binary.absolutePath))
            }
        } catch (e: Exception) {
            // Previously this propagated to the caller and left the core
            // stuck in DOWNLOADING state forever.
            states[id] = CoreState.ERROR
            Timber.e(e, "Download/install failed for ${core.displayName}")
            onProgress("Install failed for ${core.displayName}: ${e.message}")
            onComplete(Result.failure(e))
        }
    }


    /**
     * Install a custom (user-provided) core binary from a local input stream.
     *
     * The binary is copied into {@code cores/<id>/<binaryName>}, made executable
     * and checked against {@link ServerBinaryDetector}. If the binary looks like
     * a server (x86_64 Linux) build the install is refused with a clear error
     * so the UI can show the "this is for a server" warning.
     *
     * @param id stable identifier for this custom core
     * @param displayName human-readable name shown in the UI
     * @param binaryName expected file name of the binary
     * @param sourceName original file name / source label (for server detection)
     * @param input stream providing the binary bytes; closed by this method
     * @param onProgress invoked with status lines
     * @return the installed binary path on success
     */
    fun installCustomBinary(
        id: String,
        displayName: String,
        binaryName: String,
        sourceName: String,
        input: java.io.InputStream,
        onProgress: (String) -> Unit
    ): Result<String> {
        val key = id.lowercase()
        return try {
            states[key] = CoreState.INSTALLING
            onProgress("Copying $binaryName...")

            val dir = coreDir(key).apply { mkdirs() }
            val binary = File(dir, binaryName)
            input.use { stream ->
                FileOutputStream(binary).use { out -> stream.copyTo(out) }
            }

            // Refuse server builds before making them executable.
            if (ServerBinaryDetector.isServerBinary(sourceName, binary)) {
                binary.delete()
                states[key] = CoreState.ERROR
                onProgress("Rejected server binary: $sourceName")
                return Result.failure(ServerBinaryException(sourceName))
            }

            makeExecutable(binary)
            binaryPaths[key] = binary.absolutePath
            states[key] = CoreState.INSTALLED
            versions[key] = ""
            persistCustomCore(key, displayName, binaryName, binary.absolutePath)

            onProgress("$displayName installed at ${binary.absolutePath}")
            Result.success(binary.absolutePath)
        } catch (e: Exception) {
            states[key] = CoreState.ERROR
            onProgress("Install failed: ${e.message}")
            Result.failure(e)
        }
    }

    /** List of installed custom (non-catalogue) cores. */
    fun customCores(): List<CustomCoreInfo> {
        val catalogueIds = setOf("sing-box", "xray", "clash", "dnscrypt", "byedpi", "i2pd", "warp")
        return storageDir.listFiles { f -> f.isFile && f.extension == "json" }
            ?.mapNotNull { file ->
                val id = file.nameWithoutExtension.lowercase()
                if (id in catalogueIds) return@mapNotNull null
                try {
                    val json = JSONObject(file.readText())
                    CustomCoreInfo(
                        id = id,
                        displayName = json.optString("displayName", id),
                        binaryName = json.optString("binaryName", id),
                        binaryPath = json.optString("binaryPath", "")
                    )
                } catch (e: Exception) {
                    null
                }
            } ?: emptyList()
    }

    /** Remove a core's binary and persisted state. */
    fun uninstall(id: String): Boolean {
        val key = id.lowercase()
        val dir = coreDir(key)
        if (dir.exists()) {
            dir.deleteRecursively()
        }
        states.remove(key)
        binaryPaths.remove(key)
        versions.remove(key)
        File(storageDir, "$key.json").delete()
        return true
    }

    private fun extractBinary(core: PluginCore, archive: File, dir: File): File {
        return when (core.archiveFormat) {
            ArchiveFormat.TAR_GZ -> extractTarGz(archive, dir, core.binaryName)
            ArchiveFormat.ZIP -> extractZip(archive, dir, core.binaryName)
            ArchiveFormat.GZ -> extractGz(archive, dir, core.binaryName)
        }
    }

    private fun extractTarGz(archive: File, dir: File, binaryName: String): File {
        // Pure-Kotlin tar reader over the gzip stream. The previous version
        // shelled out to a system `tar` binary, which does not exist inside
        // an Android app sandbox, so every tar.gz core failed to install.
        GZIPInputStream(archive.inputStream()).use { gz ->
            val header = ByteArray(512)
            while (true) {
                if (readFully(gz, header) < 512) break
                if (header.all { it == 0.toByte() }) break
                val name = String(header, 0, 100, Charsets.UTF_8).trim('\u0000', ' ')
                val size = parseTarSize(header)
                val typeFlag = header[156].toInt().toChar()
                val isRegular = typeFlag == '0' || typeFlag == '\u0000'
                val safeName = safeRelativePath(name)
                if (isRegular && safeName.isNotBlank()) {
                    val target = File(dir, safeName)
                    target.parentFile?.mkdirs()
                    var remaining = size
                    val buf = ByteArray(8192)
                    FileOutputStream(target).use { out ->
                        while (remaining > 0) {
                            val toRead = minOf(buf.size.toLong(), remaining).toInt()
                            val n = gz.read(buf, 0, toRead)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            remaining -= n
                        }
                    }
                    skipFully(gz, tarPadding(size))
                } else {
                    skipFully(gz, size + tarPadding(size))
                }
            }
        }
        return findBinary(dir, binaryName)
    }

    private fun readFully(input: InputStream, target: ByteArray): Int {
        var total = 0
        while (total < target.size) {
            val n = input.read(target, total, target.size - total)
            if (n < 0) break
            total += n
        }
        return total
    }

    private fun skipFully(input: InputStream, count: Long) {
        var remaining = count
        val buf = ByteArray(8192)
        while (remaining > 0) {
            val n = input.read(buf, 0, minOf(buf.size.toLong(), remaining).toInt())
            if (n < 0) break
            remaining -= n
        }
    }

    private fun tarPadding(size: Long): Long = (512L - (size % 512L)) % 512L

    private fun parseTarSize(header: ByteArray): Long {
        // Size field: 12 bytes at offset 124. ASCII octal, or base-256 when
        // the high bit of the first byte is set (GNU tar large files).
        if (header[124].toInt() and 0x80 != 0) {
            var value = (header[124].toLong() and 0x7F)
            for (i in 125 until 136) {
                value = (value shl 8) or (header[i].toLong() and 0xFF)
            }
            return value
        }
        val text = String(header, 124, 12, Charsets.US_ASCII).trim('\u0000', ' ')
        return text.toLongOrNull(8) ?: 0L
    }

    /** Tar entry name sanitised against path traversal outside [dir]. */
    private fun safeRelativePath(name: String): String =
        name.replace('\\', '/')
            .trimStart('/')
            .split('/')
            .filter { it.isNotEmpty() && it != "." && it != ".." }
            .joinToString("/")

    private fun verifySha256(file: File, expectedHex: String) {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(8192)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                digest.update(buf, 0, n)
            }
        }
        val actual = digest.digest().joinToString("") { "%02x".format(it) }
        if (!actual.equals(expectedHex.trim(), ignoreCase = true)) {
            throw IOException(
                "SHA-256 mismatch for ${file.name}: expected $expectedHex, got $actual"
            )
        }
    }

    private fun extractZip(archive: File, dir: File, binaryName: String): File {
        ZipInputStream(archive.inputStream()).use { zip ->
            var entry = zip.nextEntry
            while (entry != null) {
                val target = File(dir, File(entry.name).name)
                if (!entry.isDirectory) {
                    FileOutputStream(target).use { out -> zip.copyTo(out) }
                    if (target.name == binaryName) {
                        return target
                    }
                }
                entry = zip.nextEntry
            }
        }
        return findBinary(dir, binaryName)
    }

    private fun extractGz(archive: File, dir: File, binaryName: String): File {
        val target = File(dir, binaryName)
        GZIPInputStream(archive.inputStream()).use { input ->
            FileOutputStream(target).use { output -> input.copyTo(output) }
        }
        return target
    }

    private fun findBinary(dir: File, binaryName: String): File {
        val direct = File(dir, binaryName)
        if (direct.exists()) return direct
        return dir.walkTopDown()
            .firstOrNull { it.isFile && it.name == binaryName }
            ?: throw IOException("Binary '$binaryName' not found in archive")
    }

    private fun makeExecutable(file: File) {
        // No external `chmod` binary exists in the app sandbox; use the API.
        try {
            Os.chmod(file.absolutePath, 493) // 0755
        } catch (e: Exception) {
            Timber.w(e, "Os.chmod failed for ${file.absolutePath}, falling back to setExecutable")
            if (!file.setExecutable(true, false)) {
                Timber.w("setExecutable failed for ${file.absolutePath}")
            }
        }
    }

    private fun loadPersistedCores() {
        storageDir.listFiles { f -> f.isFile && f.extension == "json" }
            ?.forEach { file ->
                val id = file.nameWithoutExtension.lowercase()
                try {
                    val json = JSONObject(file.readText())
                    val path = json.optString("binaryPath", "")
                    if (path.isNotEmpty() && File(path).exists()) {
                        states[id] = CoreState.INSTALLED
                        binaryPaths[id] = path
                        versions[id] = json.optString("version", "")
                    } else {
                        file.delete()
                    }
                } catch (e: Exception) {
                    Timber.w(e, "Failed to read persisted state for $id")
                }
            }
    }

    private fun persistCore(id: String, binaryPath: String, version: String, displayName: String) {
        val manifest = JSONObject()
            .put("id", id)
            .put("binaryPath", binaryPath)
            .put("version", version)
            .put("displayName", displayName)
            .put("installed", true)
        File(storageDir, "$id.json").writeText(manifest.toString())
    }

    private fun persistCustomCore(id: String, displayName: String, binaryName: String, binaryPath: String) {
        val manifest = JSONObject()
            .put("id", id)
            .put("displayName", displayName)
            .put("binaryName", binaryName)
            .put("binaryPath", binaryPath)
            .put("installed", true)
            .put("custom", true)
        File(storageDir, "$id.json").writeText(manifest.toString())
    }
}
