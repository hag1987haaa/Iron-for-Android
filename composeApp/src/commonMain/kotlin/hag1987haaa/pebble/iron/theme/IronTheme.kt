package hag1987haaa.pebble.iron.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.compositeOver
import hag1987haaa.pebble.iron.domain.model.ActivityType
import hag1987haaa.pebble.iron.domain.settings.ThemeMode
import hag1987haaa.pebble.iron.util.getPastelColor

/** True while the app is drawn with a dark colour scheme (Dark or AMOLED). */
val LocalIronDarkTheme = staticCompositionLocalOf { false }

private val IronLightColors = lightColorScheme()

private val IronDarkColors = darkColorScheme()

/**
 * True black everywhere the eye rests, so OLED pixels switch off. Containers keep a faint lift
 * above black so cards, sheets and menus stay distinguishable.
 */
private val IronAmoledColors = darkColorScheme(
    background = Color.Black,
    onBackground = Color(0xFFE6E1E5),
    surface = Color.Black,
    onSurface = Color(0xFFE6E1E5),
    surfaceVariant = Color(0xFF1C1B1F),
    onSurfaceVariant = Color(0xFFCAC4D0),
    surfaceTint = Color(0xFF6E6680),
    surfaceDim = Color.Black,
    surfaceBright = Color(0xFF242329),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF0A0A0C),
    surfaceContainer = Color(0xFF111114),
    surfaceContainerHigh = Color(0xFF18181C),
    surfaceContainerHighest = Color(0xFF202024),
    outlineVariant = Color(0xFF2E2D33),
)

fun ThemeMode.isDark(systemDark: Boolean): Boolean = when (this) {
    ThemeMode.SYSTEM -> systemDark
    ThemeMode.LIGHT -> false
    ThemeMode.DARK, ThemeMode.AMOLED -> true
}

@Composable
fun IronTheme(mode: ThemeMode, content: @Composable () -> Unit) {
    val dark = mode.isDark(isSystemInDarkTheme())
    val colors = when {
        mode == ThemeMode.AMOLED -> IronAmoledColors
        dark -> IronDarkColors
        else -> IronLightColors
    }
    CompositionLocalProvider(LocalIronDarkTheme provides dark) {
        MaterialTheme(colorScheme = colors, content = content)
    }
}

/**
 * Card / chip background for an activity. Light theme keeps the bright pastel; dark themes tint
 * the surface with it instead, so a list of workouts does not glare at night.
 */
@Composable
@ReadOnlyComposable
fun ActivityType.containerColor(): Color {
    val pastel = getPastelColor()
    return if (LocalIronDarkTheme.current) {
        pastel.copy(alpha = 0.22f).compositeOver(MaterialTheme.colorScheme.surfaceContainer)
    } else {
        pastel
    }
}

/** Text and icon colour to use on [containerColor]. */
@Composable
@ReadOnlyComposable
fun onActivityContainerColor(): Color =
    if (LocalIronDarkTheme.current) MaterialTheme.colorScheme.onSurface else Color(IronColors.TEXT_ON_PASTEL)
