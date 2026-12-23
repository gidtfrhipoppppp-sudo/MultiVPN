package com.multivpn.app.ui.theme

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.graphics.Color as AndroidColor
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import com.multivpn.app.data.PreferenceHelper
import com.multivpn.app.theme.AppTheme
import com.multivpn.app.theme.ThemeDefaults
import com.multivpn.app.theme.ThemeParser
import com.multivpn.app.theme.ThemeRuntime

/**
 * Resolved density/shape/layout tokens from the active JSON theme. Components
 * read these via [LocalAppTheme] instead of hardcoding oversized controls.
 */
data class AppThemeTokens(
    val buttonHeight: Dp = 40.dp,
    val connectButtonSize: Dp = 64.dp,
    val cardPadding: Dp = 16.dp,
    val elementGap: Dp = 10.dp,
    val fontSizeBase: TextUnit = 14.sp,
    val fontSizeMono: TextUnit = 12.sp,
    val cardCorner: Dp = 16.dp,
    val buttonCorner: Dp = 10.dp,
    val borderWidth: Dp = 1.dp,
    val cardBlur: Dp = 0.dp,
    val fontFamilyUI: String = "Inter, system-ui, sans-serif",
    val fontFamilyMono: String = "JetBrains Mono, monospace",
    val connectButtonPosition: String = "bottom",
    val showSpeedGraph: Boolean = true,
    val compactServerList: Boolean = false,
    val sidebarCollapsed: Boolean = false
)

val LocalAppTheme = staticCompositionLocalOf { AppThemeTokens() }

private val FallbackLightColors = lightColorScheme(
    primary = Color(0xFF2563EB),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9E2FF),
    onPrimaryContainer = Color(0xFF001A43),
    secondary = Color(0xFF585E71),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFDDE1F9),
    onSecondaryContainer = Color(0xFF151B2C),
    tertiary = Color(0xFF006B5B),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFF7FF8DF),
    onTertiaryContainer = Color(0xFF00201A),
    background = Color(0xFFF9F9FF),
    onBackground = Color(0xFF191B20),
    surface = Color(0xFFF9F9FF),
    onSurface = Color(0xFF191B20),
    surfaceVariant = Color(0xFFE1E2EC),
    onSurfaceVariant = Color(0xFF45464F),
    outline = Color(0xFF757780),
    outlineVariant = Color(0xFFC5C6D0)
)

private val FallbackDarkColors = darkColorScheme(
    primary = Color(0xFFB0C6FF),
    onPrimary = Color(0xFF002D6D),
    primaryContainer = Color(0xFF00429B),
    onPrimaryContainer = Color(0xFFD9E2FF),
    secondary = Color(0xFFC1C5DD),
    onSecondary = Color(0xFF2A3042),
    secondaryContainer = Color(0xFF414659),
    onSecondaryContainer = Color(0xFFDDE1F9),
    tertiary = Color(0xFF62DBC2),
    onTertiary = Color(0xFF00382F),
    tertiaryContainer = Color(0xFF005045),
    onTertiaryContainer = Color(0xFF7FF8DF),
    background = Color(0xFF111318),
    onBackground = Color(0xFFE2E2E9),
    surface = Color(0xFF111318),
    onSurface = Color(0xFFE2E2E9),
    surfaceVariant = Color(0xFF45464F),
    onSurfaceVariant = Color(0xFFC5C6D0),
    outline = Color(0xFF8F909A),
    outlineVariant = Color(0xFF45464F)
)

/** Parse a strict #RRGGBB theme colour into a Compose Color. */
fun String.toThemeColor(fallback: Color = Color(0xFF0B0D11)): Color = try {
    Color(AndroidColor.parseColor(this))
} catch (e: Exception) {
    fallback
}

