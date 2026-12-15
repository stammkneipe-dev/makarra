package dev.stammkneipe.makarra.model

import kotlinx.coroutines.runBlocking
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

/** The shared callback bridge (#327): one body for the phone's and the watch's Task await. */
class AwaitTest {
    @Test
    fun resultResumesTheAwait() =
        runBlocking {
            assertEquals(7, awaitCallback<Int> { onResult, _ -> onResult(7) })
        }

    @Test
    fun failureIsThrownAtTheAwait() =
        runBlocking {
            val thrown =
                assertFailsWith<IllegalStateException> {
                    awaitCallback<Int> { _, onFailure -> onFailure(IllegalStateException("no peer")) }
                }
            assertEquals("no peer", thrown.message)
        }
}
