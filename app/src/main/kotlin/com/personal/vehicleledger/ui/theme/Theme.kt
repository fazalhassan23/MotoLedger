package com.personal.vehicleledger.ui.theme

import android.app.Activity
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/**
 * Brand accent & telemetry palette for Personal Vehicle Ledger:
 * Warm Alabaster surfaces paired with Racing Forest-Slate and Burnished Tangerine.
 */
object PvlBrandColors {
    val HeroForestStart = Color(0xFF182B26)
    val HeroForestMid = Color(0xFF243C35)
    val HeroForestEnd = Color(0xFF13231F)

    val HeroGridLine = Color.White.copy(alpha = 0.06f)
    val HeroDiagonalBeam = Color.White.copy(alpha = 0.045f)
    val HeroPillBg = Color.White.copy(alpha = 0.14f)
    val HeroPillBorder = Color.White.copy(alpha = 0.20f)

    // Blueprint route map surface & accents
    val TelemetrySurface = Color(0xFF152420)
    val TelemetryGrid = Color(0xFF233832)
    val TelemetryRouteGlow = Color(0xFFDF5B26)
    val TelemetryRouteStroke = Color(0xFFF37A48)
    val TelemetryStartPin = Color(0xFF4ADE80)
    val TelemetryEndPin = Color(0xFFFAF9F5)
}

/** A tinted surface and the text/icon colour that stays readable on it. */
@Immutable
data class LedgerTone(val container: Color, val content: Color)

/**
 * Semantic colours that Material's scheme has no slot for. Each theme supplies its own set, so
 * badges and pills keep a WCAG AA (4.5:1) text contrast in both light and dark mode.
 */
@Immutable
data class LedgerColors(
    val odometer: LedgerTone,
    val economy: LedgerTone,
    val fuel: LedgerTone,
    val expense: LedgerTone,
    val neutral: LedgerTone,
    val danger: LedgerTone,
)

internal val LightLedgerColors = LedgerColors(
    odometer = LedgerTone(Color(0xFFEDF3FD), Color(0xFF2B64C0)),
    economy = LedgerTone(Color(0xFFE9F6EE), Color(0xFF1A7348)),
    fuel = LedgerTone(Color(0xFFFEEFE7), Color(0xFFBA4414)),
    expense = LedgerTone(Color(0xFFF2EEFC), Color(0xFF6B48C2)),
    neutral = LedgerTone(Color(0xFFF0EFEA), Color(0xFF3A413E)),
    danger = LedgerTone(Color(0xFFFDE8E8), Color(0xFFB42828)),
)

internal val DarkLedgerColors = LedgerColors(
    odometer = LedgerTone(Color(0xFF1B2A44), Color(0xFF9DBDF5)),
    economy = LedgerTone(Color(0xFF14352A), Color(0xFF6FD3A0)),
    fuel = LedgerTone(Color(0xFF3A2015), Color(0xFFF5936A)),
    expense = LedgerTone(Color(0xFF2C2444), Color(0xFFBBA5F2)),
    neutral = LedgerTone(Color(0xFF2A322F), Color(0xFFC3CCC8)),
    danger = LedgerTone(Color(0xFF43201F), Color(0xFFF6A39B)),
)

private val LocalLedgerColors = staticCompositionLocalOf { LightLedgerColors }

/** Entry point for app-specific theme values, mirroring how [MaterialTheme] is read. */
object LedgerTheme {
    val colors: LedgerColors
        @Composable @ReadOnlyComposable get() = LocalLedgerColors.current
}

internal val LightColors = lightColorScheme(
    primary = Color(0xFF1C302B),
    onPrimary = Color(0xFFFAF9F5),
    primaryContainer = Color(0xFFD9E7E2),
    onPrimaryContainer = Color(0xFF0E1D19),
    secondary = Color(0xFFBF4716),
    onSecondary = Color(0xFFFFFFFF),
    secondaryContainer = Color(0xFFFDECE4),
    onSecondaryContainer = Color(0xFF561D05),
    tertiary = Color(0xFF1E7E4F),
    onTertiary = Color(0xFFFFFFFF),
    tertiaryContainer = Color(0xFFE6F5EC),
    onTertiaryContainer = Color(0xFF07311D),
    background = Color(0xFFF7F6F2),
    onBackground = Color(0xFF171A19),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF171A19),
    surfaceVariant = Color(0xFFEFEDE7),
    onSurfaceVariant = Color(0xFF5D6360),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFFBFBF9),
    surfaceContainer = Color(0xFFF2F0EA),
    surfaceContainerHigh = Color(0xFFEBE8E0),
    surfaceContainerHighest = Color(0xFFE3DFD5),
    outline = Color(0xFF858276),
    outlineVariant = Color(0xFFE8E5DC),
    error = Color(0xFFC53030),
    onError = Color.White,
    errorContainer = Color(0xFFFDE8E8),
    onErrorContainer = Color(0xFF5B0D0D),
)

