package dev.stammkneipe.makarra.ui.tracking

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.BikeSession
import dev.stammkneipe.makarra.model.Bodyweight
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ErrorBody
import dev.stammkneipe.makarra.model.ErrorCode
import dev.stammkneipe.makarra.model.ErrorDetails
import dev.stammkneipe.makarra.model.Idempotent
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Measurement
import dev.stammkneipe.makarra.model.MeasurementApi
import dev.stammkneipe.makarra.model.MeasurementTrend
import dev.stammkneipe.makarra.model.MeasurementTrendPoint
import dev.stammkneipe.makarra.model.NewBikeSession
import dev.stammkneipe.makarra.model.NewBodyweight
import dev.stammkneipe.makarra.model.NewMeasurement
import dev.stammkneipe.makarra.model.NewSwimSession
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SwimSession
import dev.stammkneipe.makarra.model.TrendPoint
import dev.stammkneipe.makarra.model.TrendResponse
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.model.WorkoutType
import dev.stammkneipe.makarra.training.MemoryOutbox
import dev.stammkneipe.makarra.training.TestClock
import dev.stammkneipe.makarra.widget.WidgetRefresher
import java.io.IOException
import java.lang.reflect.Proxy

/** Every route tracking does not use fails the test. */
private val unexpected: MakarraApi =
    // SAFETY: the proxy is created for exactly the MakarraApi interface, so the cast cannot fail.
    Proxy.newProxyInstance(MakarraApi::class.java.classLoader, arrayOf(MakarraApi::class.java)) { _, method, _ ->
        throw AssertionError("unexpected API call ${method.name}")
    } as MakarraApi

/** The tracking routes, recorded in [calls]. A reply may throw an `ApiFailure`. */
internal class TrackingFakeApi : MakarraApi by unexpected {
    val calls = mutableListOf<String>()
    val bikes = mutableListOf<NewBikeSession>()
    val swims = mutableListOf<NewSwimSession>()
    val created = mutableListOf<NewBodyweight>()
    val patched = mutableListOf<Pair<String, NewBodyweight>>()

    var sessionsReply: () -> List<Session> = { emptyList() }
    var bikeReply: (NewBikeSession) -> Idempotent<BikeSession> = { Idempotent(bike("b1", it.durationMin), false) }
    var swimReply: (NewSwimSession) -> Idempotent<SwimSession> = { Idempotent(swim("s1"), false) }
    var deleteSessionReply: (String) -> Unit = {}
    var bodyweightReply: () -> List<Bodyweight> = { emptyList() }
    var createReply: (NewBodyweight) -> Bodyweight = { weighIn("w-new", it.measuredOn.iso, it.weightKg) }
    var updateReply: (String, NewBodyweight) -> Bodyweight = { id, body ->
        weighIn(id, body.measuredOn.iso, body.weightKg)
    }
    var deleteBodyweightReply: (String) -> Unit = {}
    var trendReply: () -> TrendResponse = { trend() }

    override suspend fun sessions(
        type: WorkoutType?,
        includeSwim: Boolean,
        limit: Int,
        before: String?,
    ): List<Session> {
        calls += "sessions type=$type includeSwim=$includeSwim limit=$limit before=$before"
        return sessionsReply()
    }

    override suspend fun createBike(body: NewBikeSession): Idempotent<BikeSession> {
        calls += "createBike"
        bikes += body
        return bikeReply(body)
    }

    override suspend fun createSwim(body: NewSwimSession): Idempotent<SwimSession> {
        calls += "createSwim"
        swims += body
        return swimReply(body)
    }

    override suspend fun deleteSession(id: String) {
        calls += "deleteSession $id"
        deleteSessionReply(id)
    }

    override suspend fun bodyweight(): List<Bodyweight> {
        calls += "bodyweight"
        return bodyweightReply()
    }

    override suspend fun createBodyweight(body: NewBodyweight): Bodyweight {
        calls += "createBodyweight"
        created += body
        return createReply(body)
    }

    override suspend fun updateBodyweight(
        id: String,
        body: NewBodyweight,
    ): Bodyweight {
        calls += "updateBodyweight $id"
        patched += id to body
        return updateReply(id, body)
    }

    override suspend fun deleteBodyweight(id: String) {
        calls += "deleteBodyweight $id"
        deleteBodyweightReply(id)
    }

    override suspend fun trend(weeks: Int): TrendResponse {
        calls += "trend $weeks"
        return trendReply()
    }
}

/** The mirror in memory; a refresh copies what [api] answers, like `MirrorRepository`. */
internal class MemoryMirror(
    private val api: MakarraApi,
) : TrackingMirror {
    var sessions = emptyList<Session>()
    var bodyweight = emptyList<Bodyweight>()
    var refreshes = 0

    override suspend fun refreshSessions() {
        refreshes += 1
        sessions = api.sessions(null, true, 100, null)
    }

    override suspend fun sessions(): List<Session> = sessions

    override suspend fun refreshBodyweight() {
        refreshes += 1
        bodyweight = api.bodyweight()
    }

    override suspend fun bodyweight(): List<Bodyweight> = bodyweight
}

