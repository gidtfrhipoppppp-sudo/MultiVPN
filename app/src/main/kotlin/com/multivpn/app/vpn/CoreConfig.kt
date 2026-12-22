package com.multivpn.app.vpn

import com.multivpn.app.config.ProfileProtocol
import com.multivpn.app.config.VpnProfile
import com.multivpn.app.data.CoreSettings
import org.json.JSONArray
import org.json.JSONObject
import java.net.URI

/**
 * Generates the config consumed by the selected core binary.
 *
 * Every core gets its own dialect for the same local proxy endpoint
 * (SOCKS5 on [LOCAL_HOST]:[port]):
 * - sing-box: JSON with a `socks` inbound (`listen_port`);
 * - Xray: JSON with a `socks` inbound (`port`/`listen`/`protocol`);
 * - mihomo (Clash): YAML with `mixed-port`.
 *
 * Outbound selection priority:
 *  1. per-core custom config ([CoreSettings.customConfig]);
 *  2. raw profile config (imported full JSON/YAML);
 *  3. generated outbound from the active imported profile;
 *  4. legacy global custom config;
 *  5. direct/freedom outbound (no upstream).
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
     * Legacy entry point kept for callers that only pass a raw global config.
     */
    fun build(customConfig: String, coreId: String?): String =
        build(null, CoreSettings(), customConfig, coreId)

    /**
     * Build the config text for [coreId] using the active [profile] and the
     * per-core [settings].
     */
    fun build(
        profile: VpnProfile?,
        settings: CoreSettings,
        globalCustomConfig: String,
        coreId: String?
    ): String {
        val id = coreId?.lowercase().orEmpty()
        val port = settings.port.coerceIn(1024, 65535)

        // 1. Per-core override always wins.
        if (settings.customConfig.isNotBlank()) {
            return validateOrFallback(settings.customConfig, effectiveDialect(id, profile))
        }
        // 2. A raw imported profile is a complete core config.
        if (profile != null && profile.protocol == ProfileProtocol.RAW &&
            profile.rawConfig.isNotBlank()
        ) {
            return profile.rawConfig
        }
        // 3. Generate from the active proxy profile.
        if (profile != null && profile.protocol != ProfileProtocol.RAW) {
            return when (id) {
                "xray" -> buildXray(profile, settings, port)
                "clash", "mihomo" -> buildMihomo(profile, settings, port)
                else -> buildSingBox(profile, settings, port)
            }
        }
        // 4. Legacy global custom config.
        if (globalCustomConfig.isNotBlank()) {
            return validateOrFallback(globalCustomConfig, id)
        }
        // 5. No upstream configured: local proxy with direct outbound.
        return when (id) {
            "xray" -> buildXrayDefault(settings, port)
            "clash", "mihomo" -> buildMihomoDefault(settings, port)
            else -> buildSingBoxDefault(settings, port)
        }
    }

    /**
     * A custom "custom-*" core binary is usually sing-box/Xray-like; if a raw
     * Clash YAML profile is loaded, keep its dialect so it is passed through.
     */
    private fun effectiveDialect(id: String, profile: VpnProfile?): String {
        if (id in SUPPORTED_PROXY_CORES) return id
        if (profile != null && profile.protocol == ProfileProtocol.RAW &&
            profile.rawConfig.trimStart().contains("proxies:")
        ) {
            return "clash"
        }
        return "sing-box"
    }

    // ------------------------------------------------------------ sing-box

    private fun buildSingBox(profile: VpnProfile, settings: CoreSettings, port: Int): String {
        val root = JSONObject()
            .put("log", JSONObject().put("level", singBoxLogLevel(settings.logLevel)))
            .put("inbounds", JSONArray().put(singBoxInbound(port)))
            .put("outbounds", JSONArray().put(singBoxOutbound(profile)))
            .put("route", JSONObject().put("final", "proxy"))
        singBoxDns(settings.dns)?.let {
            root.put("dns", JSONObject().put("servers", JSONArray().put(it)))
        }
        return root.toString(2)
    }

    private fun buildSingBoxDefault(settings: CoreSettings, port: Int): String {
        val root = JSONObject()
            .put("log", JSONObject().put("level", singBoxLogLevel(settings.logLevel)))
            .put("inbounds", JSONArray().put(singBoxInbound(port)))
            .put(
                "outbounds",
                JSONArray().put(JSONObject().put("type", "direct").put("tag", "direct"))
            )
        singBoxDns(settings.dns)?.let {
            root.put("dns", JSONObject().put("servers", JSONArray().put(it)))
        }
        return root.toString(2)
    }

    private fun singBoxInbound(port: Int): JSONObject = JSONObject()
        .put("type", "socks")
        .put("tag", "socks-in")
        .put("listen", LOCAL_HOST)
        .put("listen_port", port)

    private fun singBoxOutbound(profile: VpnProfile): JSONObject {
        val out = JSONObject()
            .put("tag", "proxy")
            .put("server", profile.server)
            .put("server_port", profile.port)
        when (profile.protocol) {
            ProfileProtocol.VLESS -> {
                out.put("type", "vless")
                out.put("uuid", profile.uuid)
                if (profile.flow.isNotBlank()) out.put("flow", profile.flow)
                applySingBoxTls(out, profile)
                applySingBoxTransport(out, profile)
            }
            ProfileProtocol.VMESS -> {
                out.put("type", "vmess")
                out.put("uuid", profile.uuid)
                out.put("alter_id", profile.alterId)
                out.put("security", profile.method.ifBlank { "auto" })
                applySingBoxTls(out, profile)
                applySingBoxTransport(out, profile)
            }
            ProfileProtocol.TROJAN -> {
                out.put("type", "trojan")
                out.put("password", profile.password)
                applySingBoxTls(out, profile, forceTls = true)
                applySingBoxTransport(out, profile)
            }
            ProfileProtocol.SHADOWSOCKS -> {
                out.put("type", "shadowsocks")
                out.put("method", profile.method.ifBlank { "aes-128-gcm" })
                out.put("password", profile.password)
            }
            ProfileProtocol.SOCKS -> {
                out.put("type", "socks")
                out.put("version", "5")
                if (profile.username.isNotBlank()) out.put("username", profile.username)
                if (profile.password.isNotBlank()) out.put("password", profile.password)
            }
            ProfileProtocol.HTTP -> {
                out.put("type", "http")
                if (profile.username.isNotBlank()) out.put("username", profile.username)
                if (profile.password.isNotBlank()) out.put("password", profile.password)
            }
            ProfileProtocol.RAW -> out.put("type", "direct")
        }
        return out
    }

    private fun applySingBoxTls(out: JSONObject, profile: VpnProfile, forceTls: Boolean = false) {
        val security = profile.security.lowercase()
        val tlsEnabled = forceTls || security == "tls" || security == "reality"
        if (!tlsEnabled) return
        val tls = JSONObject()
            .put("enabled", true)
            .put("server_name", profile.sni.ifBlank { profile.server })
            .put("insecure", false)
        if (profile.alpn.isNotBlank()) {
            tls.put("alpn", JSONArray(profile.alpn.split(',').map { it.trim() }.filter { it.isNotEmpty() }))
        }
        tls.put(
            "utls",
            JSONObject()
                .put("enabled", true)
                .put("fingerprint", profile.fingerprint.ifBlank { "chrome" })
        )
        if (security == "reality") {
            tls.put(
                "reality",
                JSONObject()
                    .put("enabled", true)
                    .put("public_key", profile.publicKey)
                    .put("short_id", profile.shortId)
            )
        }
        out.put("tls", tls)
    }

    private fun applySingBoxTransport(out: JSONObject, profile: VpnProfile) {
        when (profile.network.lowercase()) {
            "ws" -> {
                val ws = JSONObject().put("type", "ws").put("path", profile.path.ifBlank { "/" })
                if (profile.host.isNotBlank()) {
                    ws.put("headers", JSONObject().put("Host", profile.host))
                }
                out.put("transport", ws)
            }
            "grpc" -> out.put(
                "transport",
                JSONObject()
                    .put("type", "grpc")
                    .put("service_name", profile.serviceName.ifBlank { profile.path })
            )
            "http", "h2" -> {
                val http = JSONObject()
                    .put("type", "http")
                    .put("path", profile.path.ifBlank { "/" })
                if (profile.host.isNotBlank()) {
                    http.put("host", JSONArray().put(profile.host))
                }
                out.put("transport", http)
            }
        }
    }

    private fun singBoxDns(raw: String): JSONObject? {
        val dns = raw.trim()
        if (dns.isEmpty()) return null
        return try {
            when {
                dns.startsWith("https://", true) -> {
                    val uri = URI(dns)
                    val server = uri.host ?: dns
                    val path = uri.path?.ifBlank { "/dns-query" } ?: "/dns-query"
                    JSONObject()
                        .put("type", "https")
                        .put("tag", "dns")
                        .put("server", server)
                        .put("path", path)
                }
                dns.startsWith("tls://", true) -> {
                    val uri = URI(dns)
                    JSONObject()
                        .put("type", "tls")
                        .put("tag", "dns")
                        .put("server", uri.host ?: dns.removePrefix("tls://"))
                }
                dns.startsWith("quic://", true) -> {
                    val uri = URI(dns)
                    JSONObject()
                        .put("type", "quic")
                        .put("tag", "dns")
                        .put("server", uri.host ?: dns.removePrefix("quic://"))
                }
                else -> JSONObject()
                    .put("type", "udp")
                    .put("tag", "dns")
                    .put("server", dns.substringBefore(":"))
            }
        } catch (e: Exception) {
            null
        }
    }

    private fun singBoxLogLevel(level: String): String = when (level.lowercase()) {
        "warning", "warn" -> "warn"
        "error" -> "error"
        "debug" -> "debug"
        else -> "info"
    }

    // ---------------------------------------------------------------- Xray

    private fun buildXray(profile: VpnProfile, settings: CoreSettings, port: Int): String {
        val root = JSONObject()
            .put("log", JSONObject().put("loglevel", xrayLogLevel(settings.logLevel)))
            .put("inbounds", JSONArray().put(xrayInbound(port)))
            .put(
                "outbounds",
                JSONArray()
                    .put(xrayOutbound(profile))
                    .put(JSONObject().put("protocol", "freedom").put("tag", "direct"))
            )
        if (settings.dns.isNotBlank()) {
            val servers = JSONArray().put(settings.dns.trim())
            root.put("dns", JSONObject().put("servers", servers))
        }
        return root.toString(2)
    }

    private fun buildXrayDefault(settings: CoreSettings, port: Int): String = JSONObject()
        .put("log", JSONObject().put("loglevel", xrayLogLevel(settings.logLevel)))
        .put("inbounds", JSONArray().put(xrayInbound(port)))
        .put(
            "outbounds",
            JSONArray().put(JSONObject().put("protocol", "freedom").put("tag", "direct"))
        )
        .toString(2)

    private fun xrayInbound(port: Int): JSONObject = JSONObject()
        .put("port", port)
        .put("listen", LOCAL_HOST)
        .put("protocol", "socks")
        .put("settings", JSONObject().put("udp", true).put("auth", "noauth"))

    private fun xrayOutbound(profile: VpnProfile): JSONObject {
        val out = JSONObject().put("tag", "proxy")
        when (profile.protocol) {
            ProfileProtocol.VLESS, ProfileProtocol.VMESS -> {
                val isVless = profile.protocol == ProfileProtocol.VLESS
                out.put("protocol", if (isVless) "vless" else "vmess")
                val user = JSONObject().put("id", profile.uuid)
                if (isVless) {
                    user.put("encryption", profile.method.ifBlank { "none" })
                    if (profile.flow.isNotBlank()) user.put("flow", profile.flow)
                } else {
                    user.put("alterId", profile.alterId)
                    user.put("security", profile.method.ifBlank { "auto" })
                }
                val vnext = JSONObject()
                    .put("address", profile.server)
                    .put("port", profile.port)
                    .put("users", JSONArray().put(user))
                out.put("settings", JSONObject().put("vnext", JSONArray().put(vnext)))
                out.put("streamSettings", xrayStreamSettings(profile))
            }
            ProfileProtocol.TROJAN -> {
                out.put("protocol", "trojan")
                val server = JSONObject()
                    .put("address", profile.server)
                    .put("port", profile.port)
                    .put("password", profile.password)
                out.put("settings", JSONObject().put("servers", JSONArray().put(server)))
                out.put("streamSettings", xrayStreamSettings(profile, forceTls = true))
            }
            ProfileProtocol.SHADOWSOCKS -> {
                out.put("protocol", "shadowsocks")
                val server = JSONObject()
                    .put("address", profile.server)
                    .put("port", profile.port)
                    .put("method", profile.method.ifBlank { "aes-128-gcm" })
                    .put("password", profile.password)
                out.put("settings", JSONObject().put("servers", JSONArray().put(server)))
            }
            ProfileProtocol.SOCKS, ProfileProtocol.HTTP -> {
                out.put("protocol", if (profile.protocol == ProfileProtocol.SOCKS) "socks" else "http")
                val server = JSONObject()
                    .put("address", profile.server)
                    .put("port", profile.port)
                if (profile.username.isNotBlank() || profile.password.isNotBlank()) {
                    server.put(
                        "users",
                        JSONArray().put(
                            JSONObject()
                                .put("user", profile.username)
                                .put("pass", profile.password)
                        )
                    )
                }
                out.put("settings", JSONObject().put("servers", JSONArray().put(server)))
            }
            ProfileProtocol.RAW -> out.put("protocol", "freedom")
        }
        return out
    }

    private fun xrayStreamSettings(
        profile: VpnProfile,
        forceTls: Boolean = false
    ): JSONObject {
        val security = profile.security.lowercase()
        val stream = JSONObject()
            .put("network", profile.network.lowercase().ifBlank { "tcp" })
        val effectiveSecurity = when {
            security == "reality" -> "reality"
            forceTls || security == "tls" -> "tls"
            else -> "none"
        }
        stream.put("security", effectiveSecurity)
        if (effectiveSecurity == "tls") {
            val tls = JSONObject()
                .put("serverName", profile.sni.ifBlank { profile.server })
                .put("allowInsecure", false)
            if (profile.fingerprint.isNotBlank()) tls.put("fingerprint", profile.fingerprint)
            if (profile.alpn.isNotBlank()) {
                tls.put("alpn", JSONArray(profile.alpn.split(',').map { it.trim() }.filter { it.isNotEmpty() }))
            }
            stream.put("tlsSettings", tls)
        } else if (effectiveSecurity == "reality") {
            val reality = JSONObject()
                .put("serverName", profile.sni.ifBlank { profile.server })
                .put("publicKey", profile.publicKey)
                .put("shortId", profile.shortId)
                .put("allowInsecure", false)
                .put("show", false)
            if (profile.fingerprint.isNotBlank()) reality.put("fingerprint", profile.fingerprint)
            stream.put("realitySettings", reality)
        }
        when (profile.network.lowercase()) {
            "ws" -> {
                val ws = JSONObject().put("path", profile.path.ifBlank { "/" })
                if (profile.host.isNotBlank()) {
                    ws.put("headers", JSONObject().put("Host", profile.host))
                }
                stream.put("wsSettings", ws)
            }
            "grpc" -> stream.put(
                "grpcSettings",
                JSONObject().put("serviceName", profile.serviceName.ifBlank { profile.path })
            )
            "http", "h2" -> {
                val http = JSONObject().put("path", profile.path.ifBlank { "/" })
                if (profile.host.isNotBlank()) {
                    http.put("host", JSONArray().put(profile.host))
                }
                stream.put("httpSettings", http)
            }
        }
        return stream
    }

    private fun xrayLogLevel(level: String): String = when (level.lowercase()) {
        "debug" -> "debug"
        "error" -> "error"
        "warning", "warn" -> "warning"
        "none" -> "none"
        else -> "info"
    }

    // -------------------------------------------------------------- mihomo

    private fun buildMihomo(profile: VpnProfile, settings: CoreSettings, port: Int): String {
        val sb = StringBuilder()
        appendMihomoBase(sb, settings, port)
        sb.append("proxies:\n")
        appendMihomoProxy(sb, profile)
        sb.append("proxy-groups:\n")
        sb.append("  - name: \"PROXY\"\n")
        sb.append("    type: select\n")
        sb.append("    proxies:\n")
        sb.append("      - \"proxy\"\n")
        sb.append("rules:\n")
        sb.append("  - \"MATCH,PROXY\"\n")
        return sb.toString()
    }

    private fun buildMihomoDefault(settings: CoreSettings, port: Int): String {
        val sb = StringBuilder()
        appendMihomoBase(sb, settings, port)
        sb.append("rules:\n")
        sb.append("  - \"MATCH,DIRECT\"\n")
        return sb.toString()
    }

    private fun appendMihomoBase(sb: StringBuilder, settings: CoreSettings, port: Int) {
        val mode = settings.mode.lowercase().let {
            if (it in setOf("rule", "global", "direct")) it else "rule"
        }
        sb.append("mixed-port: $port\n")
        sb.append("allow-lan: false\n")
        sb.append("bind-address: $LOCAL_HOST\n")
        sb.append("mode: $mode\n")
        sb.append("log-level: ${mihomoLogLevel(settings.logLevel)}\n")
        if (settings.dns.isNotBlank()) {
            sb.append("dns:\n")
            sb.append("  enable: true\n")
            sb.append("  nameserver:\n")
            sb.append("    - ${yamlString(settings.dns.trim())}\n")
        }
    }

    private fun appendMihomoProxy(sb: StringBuilder, profile: VpnProfile) {
        sb.append("  - name: \"proxy\"\n")
        sb.append("    server: ${yamlString(profile.server)}\n")
        sb.append("    port: ${profile.port}\n")
        val net = profile.network.lowercase().ifBlank { "tcp" }
        when (profile.protocol) {
            ProfileProtocol.VLESS -> {
                sb.append("    type: vless\n")
                sb.append("    uuid: ${yamlString(profile.uuid)}\n")
                sb.append("    udp: true\n")
                if (profile.flow.isNotBlank()) sb.append("    flow: ${yamlString(profile.flow)}\n")
                appendMihomoTls(sb, profile)
                appendMihomoTransport(sb, net, profile)
            }
            ProfileProtocol.VMESS -> {
                sb.append("    type: vmess\n")
                sb.append("    uuid: ${yamlString(profile.uuid)}\n")
                sb.append("    alterId: ${profile.alterId}\n")
                sb.append("    cipher: ${yamlString(profile.method.ifBlank { "auto" })}\n")
                sb.append("    udp: true\n")
                appendMihomoTls(sb, profile)
                appendMihomoTransport(sb, net, profile)
            }
            ProfileProtocol.TROJAN -> {
                sb.append("    type: trojan\n")
                sb.append("    password: ${yamlString(profile.password)}\n")
                sb.append("    udp: true\n")
                sb.append("    sni: ${yamlString(profile.sni.ifBlank { profile.server })}\n")
                appendMihomoTransport(sb, net, profile)
            }
            ProfileProtocol.SHADOWSOCKS -> {
                sb.append("    type: ss\n")
                sb.append("    cipher: ${yamlString(profile.method.ifBlank { "aes-128-gcm" })}\n")
                sb.append("    password: ${yamlString(profile.password)}\n")
                sb.append("    udp: true\n")
            }
            ProfileProtocol.SOCKS -> {
                sb.append("    type: socks5\n")
                if (profile.username.isNotBlank()) sb.append("    username: ${yamlString(profile.username)}\n")
                if (profile.password.isNotBlank()) sb.append("    password: ${yamlString(profile.password)}\n")
                sb.append("    udp: true\n")
            }
            ProfileProtocol.HTTP -> {
                sb.append("    type: http\n")
                if (profile.username.isNotBlank()) sb.append("    username: ${yamlString(profile.username)}\n")
                if (profile.password.isNotBlank()) sb.append("    password: ${yamlString(profile.password)}\n")
            }
            ProfileProtocol.RAW -> sb.append("    type: direct\n")
        }
    }

    private fun appendMihomoTls(sb: StringBuilder, profile: VpnProfile) {
        val security = profile.security.lowercase()
        if (security != "tls" && security != "reality") return
        sb.append("    tls: true\n")
        sb.append("    servername: ${yamlString(profile.sni.ifBlank { profile.server })}\n")
        if (profile.alpn.isNotBlank()) {
            val alpn = profile.alpn.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            if (alpn.isNotEmpty()) {
                sb.append("    alpn:\n")
                alpn.forEach { sb.append("      - ${yamlString(it)}\n") }
            }
        }
        if (profile.fingerprint.isNotBlank()) {
            sb.append("    client-fingerprint: ${yamlString(profile.fingerprint)}\n")
        }
        if (security == "reality") {
            sb.append("    reality-opts:\n")
            sb.append("      public-key: ${yamlString(profile.publicKey)}\n")
            sb.append("      short-id: ${yamlString(profile.shortId)}\n")
        }
    }

    private fun appendMihomoTransport(sb: StringBuilder, net: String, profile: VpnProfile) {
        sb.append("    network: ${yamlString(net)}\n")
        when (net) {
            "ws" -> {
                sb.append("    ws-opts:\n")
                sb.append("      path: ${yamlString(profile.path.ifBlank { "/" })}\n")
                if (profile.host.isNotBlank()) {
                    sb.append("      headers:\n")
                    sb.append("        Host: ${yamlString(profile.host)}\n")
                }
            }
            "grpc" -> {
                sb.append("    grpc-opts:\n")
                sb.append("      grpc-service-name: ${yamlString(profile.serviceName.ifBlank { profile.path })}\n")
            }
        }
    }

    private fun mihomoLogLevel(level: String): String = when (level.lowercase()) {
        "debug" -> "debug"
        "error" -> "error"
        "warning", "warn" -> "warning"
        "silent", "none" -> "silent"
        else -> "info"
    }

    private fun yamlString(value: String): String =
        "\"" + value.replace("\\", "\\\\").replace("\"", "\\\"") + "\""

    // -------------------------------------------------------------- generic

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
