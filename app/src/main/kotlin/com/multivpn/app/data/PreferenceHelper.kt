package com.multivpn.app.data

import android.content.Context
import android.content.SharedPreferences
import androidx.core.content.edit
import androidx.security.crypto.EncryptedSharedPreferences
import androidx.security.crypto.MasterKey

/**
 * Experience tier chosen by the user during OOBE and editable in Settings.
 *
 * - BASIC: connect/disconnect, server/profile choice and status only.
 * - STANDARD: adds active core selection (core-agnostic adapters), current IP,
 *   ping and a compact speed graph.
 * - PRO: adds live core logs, routing/split-tunneling/domain rule editor,
 *   manual JSON config editor and detailed connection statistics.
 *
 * Legacy ids ("intermediate", "professional") are still accepted so existing
 * installs keep their chosen tier after the rename.
 */
enum class ExperienceLevel(val id: String, val legacyIds: Set<String>, val order: Int) {
    BASIC("basic", emptySet(), 0),
    STANDARD("standard", setOf("intermediate"), 1),
    PRO("pro", setOf("professional"), 2);

    companion object {
        fun fromId(id: String?): ExperienceLevel {
            val value = id?.trim()?.lowercase() ?: return BASIC
            return values().firstOrNull { it.id == value || value in it.legacyIds } ?: BASIC
        }

        fun fromOrder(order: Int): ExperienceLevel =
            values().firstOrNull { it.order == order } ?: BASIC
    }
}

/**
 * Centralised access to the app's SharedPreferences so every screen reads
 * and writes the same keys.
 */
class PreferenceHelper(context: Context) {

    // Encrypted at rest (AES256-GCM/SIV). Custom configs can contain
    // server credentials; plain MODE_PRIVATE prefs leaked them into backups.
    // Falls back to plain prefs if the device keystore is unavailable —
    // note existing plain installs keep working via that fallback path.
    private val prefs: SharedPreferences = createPrefs(context.applicationContext)

    var experienceLevel: ExperienceLevel
        get() = ExperienceLevel.fromId(prefs.getString(KEY_LEVEL, null))
        set(value) = prefs.edit { putString(KEY_LEVEL, value.id) }

    var oobeCompleted: Boolean
        get() = prefs.getBoolean(KEY_OOBE_DONE, false)
        set(value) = prefs.edit { putBoolean(KEY_OOBE_DONE, value) }

    var darkTheme: Boolean
        get() = prefs.getBoolean(KEY_DARK_THEME, false)
        set(value) = prefs.edit { putBoolean(KEY_DARK_THEME, value) }

    /**
     * Theme mode: "system", "light" or "dark".
     * Falls back to the legacy darkTheme boolean for existing installs.
     */
    var themeMode: String
        get() = prefs.getString(KEY_THEME_MODE, null)
            ?: if (prefs.getBoolean(KEY_DARK_THEME, false)) "dark" else "system"
        set(value) = prefs.edit {
            putString(KEY_THEME_MODE, value)
            putBoolean(KEY_DARK_THEME, value == "dark")
        }

    /** Selected JSON theme id; empty means Material You (dynamic colors). */
    var selectedThemeId: String
        get() = prefs.getString(KEY_SELECTED_THEME_ID, "") ?: ""
        set(value) = prefs.edit { putString(KEY_SELECTED_THEME_ID, value) }

    /** Canonical JSON of the selected theme so it survives process restarts. */
    var selectedThemeJson: String
        get() = prefs.getString(KEY_SELECTED_THEME_JSON, "") ?: ""
        set(value) = prefs.edit { putString(KEY_SELECTED_THEME_JSON, value) }

    /** Pro: newline-separated routing/domain rules edited in Pro tools. */
    var domainRules: String
        get() = prefs.getString(KEY_DOMAIN_RULES, "") ?: ""
        set(value) = prefs.edit { putString(KEY_DOMAIN_RULES, value) }

    var autoStart: Boolean
        get() = prefs.getBoolean(KEY_AUTO_START, true)
        set(value) = prefs.edit { putBoolean(KEY_AUTO_START, value) }

    var notifications: Boolean
        get() = prefs.getBoolean(KEY_NOTIFICATIONS, true)
        set(value) = prefs.edit { putBoolean(KEY_NOTIFICATIONS, value) }

    var analyticsEnabled: Boolean
        get() = prefs.getBoolean(KEY_ANALYTICS, false)
        set(value) = prefs.edit { putBoolean(KEY_ANALYTICS, value) }

    var debugMode: Boolean
        get() = prefs.getBoolean(KEY_DEBUG_MODE, false)
        set(value) = prefs.edit { putBoolean(KEY_DEBUG_MODE, value) }

    var killSwitch: Boolean
        get() = prefs.getBoolean(KEY_KILL_SWITCH, false)
        set(value) = prefs.edit { putBoolean(KEY_KILL_SWITCH, value) }

    var autoConnect: Boolean
        get() = prefs.getBoolean(KEY_AUTO_CONNECT, false)
        set(value) = prefs.edit { putBoolean(KEY_AUTO_CONNECT, value) }

