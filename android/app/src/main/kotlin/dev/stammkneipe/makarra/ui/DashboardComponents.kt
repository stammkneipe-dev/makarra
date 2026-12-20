package dev.stammkneipe.makarra.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedButtonColors
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.dp

/** The iOS spacing/radius tokens (`docs/ios/design-tokens.md`), in dp. */
object Dash {
    val edge = 20.dp
    val pad = 16.dp
    val gap = 12.dp
    val section = 24.dp
    val row = 8.dp
    val unit = 4.dp
    val touchTarget = 48.dp
    val largeTarget = 56.dp
    val cardRadius = RoundedCornerShape(16.dp)
    val controlRadius = RoundedCornerShape(12.dp)
    val chipRadius = RoundedCornerShape(8.dp)
}

/** Dashboard and control colors provided alongside the Material color scheme. */
internal class DashColors(
    val kraft: Color,
    val kraftFill: Color,
    val hairline: Color,
    val radSoft: Color,
    val wasserSoft: Color,
    val stepper: Color,
)

internal val LightDashColors =
    DashColors(
        Light.kraft,
        Light.kraftFill,
        Light.hairline,
        Light.radSoft,
        Light.wasserSoft,
        Light.stepper,
    )

internal val DarkDashColors =
    DashColors(
        Dark.kraft,
        Dark.kraftFill,
        Dark.hairline,
        Dark.radSoft,
        Dark.wasserSoft,
        Dark.stepper,
    )

/** Provided by [MakarraTheme] from its own dark-theme argument, so forced themes stay consistent. */
internal val LocalDashColors = staticCompositionLocalOf { LightDashColors }

@Composable
internal fun dashColors(): DashColors = LocalDashColors.current

@Composable
internal fun kraftChipColors() =
    FilterChipDefaults.filterChipColors(
        selectedContainerColor = dashColors().kraftFill,
        selectedLabelColor = Color.White,
    )

/**
 * The one prominent filled button: kraftFill with white text (the only place the fill color belongs).
 * Everything else uses plain Material buttons, whose text accent is kraftInk via the color scheme.
 */
@Composable
fun ProminentButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    content: @Composable RowScope.() -> Unit,
) {
    Button(
        onClick = onClick,
        modifier = modifier,
        enabled = enabled,
        shape = MaterialTheme.shapes.medium,
        colors =
            ButtonDefaults.buttonColors(
                containerColor = dashColors().kraftFill,
                contentColor = Color.White,
            ),
        content = content,
    )
}

/**
 * The brand selection of a segmented button: kraftFill with a white label, like the onboarding chips (#392),
 * instead of Material's secondary container.
 */
@Composable
fun kraftSegmentColors(): SegmentedButtonColors =
    SegmentedButtonDefaults.colors(
        activeContainerColor = dashColors().kraftFill,
        activeContentColor = Color.White,
        activeBorderColor = dashColors().kraftFill,
    )

/** Tabular figures for every metric, like the iOS rounded monospaced digits. */
internal val tabular: TextStyle
    @Composable get() = MaterialTheme.typography.headlineMedium

/** A section heading above its cards ("Heute", "Letzte 8 Wochen", ...). */
@Composable
fun DashSectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleMedium,
        modifier = Modifier.semantics { heading() },
    )
}

/** One `surface` card: 1dp hairline, 16dp radius/padding, no shadow. */
@Composable
fun DashCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = dashColors()
    val shape = MaterialTheme.shapes.large
    val cardModifier =
        modifier
            .fillMaxWidth()
            .let { base -> if (onClick == null) base else base.clickable(role = Role.Button) { onClick() } }
    Surface(
        modifier = cardModifier,
        shape = shape,
        color = MaterialTheme.colorScheme.surface,
        border = BorderStroke(1.dp, colors.hairline),
    ) {
        Column(Modifier.padding(Dash.pad), verticalArrangement = Arrangement.spacedBy(Dash.row)) { content() }
    }
}

/** A big number over its label, tabular like every iOS metric. */
@Composable
fun DashMetric(
    value: String,
    label: String,
    modifier: Modifier = Modifier,
    valueColor: Color? = null,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
        Text(value, style = tabular, color = valueColor ?: MaterialTheme.colorScheme.onSurface)
        Text(label, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A tappable navigation row inside a card: title, optional supporting line, whole row is the target. */
@Composable
fun DashNavRow(
    title: String,
    supporting: String? = null,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Row(
        modifier
            .fillMaxWidth()
            .heightIn(min = Dash.touchTarget)
            .clickable(role = Role.Button) { onClick() }
            .padding(vertical = Dash.row),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            if (supporting != null) {
                Text(
                    supporting,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        Text("›", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** A compact empty/loading hint inside a card: secondary text, no giant placeholder button. */
@Composable
fun DashMuted(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}
