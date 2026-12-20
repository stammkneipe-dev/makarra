package dev.stammkneipe.makarra.network

import dev.stammkneipe.makarra.model.BikeSession
import dev.stammkneipe.makarra.model.Bodyweight
import dev.stammkneipe.makarra.model.ErrorBody
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.model.Measurement
import dev.stammkneipe.makarra.model.MeasurementTrend
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.ReadyWorkout
import dev.stammkneipe.makarra.model.ReadyWorkoutExercise
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.SwimSession
import dev.stammkneipe.makarra.model.Template
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import java.io.File
import kotlin.test.Test
import kotlin.test.assertTrue

/**
 * PLAN.md section 6: the app's view of `openapi.json` at the repo root. Fails when the contract drops a
 * route the client calls or a required property of a type the app decodes. It does not start a server.
 */
class OpenApiLockTest {
    @Test
    fun everyRouteTheClientCallsExists() {
        val missing =
            ROUTES.flatMap { (path, methods) ->
                val operations = paths[path]?.jsonObject
                methods.filter { operations?.containsKey(it) != true }.map { "${it.uppercase()} $path" }
            }
        assertTrue(missing.isEmpty(), "openapi.json lost routes MakarraApi calls: $missing")
    }

    @Test
    fun requiredPropertiesTheAppDecodesStayRequired() {
        val lost =
            REQUIRED.flatMap { (schema, names) ->
                val required = requiredOf(schema)
                (names - required).map { "$schema.$it" }
            }
        assertTrue(lost.isEmpty(), "openapi.json no longer requires: $lost")
    }

    /** Ties the fixture above to the decoders: a field the app cannot do without must be in it. */
    @Test
    fun theFixtureCoversEveryFieldTheModelsRequire() {
        val decoders =
            mapOf(
                "StrengthSession" to StrengthSession.serializer().descriptor,
                "BikeSession" to BikeSession.serializer().descriptor,
                "SwimSession" to SwimSession.serializer().descriptor,
                "Exercise" to Exercise.serializer().descriptor,
                "SessionExercise" to SessionExercise.serializer().descriptor,
                "Set" to SetEntry.serializer().descriptor,
                "Gym" to Gym.serializer().descriptor,
                "Plan" to Plan.serializer().descriptor,
                "Template" to Template.serializer().descriptor,
                "Program" to Program.serializer().descriptor,
                "ReadyWorkout" to ReadyWorkout.serializer().descriptor,
                "ReadyWorkoutExercise" to ReadyWorkoutExercise.serializer().descriptor,
                "ProgramRun" to ProgramRun.serializer().descriptor,
                "Profile" to Profile.serializer().descriptor,
                "Bodyweight" to Bodyweight.serializer().descriptor,
                "Measurement" to Measurement.serializer().descriptor,
                "MeasurementTrendResponse" to MeasurementTrend.serializer().descriptor,
                "Error" to ErrorBody.serializer().descriptor,
                "Error.error" to ErrorBody.serializer().descriptor.getElementDescriptor(0),
            )
        val uncovered =
            decoders.flatMap { (schema, descriptor) ->
                (requiredElements(descriptor) - REQUIRED.getValue(schema)).map { "$schema.$it" }
            }
        assertTrue(uncovered.isEmpty(), "models require fields the lock does not check: $uncovered")
    }

    private fun requiredOf(schema: String): Set<String> {
        val name = schema.substringBefore('.')
        var node = schemas.getValue(name).jsonObject
        if (schema.contains('.')) {
            node =
                node
                    .getValue("properties")
                    .jsonObject
                    .getValue(schema.substringAfter('.'))
                    .jsonObject
        }
        return node["required"]
            ?.jsonArray
            ?.map { it.jsonPrimitive.content }
            .orEmpty()
            .toSet()
    }

    private fun requiredElements(descriptor: SerialDescriptor): Set<String> =
        (0 until descriptor.elementsCount)
            .filterNot { descriptor.isElementOptional(it) }
            .map { descriptor.getElementName(it) }
            .toSet()

