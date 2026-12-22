package com.multivpn.app.config

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey
import org.json.JSONArray
import org.json.JSONObject

/**
 * Persists imported VPN profiles and the active profile id.
 *
 * Profiles contain server credentials, so they are stored in
 * EncryptedSharedPreferences when the keystore is available, falling back to
 * private SharedPreferences otherwise.
 */
class ProfileStore(context: Context) {

    private val prefs: SharedPreferences = createPrefs(context.applicationContext)

    fun load(): List<VpnProfile> {
        val raw = prefs.getString(KEY_PROFILES, null) ?: return emptyList()
        return try {
            val array = JSONArray(raw)
            (0 until array.length()).mapNotNull { i ->
                try {
                    fromJson(array.getJSONObject(i))
                } catch (e: Exception) {
                    null
                }
            }
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun saveAll(profiles: List<VpnProfile>) {
        val array = JSONArray()
        profiles.forEach { array.put(toJson(it)) }
        prefs.edit { putString(KEY_PROFILES, array.toString()) }
    }

    /** Add profiles, replacing an existing one with the same server+port+protocol. */
    fun addAll(newProfiles: List<VpnProfile>): Int {
        if (newProfiles.isEmpty()) return 0
        val existing = load().toMutableList()
        var added = 0
        for (profile in newProfiles) {
            val duplicateIndex = existing.indexOfFirst {
                it.protocol == profile.protocol &&
                    it.server == profile.server &&
                    it.port == profile.port &&
                    it.uuid == profile.uuid &&
                    it.password == profile.password &&
                    it.rawConfig == profile.rawConfig
            }
            if (duplicateIndex >= 0) {
                existing[duplicateIndex] = profile.copy(id = existing[duplicateIndex].id)
            } else {
                existing.add(profile)
                added++
            }
        }
        saveAll(existing)
        return added
    }

    fun delete(id: String) {
        val remaining = load().filterNot { it.id == id }
        saveAll(remaining)
        if (activeProfileId == id) activeProfileId = ""
    }

    var activeProfileId: String
        get() = prefs.getString(KEY_ACTIVE, "") ?: ""
        set(value) = prefs.edit { putString(KEY_ACTIVE, value) }

    fun activeProfile(): VpnProfile? {
        val id = activeProfileId
        if (id.isBlank()) return null
        return load().firstOrNull { it.id == id }
    }

    private fun toJson(p: VpnProfile): JSONObject = JSONObject()
        .put("id", p.id)
        .put("name", p.name)
        .put("protocol", p.protocol.id)
        .put("server", p.server)
        .put("port", p.port)
        .put("uuid", p.uuid)
        .put("password", p.password)
        .put("method", p.method)
        .put("alterId", p.alterId)
        .put("security", p.security)
        .put("sni", p.sni)
        .put("flow", p.flow)
        .put("network", p.network)
        .put("path", p.path)
        .put("host", p.host)
        .put("serviceName", p.serviceName)
        .put("publicKey", p.publicKey)
        .put("shortId", p.shortId)
        .put("fingerprint", p.fingerprint)
        .put("alpn", p.alpn)
        .put("username", p.username)
        .put("rawConfig", p.rawConfig)

    private fun fromJson(json: JSONObject): VpnProfile = VpnProfile(
        id = json.optString("id"),
        name = json.optString("name"),
        protocol = ProfileProtocol.fromId(json.optString("protocol")),
        server = json.optString("server"),
        port = json.optInt("port", 0),
        uuid = json.optString("uuid"),
        password = json.optString("password"),
        method = json.optString("method"),
        alterId = json.optInt("alterId", 0),
        security = json.optString("security", "none"),
        sni = json.optString("sni"),
        flow = json.optString("flow"),
        network = json.optString("network", "tcp"),
        path = json.optString("path"),
        host = json.optString("host"),
        serviceName = json.optString("serviceName"),
        publicKey = json.optString("publicKey"),
        shortId = json.optString("shortId"),
        fingerprint = json.optString("fingerprint"),
        alpn = json.optString("alpn"),
        username = json.optString("username"),
        rawConfig = json.optString("rawConfig")
    )

    companion object {
        private const val PREFS_NAME = "vpn_profiles"
        private const val KEY_PROFILES = "profiles_json"
        private const val KEY_ACTIVE = "active_profile_id"

        private fun createPrefs(context: Context): SharedPreferences {
            return try {
                val masterKey = MasterKey.Builder(context)
                    .setKeyScheme(MasterKey.KeyScheme.AES256_GCM)
                    .build()
                EncryptedSharedPreferences.create(
                    context,
                    PREFS_NAME,
                    masterKey,
                    EncryptedSharedPreferences.PrefKeyEncryptionScheme.AES256_SIV,
                    EncryptedSharedPreferences.PrefValueEncryptionScheme.AES256_GCM
                )
            } catch (e: Exception) {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            }
        }
    }
}
