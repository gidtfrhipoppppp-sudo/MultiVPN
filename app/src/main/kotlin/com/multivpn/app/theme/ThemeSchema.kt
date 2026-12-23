package com.multivpn.app.theme

import org.json.JSONObject

/** Theme metadata required to identify a theme in the store. */
data class ThemeMeta(
    val id: String,
    val name: String,
    val author: String = "MultiVPN",
    val version: String = "1.0.0",
    val description: String = ""
)

/**
 * Density tokens. All values are normalised to CSS-friendly px strings
 * (e.g. "36px"); Compose reads the numeric part as dp/sp where appropriate.
 */
data class ThemeDensity(
    val scale: String = "standard",
    val buttonHeight: String = "40px",
    val connectButtonSize: String = "64px",
    val cardPadding: String = "16px",
    val elementGap: String = "10px",
    val fontSizeBase: String = "14px",
    val fontSizeMono: String = "12px"
)

/** Palette tokens. Every colour is a validated #RRGGBB value. */
data class ThemeColors(
    val bgPrimary: String = "#0b0d11",
    val bgSecondary: String = "#13161d",
    val bgCard: String = "#181c24",
    val bgHover: String = "#222733",
    val textPrimary: String = "#f3f4f6",
    val textSecondary: String = "#9ca3af",
    val accentPrimary: String = "#3b82f6",
    val accentText: String = "#ffffff",
    val statusConnected: String = "#10b981",
    val statusConnecting: String = "#f59e0b",
    val statusError: String = "#ef4444",
    val border: String = "#262b36"
)

/** Shape, typography and visual effect tokens. */
data class ThemeShapeAndEffects(
    val borderRadiusCard: String = "16px",
    val borderRadiusButton: String = "10px",
    val borderWidth: String = "1px",
    val cardBlur: String = "0px",
    val shadow: String = "none",
    val fontFamilyUI: String = "Inter, system-ui, sans-serif",
    val fontFamilyMono: String = "JetBrains Mono, monospace"
)

/** Optional UI layout switches and overrides. */
data class ThemeLayoutOverrides(
    val connectButtonPosition: String = "bottom",
    val showSpeedGraph: Boolean = true,
    val compactServerList: Boolean = false,
    val sidebarCollapsed: Boolean = false
)

/** Full JSON theme document, matching the strict schema in store/themes. */
data class AppTheme(
    val meta: ThemeMeta,
    val density: ThemeDensity,
    val colors: ThemeColors,
    val shapeAndEffects: ThemeShapeAndEffects,
    val layoutOverrides: ThemeLayoutOverrides
)

data class ThemeParseResult(
    val theme: AppTheme,
    val errors: List<String>,
    val warnings: List<String>
) {
    val isValid: Boolean get() = errors.isEmpty()
}

object ThemeDefaults {
    const val SCHEMA_VERSION = 1

    fun density() = ThemeDensity()
    fun colors() = ThemeColors()
    fun shapeAndEffects() = ThemeShapeAndEffects()
    fun layoutOverrides() = ThemeLayoutOverrides()

    fun theme(
        id: String = "default",
        name: String = "Default"
    ): AppTheme = AppTheme(
        meta = ThemeMeta(id = id, name = name),
        density = density(),
        colors = colors(),
        shapeAndEffects = shapeAndEffects(),
        layoutOverrides = layoutOverrides()
    )

    val allowedDensityScales = setOf("compact", "standard", "comfortable")
    val allowedConnectPositions = setOf("top-bar", "bottom", "floating")
    val colorKeys = listOf(
        "bgPrimary", "bgSecondary", "bgCard", "bgHover",
        "textPrimary", "textSecondary", "accentPrimary", "accentText",
        "statusConnected", "statusConnecting", "statusError", "border"
    )
}

/**
 * Strict parser/validator for the theme JSON schema.
 *
 * - all five top-level sections must be JSON objects;
 * - missing fields fall back to defaults and are reported as warnings;
 * - invalid colour/dimension/type values are errors and fall back to defaults;
 * - dimensions are clamped to safe UI ranges so a theme can never produce
 *   oversized controls or broken layout.
 */
