package dev.stammkneipe.makarra.wear

import dev.stammkneipe.makarra.model.HeartSample
import dev.stammkneipe.makarra.model.WatchAck
import dev.stammkneipe.makarra.model.WatchPaths
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

/** The watch's side items (#169): every small item wakes the phone listener (#333). */
class WatchSideChannelTest {
    private val at: Instant = Instant.parse("2026-12-02T18:10:00Z")

    @Test
    fun heartWakesThePhoneLikeAck() =
        runTest {
            val written = mutableListOf<String>()
            val woken = mutableListOf<String>()
            val channel =
                WearWatchSideChannel(
                    writeData = { path, _ -> written.add(path) },
                    wakePeer = { path -> woken.add(path) },
                )

            channel.heart(HeartSample(at, 121))
            channel.ack(WatchAck("app-1", started = true, at))

            assertEquals(listOf(WatchPaths.HEART, WatchPaths.ACK), written)
            assertEquals(listOf(WatchPaths.HEART, WatchPaths.ACK), woken)
        }
}
