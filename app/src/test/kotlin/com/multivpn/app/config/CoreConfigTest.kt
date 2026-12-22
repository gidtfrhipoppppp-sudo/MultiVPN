package com.multivpn.app.config

import com.multivpn.app.data.CoreSettings
import com.multivpn.app.vpn.CoreConfig
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreConfigTest {

    private val vless = VpnProfile(
        name = "Test",
        protocol = ProfileProtocol.VLESS,
        server = "example.com",
        port = 443,
        uuid = "11111111-2222-3333-4444-555555555555",
        security = "reality",
        sni = "www.example.com",
        flow = "xtls-rprx-vision",
        publicKey = "PUBKEY",
        shortId = "abcd",
        fingerprint = "chrome"
    )

    @Test
    fun singBoxUsesImportedProfileAndSettings() {
        val settings = CoreSettings(port = 12345, logLevel = "debug", dns = "https://dns.example/dns-query")
        val json = JSONObject(CoreConfig.build(vless, settings, "", "sing-box"))
        assertEquals(12345, json.getJSONArray("inbounds").getJSONObject(0).getInt("listen_port"))
        assertEquals("debug", json.getJSONObject("log").getString("level"))
        val out = json.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("vless", out.getString("type"))
        assertEquals("example.com", out.getString("server"))
        assertEquals(443, out.getInt("server_port"))
        assertEquals("PUBKEY", out.getJSONObject("tls").getJSONObject("reality").getString("public_key"))
        assertEquals("https", json.getJSONObject("dns").getJSONArray("servers").getJSONObject(0).getString("type"))
    }

    @Test
    fun xrayUsesImportedProfile() {
        val settings = CoreSettings(port = 10809, logLevel = "warning")
        val json = JSONObject(CoreConfig.build(vless, settings, "", "xray"))
        assertEquals(10809, json.getJSONArray("inbounds").getJSONObject(0).getInt("port"))
        assertEquals("warning", json.getJSONObject("log").getString("loglevel"))
        val out = json.getJSONArray("outbounds").getJSONObject(0)
        assertEquals("vless", out.getString("protocol"))
        val server = out.getJSONObject("settings").getJSONArray("vnext").getJSONObject(0)
        assertEquals("example.com", server.getString("address"))
        assertEquals("reality", out.getJSONObject("streamSettings").getString("security"))
    }

    @Test
    fun mihomoRendersProxyAndGroup() {
        val settings = CoreSettings(port = 10810, logLevel = "info", dns = "1.1.1.1", mode = "global")
        val yaml = CoreConfig.build(vless, settings, "", "clash")
        assertTrue(yaml.contains("mixed-port: 10810"))
        assertTrue(yaml.contains("mode: global"))
        assertTrue(yaml.contains("type: vless"))
        assertTrue(yaml.contains("public-key: \"PUBKEY\""))
        assertTrue(yaml.contains("MATCH,PROXY"))
    }

    @Test
    fun perCoreCustomConfigWins() {
        val custom = """{"inbounds":[],"outbounds":[]}"""
        val settings = CoreSettings(customConfig = custom)
        val result = CoreConfig.build(vless, settings, "", "sing-box")
        assertEquals(JSONObject(custom).toString(), JSONObject(result).toString())
    }

    @Test
    fun rawProfileIsPassedThrough() {
        val raw = "mixed-port: 7890\nproxies: []\nrules: []\n"
        val profile = VpnProfile(name = "Raw", protocol = ProfileProtocol.RAW, rawConfig = raw)
        assertEquals(raw, CoreConfig.build(profile, CoreSettings(), "", "clash"))
    }

    @Test
    fun defaultWithoutProfileStaysDirect() {
        val json = JSONObject(CoreConfig.build(null, CoreSettings(), "", "sing-box"))
        assertEquals("direct", json.getJSONArray("outbounds").getJSONObject(0).getString("type"))
        assertFalse(json.has("route"))
    }
}