fun resolveAppThemeTokens(theme: AppTheme?): AppThemeTokens {
    val value = theme ?: ThemeDefaults.theme()
    val d = value.density
    val s = value.shapeAndEffects
    val l = value.layoutOverrides
    return AppThemeTokens(
        buttonHeight = ThemeParser.px(d.buttonHeight, 40f).dp,
        connectButtonSize = ThemeParser.px(d.connectButtonSize, 64f).dp,
        cardPadding = ThemeParser.px(d.cardPadding, 16f).dp,
        elementGap = ThemeParser.px(d.elementGap, 10f).dp,
        fontSizeBase = ThemeParser.px(d.fontSizeBase, 14f).sp,
        fontSizeMono = ThemeParser.px(d.fontSizeMono, 12f).sp,
        cardCorner = ThemeParser.px(s.borderRadiusCard, 16f).dp,
        buttonCorner = ThemeParser.px(s.borderRadiusButton, 10f).dp,
        borderWidth = ThemeParser.px(s.borderWidth, 1f).dp,
        cardBlur = ThemeParser.px(s.cardBlur, 0f).dp,
        fontFamilyUI = s.fontFamilyUI,
        fontFamilyMono = s.fontFamilyMono,
        connectButtonPosition = l.connectButtonPosition,
        showSpeedGraph = l.showSpeedGraph,
        compactServerList = l.compactServerList,
        sidebarCollapsed = l.sidebarCollapsed
    )
}

private fun buildThemedColorScheme(theme: AppTheme): androidx.compose.material3.ColorScheme {
    val c = theme.colors
    val background = c.bgPrimary.toThemeColor()
    val primary = c.accentPrimary.toThemeColor()
    val accentText = c.accentText.toThemeColor(Color.White)
    val bgSecondary = c.bgSecondary.toThemeColor()
    val bgCard = c.bgCard.toThemeColor()
    val bgHover = c.bgHover.toThemeColor()
    val textPrimary = c.textPrimary.toThemeColor()
    val textSecondary = c.textSecondary.toThemeColor()
    val border = c.border.toThemeColor()
    val connected = c.statusConnected.toThemeColor()
    val connecting = c.statusConnecting.toThemeColor()
    val error = c.statusError.toThemeColor()
    return if (background.luminance() < 0.5f) {
        darkColorScheme(
            primary = primary, onPrimary = accentText,
            primaryContainer = bgHover, onPrimaryContainer = textPrimary,
            secondary = connected, onSecondary = background,
            secondaryContainer = bgHover, onSecondaryContainer = textPrimary,
            tertiary = connecting, onTertiary = background,
            tertiaryContainer = bgHover, onTertiaryContainer = textPrimary,
            background = background, onBackground = textPrimary,
            surface = bgCard, onSurface = textPrimary,
            surfaceVariant = bgSecondary, onSurfaceVariant = textSecondary,
            outline = border, outlineVariant = border,
            error = error, onError = accentText,
            errorContainer = bgHover, onErrorContainer = textPrimary
        )
    } else {
        lightColorScheme(
            primary = primary, onPrimary = accentText,
            primaryContainer = bgHover, onPrimaryContainer = textPrimary,
            secondary = connected, onSecondary = background,
            secondaryContainer = bgHover, onSecondaryContainer = textPrimary,
            tertiary = connecting, onTertiary = background,
            tertiaryContainer = bgHover, onTertiaryContainer = textPrimary,
            background = background, onBackground = textPrimary,
            surface = bgCard, onSurface = textPrimary,
            surfaceVariant = bgSecondary, onSurfaceVariant = textSecondary,
            outline = border, outlineVariant = border,
            error = error, onError = accentText,
            errorContainer = bgHover, onErrorContainer = textPrimary
        )
    }
}