object ThemeParser {
    private val ID_REGEX = Regex("^[a-z0-9][a-z0-9._-]{0,47}$")
    private val COLOR_REGEX = Regex("^#[0-9a-fA-F]{6}$")
    private val DIMENSION_REGEX = Regex("^\\s*(\\d+(?:\\.\\d+)?)\\s*(px|dp|sp|rem|em)?\\s*$", RegexOption.IGNORE_CASE)
    private val UNSAFE_CSS = Regex("[;{}<>\\r\\n]")

    private data class DimensionRule(
        val min: Float,
        val max: Float = Float.MAX_VALUE
    )

    private val densityRules = mapOf(
        "buttonHeight" to DimensionRule(32f, 44f),
        "connectButtonSize" to DimensionRule(48f, 72f),
        "cardPadding" to DimensionRule(8f, 24f),
        "elementGap" to DimensionRule(4f, 20f),
        "fontSizeBase" to DimensionRule(12f, 16f),
        "fontSizeMono" to DimensionRule(10f, 14f)
    )
    private val shapeRules = mapOf(
        "borderRadiusCard" to DimensionRule(0f, 28f),
        "borderRadiusButton" to DimensionRule(0f, 24f),
        "borderWidth" to DimensionRule(0f, 4f),
        "cardBlur" to DimensionRule(0f, 24f)
    )
    private val densityKeys = setOf(
        "scale", "buttonHeight", "connectButtonSize", "cardPadding",
        "elementGap", "fontSizeBase", "fontSizeMono"
    )
    private val shapeKeys = setOf(
        "borderRadiusCard", "borderRadiusButton", "borderWidth", "cardBlur",
        "shadow", "fontFamilyUI", "fontFamilyMono"
    )
    private val layoutKeys = setOf(
        "connectButtonPosition", "showSpeedGraph", "compactServerList", "sidebarCollapsed"
    )
    private val metaKeys = setOf("id", "name", "author", "version", "description")
    private val rootKeys = setOf("meta", "density", "colors", "shapeAndEffects", "layoutOverrides")

    fun parse(raw: String): ThemeParseResult {
        val root = try {
            JSONObject(raw)
        } catch (e: Exception) {
            return ThemeParseResult(
                theme = ThemeDefaults.theme("invalid", "Invalid theme"),
                errors = listOf("Invalid JSON: ${e.message ?: "parse error"}"),
                warnings = emptyList()
            )
        }
        return parse(root)
    }

