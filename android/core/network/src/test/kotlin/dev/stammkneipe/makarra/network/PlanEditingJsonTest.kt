package dev.stammkneipe.makarra.network

import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ErrorBodySerializer
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanEditing
import dev.stammkneipe.makarra.model.PlanOrigin
import dev.stammkneipe.makarra.model.PlanSeriesApplyRequest
import dev.stammkneipe.makarra.model.PlanSeriesPreviewRequest
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.SeriesApplied
import dev.stammkneipe.makarra.model.SeriesChange
import dev.stammkneipe.makarra.model.SeriesPreview
import dev.stammkneipe.makarra.model.SeriesSource
import dev.stammkneipe.makarra.model.SeriesSummary
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

/**
 * The plan-editing contract decoded from the Worker's own JSON shapes (its OpenAPI schemas and the
 * examples in `makarra-plan-api.md`): dates, the nested origin, the tagged series source and change,
 * the skip entries, and the error body with its reason.
 */
class PlanEditingJsonTest {
    private val json = MakarraJson

    @Test
    fun aProgramPlanDecodesItsOriginAndDates() {
        val plan =
            json.decodeFromString(
                Plan.serializer(),
                """
                {"id":"p1","client_request_id":null,"planned_on":"2026-12-16","title":"Ganzkörper B",
                 "notes":null,"status":"planned","session_id":null,
                 "created_at":"2026-12-01T00:00:00Z","updated_at":"2026-12-16T10:00:00Z",
                 "program_run_id":"r1","program_session":2,"exercises":[],
                 "origin":{"kind":"program","program_run_id":"r1","origin_on":"2026-12-16","origin_weekday":3,"moved":false},
                 "started_at":"2026-12-16T17:00:00Z","cancelled_at":null,"edited_at":null}
                """.trimIndent(),
            )

        assertEquals(CalendarDate("2026-12-16"), plan.plannedOn)
        val origin = assertIs<PlanOrigin.Program>(plan.origin)
        assertEquals("r1", origin.programRunId)
        assertEquals(CalendarDate("2026-12-16"), origin.originOn)
        assertEquals(3, origin.originWeekday)
        assertEquals("2026-12-16T17:00:00Z", plan.startedAt)
        assertNull(plan.cancelledAt)
    }

    @Test
    fun aMovedRoutinePlanKeepsItsOriginDay() {
        val plan =
            json.decodeFromString(
                Plan.serializer(),
                """
                {"id":"p2","client_request_id":null,"planned_on":"2026-12-18","title":"Beine B",
                 "notes":null,"status":"planned","session_id":null,
                 "created_at":"2026-12-01T00:00:00Z","updated_at":"2026-12-17T10:00:00Z","exercises":[],
                 "origin":{"kind":"routine","template_id":"t1","origin_on":"2026-12-17","origin_weekday":4,"moved":true},
                 "edited_at":"2026-12-17T10:00:00Z"}
                """.trimIndent(),
            )

        val origin = assertIs<PlanOrigin.Routine>(plan.origin)
        assertEquals("t1", origin.templateId)
        assertEquals(CalendarDate("2026-12-17"), origin.originOn)
        assertTrue(origin.moved)
        assertEquals("2026-12-17T10:00:00Z", plan.editedAt)
        assertNull(plan.startedAt)
    }

    @Test
    fun aManualOriginHasNoSeriesId() {
        val plan =
            json.decodeFromString(
                Plan.serializer(),
                """
                {"id":"p3","client_request_id":null,"planned_on":"2026-12-20","title":"Frei",
                 "notes":null,"status":"planned","session_id":null,
                 "created_at":"2026-12-01T00:00:00Z","updated_at":"2026-12-01T00:00:00Z","exercises":[],
                 "origin":{"kind":"manual","origin_on":"2026-12-20","origin_weekday":7,"moved":false}}
                """.trimIndent(),
            )

        assertIs<PlanOrigin.Manual>(plan.origin)
    }

    @Test
    fun anOlderPlanWithoutOriginStillDecodes() {
        val plan =
            json.decodeFromString(
                Plan.serializer(),
                """
                {"id":"p4","client_request_id":null,"planned_on":"2026-12-20","title":"Alt",
                 "notes":null,"status":"planned","session_id":null,
                 "created_at":"2026-12-01T00:00:00Z","updated_at":"2026-12-01T00:00:00Z","exercises":[]}
                """.trimIndent(),
            )

        assertNull(plan.origin)
        assertNull(plan.startedAt)
    }

    @Test
    fun theCapabilityAnswerCarriesWeekScope() {
        val body =
            json.parseToJsonElement(
                """
                {"plan_editing":{"version":1,"start":true,"cancel":true,"move":true,"edit_exercises":true,
                 "series_preview":true,"series_apply":true,"revision":"updated_at","week_scope":true}}
                """.trimIndent(),
            )
        val answer = json.decodeFromJsonElement(PlanEditing.serializer(), body.jsonObject.getValue("plan_editing"))

        assertTrue(answer.weekScope)
        assertEquals("updated_at", answer.revision)
    }

