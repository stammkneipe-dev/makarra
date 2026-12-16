package dev.stammkneipe.makarra.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * Body measurements next to bodyweight (#287). [kind] stays a String on the wire: a newer server
 * may add a kind, and an installed app must keep decoding the list instead of failing it.
 */
@Serializable
data class Measurement(
    val id: String,
    @SerialName("measured_on") val measuredOn: CalendarDate,
    val kind: String,
    @SerialName("value_cm") val valueCm: Double,
    val notes: String?,
    @SerialName("created_at") val createdAt: String,
)

@Serializable
data class MeasurementList(
    val entries: List<Measurement>,
)

@Serializable
data class NewMeasurement(
    @SerialName("measured_on") val measuredOn: CalendarDate,
    val kind: String,
    @SerialName("value_cm") val valueCm: Double,
    val notes: String?,
)

@Serializable
data class MeasurementTrendPoint(
    val id: String,
    @SerialName("measured_on") val measuredOn: CalendarDate,
    @SerialName("value_cm") val valueCm: Double,
    val notes: String?,
)

@Serializable
data class MeasurementTrend(
    val kind: String,
    val from: CalendarDate,
    val to: CalendarDate,
    val points: List<MeasurementTrendPoint>,
    val latest: MeasurementTrendPoint?,
    @SerialName("delta_cm") val deltaCm: Double?,
    @SerialName("window_delta_cm") val windowDeltaCm: Double?,
    @SerialName("slope_cm_per_week") val slopeCmPerWeek: Double?,
)
