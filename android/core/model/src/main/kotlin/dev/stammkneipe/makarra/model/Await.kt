package dev.stammkneipe.makarra.model

import kotlinx.coroutines.suspendCancellableCoroutine
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * Bridges a callback-style async result into a suspension: the Data Layer's `Task` on the phone
 * and on the watch both go through this one body, so their cancellation and failure behaviour
 * cannot drift apart. Cancellation stops waiting but cannot cancel the work; [register] hands
 * the two callbacks to the API's listeners.
 */
suspend fun <T> awaitCallback(register: (onResult: (T) -> Unit, onFailure: (Throwable) -> Unit) -> Unit): T =
    suspendCancellableCoroutine { continuation ->
        register(
            { result -> if (continuation.isActive) continuation.resume(result) },
            { failure -> if (continuation.isActive) continuation.resumeWithException(failure) },
        )
    }
