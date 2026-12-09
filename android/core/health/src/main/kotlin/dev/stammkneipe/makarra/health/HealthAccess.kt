package dev.stammkneipe.makarra.health

import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.permission.HealthPermission
import androidx.health.connect.client.permission.HealthPermission.Companion.getReadPermission
import androidx.health.connect.client.permission.HealthPermission.Companion.getWritePermission
import androidx.health.connect.client.records.ActiveCaloriesBurnedRecord
import androidx.health.connect.client.records.DistanceRecord
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.HeartRateRecord
import androidx.health.connect.client.records.Record
import androidx.health.connect.client.records.WeightRecord
import dev.stammkneipe.makarra.model.HealthRecorder
import kotlin.reflect.KClass

/**
 * The record types of ADR-022 and PLAN.md section 9, and no others. The app manifest declares exactly
 * [all]; `HealthManifestTest` in `:app` fails when the two drift apart. The Play Console health
 * declaration must list the same types.
 */
object HealthPermissions {
    val writable: Set<KClass<out Record>> =
        setOf(
            ExerciseSessionRecord::class,
            HeartRateRecord::class,
            ActiveCaloriesBurnedRecord::class,
            DistanceRecord::class,
            WeightRecord::class,
        )

    val readable: Set<KClass<out Record>> =
        setOf(ExerciseSessionRecord::class, DistanceRecord::class, WeightRecord::class)

    /** What the permission sheet asks for. No background read, no history read. */
    val all: Set<String> =
        writable.map(HealthPermission::getWritePermission).toSet() +
            readable.map(HealthPermission::getReadPermission).toSet()
}

/** What this app may do in Health Connect right now. Read once per screen; the user can change it any time. */
sealed interface HealthAccess {
    /** `getSdkStatus` is not `SDK_AVAILABLE`. API 34+ ships Health Connect in the OS, so no store link. */
    data object Unavailable : HealthAccess

    /** Available, but none of [HealthPermissions.all] is granted. */
    data object NotGranted : HealthAccess

    /** At least one type is granted. The user may grant some types and deny others. */
    data class Granted(
        val writable: Set<KClass<out Record>>,
        val readable: Set<KClass<out Record>>,
    ) : HealthAccess

    companion object {
        /** [sdkStatus] is `HealthConnectClient.getSdkStatus`; [granted] the granted permission strings. */
        fun of(
            sdkStatus: Int,
            granted: Set<String>,
        ): HealthAccess {
            if (sdkStatus != HealthConnectClient.SDK_AVAILABLE) return Unavailable
            val writable = HealthPermissions.writable.filterTo(HashSet()) { getWritePermission(it) in granted }
            val readable = HealthPermissions.readable.filterTo(HashSet()) { getReadPermission(it) in granted }
            return if (writable.isEmpty() && readable.isEmpty()) NotGranted else Granted(writable, readable)
        }
    }
}

/** True when [type] may be written. */
fun HealthAccess.canWrite(type: KClass<out Record>): Boolean = this is HealthAccess.Granted && type in writable

/** True when [type] may be read. */
fun HealthAccess.canRead(type: KClass<out Record>): Boolean = this is HealthAccess.Granted && type in readable

/**
 * Who records a new strength workout, like iOS `begin` without a watch: the phone once exercise sessions may
 * be written, otherwise [HealthRecorder.Off]. The watch path is phase 9.
 */
val HealthAccess.recorder: HealthRecorder
    get() = if (canWrite(ExerciseSessionRecord::class)) HealthRecorder.Phone else HealthRecorder.Off
