package com.multivpn.app.core

import com.multivpn.app.plugin.ArchiveFormat
import com.multivpn.app.plugin.PluginCore
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class CoreAdapterRegistryTest {

    private fun core(
        id: String,
        binaryName: String = id,
        displayName: String = id,
        architecture: String = "android-arm64"
    ) = PluginCore(
        id = id,
        displayName = displayName,
        description = "",
        downloadUrl = "https://example.invalid/$id.tar.gz",
        fileName = "$id.tar.gz",
        archiveFormat = ArchiveFormat.TAR_GZ,
        binaryName = binaryName,
        version = "1.0.0",
        architecture = architecture
    )

    @Test
    fun selectorAdaptersContainExpectedCoreAgnosticChoices() {
        assertEquals(
            listOf("sing-box", "xray", "clash", "byedpi", "warp"),
            CoreAdapterRegistry.adapters.map { it.id }
        )
    }

    @Test
    fun aliasResolutionFindsAdapters() {
        assertEquals(SingBoxAdapter, CoreAdapterRegistry.adapterForId("singbox"))
        assertEquals(ClashAdapter, CoreAdapterRegistry.adapterForId("mihomo"))
        assertEquals(XrayAdapter, CoreAdapterRegistry.adapterForId("v2ray"))
        assertEquals(ByeDpiAdapter, CoreAdapterRegistry.adapterForId("ciadpi"))
        assertEquals(WarpAdapter, CoreAdapterRegistry.adapterForId("wgcf"))
        assertEquals(null, CoreAdapterRegistry.adapterForId(""))
    }

    @Test
    fun catalogEntriesResolveToAdaptersAndRuntimeIds() {
        assertEquals(ClashAdapter, CoreAdapterRegistry.adapterForCore(core("clash", "mihomo", "Clash (mihomo) core")))
        assertEquals("clash", CoreAdapterRegistry.runtimeCoreId(core("clash", "mihomo", "Clash (mihomo) core")))
        assertEquals(XrayAdapter, CoreAdapterRegistry.adapterForCore(core("xray", "xray", "Xray core")))
        assertEquals("xray", CoreAdapterRegistry.runtimeCoreId(core("xray")))
        assertEquals(SingBoxAdapter, CoreAdapterRegistry.adapterForCore(core("sing-box")))
        assertEquals("sing-box", CoreAdapterRegistry.runtimeCoreId(core("sing-box")))
    }

    @Test
    fun helperToolsDoNotProvideTunnel() {
        listOf(ByeDpiAdapter, WarpAdapter, DnsCryptAdapter, I2pdAdapter).forEach { adapter ->
            assertEquals(CoreKind.TOOL, adapter.kind)
            assertFalse(adapter.providesTunnel)
        }
        listOf(SingBoxAdapter, XrayAdapter, ClashAdapter).forEach { adapter ->
            assertEquals(CoreKind.PROXY_TUNNEL, adapter.kind)
            assertTrue(adapter.providesTunnel)
        }
    }

    @Test
    fun customCoresKeepTheirRuntimeId() {
        val custom = core("custom-1700000000000", "my-core", "My Core")
        val adapter = CoreAdapterRegistry.adapterForCore(custom)
        assertNotNull(adapter)
        assertEquals("custom-1700000000000", adapter.id)
        assertEquals("custom-1700000000000", CoreAdapterRegistry.runtimeCoreId(custom))
        assertTrue(adapter.providesTunnel)
    }

    @Test
    fun dnscryptAndI2pdResolveAsTools() {
        assertEquals(DnsCryptAdapter, CoreAdapterRegistry.adapterForCore(core("dnscrypt", "dnscrypt-proxy", "DNSCrypt proxy")))
        assertEquals(I2pdAdapter, CoreAdapterRegistry.adapterForCore(core("i2pd", "i2pd", "I2P (i2pd)")))
    }
}
