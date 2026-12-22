package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.PlateColorKey
import dev.stammkneipe.makarra.model.PlateSettings
import dev.stammkneipe.makarra.model.Plates
import dev.stammkneipe.makarra.ui.Dark
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.Light
import dev.stammkneipe.makarra.ui.planning.currentLocale
import java.util.Locale

private const val SIDES = 2
private const val EXTRA_SEGMENTS = 3
private const val PLATE_WIDTH_FRACTION = 0.34f
private const val SLEEVE_HEIGHT_FRACTION = 0.18f
private const val SHAFT_HEIGHT_FRACTION = 0.22f
private const val HEIGHT_25 = 1f
private const val HEIGHT_20 = 0.88f
private const val HEIGHT_15 = 0.74f
private const val HEIGHT_10 = 0.6f
private const val HEIGHT_5 = 0.46f
private const val HEIGHT_2_5 = 0.34f
private const val HEIGHT_1_25 = 0.26f

/** Heights follow `Plates.ALL_PLATES`, largest first (ADR-029). */
private val PLATE_HEIGHT_FRACTIONS: List<Float> =
    listOf(HEIGHT_25, HEIGHT_20, HEIGHT_15, HEIGHT_10, HEIGHT_5, HEIGHT_2_5, HEIGHT_1_25)

/**
 * The plates per side under a barbell set's weight (ADR-029): the bar drawn with
 * colored plates next to a small caption. Never color-only — the kg text stays and
 * the spoken label carries the list; the drawing itself is hidden from TalkBack.
 * `noPlates` shows nothing. No animation on change.
 */
