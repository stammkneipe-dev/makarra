package dev.stammkneipe.makarra.network

import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.CodeRedemption
import dev.stammkneipe.makarra.model.Entitlement
import dev.stammkneipe.makarra.model.ErrorBody
import dev.stammkneipe.makarra.model.ErrorCode
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.NewSessionExercise
import dev.stammkneipe.makarra.model.NewSet
import dev.stammkneipe.makarra.model.PersonalBest
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.Progression
import dev.stammkneipe.makarra.model.ProgressionRule
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SetType
import dev.stammkneipe.makarra.model.Tier
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException
import kotlinx.serialization.json.Json
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertIs
import kotlin.test.assertNull

/** #148 acceptance: decode the openapi.json shape, check the fields, encode back to the same JSON. */
class SerializationRoundTripTest {
    @Test
    fun strengthSession() {
        val session = assertIs<Session.Strength>(roundTrip(Session.serializer(), Fixtures.strengthSession))
        assertEquals(CalendarDate("2026-12-07"), session.performedOn)
        assertEquals("app-1", session.clientRequestId)
        val entry = session.session.exercises.single()
        assertEquals(40.0, entry.warmupSets.single().weightKg)
        assertEquals(true, entry.warmupSets.single().warmup)
        assertEquals(80.5, entry.sets.single().weightKg)
        assertEquals(SetType.Failure, entry.sets.single().setType)
        assertEquals(9.5, entry.sets.single().rpe)
        assertEquals(1, entry.sets.single().rir)
        assertEquals(SetType.Normal, entry.warmupSets.single().setType)
        assertNull(entry.warmupSets.single().rpe)
    }

    @Test
    fun bikeSession() {
        val session = assertIs<Session.Bike>(roundTrip(Session.serializer(), Fixtures.bikeSession))
        assertNull(session.clientRequestId)
        assertEquals(45, session.session.durationMin)
        assertEquals(18.2, session.session.distanceKm)
    }

    @Test
    fun swimSession() {
        val session = assertIs<Session.Swim>(roundTrip(Session.serializer(), Fixtures.swimSession))
        assertEquals(1500, session.session.distanceM)
        assertEquals(25, session.session.poolLengthM)
        assertNull(session.session.kcal)
    }

    @Test
    fun plan() {
        val plan = roundTrip(Plan.serializer(), Fixtures.plan)
        assertEquals(PlanStatus.Planned, plan.status)
        assertEquals(CalendarDate("2026-12-09"), plan.plannedOn)
        assertEquals("r1", plan.programRunId)
        assertEquals(ExerciseMeasure.Time, plan.exercises.single().exerciseMeasure)
        assertEquals(
            45,
            plan.exercises
                .single()
                .sets
                .single()
                .durationS,
        )
    }

    @Test
    fun entitlementOfTierNone() {
        assertEquals(Entitlement.None, roundTrip(Entitlement.serializer(), """{"tier":"none"}"""))
    }

    @Test
    fun paidEntitlement() {
        val json = """{"tier":"plus","proof":"jws","expires_at":"2027-01-01T00:00:00Z","ory_id":"ory-1"}"""
        assertEquals(
            Entitlement.Paid(Tier.Plus, "jws", "2027-01-01T00:00:00Z", "ory-1"),
            roundTrip(Entitlement.serializer(), json),
        )
    }

    /** #148 edge case: a paid tier without `proof` fails that object, not the process. */
    @Test
    fun paidTierWithoutProofFailsTheObject() {
        assertFailsWith<SerializationException> {
            MakarraJson.decodeFromString(Entitlement.serializer(), """{"tier":"vip"}""")
        }
    }

    @Test
    fun strengthSessionWithoutClientRequestId() {
        val json = Fixtures.strengthSession.replace("\"client_request_id\":\"app-1\",", "")
        assertNull(MakarraJson.decodeFromString(Session.serializer(), json).clientRequestId)
    }

    @Test
    fun programRunWithProgressionRule() {
        val run = roundTrip(ProgramRun.serializer(), Fixtures.programRun())
        assertEquals(ProgressionRule.Linear(2.5, 3, 10.0), run.exercises.single().progression)
        assertEquals(CalendarDate("2026-11-30"), run.startedOn)
    }

    /** OpenAPI ProgressionRule: "Unknown kinds may appear later." The program stays readable. */
    @Test
    fun unknownProgressionRuleReadsAsNone() {
        val json = Fixtures.programRun().replace(""""kind":"linear"""", """"kind":"wave"""")
        val run = MakarraJson.decodeFromString(ProgramRun.serializer(), json)
        assertEquals(ProgressionRule.None, run.exercises.single().progression)
    }

    @Test
    fun progressionSuggestionIsTaggedByKind() {
        val json = """{"kind":"add_reps","weight_kg":60.0,"targets":[{"set_number":1,"reps":9}]}"""
        val suggestion = assertIs<Progression.AddReps>(roundTrip(Progression.serializer(), json))
        assertEquals(9, suggestion.targets.single().reps)
    }

    @Test
    fun codeRedemptionIsTaggedByKind() {
        val json = """{"kind":"program","program_id":"gzclp","title":"GZCLP","label":"Gift"}"""
        assertEquals(
            CodeRedemption.Program("gzclp", "GZCLP", "Gift"),
            roundTrip(CodeRedemption.serializer(), json),
        )
    }

    @Test
    fun errorBodySitsUnderError() {
        val json = Fixtures.error("conflict", "taken", """{"id":"b1","reason":"measured_on_taken","issues":[]}""")
        val body = roundTrip(ErrorBody.serializer(), json)
        assertEquals(ErrorCode.Conflict, body.code)
        assertEquals("b1", body.details?.id)
        assertEquals("measured_on_taken", body.details?.reason)
    }

    @Test
    fun personalBestLiftsEpleyOutOfItsSnapshot() {
        val snapshot =
            """"weight_kg":100.0,"reps":3,"duration_s":null,""" +
                """"performed_on":"2026-12-01","session_id":"s","set_number":2"""
        val json =
            """{"exercise_id":"bench","best_weight":{$snapshot},"best_reps":null,""" +
                """"best_epley":{$snapshot,"epley_1rm":110.0},"best_duration":null}"""
        val best = roundTrip(PersonalBest.serializer(), json)
        assertEquals(110.0, best.bestEpley1Rm)
        assertEquals(100.0, best.bestEpley?.weightKg)
    }

    /** The server's set body is strict: no `warmup`, no null `duration_s`; the array carries the role. */
    @Test
    fun newSetsCarryTheirRoleInTheArray() {
        val json =
            """{"exercise_id":"bench","notes":null,"superset":null,""" +
                """"warmup_sets":[{"reps":5,"weight_kg":40.0,"distance_m":null,"level":null}],""" +
                """"sets":[{"reps":1,"weight_kg":0.0,"duration_s":45,"distance_m":null,"level":null,""" +
                """"set_type":"rest_pause","rpe":8.5,"rir":2}]}"""
        val entry = roundTrip(NewSessionExercise.serializer(), json)
        assertEquals(listOf(NewSet(5, 40.0, null, null, null, warmup = true)), entry.warmupSets)
        assertEquals(
            listOf(NewSet(1, 0.0, 45, null, null, warmup = false, setType = SetType.RestPause, rpe = 8.5, rir = 2)),
            entry.sets,
        )
    }

    private fun <T> roundTrip(
        serializer: KSerializer<T>,
        json: String,
    ): T {
        val value = MakarraJson.decodeFromString(serializer, json)
        assertEquals(Json.parseToJsonElement(json), MakarraJson.encodeToJsonElement(serializer, value))
        return value
    }
}
