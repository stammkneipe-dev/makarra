package dev.stammkneipe.makarra.wear

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.health.services.client.ExerciseClient
import androidx.health.services.client.ExerciseUpdateCallback
import androidx.health.services.client.HealthServices
import androidx.health.services.client.data.Availability
import androidx.health.services.client.data.DataType
import androidx.health.services.client.data.ExerciseConfig
import androidx.health.services.client.data.ExerciseLapSummary
import androidx.health.services.client.data.ExerciseType
import androidx.health.services.client.data.ExerciseUpdate
import androidx.health.services.client.data.WarmUpConfig
import androidx.health.services.client.endExercise
import androidx.health.services.client.getCapabilities
import androidx.health.services.client.getCurrentExerciseInfo
import androidx.health.services.client.prepareExercise
import androidx.health.services.client.startExercise
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow

/** Why the platform ended the exercise under us: the permission went away, or another app took over. */
enum class RecorderAbnormalEnd {
    PermissionLost,
    TakenOver,
}

/**
 * The sensor seam of the watch workout (issue #169): start and end the Health Services exercise,
 * the latest heart rate, and the abnormal ends. [ExerciseRecorder] is the production one; tests
 * fake it.
 */
interface ExerciseRecorderPort {
    /**
     * Starts strength training with heart rate. False when the platform refuses (no permission,
     * unsupported, another app owns the exercise).
     */
    suspend fun start(): Boolean

    /** Ends the exercise. Never writes Health Connect: the phone writes it after its POST. */
    suspend fun end()

    /** The newest heart-rate sample in bpm, or null before the first one. */
    val heartRate: StateFlow<Int?>

    /** Set when Health Services ends the exercise itself (`AUTO_END_PERMISSION_LOST`, superseded). */
    val abnormalEnd: SharedFlow<RecorderAbnormalEnd>
}

/**
 * Health Services strength recording (issue #169, ADR-021). Heart rate only: no location data type,
 * no `ACCESS_FINE_LOCATION`, GPS off. [start] checks the capabilities and the current exercise
 * first, warms the sensor up, then starts; any refusal is `false`, so the phone falls back at once.
 * An exercise another app owns is left alone (the guide asks for a confirmation we do not have).
 */
class ExerciseRecorder(
    private val context: Context,
) : ExerciseRecorderPort {
    private val appContext = context.applicationContext
    private val client: ExerciseClient by lazy { HealthServices.getClient(appContext).exerciseClient }

    private val mutableHeartRate = MutableStateFlow<Int?>(null)
    override val heartRate: StateFlow<Int?> = mutableHeartRate

    private val mutableAbnormalEnd = MutableSharedFlow<RecorderAbnormalEnd>(extraBufferCapacity = 1)
    override val abnormalEnd: SharedFlow<RecorderAbnormalEnd> = mutableAbnormalEnd

    private var callbackSet = false

    private val callback =
        object : ExerciseUpdateCallback {
            override fun onExerciseUpdateReceived(update: ExerciseUpdate) {
                val info = update.exerciseStateInfo
                if (info.state.isEnded) {
                    when (info.endReason) {
                        END_REASON_AUTO_END_PERMISSION_LOST ->
                            mutableAbnormalEnd.tryEmit(RecorderAbnormalEnd.PermissionLost)
                        END_REASON_AUTO_END_SUPERSEDED ->
                            mutableAbnormalEnd.tryEmit(RecorderAbnormalEnd.TakenOver)
                        else -> Unit
                    }
                    mutableHeartRate.value = null
                    return
                }
                val bpm =
                    update.latestMetrics
                        .getData(DataType.HEART_RATE_BPM)
                        .lastOrNull()
                        ?.value
                if (bpm != null) mutableHeartRate.value = bpm.toInt()
            }

            override fun onLapSummaryReceived(lapSummary: ExerciseLapSummary) = Unit

            override fun onAvailabilityChanged(
                dataType: DataType<*, *>,
                availability: Availability,
            ) = Unit

            override fun onRegistered() = Unit

            override fun onRegistrationFailed(throwable: Throwable) = Unit
        }

    override suspend fun start(): Boolean {
        if (!hasHeartRatePermission()) return false
        if (!callbackSet) {
            client.setUpdateCallback(callback)
            callbackSet = true
        }
        return try {
            val capabilities = client.getCapabilities()
            val strength = capabilities.getExerciseTypeCapabilities(ExerciseType.STRENGTH_TRAINING)
            val supported = DataType.HEART_RATE_BPM in strength.supportedDataTypes
            if (!supported) {
                false
            } else {
                when (client.getCurrentExerciseInfo().exerciseTrackedStatus) {
                    TRACKED_OWNED_EXERCISE_IN_PROGRESS -> true
                    TRACKED_OTHER_APP_IN_PROGRESS -> false
                    else -> {
                        val warmUp =
                            WarmUpConfig(ExerciseType.STRENGTH_TRAINING, setOf(DataType.HEART_RATE_BPM))
                        client.prepareExercise(warmUp)
                        client.startExercise(
                            ExerciseConfig(
                                exerciseType = ExerciseType.STRENGTH_TRAINING,
                                dataTypes = setOf(DataType.HEART_RATE_BPM),
                                isAutoPauseAndResumeEnabled = false,
                                isGpsEnabled = false,
                            ),
                        )
                        true
                    }
                }
            }
        } catch (failure: CancellationException) {
            throw failure
        } catch (ignored: Exception) {
            // The platform refused (permissions changed, sensor gone): the phone falls back to Phone.
            false
        }
    }

    override suspend fun end() {
        try {
            client.endExercise()
        } catch (failure: CancellationException) {
            throw failure
        } catch (ignored: Exception) {
            // Already ended by the platform or never started; ending again loses nothing.
        }
        mutableHeartRate.value = null
    }

    /** The runtime permission heart rate needs on this API level (Health Services permissions guide). */
    private fun hasHeartRatePermission(): Boolean {
        val permission =
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.BAKLAVA) {
                PERMISSION_READ_HEART_RATE
            } else {
                Manifest.permission.BODY_SENSORS
            }
        return ContextCompat.checkSelfPermission(appContext, permission) == PackageManager.PERMISSION_GRANTED
    }

    private companion object {
        const val PERMISSION_READ_HEART_RATE = "android.permission.health.READ_HEART_RATE"

        // The IntDef values of health-services-client 1.1.0. Their companion constants are
        // restricted to the library itself (lint RestrictedApi), while the int fields are the
        // public contract: end reasons and tracked statuses are compared by these values.
        const val END_REASON_AUTO_END_PERMISSION_LOST = 1
        const val END_REASON_AUTO_END_SUPERSEDED = 5
        const val TRACKED_OTHER_APP_IN_PROGRESS = 1
        const val TRACKED_OWNED_EXERCISE_IN_PROGRESS = 2
    }
}
