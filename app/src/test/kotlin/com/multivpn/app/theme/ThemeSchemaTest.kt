package com.multivpn.app.theme

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ThemeSchemaTest {

    private val validTheme = """
        {
          "meta": {
            "id": "test-theme",
            "name": "Test Theme",
            "author": "Unit Test",
            "version": "1.2.3",
            "description": "A complete theme"
          },
          "density": {
            "scale": "compact",
            "buttonHeight": "36px",
            "connectButtonSize": "64px",
            "cardPadding": "12px",
            "elementGap": "8px",
            "fontSizeBase": "13px",
            "fontSizeMono": "11px"
          },
          "colors": {
            "bgPrimary": "#0b0d11",
            "bgSecondary": "#13161d",
            "bgCard": "#181c24",
            "bgHover": "#222733",
            "textPrimary": "#f3f4f6",
            "textSecondary": "#9ca3af",
            "accentPrimary": "#3b82f6",
            "accentText": "#ffffff",
            "statusConnected": "#10b981",
            "statusConnecting": "#f59e0b",
            "statusError": "#ef4444",
            "border": "#262b36"
          },
          "shapeAndEffects": {
            "borderRadiusCard": "8px",
            "borderRadiusButton": "6px",
            "borderWidth": "1px",
            "cardBlur": "0px",
            "shadow": "none",
            "fontFamilyUI": "Inter, system-ui, sans-serif",
            "fontFamilyMono": "JetBrains Mono, monospace"
          },
          "layoutOverrides": {
            "connectButtonPosition": "top-bar",
            "showSpeedGraph": true,
            "compactServerList": true,
            "sidebarCollapsed": false
          }
        }
    """.trimIndent()

    @Test
    fun parsesCompleteThemeWithoutErrors() {
        val result = ThemeParser.parse(validTheme)
        assertTrue(result.isValid)
        assertTrue(result.errors.isEmpty())
        assertTrue(result.warnings.isEmpty())
        val theme = result.theme
        assertEquals("test-theme", theme.meta.id)
        assertEquals("Test Theme", theme.meta.name)
        assertEquals("compact", theme.density.scale)
        assertEquals("36px", theme.density.buttonHeight)
        assertEquals("#3b82f6", theme.colors.accentPrimary)
        assertEquals("0px", theme.shapeAndEffects.cardBlur)
        assertEquals("top-bar", theme.layoutOverrides.connectButtonPosition)
        assertTrue(theme.layoutOverrides.compactServerList)
        assertFalse(theme.layoutOverrides.sidebarCollapsed)
    }

    @Test
    fun missingSectionsFallBackToDefaultsWithWarnings() {
        val raw = """{"meta":{"id":"minimal","name":"Minimal"}}"""
        val result = ThemeParser.parse(raw)
        assertTrue(result.isValid)
        assertTrue(result.warnings.any { it.contains("density") })
        assertEquals(ThemeDefaults.theme().density, result.theme.density)
        assertEquals(ThemeDefaults.theme().colors, result.theme.colors)
        assertEquals(ThemeDefaults.theme().shapeAndEffects, result.theme.shapeAndEffects)
        assertEquals(ThemeDefaults.theme().layoutOverrides, result.theme.layoutOverrides)
    }

    @Test
    fun invalidColorIsErrorAndFallsBack() {
        val bad = JSONObject(validTheme).apply {
            getJSONObject("colors").put("bgPrimary", "#12345")
        }
        val result = ThemeParser.parse(bad)
        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("colors.bgPrimary") })
        assertEquals(ThemeDefaults.colors().bgPrimary, result.theme.colors.bgPrimary)
    }

    @Test
    fun outOfRangeDimensionsAreClamped() {
        val bad = JSONObject(validTheme).apply {
            getJSONObject("density").put("connectButtonSize", "200px")
            getJSONObject("density").put("buttonHeight", "10px")
        }
        val result = ThemeParser.parse(bad)
        assertTrue(result.isValid)
        assertEquals("72px", result.theme.density.connectButtonSize)
        assertEquals("32px", result.theme.density.buttonHeight)
        assertTrue(result.warnings.any { it.contains("clamped") })
    }

    @Test
    fun invalidJsonIsRejected() {
        val result = ThemeParser.parse("{ not valid json")
        assertFalse(result.isValid)
        assertTrue(result.errors.isNotEmpty())
    }

    @Test
    fun unsafeCssCharactersAreRejected() {
        val bad = JSONObject(validTheme).apply {
            getJSONObject("shapeAndEffects").put("fontFamilyUI", "Inter; } body { display:none")
        }
        val result = ThemeParser.parse(bad)
        assertFalse(result.isValid)
        assertTrue(result.errors.any { it.contains("fontFamilyUI") })
        assertEquals("Inter, system-ui, sans-serif", result.theme.shapeAndEffects.fontFamilyUI)
    }

    @Test
    fun exportJsonRoundTrips() {
        val theme = ThemeParser.parse(validTheme).theme
        val exported = ThemeParser.exportJson(theme)
        val reparsed = ThemeParser.parse(exported)
        assertTrue(reparsed.isValid)
        assertEquals(theme, reparsed.theme)
    }

    @Test
    fun cssVariablesAndMetaFollowSchema() {
        val theme = ThemeParser.parse(validTheme).theme
        val css = ThemeCss.rootVariables(theme)
        assertTrue(css.startsWith(":root {"))
        assertTrue(css.contains("--btn-height: 36px;"))
        assertTrue(css.contains("--bg-primary: #0b0d11;"))
        assertTrue(css.contains("--card-blur: 0px;"))
        assertTrue(css.contains("--accent-primary: #3b82f6;"))

        val meta = ThemeCss.themeColorMeta(theme)
        assertEquals("<meta name=\"theme-color\" content=\"#0b0d11\">", meta)

        val html = ThemeCss.bridgeDocument(theme)
        assertTrue(html.contains(meta))
        assertTrue(html.contains("backdrop-filter: blur(var(--card-blur))"))
        assertTrue(html.contains("Test Theme"))
    }

    @Test
    fun starterPresetsParseFromRepositoryStore() {
        val base = System.getProperty("user.dir")
        val candidates = listOf(
            java.io.File(base, "../store/themes").canonicalFile,
            java.io.File(base, "store/themes").canonicalFile
        )
        val themeDir = candidates.firstOrNull { it.isDirectory } ?: return
        val files = themeDir.listFiles { file -> file.isFile && file.extension == "json" && file.name != "index.json" }
            ?.toList()
            .orEmpty()
        assertTrue(files.isNotEmpty())
        files.forEach { file ->
            val parsed = ThemeParser.parse(file.readText())
            assertTrue("${file.name}: ${parsed.errors}", parsed.isValid)
        }
    }
}
