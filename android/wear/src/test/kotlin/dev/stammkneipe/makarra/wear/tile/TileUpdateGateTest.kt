package dev.stammkneipe.makarra.wear.tile

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** The one-minute gate of issue #170: two asks inside a minute land once; at the minute, again. */
class TileUpdateGateTest {
    private class FakeStore : TileClockStore {
        var wall: Long? = null
        var elapsed: Long? = null

        override fun loadWallMillis(): Long? = wall

        override fun loadElapsedMillis(): Long? = elapsed

        override fun save(
            wallMillis: Long,
            elapsedMillis: Long,
        ) {
            wall = wallMillis
            elapsed = elapsedMillis
        }
    }

    private var wall = 1_000_000L
    private var elapsed = 50_000L
    private var requests = 0
    private val store = FakeStore()
    private val gate =
        TileUpdateGate(
            store = store,
            requestUpdate = { requests += 1 },
            wallMillis = { wall },
            elapsedMillis = { elapsed },
        )

    @Test
    fun twoAsksInsideOneMinuteRequestOnce() {
        assertTrue(gate.maybeRequest())
        wall += 30_000L
        elapsed += 30_000L
        assertFalse(gate.maybeRequest())
        assertEquals(1, requests)
    }

    @Test
    fun theSecondAskAtExactlyOneMinuteRequestsAgain() {
        assertTrue(gate.maybeRequest())
        wall += 60_000L
        elapsed += 60_000L
        assertTrue(gate.maybeRequest())
        assertEquals(2, requests)
        assertEquals(1_060_000L, store.wall)
        assertEquals(110_000L, store.elapsed)
    }

    @Test
    fun aBackwardsWallClockDoesNotBlockTheElapsedMinute() {
        assertTrue(gate.maybeRequest())
        wall -= 3_600_000L
        elapsed += 60_000L
        assertTrue(gate.maybeRequest())
        assertEquals(2, requests)
    }

    @Test
    fun rendersRecordOnlyUnderTheSameMinuteRule() {
        gate.recordRender()
        assertEquals(1_000_000L, store.wall)
        wall += 10_000L
        elapsed += 10_000L
        gate.recordRender()
        assertEquals(1_000_000L, store.wall)
        // A data change inside the render's minute does not request a second update.
        assertFalse(gate.maybeRequest())
        assertEquals(0, requests)
    }
}