@Composable
internal fun PlatesCaption(
    result: Plates.PerSide,
    settings: PlateSettings,
    height: Dp = 20.dp,
) {
    val caption =
        plateCaptionText(
            result = result,
            locale = currentLocale(),
            words =
                PlateCaptionWords(
                    perSide = stringResource(R.string.plates_per_side),
                    and = stringResource(R.string.plates_and),
                    onlyBar = stringResource(R.string.plates_only_bar),
                    next = stringResource(R.string.plates_next_weight),
                    plus = stringResource(R.string.plates_plus),
                    minus = stringResource(R.string.plates_minus),
                    kilogram = stringResource(R.string.plates_kilogram),
                ),
        ) ?: return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GAP),
        modifier =
            Modifier
                .padding(end = Dash.pad, bottom = Dash.row)
                .semantics(mergeDescendants = true) { contentDescription = caption.spoken },
    ) {
        PlateBar(platePerSideOf(result), settings, height)
        Text(
            caption.visible,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

internal fun platePerSideOf(result: Plates.PerSide): List<Double> =
    when (result) {
        is Plates.PerSide.Exact -> result.perSide
        is Plates.PerSide.Nearest -> result.perSide
        Plates.PerSide.BelowBar, Plates.PerSide.NoPlates -> emptyList()
    }

internal data class PlateCaptionText(
    val visible: String,
    val spoken: String,
)

/** The localized words of a caption, one bundle so the builder stays small. */
internal data class PlateCaptionWords(
    val perSide: String,
    val and: String,
    val onlyBar: String,
    val next: String,
    val plus: String,
    val minus: String,
    val kilogram: String,
)

/** The visible caption and its spoken form; pure, so the tests pin the words. */
internal fun plateCaptionText(
    result: Plates.PerSide,
    words: PlateCaptionWords,
    locale: Locale = Locale.getDefault(),
): PlateCaptionText? =
    when (result) {
        is Plates.PerSide.Exact ->
            if (result.perSide.isEmpty()) {
                PlateCaptionText(words.onlyBar, words.onlyBar)
            } else {
                listCaption(result.perSide, words, null, locale)
            }
        is Plates.PerSide.Nearest ->
            if (result.perSide.isEmpty()) {
                PlateCaptionText(
                    visible = "≈ ${words.onlyBar} (${signedKg(result.deltaKg, locale)} kg)",
                    spoken = "≈ ${words.onlyBar}. ${spokenLoad(result, words, locale)}",
                )
            } else {
                listCaption(result.perSide, words, result, locale)
            }
        Plates.PerSide.BelowBar -> PlateCaptionText(words.onlyBar, words.onlyBar)
        Plates.PerSide.NoPlates -> null
    }

private fun listCaption(
    perSide: List<Double>,
    words: PlateCaptionWords,
    nearest: Plates.PerSide.Nearest?,
    locale: Locale,
): PlateCaptionText {
    val joined = perSide.joinToString(" · ") { kg(it, locale) }
    var visible = joined
    var spoken = "${words.perSide} ${spokenList(perSide, words.and, locale)} ${words.kilogram}."
    if (nearest != null) {
        visible = "≈ $joined (${signedKg(nearest.deltaKg, locale)} kg)"
        spoken += " ${spokenLoad(nearest, words, locale)}"
    }
    return PlateCaptionText(visible, spoken)
}

/** "20, 10 und 2,5" — commas between, the and-word before the last. */
private fun spokenList(
    perSide: List<Double>,
    andWord: String,
    locale: Locale,
): String {
    val values = perSide.map { kg(it, locale) }
    if (values.size <= 1) return values.firstOrNull().orEmpty()
    return values.dropLast(1).joinToString(", ") + " $andWord " + values.last()
}

private fun spokenLoad(
    nearest: Plates.PerSide.Nearest,
    words: PlateCaptionWords,
    locale: Locale,
): String {
    val word = if (nearest.deltaKg >= 0) words.plus else words.minus
    val delta = kg(kotlin.math.abs(nearest.deltaKg), locale)
    return "${words.next} ${kg(nearest.loadKg, locale)} ${words.kilogram}, $word $delta ${words.kilogram}."
}

private fun signedKg(
    deltaKg: Double,
    locale: Locale,
): String = if (deltaKg >= 0) "+${kg(deltaKg, locale)}" else "−${kg(-deltaKg, locale)}"

/**
 * A loaded barbell seen from the side: sleeve stubs at both ends, the shaft in the
 * middle, plates mirrored — heaviest innermost (ADR-029). Many small plates thin
 * out to [maxWidth] instead of clipping narrow rows.
 */
@Composable
internal fun PlateBar(
    perSide: List<Double>,
    settings: PlateSettings,
    height: Dp = 20.dp,
    maxWidth: Dp = 120.dp,
) {
    val dark = isSystemInDarkTheme()
    val sleeve = if (dark) Dark.stahl else Light.stahl
    val outline = if (dark) Dark.inkTertiary else Light.inkTertiary
    val stubW = 8.dp
    val shaftW = 18.dp
    val gap = 1.dp
    val count = perSide.size * SIDES
    val fixed = shaftW + stubW * SIDES + gap * (count + EXTRA_SEGMENTS)
    val plateW =
        if (count == 0) {
            height * PLATE_WIDTH_FRACTION
        } else {
            minOf(height * PLATE_WIDTH_FRACTION, maxOf(2.dp, (maxWidth - fixed) / count))
        }
    val width = fixed + plateW * count
    Canvas(
        Modifier
            .width(width)
            .height(height)
            .clearAndSetSemantics {},
    ) {
        fun segment(
            atX: Float,
            w: Dp,
            heightFraction: Float,
        ) {
            val h = maxOf(3.dp.toPx(), size.height * heightFraction)
            drawRoundRect(
                color = sleeve,
                topLeft = Offset(atX, (size.height - h) / 2),
                size = Size(w.toPx(), h),
                cornerRadius = CornerRadius(1.5.dp.toPx()),
            )
        }

        fun plate(
            plateKg: Double,
            atX: Float,
        ) {
            val w = plateW.toPx()
            val h = size.height * plateHeightFraction(plateKg)
            val top = (size.height - h) / 2
            val radius = CornerRadius(1.5.dp.toPx())
            drawRoundRect(
                color = plateCanvasColor(settings.colorKeyFor(plateKg), dark),
                topLeft = Offset(atX, top),
                size = Size(w, h),
                cornerRadius = radius,
            )
            drawRoundRect(
                color = outline,
                topLeft = Offset(atX, top),
                size = Size(w, h),
                cornerRadius = radius,
                style = Stroke(1.dp.toPx()),
            )
        }

        var x = 0f
        segment(x, stubW, SLEEVE_HEIGHT_FRACTION)
        x += (stubW + gap).toPx()
        for (plateKg in perSide.asReversed()) {
            plate(plateKg, x)
            x += (plateW + gap).toPx()
        }
        segment(x, shaftW, SHAFT_HEIGHT_FRACTION)
        x += (shaftW + gap).toPx()
        for (plateKg in perSide) {
            plate(plateKg, x)
            x += (plateW + gap).toPx()
        }
        segment(x, stubW, SLEEVE_HEIGHT_FRACTION)
    }
}

internal fun plateHeightFraction(plateKg: Double): Float {
    val index = Plates.ALL_PLATES.indexOf(plateKg)
    return if (index < 0) PLATE_HEIGHT_FRACTIONS.last() else PLATE_HEIGHT_FRACTIONS[index]
}

/** IWF/IPF palette tokens (ADR-029), light and dark, same hex as iOS. */
private val lightPlateColors: Map<PlateColorKey, Color> =
    mapOf(
        PlateColorKey.Red to Light.plateRed,
        PlateColorKey.Blue to Light.plateBlue,
        PlateColorKey.Yellow to Light.plateYellow,
        PlateColorKey.Green to Light.plateGreen,
        PlateColorKey.White to Light.plateWhite,
        PlateColorKey.Black to Light.plateBlack,
        PlateColorKey.Silver to Light.plateSilver,
        PlateColorKey.Orange to Light.plateOrange,
        PlateColorKey.Purple to Light.platePurple,
    )

private val darkPlateColors: Map<PlateColorKey, Color> =
    mapOf(
        PlateColorKey.Red to Dark.plateRed,
        PlateColorKey.Blue to Dark.plateBlue,
        PlateColorKey.Yellow to Dark.plateYellow,
        PlateColorKey.Green to Dark.plateGreen,
        PlateColorKey.White to Dark.plateWhite,
        PlateColorKey.Black to Dark.plateBlack,
        PlateColorKey.Silver to Dark.plateSilver,
        PlateColorKey.Orange to Dark.plateOrange,
        PlateColorKey.Purple to Dark.platePurple,
    )

internal fun plateCanvasColor(
    key: PlateColorKey,
    dark: Boolean,
): Color = (if (dark) darkPlateColors else lightPlateColors).getValue(key)
