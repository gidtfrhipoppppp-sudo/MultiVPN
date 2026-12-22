package com.multivpn.app.data

/**
 * Per-core runtime settings edited from the core settings screen.
 *
 * [port] is the local SOCKS5/mixed proxy port the core listens on; the
 * packet forwarder and the core config both use it, so they stay in sync.
 * [customConfig], when non-blank, overrides the generated config for that
 * specific core (full JSON for sing-box/Xray, YAML for mihomo).
 */
data class CoreSettings(
    val port: Int = 10808,
    val logLevel: String = "info",
    val dns: String = "",
    val mode: String = "rule",
    val customConfig: String = ""
)
