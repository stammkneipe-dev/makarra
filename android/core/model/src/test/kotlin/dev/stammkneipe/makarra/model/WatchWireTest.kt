package dev.stammkneipe.makarra.model

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.time.Instant
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The Data Layer codec (issue #168): what the phone writes, the watch reads back equal. */
class WatchWireTest {
    private val at: Instant = Instant.parse("2026-12-02T18:10:00Z")
    private val target = SetTarget(LocalId("e1"), LocalId("s1"))

    private val snapshot =
        WatchSnapshot(
            title = "Push",
            next = WatchNextSet(target, "Bank", "Satz 1", 8, 50.0, warmup = false, cardio = false, timed = false, 30),
            restEndsAt = at,
            setsDone = 1,
            setsTotal = 3,
            clientRequestId = "app-1",
            recorder = HealthRecorder.Phone,
            steps =
                listOf(
                    WatchStep(
                        WatchNextSet(target, "Bank", "Satz 1", 8, 50.0, false, false, false, null),
                        AfterSet.Rest(90),
                    ),
                ),
            applied = listOf("c1", "c2"),
            stopwatch = WatchStopwatch(target.exerciseId, target.setId, at, 30),
            heartRateBpm = 121,
            ended = WatchEnding.Saved(at),
        )

    @Test
    fun workoutContextRoundTrips() {
        val context = WatchContext.Workout(snapshot)
        assertEquals(context, WatchWire.decodeContext(WatchWire.encodeContext(context)))
    }

    @Test
    fun idleAndEndedRoundTrip() {
        assertEquals(WatchContext.Idle, WatchWire.decodeContext(WatchWire.encodeContext(WatchContext.Idle)))
        val ended = WatchContext.Ended(WatchEnding.Discarded(at))
        assertEquals(ended, WatchWire.decodeContext(WatchWire.encodeContext(ended)))
    }

    @Test
    fun commandsRoundTripInOrder() {
        val commands =
            listOf(
                WatchCommand("c1", at, WatchCommand.Action.Complete(target, 8, 50.0)),
                WatchCommand("c2", at, WatchCommand.Action.Edit(target, 9, null)),
                WatchCommand("c3", at, WatchCommand.Action.SkipRest),
            )
        assertEquals(commands, WatchWire.decodeCommands(WatchWire.encodeCommands(commands)))
    }

    @Test
    fun commandDecodesAcrossAppVersion() {
        val legacyJson = Json { ignoreUnknownKeys = true }
        val current = WatchCommand("c1", at, WatchCommand.Action.SkipRest, appVersion = "0.1.0")
        val asLegacy =
            legacyJson.decodeFromString<List<LegacyWatchCommand>>(
                WatchWire.encodeCommands(listOf(current)).decodeToString(),
            )
        assertEquals("c1", asLegacy[0].id)

        val oldBytes =
            legacyJson
                .encodeToString(listOf(LegacyWatchCommand("c2", at, WatchCommand.Action.SkipRest)))
                .encodeToByteArray()
        assertNull(WatchWire.decodeCommands(oldBytes)[0].appVersion)
    }

    @Test
    fun pathsAreTheDataLayerOnes() {
        assertEquals("/makarra/snapshot", WatchPaths.SNAPSHOT)
        assertEquals("/makarra/outbox", WatchPaths.OUTBOX)
        assertEquals("/makarra/heart", WatchPaths.HEART)
        assertEquals("/makarra/ack", WatchPaths.ACK)
        assertEquals("/makarra/heart-series", WatchPaths.HEART_SERIES)
    }

    @Test
    fun ackHeartAndSeriesRoundTrip() {
        val ack = WatchAck("app-1", started = true, at)
        assertEquals(ack, WatchWire.decodeAck(WatchWire.encodeAck(ack)))
        val sample = HeartSample(at, 121)
        assertEquals(sample, WatchWire.decodeHeart(WatchWire.encodeHeart(sample)))
        val series = HeartSeries("app-1", listOf(sample, HeartSample(at.plusSeconds(5), 122)))
        assertEquals(series, WatchWire.decodeHeartSeries(WatchWire.encodeHeartSeries(series)))
    }
}

/** The pre-`appVersion` shape of a watch command, as an older wear app sends it. */
@Serializable
private data class LegacyWatchCommand(
    val id: String,
    @Serializable(with = InstantSerializer::class) val sentAt: Instant,
    val action: WatchCommand.Action,
)
