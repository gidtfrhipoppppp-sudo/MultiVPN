package com.multivpn.app.config

import okio.ByteString.Companion.decodeBase64
import org.json.JSONObject
import java.net.URLDecoder
import java.util.UUID

enum class ProfileProtocol(val id: String) {
    VLESS("vless"),
    VMESS("vmess"),
    TROJAN("trojan"),
    SHADOWSOCKS("shadowsocks"),
    SOCKS("socks"),
    HTTP("http"),
    RAW("raw");

    companion object {
        fun fromId(id: String?): ProfileProtocol =
            values().firstOrNull { it.id.equals(id, ignoreCase = true) } ?: RAW
    }
}

/**
 * A single imported connection profile.
 *
 * [rawConfig] is populated only for [ProfileProtocol.RAW] profiles (full
 * sing-box / Xray JSON or mihomo YAML imported from a file or subscription).
 */
data class VpnProfile(
    val id: String = UUID.randomUUID().toString(),
    val name: String,
    val protocol: ProfileProtocol,
    val server: String = "",
    val port: Int = 0,
    val uuid: String = "",
    val password: String = "",
    val method: String = "",
    val alterId: Int = 0,
    val security: String = "none",
    val sni: String = "",
    val flow: String = "",
    val network: String = "tcp",
    val path: String = "",
    val host: String = "",
    val serviceName: String = "",
    val publicKey: String = "",
    val shortId: String = "",
    val fingerprint: String = "",
    val alpn: String = "",
    val username: String = "",
    val rawConfig: String = ""
) {
    /** One-line description used in the profile list and main card. */
    val endpoint: String
        get() = when (protocol) {
            ProfileProtocol.RAW -> "Полный конфиг"
            else -> if (port > 0) "$server:$port" else server
        }
}

/**
 * Parses share links and subscription payloads into [VpnProfile]s.
 *
 * Supported link schemes: vless://, vmess://, trojan://, ss://, socks://,
 * socks5://, http:// (proxy URL with host:port).
 */
object ProfileParser {

    private val RAW_JSON_KEYS = listOf("inbounds", "outbounds", "log")
    private val RAW_YAML_KEYS = listOf("proxies:", "proxy-groups:", "mixed-port:")

