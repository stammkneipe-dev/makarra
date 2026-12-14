package dev.stammkneipe.makarra.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * The barbell plate hint (ADR-029): a 1:1 port of `src/domain/plates.ts`.
 * The shared vectors in `data/plates-vectors.json` pin all three platforms together.
 */
object Plates {
    /** Plate denominations in kg, largest first. */
    val ALL_PLATES: List<Double> = listOf(25.0, 20.0, 15.0, 10.0, 5.0, 2.5, 1.25)

    sealed interface PerSide {
        data class Exact(val perSide: List<Double>) : PerSide

        /** [deltaKg] is signed: reachable load minus target. */
        data class Nearest(val perSide: List<Double>, val loadKg: Double, val deltaKg: Double) : PerSide

        data object BelowBar : PerSide

        data object NoPlates : PerSide
    }

    private fun grams(kg: Double): Long = Math.round(kg * 1000.0)

    /** The 1:1 port. Whole grams, so 0.1 kg steps cannot drift; unknown plates are ignored. */
    fun perSide(targetKg: Double, barKg: Double, enabledPlates: List<Double>): PerSide {
        val targetG = grams(targetKg)
        val barG = grams(barKg)
        if (!targetKg.isFinite() || !barKg.isFinite() || targetG < barG) return PerSide.BelowBar

        val enabled = enabledPlates.map(::grams).toSet()
        val platesG = ALL_PLATES.map(::grams).filter { it in enabled }
        val perSideG = (targetG - barG) / 2.0
        if (perSideG == 0.0) return PerSide.Exact(emptyList())
        val smallestG = platesG.lastOrNull() ?: return PerSide.NoPlates

        val perSide = mutableListOf<Double>()
        var remainingG = perSideG
        for (plateG in platesG) {
            val count = Math.floor(remainingG / plateG).toLong()
            repeat(count.toInt()) { perSide.add(plateG / 1000.0) }
            remainingG -= count * plateG
        }
        if (remainingG == 0.0) return PerSide.Exact(perSide)

        val above = remainingG * 2 > smallestG
        val chosenG: Double = perSideG - remainingG + (if (above) smallestG.toDouble() else 0.0)
        val chosen = if (above) (perSide + smallestG / 1000.0).sortedDescending() else perSide
        val loadG = barG + chosenG * 2
        return PerSide.Nearest(chosen, loadG / 1000.0, (loadG - targetG) / 1000.0)
    }
}

/** One fixed-palette color key (ADR-029); the wire names are the palette keys. */
@Serializable
enum class PlateColorKey {
    @SerialName("red") Red,
    @SerialName("blue") Blue,
    @SerialName("yellow") Yellow,
    @SerialName("green") Green,
    @SerialName("white") White,
    @SerialName("black") Black,
    @SerialName("silver") Silver,
    @SerialName("orange") Orange,
    @SerialName("purple") Purple,
}

/** The user's bar, plates, and color overrides (ADR-029), from `Profile`. */
data class PlateSettings(
    val barKg: Double = 20.0,
    val enabledPlatesKg: List<Double> = Plates.ALL_PLATES,
    /** Overrides by denomination key ("25", "2.5"); absent means the standard color. */
    val plateColors: Map<String, String> = emptyMap(),
) {
    /** Unknown keys (a newer client's palette) fall back to the standard color. */
    fun colorKeyFor(plateKg: Double): PlateColorKey {
        val override = plateColors[denomKey(plateKg)]
        return PlateColorKey.entries.firstOrNull { it.wire == override } ?: standardColorKey(plateKg)
    }

    fun withColor(plateKg: Double, key: PlateColorKey?): PlateSettings {
        val colors = plateColors.toMutableMap()
        val denom = denomKey(plateKg)
        if (key == null) {
            colors.remove(denom)
        } else {
            colors[denom] = key.wire
        }
        return copy(plateColors = colors)
    }

    companion object {
        val BAR_RANGE = 0.0..50.0

        /** IWF/IPF standard: 25 and 2.5 red, 20 blue, 15 yellow, 10 green, 5 white, 1.25 silver. */
        fun standardColorKey(plateKg: Double): PlateColorKey =
            when (plateKg) {
                25.0, 2.5 -> PlateColorKey.Red
                20.0 -> PlateColorKey.Blue
                15.0 -> PlateColorKey.Yellow
                10.0 -> PlateColorKey.Green
                5.0 -> PlateColorKey.White
                else -> PlateColorKey.Silver
            }

        fun denomKey(plateKg: Double): String =
            if (plateKg % 1.0 == 0.0) plateKg.toLong().toString() else plateKg.toString()
    }
}

private val PlateColorKey.wire: String
    get() =
        when (this) {
            PlateColorKey.Red -> "red"
            PlateColorKey.Blue -> "blue"
            PlateColorKey.Yellow -> "yellow"
            PlateColorKey.Green -> "green"
            PlateColorKey.White -> "white"
            PlateColorKey.Black -> "black"
            PlateColorKey.Silver -> "silver"
            PlateColorKey.Orange -> "orange"
            PlateColorKey.Purple -> "purple"
        }
