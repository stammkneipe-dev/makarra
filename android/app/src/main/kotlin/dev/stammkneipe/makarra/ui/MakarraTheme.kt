package dev.stammkneipe.makarra.ui

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp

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
    val stepper = hex("#EFE9DE")
    val ink = hex("#1F1B16")
    val inkSecondary = hex("#5E574D")
    val inkTertiary = hex("#706859")
    val hairline = hex("#DDD5C8")
    val kraft = hex("#D9481C")
    val kraftInk = hex("#B03A17")
    val kraftFill = hex("#C4411A")
    val kraftSoft = hex("#F7DDD2")
    val rad = hex("#4E7D1A")
    val radInk = hex("#457016")
    val radFill = hex("#4E7D1A")
    val radSoft = hex("#E1EDCF")
    val wasser = hex("#0B6F6E")
    val wasserSoft = hex("#D3EDEA")
    val wasserFill = hex("#0B6F6E")
    val stahl = hex("#35698F")
    val stahlSoft = hex("#D8E5EF")
    val danger = hex("#B3261E")

    // Plate palette (ADR-029), same hex as the iOS Colors assets.
    val plateRed = hex("#D92323")
    val plateBlue = hex("#1D5FD1")
    val plateYellow = hex("#E3B505")
    val plateGreen = hex("#1F9D4D")
    val plateWhite = hex("#FFFFFF")
    val plateBlack = hex("#1A1A1A")
    val plateSilver = hex("#9AA0A6")
    val plateOrange = hex("#E67E22")
    val platePurple = hex("#7B3FD4")
}

internal object Dark {
    val paper = hex("#121212")
    val surface = hex("#1C1C1C")
    val stepper = hex("#292826")
    val ink = hex("#EDEAE4")
    val inkSecondary = hex("#A8A39B")
    val inkTertiary = hex("#8A847B")
    val hairline = hex("#2E2E2E")
    val kraft = hex("#FF6A3D")
    val kraftInk = hex("#FF6A3D")
    val kraftFill = hex("#C4411A")
    val kraftSoft = hex("#3A1E14")
    val rad = hex("#C6F03C")
    val radInk = hex("#C6F03C")
    val radFill = hex("#2F4D24")
    val radSoft = hex("#2A3312")
    val wasser = hex("#4FD8D0")
    val wasserSoft = hex("#12302E")
    val wasserFill = hex("#1D4F4C")
    val stahl = hex("#7FB2D9")
    val stahlSoft = hex("#18283A")
    val danger = hex("#FF6B60")
    val plateRed = hex("#FF5252")
    val plateBlue = hex("#5B8DEF")
    val plateYellow = hex("#FFD34D")
    val plateGreen = hex("#3ECF6E")
    val plateWhite = hex("#F5F5F0")
    val plateBlack = hex("#2E2E2E")
    val plateSilver = hex("#B8BDC4")
    val plateOrange = hex("#FF9F45")
    val platePurple = hex("#9D6BFF")
}

internal val LightColors: ColorScheme =
    lightColorScheme(
        primary = Light.kraftInk,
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
        outlineVariant = Light.hairline,
        error = Light.danger,
        onError = Color.White,
    )

internal val DarkColors: ColorScheme =
    darkColorScheme(
        primary = Dark.kraftInk,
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
        outlineVariant = Dark.hairline,
        error = Dark.danger,
        onError = Dark.paper,
    )

private val shapes = Shapes(small = Dash.chipRadius, medium = Dash.controlRadius, large = Dash.cardRadius)

private val typography =
    Typography().run {
        copy(
            headlineLarge = headlineLarge.copy(fontWeight = FontWeight.Bold, fontFeatureSettings = "tnum"),
            headlineMedium = headlineMedium.copy(fontWeight = FontWeight.SemiBold, fontFeatureSettings = "tnum"),
            titleLarge = titleLarge.copy(fontWeight = FontWeight.Bold),
            titleMedium = titleMedium.copy(fontWeight = FontWeight.SemiBold, fontSize = 18.sp),
            labelLarge = labelLarge.copy(fontWeight = FontWeight.SemiBold),
        )
    }

/**
 * Material 3 with the Makarra colors. There is no dynamic color (PLAN.md section 11): the wallpaper never
 * replaces `kraft`, so a screenshot stays recognizable.
 */
@Composable
fun MakarraTheme(
    darkTheme: Boolean = isSystemInDarkTheme(),
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(
        LocalDashColors provides if (darkTheme) DarkDashColors else LightDashColors,
    ) {
        MaterialTheme(
            colorScheme = if (darkTheme) DarkColors else LightColors,
            typography = typography,
            shapes = shapes,
            content = content,
        )
    }
}