/** The measurement routes of the Maße page, recorded in [calls]; every reply is replaceable. */
internal class FakeMeasurementApi : MeasurementApi {
    val calls = mutableListOf<String>()
    val created = mutableListOf<NewMeasurement>()
    val patched = mutableListOf<Pair<String, NewMeasurement>>()

    var entriesReply: () -> List<Measurement> = { emptyList() }
    var createReply: (NewMeasurement) -> Measurement = { newMeasurement("m-new", it) }
    var updateReply: (String, NewMeasurement) -> Measurement = { id, body -> newMeasurement(id, body) }
    var trendReply: (String) -> MeasurementTrend = { measurementTrend(it) }
    var deleteReply: (String) -> Unit = {}

    override suspend fun measurements(
        kind: String?,
        limit: Int?,
    ): List<Measurement> {
        calls += "measurements kind=$kind limit=$limit"
        return entriesReply()
    }

    override suspend fun createMeasurement(body: NewMeasurement): Measurement {
        calls += "createMeasurement"
        created += body
        return createReply(body)
    }

    override suspend fun updateMeasurement(
        id: String,
        body: NewMeasurement,
    ): Measurement {
        calls += "updateMeasurement $id"
        patched += id to body
        return updateReply(id, body)
    }

    override suspend fun deleteMeasurement(id: String) {
        calls += "deleteMeasurement $id"
        deleteReply(id)
    }

    override suspend fun measurementTrend(
        kind: String,
        weeks: Int,
    ): MeasurementTrend {
        calls += "measurementTrend $kind $weeks"
        return trendReply(kind)
    }
}

internal fun newMeasurement(
    id: String,
    body: NewMeasurement,
) = Measurement(id, body.measuredOn, body.kind, body.valueCm, body.notes, STAMP)

internal fun measurementTrend(kind: String) =
    MeasurementTrend(
        kind = kind,
        from = CalendarDate("2026-06-09"),
        to = CalendarDate("2026-12-08"),
        points = listOf(MeasurementTrendPoint("m1", CalendarDate("2026-12-01"), 84.5, null)),
        latest = MeasurementTrendPoint("m1", CalendarDate("2026-12-01"), 84.5, null),
        deltaCm = -0.5,
        windowDeltaCm = -1.5,
        slopeCmPerWeek = -1.026,
    )

internal class Harness {
    val api = TrackingFakeApi()
    val measurements = FakeMeasurementApi()
    val mirror = MemoryMirror(api)
    val outbox = MemoryOutbox()
    val clock = TestClock()
    val widgets = RecordingWidgets()
    var flushes = 0
    var signOuts = 0
    val deps = TrackingDeps(api, mirror, outbox, { flushes += 1 }, clock) { signOuts += 1 }
}

/** The snapshot refreshes a screen asked for, so a test can check the wiring without Glance. */
internal class RecordingWidgets : WidgetRefresher {
    val weeks = mutableListOf<WeeksResponse>()
    val trends = mutableListOf<TrendResponse>()

    override suspend fun week(response: WeeksResponse) {
        weeks += response
    }

    override suspend fun weight(trend: TrendResponse) {
        trends += trend
    }
}

internal fun offline() = ApiFailure.Network(IOException("offline"))

internal fun conflict(
    reason: String?,
    id: String?,
) = ApiFailure.Conflict(
    ErrorBody(
        ErrorCode.Conflict,
        "Für diesen Tag gibt es schon eine Wiegung.",
        ErrorDetails(id, reason),
    ),
)

internal fun bike(
    id: String,
    minutes: Int = 45,
    on: String = "2026-12-08",
) = BikeSession(id, "app-$id", CalendarDate(on), null, minutes, 20.0, null, STAMP, STAMP)

internal fun swim(
    id: String,
    on: String = "2026-12-08",
) = SwimSession(id, "app-$id", CalendarDate(on), null, 40, 1500, 25, null, STAMP, STAMP)

private const val STAMP = "2026-12-08T10:00:00Z"

internal fun weighIn(
    id: String,
    on: String,
    kg: Double,
) = Bodyweight(id, CalendarDate(on), kg, null, "2026-12-08T07:00:00Z")

internal fun trend(
    points: List<TrendPoint> = listOf(TrendPoint("w1", CalendarDate("2026-12-01"), 82.4, null)),
    latest: TrendPoint? = points.lastOrNull(),
) = TrendResponse(
    from = CalendarDate("2026-06-09"),
    to = CalendarDate("2026-12-08"),
    points = points,
    latest = latest,
    deltaKg = -0.27,
    windowDeltaKg = -1.26,
    slopeKgPerWeek = -0.137,
)
