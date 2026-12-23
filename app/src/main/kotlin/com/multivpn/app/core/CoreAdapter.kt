package com.multivpn.app.core

import android.content.Context
import com.multivpn.app.data.PreferenceHelper
import com.multivpn.app.plugin.CoreState
import com.multivpn.app.plugin.CoreStatus
import com.multivpn.app.plugin.ExtensionStoreRepository
import com.multivpn.app.plugin.PluginCore
import com.multivpn.app.plugin.PluginManager
import com.multivpn.app.plugin.StoreSyncResult

/** Config dialect a core consumes. */
enum class CoreConfigFormat { JSON, YAML }

/** Broad category: full proxy tunnel cores vs helper tools. */
enum class CoreKind { PROXY_TUNNEL, TOOL }

/**
 * Core-agnostic adapter contract. UI and service code ask an adapter for
 * capabilities and runtime mapping instead of hardcoding core names.
 */
interface CoreAdapter {
    val id: String
    val displayName: String
    val aliases: Set<String>
    val configFormat: CoreConfigFormat
    val kind: CoreKind
    val runtimeCoreId: String

    val supportsHotSwitch: Boolean get() = true
    val supportsSplitTunnel: Boolean get() = kind == CoreKind.PROXY_TUNNEL
    val supportsDomainRules: Boolean get() = kind == CoreKind.PROXY_TUNNEL
    val providesTunnel: Boolean get() = kind == CoreKind.PROXY_TUNNEL

    fun matches(candidateId: String?, binaryName: String?, displayName: String?): Boolean
    fun resolveId(candidateId: String?, binaryName: String?, displayName: String?): String
}

abstract class BaseCoreAdapter(
    override val id: String,
    override val displayName: String,
    override val aliases: Set<String>,
    override val configFormat: CoreConfigFormat,
    override val kind: CoreKind,
    override val runtimeCoreId: String
) : CoreAdapter {
    private val tokens: Set<String> = (setOf(id, displayName) + aliases)
        .map { it.lowercase().trim() }
        .filter { it.isNotEmpty() }
        .toSet()

    override fun matches(candidateId: String?, binaryName: String?, displayName: String?): Boolean {
        val idValue = candidateId?.trim()?.lowercase().orEmpty()
        if (idValue.isNotEmpty() && (idValue == id || idValue in aliases.map { it.lowercase() })) return true
        val haystack = "${binaryName.orEmpty()} ${displayName.orEmpty()}".lowercase()
        if (haystack.isBlank()) return false
        return tokens.any { token -> token.length >= 3 && haystack.contains(token) }
    }

    override fun resolveId(candidateId: String?, binaryName: String?, displayName: String?): String =
        if (matches(candidateId, binaryName, displayName)) id else candidateId?.lowercase().orEmpty()
}

object SingBoxAdapter : BaseCoreAdapter(
    id = "sing-box",
    displayName = "sing-box",
    aliases = setOf("singbox", "sfa"),
    configFormat = CoreConfigFormat.JSON,
    kind = CoreKind.PROXY_TUNNEL,
    runtimeCoreId = "sing-box"
)

object XrayAdapter : BaseCoreAdapter(
    id = "xray",
    displayName = "Xray",
    aliases = setOf("xray-core", "v2ray"),
    configFormat = CoreConfigFormat.JSON,
    kind = CoreKind.PROXY_TUNNEL,
    runtimeCoreId = "xray"
)

object ClashAdapter : BaseCoreAdapter(
    id = "clash",
    displayName = "Clash (mihomo)",
    aliases = setOf("mihomo", "clash-meta", "clash"),
    configFormat = CoreConfigFormat.YAML,
    kind = CoreKind.PROXY_TUNNEL,
    runtimeCoreId = "clash"
)

object ByeDpiAdapter : BaseCoreAdapter(
    id = "byedpi",
    displayName = "ByeDPI",
    aliases = setOf("ciadpi", "byedpi"),
    configFormat = CoreConfigFormat.JSON,
    kind = CoreKind.TOOL,
    runtimeCoreId = "byedpi"
)

object WarpAdapter : BaseCoreAdapter(
    id = "warp",
    displayName = "WARP (wgcf)",
    aliases = setOf("wgcf", "cloudflare-warp"),
    configFormat = CoreConfigFormat.JSON,
    kind = CoreKind.TOOL,
    runtimeCoreId = "warp"
)

object DnsCryptAdapter : BaseCoreAdapter(
    id = "dnscrypt",
    displayName = "DNSCrypt proxy",
    aliases = setOf("dnscrypt-proxy"),
    configFormat = CoreConfigFormat.JSON,
    kind = CoreKind.TOOL,
    runtimeCoreId = "dnscrypt"
)

object I2pdAdapter : BaseCoreAdapter(
    id = "i2pd",
    displayName = "I2P (i2pd)",
    aliases = setOf("i2p"),
    configFormat = CoreConfigFormat.JSON,
    kind = CoreKind.TOOL,
    runtimeCoreId = "i2pd"
)

