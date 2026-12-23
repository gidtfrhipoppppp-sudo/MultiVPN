package com.multivpn.app.network

import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Socket
import java.util.concurrent.TimeUnit

data class NetworkProbe(
    val ip: String? = null,
    val pingMs: Int? = null
)

/**
 * Small blocking diagnostics helper used by the Standard+ UI:
 * public IP lookup plus TCP handshake latency. Call from an IO thread.
 * Sockets are not protected, so while the VPN is active they also traverse
 * the tunnel and reflect the visible exit address/latency.
 */
class NetworkDiagnostics(
    private val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .readTimeout(4, TimeUnit.SECONDS)
        .callTimeout(5, TimeUnit.SECONDS)
        .build()
) {
    private val ipEndpoints = listOf(
        "https://api.ipify.org",
        "https://icanhazip.com",
        "https://ifconfig.me/ip"
    )

    fun probe(): NetworkProbe = NetworkProbe(fetchIp(), ping())

    fun fetchIp(): String? {
        for (url in ipEndpoints) {
            try {
                val request = Request.Builder()
                    .url(url)
                    .header("User-Agent", "MultiVPN/1.1")
                    .header("Accept", "text/plain")
                    .build()
                client.newCall(request).execute().use { response ->
                    if (!response.isSuccessful) return@use
                    val value = response.body?.string()?.trim().orEmpty()
                    if (isValidAddress(value)) return value
                }
            } catch (e: Exception) {
                // Try the next endpoint.
            }
        }
        return null
    }

    fun ping(): Int? {
        return try {
            val started = System.nanoTime()
            Socket().use { socket ->
                socket.connect(InetSocketAddress(PING_HOST, PING_PORT), PING_TIMEOUT_MS)
            }
            ((System.nanoTime() - started) / 1_000_000L).toInt()
        } catch (e: IOException) {
            null
        }
    }

    private fun isValidAddress(value: String): Boolean {
        if (value.isBlank() || value.length > 64) return false
        if (value.any { it.isWhitespace() || it == '<' || it == '>' }) return false
        return value.any { it.isDigit() } && value.all { it.isLetterOrDigit() || it == '.' || it == ':' }
    }

    companion object {
        private const val PING_HOST = "1.1.1.1"
        private const val PING_PORT = 443
        private const val PING_TIMEOUT_MS = 2000
    }
}