    fun parse(root: JSONObject): ThemeParseResult {
        val errors = mutableListOf<String>()
        val warnings = mutableListOf<String>()

        for (key in root.keys()) {
            if (key !in rootKeys) warnings += "Unknown top-level field '$key'"
        }

        val metaObj = requireSection(root, "meta", errors, warnings)
        val densityObj = requireSection(root, "density", errors, warnings)
        val colorsObj = requireSection(root, "colors", errors, warnings)
        val shapeObj = requireSection(root, "shapeAndEffects", errors, warnings)
        val layoutObj = requireSection(root, "layoutOverrides", errors, warnings)

        warnUnknown(metaObj, metaKeys, "meta", warnings)
        warnUnknown(densityObj, densityKeys, "density", warnings)
        warnUnknown(colorsObj, ThemeDefaults.colorKeys.toSet(), "colors", warnings)
        warnUnknown(shapeObj, shapeKeys, "shapeAndEffects", warnings)
        warnUnknown(layoutObj, layoutKeys, "layoutOverrides", warnings)

        val defaults = ThemeDefaults.theme()

        val rawId = readString(metaObj, "id", defaults.meta.id, "meta.id", warnings)
        val id = rawId.trim().lowercase()
        if (rawId.isBlank()) {
            errors += "meta.id is required"
        } else if (!ID_REGEX.matches(id)) {
            errors += "meta.id must match [a-z0-9._-] and be at most 48 characters"
        }
        val name = readString(metaObj, "name", defaults.meta.name, "meta.name", warnings)
        if (name.isBlank()) errors += "meta.name is required"
        val author = readString(metaObj, "author", defaults.meta.author, "meta.author", warnings)
        val version = readString(metaObj, "version", defaults.meta.version, "meta.version", warnings)
        val description = readString(metaObj, "description", defaults.meta.description, "meta.description", warnings)

        val densityDefault = defaults.density
        val scale = readString(densityObj, "scale", densityDefault.scale, "density.scale", warnings)
            .trim().lowercase().let {
                if (it in ThemeDefaults.allowedDensityScales) it else {
                    warnings += "density.scale '$it' is not supported; using 'standard'"
                    "standard"
                }
            }
        val density = ThemeDensity(
            scale = scale,
            buttonHeight = readDimension(densityObj, "buttonHeight", densityDefault.buttonHeight, densityRules.getValue("buttonHeight"), "density", errors, warnings),
            connectButtonSize = readDimension(densityObj, "connectButtonSize", densityDefault.connectButtonSize, densityRules.getValue("connectButtonSize"), "density", errors, warnings),
            cardPadding = readDimension(densityObj, "cardPadding", densityDefault.cardPadding, densityRules.getValue("cardPadding"), "density", errors, warnings),
            elementGap = readDimension(densityObj, "elementGap", densityDefault.elementGap, densityRules.getValue("elementGap"), "density", errors, warnings),
            fontSizeBase = readDimension(densityObj, "fontSizeBase", densityDefault.fontSizeBase, densityRules.getValue("fontSizeBase"), "density", errors, warnings),
            fontSizeMono = readDimension(densityObj, "fontSizeMono", densityDefault.fontSizeMono, densityRules.getValue("fontSizeMono"), "density", errors, warnings),
        )

        val colorsDefault = defaults.colors
        fun color(key: String, fallback: String): String {
            if (!colorsObj.has(key)) {
                warnings += "colors.$key is missing; using default $fallback"
                return fallback
            }
            val value = colorsObj.opt(key)
            if (value !is String || !COLOR_REGEX.matches(value.trim())) {
                errors += "colors.$key must be a #RRGGBB colour (got ${value ?: "null"})"
                return fallback
            }
            return value.trim().lowercase()
        }
        val colors = ThemeColors(
            bgPrimary = color("bgPrimary", colorsDefault.bgPrimary),
            bgSecondary = color("bgSecondary", colorsDefault.bgSecondary),
            bgCard = color("bgCard", colorsDefault.bgCard),
            bgHover = color("bgHover", colorsDefault.bgHover),
            textPrimary = color("textPrimary", colorsDefault.textPrimary),
            textSecondary = color("textSecondary", colorsDefault.textSecondary),
            accentPrimary = color("accentPrimary", colorsDefault.accentPrimary),
            accentText = color("accentText", colorsDefault.accentText),
            statusConnected = color("statusConnected", colorsDefault.statusConnected),
            statusConnecting = color("statusConnecting", colorsDefault.statusConnecting),
            statusError = color("statusError", colorsDefault.statusError),
            border = color("border", colorsDefault.border),
        )

        val shapeDefault = defaults.shapeAndEffects
        val shape = ThemeShapeAndEffects(
            borderRadiusCard = readDimension(shapeObj, "borderRadiusCard", shapeDefault.borderRadiusCard, shapeRules.getValue("borderRadiusCard"), "shapeAndEffects", errors, warnings),
            borderRadiusButton = readDimension(shapeObj, "borderRadiusButton", shapeDefault.borderRadiusButton, shapeRules.getValue("borderRadiusButton"), "shapeAndEffects", errors, warnings),
            borderWidth = readDimension(shapeObj, "borderWidth", shapeDefault.borderWidth, shapeRules.getValue("borderWidth"), "shapeAndEffects", errors, warnings),
            cardBlur = readDimension(shapeObj, "cardBlur", shapeDefault.cardBlur, shapeRules.getValue("cardBlur"), "shapeAndEffects", errors, warnings),
            shadow = readCssValue(shapeObj, "shadow", shapeDefault.shadow, "shapeAndEffects.shadow", errors, warnings),
            fontFamilyUI = readCssValue(shapeObj, "fontFamilyUI", shapeDefault.fontFamilyUI, "shapeAndEffects.fontFamilyUI", errors, warnings),
            fontFamilyMono = readCssValue(shapeObj, "fontFamilyMono", shapeDefault.fontFamilyMono, "shapeAndEffects.fontFamilyMono", errors, warnings),
        )

        val layoutDefault = defaults.layoutOverrides
        val rawPosition = readString(layoutObj, "connectButtonPosition", layoutDefault.connectButtonPosition, "layoutOverrides.connectButtonPosition", warnings)
            .trim().lowercase()
        val position = if (rawPosition in ThemeDefaults.allowedConnectPositions) rawPosition else {
            warnings += "layoutOverrides.connectButtonPosition '$rawPosition' is not supported; using 'bottom'"
            "bottom"
        }
        val layout = ThemeLayoutOverrides(
            connectButtonPosition = position,
            showSpeedGraph = readBoolean(layoutObj, "showSpeedGraph", layoutDefault.showSpeedGraph, "layoutOverrides.showSpeedGraph", errors, warnings),
            compactServerList = readBoolean(layoutObj, "compactServerList", layoutDefault.compactServerList, "layoutOverrides.compactServerList", errors, warnings),
            sidebarCollapsed = readBoolean(layoutObj, "sidebarCollapsed", layoutDefault.sidebarCollapsed, "layoutOverrides.sidebarCollapsed", errors, warnings),
        )

        val theme = AppTheme(
            meta = ThemeMeta(id.ifBlank { "invalid" }, name.ifBlank { "Unnamed theme" }, author, version, description),
            density = density,
            colors = colors,
            shapeAndEffects = shape,
            layoutOverrides = layout
        )
        return ThemeParseResult(theme, errors, warnings)
    }

