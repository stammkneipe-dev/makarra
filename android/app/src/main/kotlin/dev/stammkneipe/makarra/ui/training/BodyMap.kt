package dev.stammkneipe.makarra.ui.training

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.BodyMapSelection
import dev.stammkneipe.makarra.model.BodySide
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.ui.exercises.label
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/** One drawn piece of the body in the 200 × 400 design space of `brand/body-map`. */
private data class Part(
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val corner: Float,
)

/** One tappable muscle group and the box around its parts. */
private data class Group(
    val muscle: Muscle,
    val parts: List<Part>,
) {
    val left: Float
        get() = parts.minOf { it.x }

    val top: Float
        get() = parts.minOf { it.y }

    val width: Float
        get() = parts.maxOf { it.x + it.width } - left

    val height: Float
        get() = parts.maxOf { it.y + it.height } - top
}

/** The SVG artwork as data: the silhouette and each side's groups. */
private class BodyFigure(
    val silhouette: List<Part>,
    val front: List<Group>,
    val back: List<Group>,
)

private object BodyMapArt {
    fun load(context: Context): BodyFigure {
        val text =
            context.resources
                .openRawResource(R.raw.body_map)
                .bufferedReader()
                .use { it.readText() }
        val root = Json.parseToJsonElement(text).jsonObject
        return BodyFigure(
            silhouette = root.getValue("silhouette").jsonArray.map { it.toPart() },
            front = root.getValue("front").jsonArray.mapNotNull { it.toGroup() },
            back = root.getValue("back").jsonArray.mapNotNull { it.toGroup() },
        )
    }
}

private fun JsonObject.float(key: String): Float = getValue(key).jsonPrimitive.content.toFloat()

private fun JsonElement.toPart(): Part {
    val part = jsonObject
    return Part(
        part.float("x"),
        part.float("y"),
        part.float("w"),
        part.float("h"),
        part.float("r"),
    )
}

/** A muscle this build does not know is skipped, not fatal (AGENTS.md, architecture rule 6). */
private fun JsonElement.toGroup(): Group? {
    val group = jsonObject
    val name = group.getValue("muscle").jsonPrimitive.content
    val known = Muscle.entries.firstOrNull { it.wire == name } ?: return null
    return Group(known, group.getValue("parts").jsonArray.map { it.toPart() })
}

/** Design units to pixels, with the centered origin of the 200 × 400 figure. */
private data class Placement(
    val scale: Float,
    val originX: Float,
    val originY: Float,
)

private const val DESIGN_WIDTH = 200f
private const val DESIGN_HEIGHT = 400f
private const val MIN_TARGET_DP = 44
private const val SELECTED_SHOWN = 4

private val MAP_HEIGHT = 320.dp

/** From this scale the figure gives way to the checklist, the Android counterpart of AX sizes. */
internal const val ACCESSIBILITY_FONT_SCALE = 2f

/**
 * The tappable front and back figure (issue #285). At an accessibility font scale the figure becomes a
 * checklist: the drawing cannot grow with the text, the list can, and TalkBack reads the same labels.
 */
