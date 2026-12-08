package dev.stammkneipe.makarra.model

import kotlinx.serialization.Serializable
import java.util.UUID

/** A `YYYY-MM-DD` date. Validity is [parseCalendarDate], not this constructor. JSON is the ISO string. */
@Serializable(with = CalendarDateSerializer::class)
@JvmInline
value class CalendarDate(
    val iso: String,
)

/** An id that exists only on this device, such as a draft set id. JSON is the string. */
@Serializable
@JvmInline
value class LocalId(
    val value: String,
) {
    companion object {
        fun random(): LocalId = LocalId(UUID.randomUUID().toString())
    }
}

/** `client_request_id` for a workout this app starts. Same prefix as iOS. */
fun appRequestId(): String = "app-${UUID.randomUUID()}"

/**
 * `client_request_id` for a Health Connect record imported from another app.
 * iOS uses `hk-` plus the HealthKit UUID; Android uses `hc-` so the two never collide.
 */
fun healthConnectRequestId(recordId: String): String = "hc-${recordId.lowercase()}"