    /** Serialise to the canonical strict schema, pretty-printed. */
    fun toJson(theme: AppTheme): JSONObject = JSONObject()
        .put("meta", JSONObject()
            .put("id", theme.meta.id)
            .put("name", theme.meta.name)
            .put("author", theme.meta.author)
            .put("version", theme.meta.version)
            .put("description", theme.meta.description))
        .put("density", JSONObject()
            .put("scale", theme.density.scale)
            .put("buttonHeight", theme.density.buttonHeight)
            .put("connectButtonSize", theme.density.connectButtonSize)
            .put("cardPadding", theme.density.cardPadding)
            .put("elementGap", theme.density.elementGap)
            .put("fontSizeBase", theme.density.fontSizeBase)
            .put("fontSizeMono", theme.density.fontSizeMono))
        .put("colors", JSONObject()
            .put("bgPrimary", theme.colors.bgPrimary)
            .put("bgSecondary", theme.colors.bgSecondary)
            .put("bgCard", theme.colors.bgCard)
            .put("bgHover", theme.colors.bgHover)
            .put("textPrimary", theme.colors.textPrimary)
            .put("textSecondary", theme.colors.textSecondary)
            .put("accentPrimary", theme.colors.accentPrimary)
            .put("accentText", theme.colors.accentText)
            .put("statusConnected", theme.colors.statusConnected)
            .put("statusConnecting", theme.colors.statusConnecting)
            .put("statusError", theme.colors.statusError)
            .put("border", theme.colors.border))
        .put("shapeAndEffects", JSONObject()
            .put("borderRadiusCard", theme.shapeAndEffects.borderRadiusCard)
            .put("borderRadiusButton", theme.shapeAndEffects.borderRadiusButton)
            .put("borderWidth", theme.shapeAndEffects.borderWidth)
            .put("cardBlur", theme.shapeAndEffects.cardBlur)
            .put("shadow", theme.shapeAndEffects.shadow)
            .put("fontFamilyUI", theme.shapeAndEffects.fontFamilyUI)
            .put("fontFamilyMono", theme.shapeAndEffects.fontFamilyMono))
        .put("layoutOverrides", JSONObject()
            .put("connectButtonPosition", theme.layoutOverrides.connectButtonPosition)
            .put("showSpeedGraph", theme.layoutOverrides.showSpeedGraph)
            .put("compactServerList", theme.layoutOverrides.compactServerList)
            .put("sidebarCollapsed", theme.layoutOverrides.sidebarCollapsed))

    fun exportJson(theme: AppTheme): String = toJson(theme).toString(2)

