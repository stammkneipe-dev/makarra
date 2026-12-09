package dev.stammkneipe.makarra.health

import android.content.Context
import android.os.RemoteException
import androidx.activity.result.contract.ActivityResultContract
import androidx.health.connect.client.HealthConnectClient
import androidx.health.connect.client.PermissionController
import androidx.health.connect.client.records.Record
import java.io.IOException
import java.time.Instant

/**
 * The thin adapter over [HealthConnectClient]. The client is created only when `getSdkStatus` says
 * `SDK_AVAILABLE`; on an emulator image without Health Connect every call answers
 * [HealthAccess.Unavailable] or does nothing.
 */
class HealthConnect(
    context: Context,
) {
    private val appContext = context.applicationContext

    /** The package Health Connect files our records under; the import skips it (ADR-022). */
    val ownPackage: String = appContext.packageName

    private val client: HealthConnectClient? by lazy {
        if (status() == HealthConnectClient.SDK_AVAILABLE) HealthConnectClient.getOrCreate(appContext) else null
    }

    private fun status(): Int = HealthConnectClient.getSdkStatus(appContext)

    /** Reads availability and the granted permissions once. Trouble reads as [HealthAccess.Unavailable]. */
    suspend fun access(): HealthAccess {
        val connected = client ?: return HealthAccess.Unavailable
        return try {
            HealthAccess.of(status(), connected.permissionController.getGrantedPermissions())
        } catch (ignored: IllegalStateException) {
            // The service did not bind.
            HealthAccess.Unavailable
        } catch (ignored: RemoteException) {
            HealthAccess.Unavailable
        } catch (ignored: IOException) {
            HealthAccess.Unavailable
        }
    }

    /** `insertRecords`, an upsert by `clientRecordId`. Throws what the client throws; the sink catches it. */
    suspend fun insert(records: List<Record>) {
        client?.insertRecords(records)
    }

    /** The client, for [HealthConnectSource]; null when Health Connect is unavailable. */
    internal fun clientOrNull(): HealthConnectClient? = client

    fun sink(clock: () -> Instant): HealthConnectSink = HealthConnectSink(::access, ::insert, clock)

    companion object {
        /** The Health Connect permission sheet for [HealthPermissions.all]. */
        fun permissionContract(): ActivityResultContract<Set<String>, Set<String>> =
            PermissionController.createRequestPermissionResultContract()
    }
}
