package dev.stammkneipe.makarra.network

import dev.stammkneipe.makarra.model.ApiTokenInfo
import dev.stammkneipe.makarra.model.Bodyweight
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.KnownElementsSerializer
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.ReadyWorkout
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.Template
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

// The list routes wrap their array in one key (openapi.json). Each list drops elements this build
// cannot read, so an unknown kind or type never fails the response.

@Serializable
internal data class ExerciseList(
    @Serializable(with = KnownElementsSerializer::class) val exercises: List<Exercise>,
)

@Serializable
internal data class SessionList(
    @Serializable(with = KnownElementsSerializer::class) val sessions: List<Session>,
)

@Serializable
internal data class PlanList(
    @Serializable(with = KnownElementsSerializer::class) val plans: List<Plan>,
)

@Serializable
internal data class TemplateList(
    @Serializable(with = KnownElementsSerializer::class) val templates: List<Template>,
)

@Serializable
internal data class ReadyWorkoutList(
    @SerialName("ready_workouts")
    @Serializable(with = KnownElementsSerializer::class)
    val readyWorkouts: List<ReadyWorkout>,
)

@Serializable
internal data class ProgramList(
    @Serializable(with = KnownElementsSerializer::class) val programs: List<Program>,
)

@Serializable
internal data class BodyweightList(
    @Serializable(with = KnownElementsSerializer::class) val entries: List<Bodyweight>,
)

@Serializable
internal data class TokenList(
    @Serializable(with = KnownElementsSerializer::class) val tokens: List<ApiTokenInfo>,
)

/** `GET /api/program-runs/current`: `{"run": null}` without an active run. */
@Serializable
internal data class CurrentRun(
    val run: ProgramRun? = null,
)
