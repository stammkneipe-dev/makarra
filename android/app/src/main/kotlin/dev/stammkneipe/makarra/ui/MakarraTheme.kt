package dev.stammkneipe.makarra.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

private const val HEX_RADIX = 16
private const val OPAQUE = 0xFF000000

/** `#RRGGBB` from the token table, opaque. Kept as text so the values read like `docs/ios/design-tokens.md`. */
private fun hex(rgb: String): Color = Color(OPAQUE or rgb.removePrefix("#").toLong(HEX_RADIX))

// Internal so the home screen widgets can use the same tokens without MaterialTheme.

/**
 * The tokens of `docs/ios/design-tokens.md` (PLAN.md section 11). `paper` is the background, `surface` the
 * cards, `ink` the text; `kraft`, `rad`, and `stahl` are primary, secondary, and tertiary. The soft tints
 * fill containers such as the selected destination.
 */
internal object Light {
    val paper = hex("#F4EFE6")
    val surface = hex("#FBF8F2")
    val ink = hex("#1F1B16")
    val inkSecondary = hex("#5E574D")
    val inkTertiary = hex("#8E867A")
    val kraft = hex("#D9481C")
    val kraftSoft = hex("#F7DDD2")
    val rad = hex("#4E7D1A")
    val radSoft = hex("#E1EDCF")
    val stahl = hex("#35698F")
    val stahlSoft = hex("#D8E5EF")
    val danger = hex("#B3261E")
}

internal object Dark {
    val paper = hex("#121212")
    val surface = hex("#1C1C1C")
    val ink = hex("#EDEAE4")
    val inkSecondary = hex("#A8A39B")
    val inkTertiary = hex("#6F6A63")
    val kraft = hex("#FF6A3D")
    val kraftSoft = hex("#3A1E14")
    val rad = hex("#C6F03C")
    val radSoft = hex("#2A3312")
    val stahl = hex("#7FB2D9")
    val stahlSoft = hex("#18283A")
    val danger = hex("#FF6B60")
}

internal val LightColors: ColorScheme =
    lightColorScheme(
        primary = Light.kraft,
        onPrimary = Color.White,
        primaryContainer = Light.kraftSoft,
        onPrimaryContainer = Light.ink,
        secondary = Light.rad,
        onSecondary = Color.White,
        secondaryContainer = Light.radSoft,
        onSecondaryContainer = Light.ink,
        tertiary = Light.stahl,
        onTertiary = Color.White,
        tertiaryContainer = Light.stahlSoft,
        onTertiaryContainer = Light.ink,
        background = Light.paper,
        onBackground = Light.ink,
        surface = Light.surface,
        onSurface = Light.ink,
        surfaceVariant = Light.surface,
        onSurfaceVariant = Light.inkSecondary,
        surfaceTint = Light.surface,
        surfaceContainerLowest = Light.surface,
        surfaceContainerLow = Light.surface,
        surfaceContainer = Light.surface,
        surfaceContainerHigh = Light.surface,
        surfaceContainerHighest = Light.surface,
        outline = Light.inkTertiary,
        outlineVariant = Light.inkTertiary,
        error = Light.danger,
        onError = Color.White,
    )

internal val DarkColors: ColorScheme =
    darkColorScheme(
        primary = Dark.kraft,
        onPrimary = Dark.paper,
        primaryContainer = Dark.kraftSoft,
        onPrimaryContainer = Dark.ink,
        secondary = Dark.rad,
        onSecondary = Dark.paper,
        secondaryContainer = Dark.radSoft,
        onSecondaryContainer = Dark.ink,
        tertiary = Dark.stahl,
        onTertiary = Dark.paper,
        tertiaryContainer = Dark.stahlSoft,
        onTertiaryContainer = Dark.ink,
        background = Dark.paper,
        onBackground = Dark.ink,
        surface = Dark.surface,
        onSurface = Dark.ink,
        surfaceVariant = Dark.surface,
        onSurfaceVariant = Dark.inkSecondary,
        surfaceTint = Dark.surface,
        surfaceContainerLowest = Dark.surface,
        surfaceContainerLow = Dark.surface,
        surfaceContainer = Dark.surface,
        surfaceContainerHigh = Dark.surface,
        surfaceContainerHighest = Dark.surface,
        outline = Dark.inkTertiary,
        outlineVariant = Dark.inkTertiary,
        error = Dark.danger,
        onError = Dark.paper,
    )

/**
 * Material 3 with the Makarra colors. There is no dynamic color (PLAN.md section 11): the wallpaper never
 * replaces `kraft`, so a screenshot stays recognizable.
 */
@Composable
fun MakarraTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    MaterialTheme(colorScheme = if (darkTheme) DarkColors else LightColors, content = content)
}