    private companion object {
        // Gradle runs unit tests in the module directory, android/core/network.
        val spec: JsonObject =
            Json
                .parseToJsonElement(File("../../../openapi.json").readText())
                .jsonObject
        val paths: JsonObject = spec.getValue("paths").jsonObject
        val schemas: JsonObject =
            spec
                .getValue("components")
                .jsonObject
                .getValue("schemas")
                .jsonObject

        val ROUTES: Map<String, List<String>> =
            mapOf(
                "/api/profile" to listOf("get", "patch"),
                "/api/exercises" to listOf("get", "post"),
                "/api/exercises/{id}" to listOf("get", "patch"),
                "/api/exercises/{id}/similar" to listOf("get"),
                "/api/exercises/{id}/history" to listOf("get"),
                "/api/exercises/{id}/personal-best" to listOf("get"),
                "/api/exercises/{id}/progression" to listOf("get"),
                "/api/exercises/{id}/settings" to listOf("get", "put"),
                "/api/gyms" to listOf("get", "post"),
                "/api/ready-workouts" to listOf("get"),
                "/api/gyms/{id}" to listOf("get", "patch", "delete"),
                "/api/gyms/{id}/active" to listOf("put"),
                "/api/sessions" to listOf("get", "post"),
                "/api/sessions/{id}" to listOf("get", "patch", "delete"),
                "/api/sessions/{id}/exercises" to listOf("post"),
                "/api/sessions/{id}/template" to listOf("post"),
                "/api/session-exercises/{id}" to listOf("delete"),
                "/api/session-exercises/{id}/sets" to listOf("post"),
                "/api/sets/{id}" to listOf("patch", "delete"),
                "/api/plans" to listOf("get", "post"),
                "/api/plans/{id}" to listOf("patch", "delete"),
                "/api/templates" to listOf("get", "post"),
                "/api/templates/{id}" to listOf("patch", "delete"),
                "/api/programs" to listOf("get", "post"),
                "/api/programs/{id}" to listOf("get", "patch", "delete"),
                "/api/program-runs" to listOf("post"),
                "/api/program-runs/{id}" to listOf("patch"),
                "/api/program-runs/current" to listOf("get"),
                "/api/ready-workouts" to listOf("get"),
                "/api/ready-workouts/{id}/plan" to listOf("post"),
                "/api/program-runs/{id}/next-plan" to listOf("post"),
                "/api/bodyweight" to listOf("get", "post"),
                "/api/bodyweight/{id}" to listOf("patch", "delete"),
                "/api/bodyweight/trend" to listOf("get"),
                "/api/measurements" to listOf("get", "post"),
                "/api/measurements/{id}" to listOf("patch", "delete"),
                "/api/measurements/trend" to listOf("get"),
                "/api/stats/weeks" to listOf("get"),
                "/api/stats/progression" to listOf("get"),
                "/api/stats/muscles" to listOf("get"),
                "/api/tokens" to listOf("get"),
                "/api/tokens/{id}" to listOf("delete"),
                "/api/export" to listOf("get"),
                "/api/account" to listOf("delete"),
                "/api/entitlement" to listOf("get"),
                "/api/codes/redeem" to listOf("post"),
                "/auth/app/exchange" to listOf("post"),
            )

        private val SESSION_BASE = names("id type performed_on notes created_at updated_at")

        /** Copied from openapi.json `components.schemas.*.required`. */
        val REQUIRED: Map<String, Set<String>> =
            mapOf(
                "StrengthSession" to SESSION_BASE + "exercises",
                "BikeSession" to SESSION_BASE + "duration_min",
                "SwimSession" to SESSION_BASE + names("duration_min distance_m pool_length_m kcal"),
                "Exercise" to
                    names(
                        "id user_id name muscle_group kind video_url name_de instructions instructions_de " +
                            "image_count created_at muscles equipment notes archived_at measure display_name " +
                            "display_instructions",
                    ),
                "Gym" to names("id name equipment active created_at"),
                "SessionExercise" to
                    names(
                        "id exercise_id exercise_name exercise_name_de exercise_display_name position notes " +
                            "superset warmup_sets sets",
                    ),
                "Set" to names("id set_number reps weight_kg duration_s distance_m level warmup"),
                "Plan" to
                    names(
                        "id client_request_id planned_on title notes status session_id exercises " +
                            "created_at updated_at",
                    ),
                "Template" to
                    names("id client_request_id title notes weekdays weights paused exercises created_at updated_at"),
                "Program" to
                    names(
                        "id builtin client_request_id title description experience equipment sessions_per_week " +
                            "weeks deload_week deload_load_percent display_title display_description " +
                            "next_program_id workouts created_at updated_at",
                    ),
                "ReadyWorkout" to
                    names("id display_title display_description categories requires estimated_minutes exercises"),
                "ReadyWorkoutExercise" to
                    names("id exercise_id exercise_display_name sets reps rest_seconds duration_s"),
                "ProgramRun" to
                    names(
                        "id client_request_id program_id title status weekdays progressive sessions_per_week " +
                            "weeks deload_week sessions_done sessions_total started_on finished_on next workouts " +
                            "exercises summary created_at updated_at",
                    ),
                "Profile" to names("display_name height_cm weekly_strength_target latest_bodyweight"),
                "Bodyweight" to names("id measured_on weight_kg notes created_at"),
                "Measurement" to names("id measured_on kind value_cm notes created_at"),
                "MeasurementTrendResponse" to
                    names("kind from to points latest delta_cm window_delta_cm slope_cm_per_week"),
                "Error" to names("error"),
                "Error.error" to names("code message"),
            )

        private fun names(spaced: String): Set<String> = spaced.split(' ').toSet()
    }
}