    /** Numeric part of a validated px string, safe for Compose dp/sp. */
    fun px(value: String, fallback: Float): Float =
        value.substringBefore("px").trim().toFloatOrNull() ?: fallback

    // ------------------------------------------------------------ helpers

    private fun requireSection(
        root: JSONObject,
        key: String,
        errors: MutableList<String>,
        warnings: MutableList<String>
    ): JSONObject {
        val value = root.opt(key)
        if (value is JSONObject) return value
        if (value == null) {
            warnings += "Missing '$key' section; defaults applied"
        } else {
            errors += "'$key' must be a JSON object"
        }
        // Defaults are returned via an empty object: every field falls back.
        warnings += "Section '$key' is empty; using defaults"
        return JSONObject()
    }

    private fun warnUnknown(obj: JSONObject, allowed: Set<String>, section: String, warnings: MutableList<String>) {
        for (key in obj.keys()) {
            if (key !in allowed) warnings += "Unknown field '$section.$key'"
        }
    }

    private fun readString(
        obj: JSONObject,
        key: String,
        default: String,
        path: String,
        warnings: MutableList<String>
    ): String {
        if (!obj.has(key)) {
            warnings += "$path is missing; using default"
            return default
        }
        val value = obj.opt(key)
        if (value !is String) {
            warnings += "$path must be a string; using default"
            return default
        }
        return value
    }

    private fun readBoolean(
        obj: JSONObject,
        key: String,
        default: Boolean,
        path: String,
        errors: MutableList<String>,
        warnings: MutableList<String>
    ): Boolean {
        if (!obj.has(key)) {
            warnings += "$path is missing; using default $default"
            return default
        }
        val value = obj.opt(key)
        if (value !is Boolean) {
            errors += "$path must be a boolean"
            return default
        }
        return value
    }

    private fun readCssValue(
        obj: JSONObject,
        key: String,
        default: String,
        path: String,
        errors: MutableList<String>,
        warnings: MutableList<String>
    ): String {
        if (!obj.has(key)) {
            warnings += "$path is missing; using default"
            return default
        }
        val value = obj.opt(key)
        if (value !is String || value.isBlank()) {
            errors += "$path must be a non-empty string"
            return default
        }
        val trimmed = value.trim()
        if (trimmed.length > 200 || UNSAFE_CSS.containsMatchIn(trimmed)) {
            errors += "$path contains unsupported CSS characters or is too long"
            return default
        }
        return trimmed
    }

    private fun readDimension(
        obj: JSONObject,
        key: String,
        default: String,
        rule: DimensionRule,
        section: String,
        errors: MutableList<String>,
        warnings: MutableList<String>
    ): String {
        val path = "$section.$key"
        if (!obj.has(key)) {
            warnings += "$path is missing; using default $default"
            return default
        }
        val raw = obj.opt(key)
        if (raw !is String) {
            errors += "$path must be a CSS dimension string such as \"12px\""
            return default
        }
        val match = DIMENSION_REGEX.matchEntire(raw)
        if (match == null) {
            errors += "$path has invalid dimension '$raw'"
            return default
        }
        val number = match.groupValues[1].toFloatOrNull()
        if (number == null || number.isNaN() || number.isInfinite()) {
            errors += "$path has invalid dimension '$raw'"
            return default
        }
        val unit = match.groupValues[2].lowercase()
        val px = when (unit) {
            "rem", "em" -> number * 16f
            else -> number
        }
        if (px < rule.min || px > rule.max) {
            val clamped = px.coerceIn(rule.min, rule.max)
            warnings += "$path=$raw is outside ${rule.min.toInt()}..${rule.max.toInt()}px; clamped to ${clamped.toInt()}px"
            return "${formatNumber(clamped)}px"
        }
        return "${formatNumber(px)}px"
    }

    private fun formatNumber(value: Float): String =
        if (value == value.toInt().toFloat()) value.toInt().toString() else value.toString()
}