private fun buildTypography(base: Typography, baseSize: TextUnit): Typography {
    val size = baseSize.value.coerceIn(12f, 16f)
    return base.copy(
        headlineMedium = base.headlineMedium.copy(fontSize = (size + 14f).sp, lineHeight = (size + 20f).sp),
        headlineSmall = base.headlineSmall.copy(fontSize = (size + 10f).sp, lineHeight = (size + 16f).sp),
        titleLarge = base.titleLarge.copy(fontSize = (size + 8f).sp, lineHeight = (size + 12f).sp),
        titleMedium = base.titleMedium.copy(fontSize = (size + 2f).sp, lineHeight = (size + 6f).sp),
        titleSmall = base.titleSmall.copy(fontSize = (size + 1f).sp, lineHeight = (size + 4f).sp),
        bodyLarge = base.bodyLarge.copy(fontSize = size.sp, lineHeight = (size + 5f).sp),
        bodyMedium = base.bodyMedium.copy(fontSize = (size - 1f).coerceAtLeast(10f).sp, lineHeight = (size + 3f).sp),
        bodySmall = base.bodySmall.copy(fontSize = (size - 2f).coerceAtLeast(10f).sp, lineHeight = (size + 1f).sp),
        labelLarge = base.labelLarge.copy(fontSize = size.sp),
        labelMedium = base.labelMedium.copy(fontSize = (size - 1f).coerceAtLeast(10f).sp),
        labelSmall = base.labelSmall.copy(fontSize = (size - 2f).coerceAtLeast(9f).sp)
    )
}

/**
 * Applies the active JSON theme through ThemeRuntime (or Material You dynamic
 * colours when no JSON theme is selected). ThemeManager keeps the Compose
 * tokens, CSS :root variables and system theme-color meta in sync.
 */
@Composable
fun MultiVpnTheme(
    themeMode: String = "system",
    content: @Composable () -> Unit
) {
    val theme = ThemeRuntime.currentTheme
    val systemDark = when (themeMode.lowercase()) {
        "light" -> false
        "dark" -> true
        else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val colorScheme = when {
        theme != null -> buildThemedColorScheme(theme)
        Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (systemDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        systemDark -> FallbackDarkColors
        else -> FallbackLightColors
    }
    val tokens = remember(theme) { resolveAppThemeTokens(theme) }
    val baseTypography = MaterialTheme.typography
    val typography = remember(baseTypography, tokens.fontSizeBase) {
        buildTypography(baseTypography, tokens.fontSizeBase)
    }
    val shapes = Shapes(
        small = RoundedCornerShape(tokens.buttonCorner),
        medium = RoundedCornerShape(tokens.cardCorner),
        large = RoundedCornerShape(tokens.cardCorner)
    )

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = context.findActivity()?.window ?: return@SideEffect
            // Native equivalent of <meta name="theme-color"> is the system bar
            // colour driven by bgPrimary (bgPrimary / dynamic background).
            val background = if (theme != null) {
                theme.colors.bgPrimary.toThemeColor(colorScheme.background)
            } else {
                colorScheme.background
            }
            window.statusBarColor = background.toArgb()
            window.navigationBarColor = background.toArgb()
            val lightBars = background.luminance() > 0.5f
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = lightBars
                isAppearanceLightNavigationBars = lightBars
            }
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                window.isNavigationBarContrastEnforced = false
            }
        }
    }

    CompositionLocalProvider(LocalAppTheme provides tokens) {
        MaterialTheme(
            colorScheme = colorScheme,
            typography = typography,
            shapes = shapes,
            content = content
        )
    }
}

/**
 * Reads the persisted theme mode and refreshes it whenever the screen resumes,
 * so changing the theme in Settings updates every screen on return.
 */
@Composable
fun rememberThemeMode(prefs: PreferenceHelper): String {
    var mode by remember { mutableStateOf(prefs.themeMode) }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                mode = prefs.themeMode
            }
        }
        owner.lifecycle.addObserver(observer)
        onDispose { owner.lifecycle.removeObserver(observer) }
    }
    return mode
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    else -> if (this is ContextWrapper) baseContext.findActivity() else null
}
