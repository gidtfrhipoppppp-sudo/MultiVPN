package com.multivpn.app.vpn

import android.os.Looper
import timber.log.Timber
import java.io.BufferedReader
import java.io.File
import java.io.IOException
import java.io.InputStreamReader
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

/**
 * Runs a VPN core binary (sing-box / Xray / mihomo) as a local process.
 *
 * The TUN packets are forwarded to the core's local SOCKS5 inbound
 * (127.0.0.1:10808) by [VpnPacketForwarder]. Each core has its own CLI:
 * - sing-box / Xray: `run -c <config>`
 * - mihomo (Clash): `-f <config> -d <config-dir>`
 *
 * Other downloadable tools (dnscrypt-proxy, ByeDPI, i2pd, wgcf) do not
 * implement this proxy-core contract, so starting them through here raises
 * a clear [IOException] instead of dying with a CLI usage error.
 */
class CoreProcessRunner {

    @Volatile
    private var process: Process? = null
    private val running = AtomicBoolean(false)

    /**
     * Start the core binary.
     *
     * @param binaryPath absolute path to the executable core binary
     * @param configPath absolute path to the config file for this core
     * @param coreId catalogue id (or inferred type for custom cores)
     * @param onLog invoked on a background thread for each line of core output
     */
    @Throws(IOException::class)
    fun start(
        binaryPath: String,
        configPath: String,
        coreId: String?,
        onLog: (String) -> Unit
    ) {
        stop()
        val binary = File(binaryPath)
        if (!binary.exists()) {
            throw IOException("Core binary not found: $binaryPath")
        }
        if (!binary.canExecute()) {
            // Repair permissions for cores installed by older builds or
            // restored from backup without the executable bit.
            binary.setExecutable(true, false)
        }

        val command = buildCommand(binaryPath, configPath, coreId)
        Timber.d("Starting core: ${command.joinToString(" ")}")

        val builder = ProcessBuilder(command).redirectErrorStream(true)
        val p = try {
            builder.start()
        } catch (e: IOException) {
            throw IOException("Failed to exec core binary $binaryPath: ${e.message}", e)
        }
        process = p
        running.set(true)

        Thread {
            try {
                BufferedReader(InputStreamReader(p.inputStream)).use { reader ->
                    var line = reader.readLine()
                    while (line != null) {
                        onLog(line)
                        line = reader.readLine()
                    }
                }
            } catch (e: Exception) {
                if (running.get()) {
                    Timber.e(e, "Core output reader crashed")
                }
            }
        }.start()

        Thread {
            val code = p.waitFor()
            running.set(false)
            onLog("Core process exited with code $code")
            Timber.d("Core process exited with code $code")
        }.start()
    }

    private fun buildCommand(binaryPath: String, configPath: String, coreId: String?): List<String> {
        val id = coreId?.lowercase().orEmpty()
        return when (id) {
            "clash", "mihomo" -> {
                val configDir = File(configPath).parentFile?.absolutePath ?: "."
                listOf(binaryPath, "-f", configPath, "-d", configDir)
            }
            "sing-box", "xray", "" -> listOf(binaryPath, "run", "-c", configPath)
            else -> {
                if (id.startsWith("custom-")) {
                    // Unknown dialect for user binaries: `run -c` covers the
                    // sing-box/Xray family that custom installs normally are.
                    listOf(binaryPath, "run", "-c", configPath)
                } else {
                    throw IOException(
                        "Core '$id' cannot run as a local proxy via this app. " +
                            "Use sing-box, Xray or mihomo (Clash) for the VPN connection."
                    )
                }
            }
        }
    }

    fun stop() {
        running.set(false)
        val p = process ?: return
        process = null
        p.destroy()
        val onMainThread = Looper.myLooper() == Looper.getMainLooper()
        if (!onMainThread) {
            // Blocking wait is only safe off the main thread; on the main
            // thread the waiter thread above reaps the process instead.
            try {
                if (!p.waitFor(3, TimeUnit.SECONDS)) {
                    p.destroyForcibly()
                }
            } catch (e: InterruptedException) {
                Thread.currentThread().interrupt()
                p.destroyForcibly()
            }
        }
    }

    fun isRunning(): Boolean = running.get() && process?.isAlive == true
}