/** CSS custom property generation for the schema (web bridge + export preview). */
object ThemeCss {
    fun rootVariables(theme: AppTheme): String {
        val c = theme.colors
        val d = theme.density
        val s = theme.shapeAndEffects
        val l = theme.layoutOverrides
        return buildString {
            appendLine(":root {")
            appendLine("  --density-scale: ${d.scale};")
            appendLine("  --btn-height: ${d.buttonHeight};")
            appendLine("  --connect-btn-size: ${d.connectButtonSize};")
            appendLine("  --card-padding: ${d.cardPadding};")
            appendLine("  --element-gap: ${d.elementGap};")
            appendLine("  --font-base: ${d.fontSizeBase};")
            appendLine("  --font-size-mono: ${d.fontSizeMono};")
            appendLine("  --bg-primary: ${c.bgPrimary};")
            appendLine("  --bg-secondary: ${c.bgSecondary};")
            appendLine("  --bg-card: ${c.bgCard};")
            appendLine("  --bg-hover: ${c.bgHover};")
            appendLine("  --text-primary: ${c.textPrimary};")
            appendLine("  --text-secondary: ${c.textSecondary};")
            appendLine("  --accent-primary: ${c.accentPrimary};")
            appendLine("  --accent-text: ${c.accentText};")
            appendLine("  --status-connected: ${c.statusConnected};")
            appendLine("  --status-connecting: ${c.statusConnecting};")
            appendLine("  --status-error: ${c.statusError};")
            appendLine("  --border: ${c.border};")
            appendLine("  --radius-card: ${s.borderRadiusCard};")
            appendLine("  --radius-button: ${s.borderRadiusButton};")
            appendLine("  --border-width: ${s.borderWidth};")
            appendLine("  --card-blur: ${s.cardBlur};")
            appendLine("  --shadow: ${s.shadow};")
            appendLine("  --font-ui: ${s.fontFamilyUI};")
            appendLine("  --font-code: ${s.fontFamilyMono};")
            appendLine("  --connect-button-position: ${l.connectButtonPosition};")
            appendLine("  --show-speed-graph: ${if (l.showSpeedGraph) 1 else 0};")
            appendLine("  --compact-server-list: ${if (l.compactServerList) 1 else 0};")
            append("}")
        }
    }

    fun themeColorMeta(theme: AppTheme): String =
        "<meta name=\"theme-color\" content=\"${theme.colors.bgPrimary}\">"

    /** Standalone HTML document using the generated :root variables and theme-color meta. */
    fun bridgeDocument(theme: AppTheme): String = buildString {
        appendLine("<!doctype html>")
        appendLine("<html lang=\"en\">")
        appendLine("<head>")
        appendLine("<meta charset=\"utf-8\">")
        appendLine("<meta name=\"viewport\" content=\"width=device-width, initial-scale=1\">")
        appendLine(themeColorMeta(theme))
        appendLine("<title>${escapeHtml(theme.meta.name)}</title>")
        appendLine("<style>")
        appendLine(rootVariables(theme))
        appendLine("* { box-sizing: border-box; }")
        appendLine("html, body { margin: 0; background: var(--bg-primary); color: var(--text-primary); font-family: var(--font-ui); font-size: var(--font-base); }")
        appendLine(".card { margin: 12px; padding: var(--card-padding); background: var(--bg-card); border: var(--border-width) solid var(--border); border-radius: var(--radius-card); backdrop-filter: blur(var(--card-blur)); box-shadow: var(--shadow); }")
        appendLine("button { min-height: var(--btn-height); padding: 0 16px; color: var(--accent-text); background: var(--accent-primary); border: 0; border-radius: var(--radius-button); font: inherit; }")
        appendLine("code { font-family: var(--font-code); font-size: var(--font-size-mono); color: var(--text-secondary); }")
        appendLine("</style>")
        appendLine("</head>")
        appendLine("<body>")
        appendLine("<main class=\"card\">")
        appendLine("<h1>${escapeHtml(theme.meta.name)}</h1>")
        appendLine("<p>${escapeHtml(theme.meta.description)}</p>")
        appendLine("<button>Connect</button> <code>${escapeHtml(theme.meta.id)}</code>")
        appendLine("</main>")
        appendLine("</body>")
        appendLine("</html>")
    }

    private fun escapeHtml(value: String): String = value
        .replace("&", "&amp;")
        .replace("<", "&lt;")
        .replace(">", "&gt;")
        .replace("\"", "&quot;")
}
