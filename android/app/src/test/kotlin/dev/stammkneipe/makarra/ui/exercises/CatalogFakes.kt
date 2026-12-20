package dev.stammkneipe.makarra.ui.exercises

import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.ExercisePatch
import dev.stammkneipe.makarra.model.ExerciseSetting
import dev.stammkneipe.makarra.model.ExerciseSettings
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.OwnExerciseWrite
import java.lang.reflect.Proxy

/** Every route the catalog does not use fails the test. */
private val unexpected: MakarraApi =
    // SAFETY: the proxy is created for exactly the MakarraApi interface, so the cast cannot fail.
    Proxy.newProxyInstance(MakarraApi::class.java.classLoader, arrayOf(MakarraApi::class.java)) { _, method, _ ->
        throw AssertionError("unexpected API call ${method.name}")
    } as MakarraApi

/** The catalog routes, recorded in [calls]. Each reply may throw an `ApiFailure`. */
internal class CatalogFakeApi : MakarraApi by unexpected {
    val calls = mutableListOf<String>()
    val sentSettings = mutableListOf<List<ExerciseSetting>>()

    var exercisesReply: () -> List<Exercise> = { emptyList() }
    var createReply: (OwnExerciseWrite) -> Exercise = { throw AssertionError("createExercise") }
    var updateReply: (String, ExercisePatch) -> Exercise = { _, _ -> throw AssertionError("updateExercise") }
    var settingsReply: () -> List<ExerciseSetting> = { emptyList() }

    override suspend fun exercises(
        locale: String,
        includeArchived: Boolean,
        gym: String?,
    ): List<Exercise> {
        calls += "exercises"
        return exercisesReply()
    }

    override suspend fun createExercise(body: OwnExerciseWrite): Exercise {
        calls += "createExercise ${body.name}"
        return createReply(body)
    }

    override suspend fun updateExercise(
        id: String,
        patch: ExercisePatch,
    ): Exercise {
        calls += "updateExercise $id"
        return updateReply(id, patch)
    }

    override suspend fun exerciseSettings(exerciseId: String): ExerciseSettings {
        calls += "exerciseSettings $exerciseId"
        return ExerciseSettings(exerciseId, settingsReply(), null)
    }

    override suspend fun putExerciseSettings(
        exerciseId: String,
        settings: List<ExerciseSetting>,
    ): ExerciseSettings {
        calls += "putExerciseSettings $exerciseId"
        sentSettings += settings
        return ExerciseSettings(exerciseId, settings, "2026-12-08T10:00:00Z")
    }
}

internal fun exercise(
    id: String,
    displayName: String,
    userId: String? = null,
    archivedAt: String? = null,
    imageCount: Int = 0,
) = Exercise(
    id = id,
    userId = userId,
    name = displayName,
    muscleGroup = "legs",
    kind = ExerciseKind.Strength,
    videoUrl = null,
    nameDe = null,
    instructions = emptyList(),
    instructionsDe = emptyList(),
    displayName = displayName,
    displayInstructions = listOf("Hinsetzen.", "Drücken."),
    imageCount = imageCount,
    createdAt = "2026-01-01T00:00:00Z",
    muscles = emptyList(),
    equipment = null,
    notes = null,
    archivedAt = archivedAt,
    measure = ExerciseMeasure.Reps,
)
