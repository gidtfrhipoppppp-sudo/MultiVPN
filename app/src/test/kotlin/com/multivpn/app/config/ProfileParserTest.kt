package com.multivpn.app.config

import okio.ByteString.Companion.encodeUtf8
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ProfileParserTest {

    @Test
    fun parsesVlessRealityLink() {
        val link = "vless://11111111-2222-3333-4444-555555555555@example.com:443" +
            "?encryption=none&security=reality&sni=www.example.com&fp=chrome" +
            "&pbk=PUBKEY&sid=abcd&flow=xtls-rprx-vision&type=tcp#My%20Server"
        val profile = ProfileParser.parseLink(link)!!
        assertEquals(ProfileProtocol.VLESS, profile.protocol)
        assertEquals("example.com", profile.server)
        assertEquals(443, profile.port)
        assertEquals("11111111-2222-3333-4444-555555555555", profile.uuid)
        assertEquals("reality", profile.security)
        assertEquals("www.example.com", profile.sni)
        assertEquals("PUBKEY", profile.publicKey)
        assertEquals("abcd", profile.shortId)
        assertEquals("xtls-rprx-vision", profile.flow)
        assertEquals("My Server", profile.name)
    }

    @Test
    fun parsesVmessBase64Json() {
        val json = """{"v":"2","ps":"VMess WS","add":"vm.example.com","port":"8443","id":"aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee","aid":"0","scy":"auto","net":"ws","type":"none","host":"cdn.example.com","path":"/ws","tls":"tls","sni":"cdn.example.com"}"""
        val encoded = json.encodeUtf8().base64()
        val profile = ProfileParser.parseLink("vmess://$encoded")!!
        assertEquals(ProfileProtocol.VMESS, profile.protocol)
        assertEquals("vm.example.com", profile.server)
        assertEquals(8443, profile.port)
        assertEquals("ws", profile.network)
        assertEquals("/ws", profile.path)
        assertEquals("cdn.example.com", profile.host)
        assertEquals("tls", profile.security)
        assertEquals("VMess WS", profile.name)
    }

    @Test
    fun parsesShadowsocksSip002() {
        val userInfo = "aes-256-gcm:secret".encodeUtf8().base64()
        val profile = ProfileParser.parseLink("ss://$userInfo@ss.example.com:8388#SS%20Node")!!
        assertEquals(ProfileProtocol.SHADOWSOCKS, profile.protocol)
        assertEquals("aes-256-gcm", profile.method)
        assertEquals("secret", profile.password)
        assertEquals("ss.example.com", profile.server)
        assertEquals(8388, profile.port)
        assertEquals("SS Node", profile.name)
    }

    @Test
    fun parsesTrojanLink() {
        val p = ProfileParser.parseLink(
            "trojan://p%40ss@trojan.example.com:443?sni=trojan.example.com&type=tcp#Trojan"
        )!!
        assertEquals(ProfileProtocol.TROJAN, p.protocol)
        assertEquals("p@ss", p.password)
        assertEquals("tls", p.security)
        assertEquals("trojan.example.com", p.sni)
    }

    @Test
    fun parsesBase64SubscriptionList() {
        val links = listOf(
            "vless://uuid1@a.example.com:443?security=tls#A",
            "trojan://pass@b.example.com:443#B"
        ).joinToString("\n")
        val encoded = links.encodeUtf8().base64()
        val profiles = ProfileParser.parseSubscription(encoded)
        assertEquals(2, profiles.size)
        assertEquals("A", profiles[0].name)
        assertEquals(ProfileProtocol.TROJAN, profiles[1].protocol)
    }

    @Test
    fun detectsRawJsonConfig() {
        val raw = """{"log":{"level":"info"},"inbounds":[],"outbounds":[]}"""
        val profiles = ProfileParser.parseSubscription(raw, "Full config")
        assertEquals(1, profiles.size)
        assertEquals(ProfileProtocol.RAW, profiles[0].protocol)
        assertEquals("Full config", profiles[0].name)
        assertTrue(profiles[0].rawConfig.contains("inbounds"))
    }

    @Test
    fun rejectsUnrelatedText() {
        assertNull(ProfileParser.parseLink("not a link"))
        assertTrue(ProfileParser.parseSubscription("hello world").isEmpty())
    }
}
