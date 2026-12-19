package com.powerftp.kotlin.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Density

@Immutable
data class PfColors(
    val dark: Boolean,
    val bgTop: Color,
    val bgBottom: Color,
    val surface: Color,
    val surfaceAlt: Color,
    val surfaceRaised: Color,
    val border: Color,
    val borderStrong: Color,
    val textPrimary: Color,
    val textSecondary: Color,
    val textMuted: Color,
    val accent: Color,
    val accentStrong: Color,
    val accentSoft: Color,
    val onAccent: Color,
    val folder: Color,
    val file: Color,
    val hidden: Color,
    val danger: Color,
    val dangerSoft: Color,
    val warning: Color,
    val success: Color,
    val focus: Color,
    val checkboxBorder: Color,
    val scrim: Color,
    val progressTrack: Color
)

val DarkPfColors = PfColors(
    dark = true,
    bgTop = Color(0xFF070F1B),
    bgBottom = Color(0xFF0B1627),
    surface = Color(0xFF0F1B2D),
    surfaceAlt = Color(0xFF15243A),
    surfaceRaised = Color(0xFF1B2C46),
    border = Color(0xFF22324A),
    borderStrong = Color(0xFF334863),
    textPrimary = Color(0xFFE8F0FA),
    textSecondary = Color(0xFF9DB0C8),
    textMuted = Color(0xFF6F839C),
    accent = Color(0xFF2DD4BF),
    accentStrong = Color(0xFF14B8A6),
    accentSoft = Color(0xFF123433),
    onAccent = Color(0xFF04201C),
    folder = Color(0xFF2DD4BF),
    file = Color(0xFFF2A7C3),
    hidden = Color(0xFFC084FC),
    danger = Color(0xFFF87171),
    dangerSoft = Color(0xFF3A1A1E),
    warning = Color(0xFFFBBF24),
    success = Color(0xFF34D399),
    focus = Color(0xFF7DF3E4),
    checkboxBorder = Color(0xFF405775),
    scrim = Color(0xCC02070E),
    progressTrack = Color(0xFF1B2B42)
)

val BluePfColors = PfColors(
    dark = true,
    bgTop = Color(0xFF06142B),
    bgBottom = Color(0xFF0A2142),
    surface = Color(0xFF0D2548),
    surfaceAlt = Color(0xFF12305A),
    surfaceRaised = Color(0xFF193E72),
    border = Color(0xFF214879),
    borderStrong = Color(0xFF315F9F),
    textPrimary = Color(0xFFEAF3FF),
    textSecondary = Color(0xFFAFC6E8),
    textMuted = Color(0xFF7793BE),
    accent = Color(0xFF4C9BFF),
    accentStrong = Color(0xFF2F7CE8),
    accentSoft = Color(0xFF102E58),
    onAccent = Color(0xFF041A36),
    folder = Color(0xFF5DADFF),
    file = Color(0xFF9CC8FF),
    hidden = Color(0xFFC4B5FD),
    danger = Color(0xFFF87171),
    dangerSoft = Color(0xFF3A1824),
    warning = Color(0xFFFBBF24),
    success = Color(0xFF34D399),
    focus = Color(0xFF9CC8FF),
    checkboxBorder = Color(0xFF3C6094),
    scrim = Color(0xCC030814),
    progressTrack = Color(0xFF18365F)
)

val LightPfColors = PfColors(
    dark = false,
    bgTop = Color(0xFFEDF3F9),
    bgBottom = Color(0xFFF8FAFD),
    surface = Color(0xFFFFFFFF),
    surfaceAlt = Color(0xFFF1F6FB),
    surfaceRaised = Color(0xFFE7EFF8),
    border = Color(0xFFD2DEEB),
    borderStrong = Color(0xFFB3C5D9),
    textPrimary = Color(0xFF122035),
    textSecondary = Color(0xFF4B5F78),
    textMuted = Color(0xFF7A8DA4),
    accent = Color(0xFF0F9D8A),
    accentStrong = Color(0xFF0A7E6F),
    accentSoft = Color(0xFFDDF3EE),
    onAccent = Color(0xFFFFFFFF),
    folder = Color(0xFF0F9D8A),
    file = Color(0xFFC94A86),
    hidden = Color(0xFF7C3AED),
    danger = Color(0xFFD02F35),
    dangerSoft = Color(0xFFFBE4E4),
    warning = Color(0xFFB45309),
    success = Color(0xFF047857),
    focus = Color(0xFF0B8575),
    checkboxBorder = Color(0xFF9FB3C8),
    scrim = Color(0x9908131F),
    progressTrack = Color(0xFFDCE6F1)
)

val LocalPfColors = staticCompositionLocalOf { DarkPfColors }
val LocalTvMode = staticCompositionLocalOf { false }
/** Scaled app density, re-provided inside dialog windows so they follow the interface size. */
val LocalAppDensity = staticCompositionLocalOf<Density?> { null }

object PfTheme {
    val colors: PfColors
        @Composable get() = LocalPfColors.current
}

@Composable
fun PfProvideAppDensity(content: @Composable () -> Unit) {
    val density = LocalAppDensity.current
    if (density == null) {
        content()
    } else {
        CompositionLocalProvider(LocalDensity provides density, content = content)
    }
}

@Composable
fun PowerFtpTheme(theme: String, content: @Composable () -> Unit) {
    val dark = theme != "light"
    val colors = when (theme) {
        "blue" -> BluePfColors
        "light" -> LightPfColors
        else -> DarkPfColors
    }
    val scheme = if (dark) {
        darkColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            primaryContainer = colors.accentSoft,
            onPrimaryContainer = colors.textPrimary,
            secondary = colors.surfaceAlt,
            onSecondary = colors.textPrimary,
            background = colors.bgBottom,
            onBackground = colors.textPrimary,
            surface = colors.surface,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.surfaceAlt,
            onSurfaceVariant = colors.textSecondary,
            outline = colors.borderStrong,
            error = colors.danger,
            onError = Color(0xFF1F0707)
        )
    } else {
        lightColorScheme(
            primary = colors.accent,
            onPrimary = colors.onAccent,
            primaryContainer = colors.accentSoft,
            onPrimaryContainer = colors.textPrimary,
            secondary = colors.surfaceAlt,
            onSecondary = colors.textPrimary,
            background = colors.bgBottom,
            onBackground = colors.textPrimary,
            surface = colors.surface,
            onSurface = colors.textPrimary,
            surfaceVariant = colors.surfaceAlt,
            onSurfaceVariant = colors.textSecondary,
            outline = colors.borderStrong,
            error = colors.danger,
            onError = Color.White
        )
    }
    CompositionLocalProvider(LocalPfColors provides colors) {
        MaterialTheme(colorScheme = scheme, content = content)
    }
}

@Composable
fun PfScreenBackground(content: @Composable () -> Unit) {
    val colors = PfTheme.colors
    Box(
        Modifier
            .fillMaxSize()
            .background(Brush.verticalGradient(listOf(colors.bgTop, colors.bgBottom)))
    ) {
        content()
    }
}