internal val DarkColors = darkColorScheme(
    primary = Color(0xFFD6E6E0),
    onPrimary = Color(0xFF10201C),
    primaryContainer = Color(0xFF223933),
    onPrimaryContainer = Color(0xFFDEF0EA),
    secondary = Color(0xFFF07B4B),
    onSecondary = Color(0xFF3E1403),
    secondaryContainer = Color(0xFF4C2210),
    onSecondaryContainer = Color(0xFFFFE2D4),
    tertiary = Color(0xFF5AC790),
    onTertiary = Color(0xFF042B20),
    tertiaryContainer = Color(0xFF123B27),
    onTertiaryContainer = Color(0xFFD4F5EA),
    background = Color(0xFF0E1211),
    onBackground = Color(0xFFEDF1EF),
    surface = Color(0xFF161C1A),
    onSurface = Color(0xFFEDF1EF),
    surfaceVariant = Color(0xFF202825),
    onSurfaceVariant = Color(0xFF98A39E),
    surfaceContainerLowest = Color(0xFF101513),
    surfaceContainerLow = Color(0xFF141918),
    surfaceContainer = Color(0xFF1A211F),
    surfaceContainerHigh = Color(0xFF212926),
    surfaceContainerHighest = Color(0xFF28322E),
    outline = Color(0xFF6B7872),
    outlineVariant = Color(0xFF28322F),
    error = Color(0xFFF28B82),
    onError = Color(0xFF540D0D),
    errorContainer = Color(0xFF5F1414),
    onErrorContainer = Color(0xFFFFDAD6),
)

val VehicleLedgerTypography = Typography(
    displaySmall = TextStyle(fontSize = 32.sp, lineHeight = 36.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.6).sp),
    headlineMedium = TextStyle(fontSize = 26.sp, lineHeight = 31.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.5).sp),
    headlineSmall = TextStyle(fontSize = 22.sp, lineHeight = 27.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.3).sp),
    titleLarge = TextStyle(fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, letterSpacing = (-0.2).sp),
    titleMedium = TextStyle(fontSize = 16.sp, lineHeight = 21.sp, fontWeight = FontWeight.SemiBold, letterSpacing = (-0.1).sp),
    titleSmall = TextStyle(fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.sp),
    bodyLarge = TextStyle(fontSize = 15.sp, lineHeight = 22.sp, fontWeight = FontWeight.Normal),
    bodyMedium = TextStyle(fontSize = 14.sp, lineHeight = 20.sp, fontWeight = FontWeight.Normal),
    bodySmall = TextStyle(fontSize = 12.sp, lineHeight = 17.sp, fontWeight = FontWeight.Normal),
    labelLarge = TextStyle(fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.SemiBold),
    labelMedium = TextStyle(fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 0.2.sp),
    labelSmall = TextStyle(fontSize = 11.sp, lineHeight = 14.sp, fontWeight = FontWeight.Medium, letterSpacing = 0.35.sp),
)

val VehicleLedgerShapes = Shapes(
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(22.dp),
    extraLarge = RoundedCornerShape(28.dp),
)

@Composable
fun VehicleLedgerTheme(
    themeMode: String = "SYSTEM",
    dynamicColor: Boolean = false,
    content: @Composable () -> Unit,
) {
    val dark = when (themeMode) {
        "DARK" -> true
        "LIGHT" -> false
        else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val scheme = when {
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> {
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        }
        dark -> DarkColors
        else -> LightColors
    }

    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as? Activity)?.window
            if (window != null) {
                @Suppress("DEPRECATION")
                window.statusBarColor = scheme.background.toArgb()
                @Suppress("DEPRECATION")
                window.navigationBarColor = scheme.surface.toArgb()
                val controller = WindowCompat.getInsetsController(window, view)
                controller.isAppearanceLightStatusBars = !dark
                controller.isAppearanceLightNavigationBars = !dark
            }
        }
    }

    CompositionLocalProvider(LocalLedgerColors provides if (dark) DarkLedgerColors else LightLedgerColors) {
        MaterialTheme(
            colorScheme = scheme,
            typography = VehicleLedgerTypography,
            shapes = VehicleLedgerShapes,
            content = content,
        )
    }
}
