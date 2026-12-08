package dev.stammkneipe.makarra.training

import dev.stammkneipe.makarra.model.DraftStore
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.WorkoutEffect
import java.time.Instant

/** A [DraftStore] in memory that counts its writes. Shared by several ViewModels to stand in for process death. */
class MemoryDraftStore(
    var draft: WorkoutDraft? = null,
) : DraftStore {
    var saves = 0

    override suspend fun load(): WorkoutDraft? = draft

    override suspend fun save(draft: WorkoutDraft?) {
        saves += 1
        this.draft = draft
    }
}

/** Records every effect with the draft it came with. */
class RecordingEffects : EffectHandler {
    val seen = mutableListOf<Pair<WorkoutEffect, WorkoutDraft?>>()

    val effects: List<WorkoutEffect>
        get() = seen.map { it.first }

    override fun handle(
        effect: WorkoutEffect,
        draft: WorkoutDraft?,
    ) {
        seen += effect to draft
    }
}

/** A clock tests move by hand. */
class TestClock(
    var now: Instant = Instant.parse("2026-12-08T18:00:00Z"),
) : () -> Instant {
    override fun invoke(): Instant = now

    fun advance(seconds: Long) {
        now = now.plusSeconds(seconds)
    }
}

fun exercise(
    id: String = "bench",
    kind: ExerciseKind = ExerciseKind.Strength,
    measure: ExerciseMeasure = ExerciseMeasure.Reps,
) = Exercise(
    id = id,
    userId = null,
    name = id,
    muscleGroup = "chest",
    kind = kind,
    videoUrl = null,
    nameDe = null,
    instructions = emptyList(),
    instructionsDe = emptyList(),
    displayName = id,
    displayInstructions = emptyList(),
    imageCount = 0,
    createdAt = "2026-01-01T00:00:00Z",
    muscles = emptyList(),
    equipment = null,
    notes = null,
    archivedAt = null,
    measure = measure,
)
