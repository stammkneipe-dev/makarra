package dev.stammkneipe.makarra.ui.tracking

import androidx.annotation.StringRes
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.NewBikeSession
import dev.stammkneipe.makarra.model.NewSwimSession

/** The server's bounds (`src/schemas.ts`); a value outside them never reaches the API. */
internal object SessionLimits {
    const val MIN_MINUTES = 1
    const val MAX_MINUTES = 600
    const val MAX_KM = 500.0
    const val MAX_METERS = 100_000
    const val MAX_KCAL = 10_000
    const val NOTES_MAX = 2000
    const val POOL_SHORT_M = 25
    const val POOL_LONG_M = 50
}

/** A form read into a request body, or why not. */
sealed interface Parsed<out T> {
    data class Ok<T>(
        val value: T,
    ) : Parsed<T>

    data class Invalid(
        @param:StringRes val reason: Int,
    ) : Parsed<Nothing>
}

/** Where a swim took place. Only 25, 50, or null (open water) are sent; never 0 (#162). */
enum class SwimPool(
    val lengthM: Int?,
) {
    Short(SessionLimits.POOL_SHORT_M),
    Long(SessionLimits.POOL_LONG_M),
    Open(null),
}

/** "Neue Fahrt" as typed: date, minutes, optional km and kcal, notes. */
data class BikeForm(
    val date: CalendarDate,
    val minutes: String = "45",
    val km: String = "",
    val kcal: String = "",
    val notes: String = "",
)

/** A swim as typed: date, minutes, optional meters, the pool, optional kcal, notes. */
data class SwimForm(
    val date: CalendarDate,
    val minutes: String = "40",
    val meters: String = "",
    val pool: SwimPool = SwimPool.Short,
    val kcal: String = "",
    val notes: String = "",
)

fun BikeForm.toBody(requestId: String): Parsed<NewBikeSession> {
    val duration = minutes(minutes) ?: return Parsed.Invalid(R.string.tracking_invalid_minutes)
    val distance = optional(km, ::decimal) { it in 0.0..SessionLimits.MAX_KM }
    val energy = optional(kcal, String::toIntOrNull) { it in 0..SessionLimits.MAX_KCAL }
    return when {
        distance is Optional.Bad -> Parsed.Invalid(R.string.tracking_invalid_km)
        energy is Optional.Bad -> Parsed.Invalid(R.string.tracking_invalid_kcal)
        else ->
            Parsed.Ok(
                NewBikeSession(requestId, date, notesOf(notes), duration, distance.value(), energy.value()),
            )
    }
}

fun SwimForm.toBody(requestId: String): Parsed<NewSwimSession> {
    val duration = minutes(minutes) ?: return Parsed.Invalid(R.string.tracking_invalid_minutes)
    val distance = optional(meters, String::toIntOrNull) { it in 0..SessionLimits.MAX_METERS }
    val energy = optional(kcal, String::toIntOrNull) { it in 0..SessionLimits.MAX_KCAL }
    return when {
        distance is Optional.Bad -> Parsed.Invalid(R.string.tracking_invalid_meters)
        energy is Optional.Bad -> Parsed.Invalid(R.string.tracking_invalid_kcal)
        else ->
            Parsed.Ok(
                NewSwimSession(
                    clientRequestId = requestId,
                    performedOn = date,
                    notes = notesOf(notes),
                    durationMin = duration,
                    distanceM = distance.value(),
                    poolLengthM = pool.lengthM,
                    kcal = energy.value(),
                ),
            )
    }
}

/** Whole minutes 1…600, or null. */
internal fun minutes(text: String): Int? = text.trim().toIntOrNull()?.takeIf { it in MINUTES }

private val MINUTES = SessionLimits.MIN_MINUTES..SessionLimits.MAX_MINUTES

/** `82,5` and `82.5` both read as 82.5. */
internal fun decimal(text: String): Double? =
    text
        .trim()
        .replace(',', '.')
        .toDoubleOrNull()
        ?.takeIf { it.isFinite() }

/** Blank notes are sent as null. */
internal fun notesOf(text: String): String? = text.trim().take(SessionLimits.NOTES_MAX).takeIf { it.isNotEmpty() }

/** An optional field: empty is [Optional.Empty]; typed but unreadable or out of range is [Optional.Bad]. */
private sealed interface Optional<out T> {
    data object Empty : Optional<Nothing>

    data object Bad : Optional<Nothing>

    data class Value<T>(
        val value: T,
    ) : Optional<T>
}

private fun <T> Optional<T>.value(): T? =
    when (this) {
        is Optional.Value -> value
        Optional.Empty, Optional.Bad -> null
    }

private fun <T : Any> optional(
    text: String,
    read: (String) -> T?,
    valid: (T) -> Boolean,
): Optional<T> {
    if (text.isBlank()) return Optional.Empty
    return read(text.trim())?.takeIf(valid)?.let { Optional.Value(it) } ?: Optional.Bad
}
