package com.multivpn.app.vpn

import org.json.JSONArray
import org.json.JSONObject

/**
 * Generates the config consumed by the selected core binary.
 *
 * Each core gets its own dialect for the same local proxy endpoint
 * (SOCKS5 on [LOCAL_HOST]:[LOCAL_PORT]):
 * - sing-box: JSON with a `socks` inbound (`listen_port`);
 * - Xray: JSON with a `socks` inbound (`port`/`listen`/`protocol`);
 * - mihomo (Clash): YAML with `mixed-port`.
 *
 * A user-provided custom config from the Pro settings takes precedence for
 * sing-box/Xray when it parses as JSON; for mihomo it is passed through raw
 * (YAML is not JSON). The default outbound is direct/freedom — the user is
 * expected to edit the custom config in Settings to point at their actual
 * upstream server.
 */
object CoreConfig {

    const val LOCAL_HOST = "127.0.0.1"
    const val LOCAL_PORT = 10808

    /** Core ids whose CLI/config dialect this app knows how to drive. */
    val SUPPORTED_PROXY_CORES = setOf("sing-box", "xray", "clash", "mihomo")

    fun isSupportedProxyCore(coreId: String?): Boolean {
        if (coreId.isNullOrBlank()) return true // legacy intents default to sing-box
        val id = coreId.lowercase()
        return id in SUPPORTED_PROXY_CORES || id.startsWith("custom-")
    }

    /**
     * Build the config text for [coreId]. A non-blank [customConfig] wins
     * over the generated default.
     */
    fun build(customConfig: String, coreId: String?): String {
        val id = coreId?.lowercase().orEmpty()
        if (customConfig.isNotBlank()) {
            return validateOrFallback(customConfig, id)
        }
        return when (id) {
            "xray" -> buildXrayDefault()
            "clash", "mihomo" -> buildMihomoDefault()
            else -> buildSingBoxDefault()
        }
    }

    private fun buildSingBoxDefault(): String {
        val inbound = JSONObject()
            .put("type", "socks")
            .put("tag", "socks-in")
            .put("listen", LOCAL_HOST)
            .put("listen_port", LOCAL_PORT)

        val outbound = JSONObject()
            .put("type", "direct")
            .put("tag", "direct")

        return JSONObject()
            .put("inbounds", JSONArray().put(inbound))
            .put("outbounds", JSONArray().put(outbound))
            .put("log", JSONObject().put("level", "info"))
            .toString()
    }

    private fun buildXrayDefault(): String {
        val inbound = JSONObject()
            .put("port", LOCAL_PORT)
            .put("listen", LOCAL_HOST)
            .put("protocol", "socks")
            .put("settings", JSONObject().put("udp", true))

        val outbound = JSONObject()
            .put("protocol", "freedom")
            .put("tag", "direct")

        return JSONObject()
            .put("log", JSONObject().put("loglevel", "warning"))
            .put("inbounds", JSONArray().put(inbound))
            .put("outbounds", JSONArray().put(outbound))
            .toString()
    }

    private fun buildMihomoDefault(): String = """
        mixed-port: $LOCAL_PORT
        allow-lan: false
        bind-address: $LOCAL_HOST
        mode: rule
        log-level: info
        rules:
          - MATCH,DIRECT
        """.trimIndent()

    private fun validateOrFallback(raw: String, coreId: String): String {
        // mihomo/clash configs are YAML, not JSON: pass them through as-is.
        if (coreId == "clash" || coreId == "mihomo") return raw
        return try {
            JSONObject(raw).toString()
        } catch (e: Exception) {
            // Not valid JSON — fall back to the default config for this core
            // so the core at least starts and the error shows up in its log.
            build("", coreId)
        }
    }
}