    /** Parse a single share link. Returns null when the link is not recognised. */
    fun parseLink(link: String): VpnProfile? {
        val trimmed = link.trim()
        if (trimmed.isEmpty() || trimmed.startsWith("#")) return null
        return try {
            when {
                trimmed.startsWith("vless://", true) -> parseVless(trimmed)
                trimmed.startsWith("vmess://", true) -> parseVmess(trimmed)
                trimmed.startsWith("trojan://", true) -> parseTrojan(trimmed)
                trimmed.startsWith("ss://", true) -> parseShadowsocks(trimmed)
                trimmed.startsWith("socks5://", true) ||
                    trimmed.startsWith("socks://", true) -> parseSocks(trimmed)
                trimmed.startsWith("http://", true) ||
                    trimmed.startsWith("https://", true) -> parseHttpProxy(trimmed)
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    /**
     * Parse a pasted bundle: a single link, newline-separated links, or a
     * base64-encoded subscription list. If [fallbackName] is blank profiles
     * keep their own names from link fragments / remarks.
     */
    fun parseSubscription(text: String, fallbackName: String = ""): List<VpnProfile> {
        val body = text.trim()
        if (body.isEmpty()) return emptyList()

        if (looksLikeRawConfig(body)) {
            val isJson = body.startsWith("{")
            return listOf(
                VpnProfile(
                    name = fallbackName.ifBlank { if (isJson) "Импортированный JSON" else "Импортированный YAML" },
                    protocol = ProfileProtocol.RAW,
                    rawConfig = body
                )
            )
        }

        val decoded = decodeBase64Text(body)
        val candidate = if (decoded != null && decoded.contains("://")) decoded else body
        val profiles = candidate.lineSequence()
            .map { it.trim() }
            .filter { it.isNotEmpty() && !it.startsWith("#") }
            .mapNotNull { parseLink(it) }
            .toMutableList()

        if (profiles.isEmpty() && fallbackName.isNotBlank()) {
            parseLink(body)?.let { profiles.add(it.copy(name = fallbackName)) }
        }
        return profiles.mapIndexed { index, profile ->
            if (profile.name.isBlank()) profile.copy(name = "Профиль ${index + 1}") else profile
        }
    }

    /** True if the payload looks like a complete core config (JSON or Clash YAML). */
    fun looksLikeRawConfig(text: String): Boolean {
        val t = text.trim()
        if (t.startsWith("{")) {
            return try {
                val json = JSONObject(t)
                RAW_JSON_KEYS.any { json.has(it) }
            } catch (e: Exception) {
                false
            }
        }
        return RAW_YAML_KEYS.any { t.contains(it) }
    }

    // --------------------------------------------------------------- VLESS

    private fun parseVless(link: String): VpnProfile {
        val parts = splitLink(link)
        val uuid = decode(parts.userInfo).substringBefore("@")
        val (host, port) = splitHostPort(parts.hostPort)
        val q = parseQuery(parts.query)
        val security = q["security"].orEmpty().ifBlank { "none" }.lowercase()
        val network = q["type"].orEmpty().ifBlank { "tcp" }.lowercase()
        return VpnProfile(
            name = parts.fragment.ifBlank { host },
            protocol = ProfileProtocol.VLESS,
            server = host,
            port = port,
            uuid = uuid,
            security = security,
            sni = q["sni"].orEmpty().ifBlank { q["peer"].orEmpty() },
            flow = q["flow"].orEmpty(),
            network = network,
            path = q["path"].orEmpty(),
            host = q["host"].orEmpty(),
            serviceName = q["serviceName"].orEmpty(),
            publicKey = q["pbk"].orEmpty(),
            shortId = q["sid"].orEmpty(),
            fingerprint = q["fp"].orEmpty(),
            alpn = q["alpn"].orEmpty()
        )
    }

    // --------------------------------------------------------------- VMess

    private fun parseVmess(link: String): VpnProfile {
        val payload = link.substringAfter("vmess://").substringBefore("#").trim()
        val jsonText = decodeBase64Text(payload)
            ?: throw IllegalArgumentException("vmess payload is not base64")
        val json = JSONObject(jsonText)
        val host = json.optString("add")
        val port = json.optString("port").toIntOrNull() ?: 0
        val tls = json.optString("tls").lowercase()
        val network = json.optString("net", "tcp").ifBlank { "tcp" }
        val hostHeader = json.optString("host")
        val path = json.optString("path")
        val name = json.optString("ps").ifBlank { host }
        return VpnProfile(
            name = name,
            protocol = ProfileProtocol.VMESS,
            server = host,
            port = port,
            uuid = json.optString("id"),
            alterId = json.optString("aid").toIntOrNull() ?: 0,
            method = json.optString("scy", "auto").ifBlank { "auto" },
            security = if (tls == "tls" || tls == "reality") tls else "none",
            sni = json.optString("sni").ifBlank { hostHeader },
            network = network,
            path = path,
            host = hostHeader,
            serviceName = path,
            fingerprint = json.optString("fp"),
            alpn = json.optString("alpn"),
            flow = json.optString("flow")
        )
    }

    // -------------------------------------------------------------- Trojan

    private fun parseTrojan(link: String): VpnProfile {
        val parts = splitLink(link)
        val (host, port) = splitHostPort(parts.hostPort)
        val q = parseQuery(parts.query)
        return VpnProfile(
            name = parts.fragment.ifBlank { host },
            protocol = ProfileProtocol.TROJAN,
            server = host,
            port = port,
            password = decode(parts.userInfo),
            security = q["security"].orEmpty().ifBlank { "tls" }.lowercase(),
            sni = q["sni"].orEmpty().ifBlank { q["peer"].orEmpty() },
            network = q["type"].orEmpty().ifBlank { "tcp" }.lowercase(),
            path = q["path"].orEmpty(),
            host = q["host"].orEmpty(),
            serviceName = q["serviceName"].orEmpty(),
            fingerprint = q["fp"].orEmpty(),
            alpn = q["alpn"].orEmpty(),
            publicKey = q["pbk"].orEmpty(),
            shortId = q["sid"].orEmpty()
        )
    }

    // --------------------------------------------------------- Shadowsocks

    private fun parseShadowsocks(link: String): VpnProfile {
        val body = link.substringAfter("ss://").substringBefore("#")
        val fragment = fragmentOf(link)
        val queryIndex = body.indexOf('?')
        val main = if (queryIndex >= 0) body.substring(0, queryIndex) else body
        val (method, password, host, port) = if (main.contains("@")) {
            val at = main.lastIndexOf('@')
            val userPart = main.substring(0, at)
            val hostPort = main.substring(at + 1)
            val (m, p) = parseSsCredentials(userPart)
            val (h, pt) = splitHostPort(hostPort)
            SsParts(m, p, h, pt)
        } else {
            // Legacy form: ss://base64(method:password@host:port)
            val decoded = decodeBase64Text(decode(main))
                ?: throw IllegalArgumentException("ss payload is not base64")
            val at = decoded.lastIndexOf('@')
            val creds = decoded.substring(0, at)
            val hostPort = decoded.substring(at + 1)
            val colon = creds.indexOf(':')
            val (h, pt) = splitHostPort(hostPort)
            SsParts(
                if (colon >= 0) creds.substring(0, colon) else creds,
                if (colon >= 0) creds.substring(colon + 1) else "",
                h, pt
            )
        }
        return VpnProfile(
            name = fragment.ifBlank { host },
            protocol = ProfileProtocol.SHADOWSOCKS,
            server = host,
            port = port,
            method = method,
            password = password
        )
    }

    private data class SsParts(val method: String, val password: String, val host: String, val port: Int)

    private fun parseSsCredentials(raw: String): Pair<String, String> {
        val decodedPart = if (raw.contains(':')) raw else decodeBase64Text(raw) ?: raw
        val colon = decodedPart.indexOf(':')
        return if (colon >= 0) {
            decodedPart.substring(0, colon) to decodedPart.substring(colon + 1)
        } else {
            decode(decodedPart) to ""
        }
    }

    // -------------------------------------------------------------- SOCKS

    private fun parseSocks(link: String): VpnProfile {
        val parts = splitLink(link)
        val (host, port) = splitHostPort(parts.hostPort)
        var user = ""
        var pass = ""
        if (parts.userInfo.contains(":")) {
            val (u, p) = decode(parts.userInfo).split(":", limit = 2).let { it.getOrElse(0) { "" } to it.getOrElse(1) { "" } }
            user = u
            pass = p
        } else {
            val decoded = decodeBase64Text(parts.userInfo)
            if (decoded != null && decoded.contains(":")) {
                val idx = decoded.indexOf(':')
                user = decoded.substring(0, idx)
                pass = decoded.substring(idx + 1)
            } else if (parts.userInfo.isNotBlank()) {
                user = decode(parts.userInfo)
            }
        }
        return VpnProfile(
            name = parts.fragment.ifBlank { host },
            protocol = ProfileProtocol.SOCKS,
            server = host,
            port = port,
            username = user,
            password = pass
        )
    }

    private fun parseHttpProxy(link: String): VpnProfile? {
        // Only treat as a proxy config when a port is present and there is no
        // path (subscription URLs themselves are fetched, not imported).
        val body = link.substringAfter("://").substringBefore("#").substringBefore("?")
        if (body.contains('/')) return null
        if (!body.substringAfterLast(':').all { it.isDigit() }) return null
        val parts = splitLink(link)
        val (host, port) = splitHostPort(parts.hostPort)
        if (port <= 0) return null
        val decodedUser = decode(parts.userInfo)
        val idx = decodedUser.indexOf(':')
        return VpnProfile(
            name = parts.fragment.ifBlank { host },
            protocol = ProfileProtocol.HTTP,
            server = host,
            port = port,
            username = if (idx >= 0) decodedUser.substring(0, idx) else decodedUser,
            password = if (idx >= 0) decodedUser.substring(idx + 1) else ""
        )
    }

    // -------------------------------------------------------------- helpers

    private data class LinkParts(
        val userInfo: String,
        val hostPort: String,
        val query: String,
        val fragment: String
    )

    private fun fragmentOf(link: String): String {
        val idx = link.indexOf('#')
        return if (idx >= 0) decode(link.substring(idx + 1)) else ""
    }

    private fun splitLink(link: String): LinkParts {
        val withoutScheme = link.substringAfter("://")
        val hash = withoutScheme.indexOf('#')
        val fragment = if (hash >= 0) decode(withoutScheme.substring(hash + 1)) else ""
        val beforeHash = if (hash >= 0) withoutScheme.substring(0, hash) else withoutScheme
        val qIdx = beforeHash.indexOf('?')
        val query = if (qIdx >= 0) beforeHash.substring(qIdx + 1) else ""
        val main = if (qIdx >= 0) beforeHash.substring(0, qIdx) else beforeHash
        val at = main.lastIndexOf('@')
        val userInfo = if (at >= 0) main.substring(0, at) else ""
        val hostPort = if (at >= 0) main.substring(at + 1) else main
        return LinkParts(userInfo, hostPort, query, fragment)
    }

    private fun splitHostPort(hostPort: String): Pair<String, Int> {
        val clean = hostPort.trim().trimEnd('/')
        if (clean.startsWith("[")) {
            val end = clean.indexOf(']')
            if (end > 0) {
                val host = clean.substring(1, end)
                val port = clean.substring(end + 1).removePrefix(":").toIntOrNull() ?: 0
                return host to port
            }
        }
        val colon = clean.lastIndexOf(':')
        return if (colon >= 0) {
            val host = clean.substring(0, colon)
            val port = clean.substring(colon + 1).toIntOrNull() ?: 0
            host to port
        } else {
            clean to 0
        }
    }

    private fun parseQuery(query: String): Map<String, String> {
        if (query.isBlank()) return emptyMap()
        val result = mutableMapOf<String, String>()
        for (pair in query.split('&')) {
            if (pair.isEmpty()) continue
            val idx = pair.indexOf('=')
            val key = if (idx >= 0) pair.substring(0, idx) else pair
            val value = if (idx >= 0) pair.substring(idx + 1) else ""
            result[decode(key)] = decode(value)
        }
        return result
    }

    private fun decode(value: String): String = try {
        URLDecoder.decode(value, "UTF-8")
    } catch (e: Exception) {
        value
    }

    /**
     * Decodes base64 (standard or URL-safe, padded or not) into UTF-8 text.
     * Returns null when the input is not valid base64 text.
     */
    fun decodeBase64Text(raw: String): String? {
        val compact = raw.trim().filterNot { it.isWhitespace() }
        if (compact.isEmpty()) return null
        val normalized = compact.replace('-', '+').replace('_', '/')
        val pad = (4 - normalized.length % 4) % 4
        val padded = normalized + "=".repeat(pad)
        if (!padded.matches(Regex("[A-Za-z0-9+/=]+"))) return null
        return try {
            padded.decodeBase64()?.toByteArray()?.toString(Charsets.UTF_8)
        } catch (e: Exception) {
            null
        }
    }
}
