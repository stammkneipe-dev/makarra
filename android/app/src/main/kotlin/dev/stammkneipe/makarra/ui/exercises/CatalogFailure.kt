package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiFailure

/** Why a catalog call failed, as the screens show it. [Server] carries the server's own message. */
sealed interface CatalogFailure {
    data class Server(
        val message: String,
    ) : CatalogFailure

    data object Offline : CatalogFailure

    data object Unknown : CatalogFailure
}

/** A 400 or 409 has a message meant for the user (#154 step 4); the rest map to a string resource. */
fun ApiFailure.toCatalogFailure(): CatalogFailure =
    when (this) {
        is ApiFailure.Conflict -> CatalogFailure.Server(body.message)
        is ApiFailure.Validation -> CatalogFailure.Server(body.message)
        is ApiFailure.Network, is ApiFailure.Unavailable -> CatalogFailure.Offline
        else -> CatalogFailure.Unknown
    }

sealed interface Attempt<out T> {
    data class Done<T>(
        val value: T,
    ) : Attempt<T>

    data class Failed(
        val failure: CatalogFailure,
    ) : Attempt<Nothing>
}

/**
 * Runs one catalog call. Every [ApiFailure] becomes a [CatalogFailure]; a 401 also runs [onUnauthorized], the
 * one sign-out of PLAN.md section 10.
 */
suspend fun <T> attempt(
    onUnauthorized: suspend () -> Unit,
    call: suspend () -> T,
): Attempt<T> =
    try {
        Attempt.Done(call())
    } catch (unauthorized: ApiFailure.Unauthorized) {
        onUnauthorized()
        Attempt.Failed(unauthorized.toCatalogFailure())
    } catch (failed: ApiFailure) {
        Attempt.Failed(failed.toCatalogFailure())
    }

@Composable
fun CatalogFailure.text(): String =
    when (this) {
        is CatalogFailure.Server -> message
        CatalogFailure.Offline -> stringResource(R.string.catalog_error_offline)
        CatalogFailure.Unknown -> stringResource(R.string.catalog_error_unknown)
    }