    var dns: String
        get() = prefs.getString(KEY_DNS, "8.8.8.8") ?: "8.8.8.8"
        set(value) = prefs.edit { putString(KEY_DNS, value) }

    var mtu: Int
        get() = prefs.getInt(KEY_MTU, 1400)
        set(value) = prefs.edit { putInt(KEY_MTU, value) }

    var dataLimitMb: Int
        get() = prefs.getInt(KEY_DATA_LIMIT, 0)
        set(value) = prefs.edit { putInt(KEY_DATA_LIMIT, value) }

    var protocol: String
        get() = prefs.getString(KEY_PROTOCOL, "auto") ?: "auto"
        set(value) = prefs.edit { putString(KEY_PROTOCOL, value) }

    /** Pro-only: raw config passed to the core binary. */
    var customConfig: String
        get() = prefs.getString(KEY_CUSTOM_CONFIG, "") ?: ""
        set(value) = prefs.edit { putString(KEY_CUSTOM_CONFIG, value) }

    /** Pro-only: comma-separated package names for split tunneling. */
    var perAppPackages: String
        get() = prefs.getString(KEY_PER_APP, "") ?: ""
        set(value) = prefs.edit { putString(KEY_PER_APP, value) }

    /**
     * Split tunneling mode: "off", "bypass" (selected apps skip the tunnel)
     * or "only" (only selected apps use the tunnel).
     */
    var splitTunnelMode: String
        get() = prefs.getString(KEY_SPLIT_MODE, "bypass") ?: "bypass"
        set(value) = prefs.edit { putString(KEY_SPLIT_MODE, value) }

    /** Pro-only: allow LAN bypass while the tunnel is up. */
    var bypassLan: Boolean
        get() = prefs.getBoolean(KEY_BYPASS_LAN, true)
        set(value) = prefs.edit { putBoolean(KEY_BYPASS_LAN, value) }

    /** Currently selected core id; empty means auto-pick the first installed. */
    var activeCoreId: String
        get() = prefs.getString(KEY_ACTIVE_CORE, "") ?: ""
        set(value) = prefs.edit { putString(KEY_ACTIVE_CORE, value) }

    /** Per-core settings (port, log level, DNS, mode, custom config). */
    fun coreSettings(coreId: String): CoreSettings {
        val raw = prefs.getString(KEY_CORE_SETTINGS_PREFIX + coreId.lowercase(), null)
            ?: return CoreSettings()
        return try {
            val json = org.json.JSONObject(raw)
            CoreSettings(
                port = json.optInt("port", 10808).coerceIn(1024, 65535),
                logLevel = json.optString("logLevel", "info"),
                dns = json.optString("dns", ""),
                mode = json.optString("mode", "rule"),
                customConfig = json.optString("customConfig", "")
            )
        } catch (e: Exception) {
            CoreSettings()
        }
    }

    fun saveCoreSettings(coreId: String, settings: CoreSettings) {
        val json = org.json.JSONObject()
            .put("port", settings.port.coerceIn(1024, 65535))
            .put("logLevel", settings.logLevel)
            .put("dns", settings.dns)
            .put("mode", settings.mode)
            .put("customConfig", settings.customConfig)
        prefs.edit { putString(KEY_CORE_SETTINGS_PREFIX + coreId.lowercase(), json.toString()) }
    }

    /** Clear user settings but keep the OOBE/experience-level selection. */
    fun resetSettings() {
        val level = experienceLevel
        val oobe = oobeCompleted
        prefs.edit { clear() }
        experienceLevel = level
        oobeCompleted = oobe
    }

    companion object {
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

        private const val PREFS_NAME = "app_settings"
        private const val KEY_LEVEL = "experience_level"
        private const val KEY_OOBE_DONE = "oobe_completed"
        private const val KEY_DARK_THEME = "dark_theme"
        private const val KEY_AUTO_START = "auto_start"
        private const val KEY_NOTIFICATIONS = "notifications"
        private const val KEY_DEBUG_MODE = "debug_mode"
        private const val KEY_KILL_SWITCH = "kill_switch"
        private const val KEY_AUTO_CONNECT = "auto_connect"
        private const val KEY_DNS = "dns"
        private const val KEY_MTU = "mtu"
        private const val KEY_DATA_LIMIT = "data_limit_mb"
        private const val KEY_PROTOCOL = "protocol"
        private const val KEY_CUSTOM_CONFIG = "custom_config"
        private const val KEY_PER_APP = "per_app_packages"
        private const val KEY_BYPASS_LAN = "bypass_lan"
        private const val KEY_ANALYTICS = "analytics_enabled"
        private const val KEY_ACTIVE_CORE = "active_core_id"
        private const val KEY_CORE_SETTINGS_PREFIX = "core_settings_"
        private const val KEY_THEME_MODE = "theme_mode"
        private const val KEY_SPLIT_MODE = "split_tunnel_mode"
        private const val KEY_SELECTED_THEME_ID = "selected_theme_id"
        private const val KEY_SELECTED_THEME_JSON = "selected_theme_json"
        private const val KEY_DOMAIN_RULES = "domain_rules"
    }
}