    @Test
    fun aPreviewDecodesTheSourceViewTheEchoedExercisesAndTheSkipEntry() {
        val preview =
            json.decodeFromString(
                SeriesPreview.serializer(),
                """
                {"source":{"kind":"program","id":"r1","title":"GZCLP"},
                 "change":{"kind":"exercises","plan_id":"p1","exercises":[{"exercise_id":"bench-press",
                   "notes":null,"superset":null,"warmup_sets":[],
                   "sets":[{"set_number":1,"reps":8,"weight_kg":60.0,"rest_seconds":120,
                            "duration_s":null,"distance_m":null,"level":null,"warmup":false}]}]},
                 "week_start":"2026-12-14","skip_plan_ids":["p7"],
                 "revision":"9f2c","today":"2026-12-14",
                 "entries":[
                   {"plan_id":"p1","action":"skip","reason":"explicit","from_on":"2026-12-18","to_on":"2026-12-18",
                    "from_weekday":5,"to_weekday":5,"title":"Ganzkörper A","program_session":2},
                   {"plan_id":"p2","action":"keep","reason":"started","from_on":"2026-12-16","to_on":"2026-12-16",
                    "from_weekday":3,"to_weekday":3,"title":"Ganzkörper B","program_session":3}
                 ],
                 "creates":[{"planned_on":"2026-12-17","origin_weekday":4,"title":"Ganzkörper A","program_session":4}],
                 "conflicts":[{"plan_id":"p1","reason":"target_occupied","target_on":"2026-12-15","occupied_by":"p9"}],
                 "summary":{"move":0,"edit":0,"skip":1,"keep":1,"create":1,"conflicts":1}}
                """.trimIndent(),
            )

        assertEquals("r1", preview.source.id)
        assertEquals("GZCLP", preview.source.title)
        assertEquals(CalendarDate("2026-12-14"), preview.weekStart)
        assertEquals(listOf("p7"), preview.skipPlanIds)
        val change = assertIs<SeriesChange.Exercises>(preview.change)
        assertEquals("p1", change.planId)
        val exercise = change.exercises.single()
        val set = exercise.sets.single()
        assertEquals(8, set.reps)
        assertEquals(60.0, set.weightKg)
        assertTrue(preview.entries.first().skips)
        assertEquals(1, preview.summary?.skip)
        assertTrue(preview.blocked)
    }

    @Test
    fun anAppliedChangeWithASkipDecodes() {
        val applied =
            json.decodeFromString(
                SeriesApplied.serializer(),
                """
                {"source":{"kind":"routine","id":"t1","title":"Ganzkörper A/B"},
                 "change":{"kind":"weekdays","weekdays":[2,4]},
                 "revision":"rev","moved":[],"edited":[],"skipped":[{"plan_id":"p7"}],
                 "kept":[{"plan_id":"p8","reason":"started"}],
                 "created":[{"plan_id":"p9","planned_on":"2026-12-17"}],
                 "source_updated_at":"2026-12-14T18:00:00Z","plans":[]}
                """.trimIndent(),
            )

        assertEquals(listOf("p7"), applied.skipped.map { it.planId })
        assertEquals(listOf("p8"), applied.kept.map { it.planId })
        assertEquals(CalendarDate("2026-12-17"), applied.created.single().plannedOn)
    }

    @Test
    fun anErrorBodyDecodesItsReason() {
        val error =
            json.decodeFromString(
                ErrorBodySerializer,
                """
                {"error":{"code":"conflict","message":"The unit was started on another device. Reload it.",
                 "details":{"id":"p1","reason":"started"}}}
                """.trimIndent(),
            )

        assertEquals("started", error.details?.reason)
        assertEquals("p1", error.details?.id)
    }

    @Test
    fun aWeekRequestEncodesWeekStartAndSkipsAndOmitsThemOtherwise() {
        val week =
            json
                .encodeToString(
                    PlanSeriesPreviewRequest.serializer(),
                    PlanSeriesPreviewRequest(
                        SeriesSource.Program("r1"),
                        SeriesChange.Weekdays(listOf(2, 4)),
                        weekStart = CalendarDate("2026-12-14"),
                        skipPlanIds = listOf("p7"),
                    ),
                ).let(Json::parseToJsonElement)
                .jsonObject
        assertEquals("2026-12-14", week["week_start"]?.jsonPrimitive?.content)
        assertEquals("""["p7"]""", week["skip_plan_ids"].toString())

        val permanent =
            json
                .encodeToString(
                    PlanSeriesPreviewRequest.serializer(),
                    PlanSeriesPreviewRequest(SeriesSource.Routine("t1"), SeriesChange.Weekdays(listOf(2))),
                ).let(Json::parseToJsonElement)
                .jsonObject
        assertTrue("week_start" !in permanent)
        assertTrue("skip_plan_ids" !in permanent)
    }

    @Test
    fun anApplyRequestKeepsThePreviewFieldsBesideTheRevision() {
        val body =
            PlanSeriesApplyRequest(
                PlanSeriesPreviewRequest(
                    SeriesSource.Routine("t1"),
                    SeriesChange.Weekdays(listOf(2)),
                    weekStart = CalendarDate("2026-12-14"),
                ),
                "rev",
            )
        assertEquals("rev", body.revision)
        assertEquals(CalendarDate("2026-12-14"), body.preview.weekStart)
    }

    @Test
    fun aSummaryDefaultsEveryCount() {
        val summary = json.decodeFromString(SeriesSummary.serializer(), "{}")
        assertEquals(0, summary.move)
        assertEquals(0, summary.skip)
    }

    @Test
    fun aDonePlanStatusStillDecodes() {
        val plan =
            json.decodeFromString(
                Plan.serializer(),
                """
                {"id":"p5","client_request_id":null,"planned_on":"2026-12-10","title":"Alt",
                 "notes":null,"status":"done","session_id":"s1",
                 "created_at":"2026-12-01T00:00:00Z","updated_at":"2026-12-10T00:00:00Z","exercises":[]}
                """.trimIndent(),
            )
        assertEquals(PlanStatus.Done, plan.status)
    }
}
