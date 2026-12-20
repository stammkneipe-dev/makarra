package dev.stammkneipe.makarra.ui.training

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.BodyMapSelection
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.exercises.label

private const val CHECKLIST_FONT_SCALE = 1.8f
private const val DEFAULT_COLUMNS = 3

private val groups =
    listOf(
        Muscle.Chest,
        Muscle.Back,
        Muscle.Shoulders,
        Muscle.Biceps,
        Muscle.Triceps,
        Muscle.Forearms,
        Muscle.Abs,
        Muscle.Glutes,
        Muscle.Calves,
        Muscle.Quads,
        Muscle.Hamstrings,
    )

@Composable
fun BodyMap(
    selection: BodyMapSelection,
    onToggle: (Muscle) -> Unit,
    modifier: Modifier = Modifier,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            stringResource(R.string.session_builder_hint),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(Modifier.padding(vertical = 16.dp).widthIn(max = 336.dp)) {
            Figure(selection, onToggle)
            Row(Modifier.fillMaxWidth().padding(top = Dash.row)) {
                for (id in listOf(R.string.session_builder_front, R.string.session_builder_back)) {
                    Text(
                        stringResource(id),
                        Modifier.weight(1f),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center,
                    )
                }
            }
        }
        val columns =
            when {
                LocalDensity.current.fontScale >= CHECKLIST_FONT_SCALE -> 1
                LocalDensity.current.fontScale > 1f -> 2
                else -> DEFAULT_COLUMNS
            }
        Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) {
            groups.chunked(columns).forEach { muscles ->
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
                    muscles.forEach { muscle ->
                        MuscleChip(muscle, selection.isSelected(muscle), Modifier.weight(1f)) { onToggle(muscle) }
                    }
                }
            }
        }
    }
}

@Composable
private fun MuscleChip(
    muscle: Muscle,
    selected: Boolean,
    modifier: Modifier,
    onToggle: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = modifier,
        selected = selected,
        onClick = onToggle,
        shape = Dash.controlRadius,
        border = BorderStroke(1.dp, if (selected) colors.primary else colors.outlineVariant),
        color = if (selected) colors.primaryContainer else colors.surface,
        contentColor = if (selected) colors.primary else colors.onSurface,
    ) {
        Row(
            Modifier.heightIn(min = Dash.touchTarget).padding(Dash.unit),
            horizontalArrangement = Arrangement.spacedBy(Dash.unit, Alignment.CenterHorizontally),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selected) Icon(painterResource(R.drawable.ic_check), null, Modifier.size(16.dp))
            Text(
                stringResource(muscle.label()),
                style = MaterialTheme.typography.bodyMedium,
                textAlign = TextAlign.Center,
            )
        }
    }
}

/**
 * The same body graphic, static and unselected: a preview for the "Muskelgruppen" tile, not a picker.
 * It has no tap targets and no text of its own; the tile around it is the one button.
 */
@Composable
fun BodyMapPreview(modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val art = remember(context) { BodyMapArt(context) }
    val colors = MaterialTheme.colorScheme
    Canvas(modifier) {
        // Fit the whole figure inside the tile: never clip a head, never draw over the label below.
        val factor = minOf(size.width / MAP_WIDTH, size.height / MAP_HEIGHT)
        val left = (size.width - MAP_WIDTH * factor) / 2
        val top = (size.height - MAP_HEIGHT * factor) / 2
        translate(left, top) {
            scale(factor, pivot = Offset.Zero) {
                drawPath(art.outline.asComposePath(), colors.onSurface.copy(alpha = 0.27f))
                drawPath(art.shading.asComposePath(), colors.onSurface.copy(alpha = 0.19f))
                for (shape in art.muscles.values) {
                    val path = shape.asComposePath()
                    drawPath(path, colors.onSurfaceVariant)
                    drawPath(path, colors.background, style = Stroke(width = 1.5f, join = StrokeJoin.Round))
                }
            }
        }
    }
}

@Composable
private fun Figure(
    selection: BodyMapSelection,
    onToggle: (Muscle) -> Unit,
) {
    val context = LocalContext.current
    val art = remember(context) { BodyMapArt(context) }
    val toggle = rememberUpdatedState(onToggle)
    val colors = MaterialTheme.colorScheme
    val accent = dashColors().kraft
    val fills =
        art.muscles.keys.associateWith { muscle ->
            animateColorAsState(if (selection.isSelected(muscle)) accent else colors.onSurfaceVariant)
        }
    Canvas(
        Modifier.fillMaxWidth().aspectRatio(MAP_WIDTH.toFloat() / MAP_HEIGHT).pointerInput(art) {
            detectTapGestures { point ->
                val factor = size.width.toFloat() / MAP_WIDTH
                art.hit(point / factor, density / factor)?.let { toggle.value(it) }
            }
        },
    ) {
        scale(size.width / MAP_WIDTH, pivot = Offset.Zero) {
            drawPath(art.outline.asComposePath(), colors.onSurface.copy(alpha = 0.27f))
            drawPath(art.shading.asComposePath(), colors.onSurface.copy(alpha = 0.19f))
            for ((muscle, shape) in art.muscles) {
                val path = shape.asComposePath()
                drawPath(path, fills.getValue(muscle).value)
                drawPath(path, colors.background, style = Stroke(width = 1.5f, join = StrokeJoin.Round))
                if (selection.isSelected(muscle)) {
                    drawPath(path, colors.primary, style = Stroke(width = 0.55f, join = StrokeJoin.Round))
                }
            }
        }
    }
}
