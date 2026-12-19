package dev.stammkneipe.makarra.wear

import dev.stammkneipe.makarra.model.WatchCommand
import dev.stammkneipe.makarra.model.WatchFinishRules
import dev.stammkneipe.makarra.model.WatchSnapshot
import java.text.NumberFormat
import java.time.Instant
import java.util.Locale

/**
 * What the recording screen shows of "Training beenden" (iOS `WatchWorkoutModel` after #406).
 * [supported]: the phone takes a finish from the watch. [saving]: a finish is on its way or the
 * phone posts it; the screen shows the save instead of the set. [failed]: the phone's POST failed;
 * the banner shows and [canFinish] offers the retry.
 */
data class FinishUi(
    val supported: Boolean,
    val saving: Boolean,
    val canFinish: Boolean,
    val failed: Boolean,
) {
    companion object {
        /** [phone] as the phone sent it, [played] with [pending] taps played forward. */
        fun of(
            phone: WatchSnapshot,
            played: WatchSnapshot,
            pending: List<WatchCommand>,
            finishingSince: Instant?,
            now: Instant,
        ): FinishUi {
            val saving = WatchFinishRules.saving(phone, pending, finishingSince, now)
            return FinishUi(
                supported = WatchFinishRules.supported(phone),
                saving = saving,
                canFinish = WatchFinishRules.canFinish(played, saving),
                failed = phone.finishFailed == true && !saving,
            )
        }
    }
}

/**
 * The weight number as the set field shows it: up to two fraction digits in the watch's locale,
 * no grouping, so 61.25 kg never reads as 61.3 kg (iOS `WatchWeight`, #312). The caller adds the
 * unit; a null weight is body weight and has its own label.
 */
fun weightNumber(
    weightKg: Double,
    locale: Locale = Locale.getDefault(),
): String =
    NumberFormat.getNumberInstance(locale).run {
        maximumFractionDigits = 2
        minimumFractionDigits = 0
        isGroupingUsed = false
        format(weightKg)
    }