private class GenericProxyAdapter(override val id: String) : CoreAdapter {
    override val displayName: String = id
    override val aliases: Set<String> = emptySet()
    override val configFormat: CoreConfigFormat = CoreConfigFormat.JSON
    override val kind: CoreKind = CoreKind.PROXY_TUNNEL
    // Unknown custom cores use the sing-box dialect in CoreConfig (the service
    // accepts ids starting with "custom-", so preserve the original id).
    override val runtimeCoreId: String = if (id.startsWith("custom-")) id else "sing-box"

    override fun matches(candidateId: String?, binaryName: String?, displayName: String?): Boolean =
        candidateId?.equals(id, ignoreCase = true) == true

    override fun resolveId(candidateId: String?, binaryName: String?, displayName: String?): String = id
}

object CoreAdapterRegistry {
    /** Selectable tunnel/tool adapters shown by the Standard+ core selector. */
    val adapters: List<CoreAdapter> = listOf(
        SingBoxAdapter,
        XrayAdapter,
        ClashAdapter,
        ByeDpiAdapter,
        WarpAdapter
    )

    /** Every built-in adapter, including helper tools managed on the Cores tab. */
    private val allAdapters: List<CoreAdapter> = adapters + listOf(
        DnsCryptAdapter,
        I2pdAdapter
    )

    fun adapterForId(id: String?): CoreAdapter? {
        val value = id?.trim()?.lowercase().orEmpty()
        if (value.isEmpty()) return null
        return allAdapters.firstOrNull { adapter ->
            adapter.id.equals(value, ignoreCase = true) ||
                adapter.aliases.any { it.equals(value, ignoreCase = true) }
        }
    }

    /** Resolve an adapter for a concrete catalogue/custom core entry. */
    fun adapterForCore(core: PluginCore): CoreAdapter {
        adapterForId(core.id)?.let { return it }
        allAdapters.firstOrNull { it.matches(core.id, core.binaryName, core.displayName) }?.let { return it }
        return GenericProxyAdapter(core.id.lowercase())
    }

    /** Runtime core id understood by MultiVpnService/CoreConfig. */
    fun runtimeCoreId(core: PluginCore): String = adapterForCore(core).runtimeCoreId
}

/**
 * Single facade over storage, extension-store sync and active core selection.
 * UI talks to CoreRuntime + CoreAdapter instead of binding directly to
 * catalog ids, so adding a core only needs a new adapter/catalogue entry.
 */
class CoreRuntime(context: Context) {

    private val appContext = context.applicationContext
    val pluginManager = PluginManager(appContext.filesDir)
    val storeRepository = ExtensionStoreRepository(appContext, pluginManager)
    private val prefs = PreferenceHelper(appContext)

    fun loadLocalCores(): List<PluginCore> = storeRepository.loadLocal()

    fun cachedCores(): List<PluginCore> = storeRepository.cachedCores()

    fun remoteIndexUrl(): String = storeRepository.remoteIndexUrl()

    @Throws(java.io.IOException::class)
    fun syncFromRepo(): StoreSyncResult = storeRepository.syncFromRepo()

    fun activeCoreId(): String = prefs.activeCoreId

    fun adapterFor(core: PluginCore): CoreAdapter = CoreAdapterRegistry.adapterForCore(core)

    fun runtimeCoreId(core: PluginCore): String = CoreAdapterRegistry.runtimeCoreId(core)

    fun selectCore(coreId: String) {
        prefs.activeCoreId = coreId
    }

    fun isUsable(status: CoreStatus): Boolean =
        status.state == CoreState.INSTALLED && !status.binaryPath.isNullOrEmpty()

    /** Snapshot statuses and auto-select the first installed core if none is set. */
    fun statuses(): List<CoreStatus> {
        try {
            storeRepository.loadLocal()
        } catch (e: Exception) {
            // Bundled/cached catalogue unavailable: statuses still include custom cores.
        }
        val statuses = storeRepository.statuses()
        var active = prefs.activeCoreId
        val activeMatches = statuses.any { it.core.id.equals(active, ignoreCase = true) && isUsable(it) }
        if (active.isBlank() || !activeMatches) {
            val firstInstalled = statuses.firstOrNull { isUsable(it) }
            if (firstInstalled != null) {
                active = firstInstalled.core.id
                prefs.activeCoreId = active
            }
        }
        return statuses
    }

    fun activeStatus(statuses: List<CoreStatus> = statuses()): CoreStatus? {
        val active = prefs.activeCoreId
        if (active.isNotBlank()) {
            statuses.firstOrNull { it.core.id.equals(active, ignoreCase = true) && isUsable(it) }?.let { return it }
        }
        return statuses.firstOrNull { isUsable(it) }
    }

    /**
     * Pick the core to launch: explicit active core first, then preferred
     * tunnel adapters, then any installed entry.
     */
    fun preferredTunnelStatus(statuses: List<CoreStatus>): CoreStatus? {
        val active = activeStatus(statuses)
        if (active != null && adapterFor(active.core).providesTunnel) return active
        val preferred = listOf("sing-box", "xray", "clash")
        preferred.forEach { preferredId ->
            statuses.firstOrNull { status ->
                isUsable(status) && adapterFor(status.core).providesTunnel &&
                    adapterFor(status.core).id == preferredId
            }?.let { return it }
        }
        return statuses.firstOrNull { isUsable(it) && adapterFor(it.core).providesTunnel }
    }
}
