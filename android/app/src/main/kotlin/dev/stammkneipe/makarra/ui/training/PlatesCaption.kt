package dev.stammkneipe.makarra.ui.training

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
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
import dev.stammkneipe.makarra.ui.Light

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
            perSideWord = stringResource(R.string.plates_per_side),
            andWord = stringResource(R.string.plates_and),
            onlyBarWord = stringResource(R.string.plates_only_bar),
            nextWord = stringResource(R.string.plates_next_weight),
            plusWord = stringResource(R.string.plates_plus),
            minusWord = stringResource(R.string.plates_minus),
            kilogramWord = stringResource(R.string.plates_kilogram),
        ) ?: return
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(GAP),
        modifier = Modifier.semantics(mergeDescendants = true) { contentDescription = caption.spoken },
    ) {
        PlateBar(platePerSideOf(result), settings, height)
        Text(caption.visible, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

internal fun platePerSideOf(result: Plates.PerSide): List<Double> =
    when (result) {
        is Plates.PerSide.Exact -> result.perSide
        is Plates.PerSide.Nearest -> result.perSide
        Plates.PerSide.BelowBar, Plates.PerSide.NoPlates -> emptyList()
    }

internal data class PlateCaptionText(val visible: String, val spoken: String)

/** The visible caption and its spoken form; pure, so the tests pin the words. */
internal fun plateCaptionText(
    result: Plates.PerSide,
    perSideWord: String,
    andWord: String,
    onlyBarWord: String,
    nextWord: String,
    plusWord: String,
    minusWord: String,
    kilogramWord: String,
): PlateCaptionText? =
    when (result) {
        is Plates.PerSide.Exact ->
            if (result.perSide.isEmpty()) {
                PlateCaptionText(onlyBarWord, onlyBarWord)
            } else {
                listCaption(result.perSide, "", "", null, null, perSideWord, andWord, kilogramWord)
            }
        is Plates.PerSide.Nearest -> {
            val suffix = "(${signedKg(result.deltaKg)} kg)"
            if (result.perSide.isEmpty()) {
                PlateCaptionText(
                    visible = "≈ $onlyBarWord $suffix",
                    spoken = "≈ $onlyBarWord. ${spokenLoad(result.loadKg, result.deltaKg, nextWord, plusWord, minusWord, kilogramWord)}",
                )
            } else {
                listCaption(result.perSide, "≈ ", " $suffix", result.loadKg, result.deltaKg, perSideWord, andWord, kilogramWord, nextWord, plusWord, minusWord)
            }
        }
        Plates.PerSide.BelowBar -> PlateCaptionText(onlyBarWord, onlyBarWord)
        Plates.PerSide.NoPlates -> null
    }

private fun listCaption(
    perSide: List<Double>,
    prefix: String,
    suffix: String,
    loadKg: Double?,
    deltaKg: Double?,
    perSideWord: String,
    andWord: String,
    kilogramWord: String,
    nextWord: String = "",
    plusWord: String = "",
    minusWord: String = "",
): PlateCaptionText {
    val joined = perSide.joinToString(" · ") { kg(it) }
    var spoken = "$perSideWord ${spokenList(perSide, andWord)} $kilogramWord."
    if (loadKg != null && deltaKg != null) {
        spoken += " ${spokenLoad(loadKg, deltaKg, nextWord, plusWord, minusWord, kilogramWord)}"
    }
    return PlateCaptionText("$prefix$joined$suffix", spoken)
}

/** "20, 10 und 2,5" — commas between, the and-word before the last. */
private fun spokenList(perSide: List<Double>, andWord: String): String {
    val values = perSide.map { kg(it) }
    if (values.size <= 1) return values.firstOrNull().orEmpty()
    return values.dropLast(1).joinToString(", ") + " $andWord " + values.last()
}

private fun spokenLoad(loadKg: Double, deltaKg: Double, nextWord: String, plusWord: String, minusWord: String, kilogramWord: String): String {
    val word = if (deltaKg >= 0) plusWord else minusWord
    return "$nextWord ${kg(loadKg)} $kilogramWord, $word ${kg(kotlin.math.abs(deltaKg))} $kilogramWord."
}

private fun signedKg(deltaKg: Double): String =
    if (deltaKg >= 0) "+${kg(deltaKg)}" else "−${kg(-deltaKg)}"

/** One side of the bar: sleeve, then plates inside out, largest first (ADR-029). */
@Composable
internal fun PlateBar(
    perSide: List<Double>,
    settings: PlateSettings,
    height: Dp = 20.dp,
) {
    val dark = isSystemInDarkTheme()
    val sleeve = if (dark) Dark.stahl else Light.stahl
    val outline = if (dark) Dark.inkTertiary else Light.inkTertiary
    val sleeveW = 10.dp
    val plateW = height * 0.34f
    val gap = 1.dp
    val width = sleeveW + (plateW + gap) * perSide.size
    Canvas(
        Modifier
            .width(width)
            .height(height)
            .clearAndSetSemantics {},
    ) {
        val sleeveH = maxOf(3.dp.toPx(), size.height * 0.18f)
        drawRoundRect(
            color = sleeve,
            topLeft = Offset(0f, (size.height - sleeveH) / 2),
            size = Size(sleeveW.toPx(), sleeveH),
            cornerRadius = CornerRadius(1.5.dp.toPx()),
        )
        var x = sleeveW.toPx() + gap.toPx()
        for (plate in perSide) {
            val w = plateW.toPx()
            val h = size.height * plateHeightFraction(plate)
            val top = (size.height - h) / 2
            val radius = CornerRadius(1.5.dp.toPx())
            drawRoundRect(
                color = plateCanvasColor(settings.colorKeyFor(plate), dark),
                topLeft = Offset(x, top),
                size = Size(w, h),
                cornerRadius = radius,
            )
            drawRoundRect(
                color = outline,
                topLeft = Offset(x, top),
                size = Size(w, h),
                cornerRadius = radius,
                style = Stroke(1.dp.toPx()),
            )
            x += w + gap.toPx()
        }
    }
}

internal fun plateHeightFraction(plateKg: Double): Float =
    when (plateKg) {
        25.0 -> 1f
        20.0 -> 0.88f
        15.0 -> 0.74f
        10.0 -> 0.6f
        5.0 -> 0.46f
        2.5 -> 0.34f
        else -> 0.26f
    }

/** IWF/IPF palette tokens (ADR-029), light and dark, same hex as iOS. */
internal fun plateCanvasColor(key: PlateColorKey, dark: Boolean): Color =
    when (key) {
        PlateColorKey.Red -> if (dark) Dark.plateRed else Light.plateRed
        PlateColorKey.Blue -> if (dark) Dark.plateBlue else Light.plateBlue
        PlateColorKey.Yellow -> if (dark) Dark.plateYellow else Light.plateYellow
        PlateColorKey.Green -> if (dark) Dark.plateGreen else Light.plateGreen
        PlateColorKey.White -> if (dark) Dark.plateWhite else Light.plateWhite
        PlateColorKey.Black -> if (dark) Dark.plateBlack else Light.plateBlack
        PlateColorKey.Silver -> if (dark) Dark.plateSilver else Light.plateSilver
        PlateColorKey.Orange -> if (dark) Dark.plateOrange else Light.plateOrange
        PlateColorKey.Purple -> if (dark) Dark.platePurple else Light.platePurple
    }