@Composable
fun BodyMap(
    selection: BodyMapSelection,
    onToggle: (Muscle) -> Unit,
    onSide: (BodySide) -> Unit,
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val figure = remember(context) { BodyMapArt.load(context) }
    Column(modifier, verticalArrangement = Arrangement.spacedBy(8.dp)) {
        val fontScale = LocalDensity.current.fontScale
        if (fontScale >= ACCESSIBILITY_FONT_SCALE) {
            Checklist(selection, onToggle)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                BodySide.entries.forEach { side ->
                    FilterChip(
                        selected = selection.side == side,
                        onClick = { onSide(side) },
                        label = {
                            Text(
                                stringResource(
                                    if (side == BodySide.Front) {
                                        R.string.session_builder_front
                                    } else {
                                        R.string.session_builder_back
                                    },
                                ),
                            )
                        },
                    )
                }
            }
            Figure(selection, figure, onToggle, Modifier.fillMaxWidth().height(MAP_HEIGHT))
            if (!selection.isEmpty) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    selection.ordered.take(SELECTED_SHOWN).forEach { muscle ->
                        Text(
                            stringResource(muscle.label()),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                    if (selection.ordered.size > SELECTED_SHOWN) {
                        Text(
                            "+" + (selection.ordered.size - SELECTED_SHOWN),
                            style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun Figure(
    selection: BodyMapSelection,
    figure: BodyFigure,
    onToggle: (Muscle) -> Unit,
    modifier: Modifier,
) {
    val density = LocalDensity.current
    BoxWithConstraints(modifier) {
        val widthPx = with(density) { maxWidth.toPx() }
        val heightPx = with(density) { maxHeight.toPx() }
        val scale = min(widthPx / DESIGN_WIDTH, heightPx / DESIGN_HEIGHT)
        val placement = Placement(scale, (widthPx - DESIGN_WIDTH * scale) / 2f, (heightPx - DESIGN_HEIGHT * scale) / 2f)
        val shown = if (selection.side == BodySide.Front) figure.front else figure.back
        BodyCanvas(shown, figure.silhouette, selection, placement, onToggle)
        shown.forEach { group -> GroupTarget(group, selection, placement, onToggle) }
    }
}

@Composable
private fun BodyCanvas(
    shown: List<Group>,
    silhouette: List<Part>,
    selection: BodyMapSelection,
    placement: Placement,
    onToggle: (Muscle) -> Unit,
) {
    val selectedColor = MaterialTheme.colorScheme.primary
    val idleColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.28f)
    val strokeColor = MaterialTheme.colorScheme.outline
    val bodyColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.10f)
    Canvas(
        Modifier.fillMaxSize().pointerInput(shown, placement) {
            detectTapGestures { offset ->
                val nearest =
                    shown.minByOrNull { group ->
                        val x = placement.originX + (group.left + group.width / 2f) * placement.scale
                        val y = placement.originY + (group.top + group.height / 2f) * placement.scale
                        (offset.x - x) * (offset.x - x) + (offset.y - y) * (offset.y - y)
                    }
                if (nearest != null) onToggle(nearest.muscle)
            }
        },
    ) {
        translate(placement.originX, placement.originY) {
            silhouette.forEach { drawPart(it, bodyColor, placement.scale) }
            shown.forEach { group ->
                val color = if (selection.isSelected(group.muscle)) selectedColor else idleColor
                group.parts.forEach { drawPart(it, color, placement.scale, strokeColor) }
            }
        }
    }
}

@Composable
private fun GroupTarget(
    group: Group,
    selection: BodyMapSelection,
    placement: Placement,
    onToggle: (Muscle) -> Unit,
) {
    val density = LocalDensity.current
    val minTarget = with(density) { MIN_TARGET_DP.dp.toPx() }
    val boxWidth = max(group.width * placement.scale, minTarget)
    val boxHeight = max(group.height * placement.scale, minTarget)
    val left =
        placement.originX + group.left * placement.scale - (boxWidth - group.width * placement.scale) / 2f
    val top =
        placement.originY + group.top * placement.scale - (boxHeight - group.height * placement.scale) / 2f
    val label = stringResource(group.muscle.label())
    val selected = selection.isSelected(group.muscle)
    val state =
        stringResource(
            if (selected) R.string.session_builder_selected else R.string.session_builder_not_selected,
        )
    Box(
        Modifier
            .offset { IntOffset(left.roundToInt(), top.roundToInt()) }
            .size(with(density) { boxWidth.toDp() }, with(density) { boxHeight.toDp() })
            .semantics {
                contentDescription = label
                role = Role.Button
                this.selected = selected
                stateDescription = state
                onClick {
                    onToggle(group.muscle)
                    true
                }
            },
    )
}

private fun DrawScope.drawPart(
    part: Part,
    color: Color,
    scale: Float,
    stroke: Color? = null,
) {
    val topLeft = Offset(part.x * scale, part.y * scale)
    val size = Size(part.width * scale, part.height * scale)
    val radius = CornerRadius(part.corner * scale)
    drawRoundRect(color, topLeft, size, radius)
    if (stroke != null) drawRoundRect(stroke, topLeft, size, radius, style = Stroke(width = 1f))
}

@Composable
private fun Checklist(
    selection: BodyMapSelection,
    onToggle: (Muscle) -> Unit,
) {
    Column {
        Muscle.entries.forEach { muscle ->
            FilterChip(
                selected = selection.isSelected(muscle),
                onClick = { onToggle(muscle) },
                label = { Text(stringResource(muscle.label())) },
            )
        }
    }
}
