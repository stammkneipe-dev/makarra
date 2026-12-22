package dev.stammkneipe.makarra.data

import dev.stammkneipe.makarra.model.BikeSession
import dev.stammkneipe.makarra.model.Bodyweight
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.EnduranceBlock
import dev.stammkneipe.makarra.model.EnduranceDiscipline
import dev.stammkneipe.makarra.model.EndurancePlan
import dev.stammkneipe.makarra.model.EnduranceRecipe
import dev.stammkneipe.makarra.model.EnduranceStep
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.NewBikeSession
import dev.stammkneipe.makarra.model.NewStrengthSession
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.PlanStatus
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.TemplateWeights

/** Server rows for the tests. Values are arbitrary; tests compare what went in with what comes out. */
internal object Rows {
    fun exercise(
        id: String,
        name: String = "Bench Press",
    ) = Exercise(
        id = id,
        userId = null,
        name = name,
        muscleGroup = "chest",
        kind = ExerciseKind.Strength,
        videoUrl = null,
        nameDe = null,
        instructions = emptyList(),
        instructionsDe = emptyList(),
        displayName = name,
        displayInstructions = emptyList(),
        imageCount = 0,
        createdAt = "2026-01-01T00:00:00Z",
        muscles = emptyList(),
        equipment = null,
        notes = null,
        archivedAt = null,
        measure = ExerciseMeasure.Reps,
    )

    fun strength(
        id: String,
        clientRequestId: String = "app-$id",
    ) = StrengthSession(
        id = id,
        clientRequestId = clientRequestId,
        performedOn = CalendarDate("2026-12-07"),
        notes = null,
        exercises = emptyList(),
        createdAt = "2026-12-07T10:00:00Z",
        updatedAt = "2026-12-07T10:00:00Z",
    )

    fun session(id: String): Session = Session.Strength(strength(id))

    fun set(id: String) = SetEntry(id, 1, 8, 82.5, null, null, null, false)

    fun bike(id: String) =
        BikeSession(
            id = id,
            clientRequestId = null,
            performedOn = CalendarDate("2026-12-06"),
            notes = null,
            durationMin = 45,
            distanceKm = 18.2,
            kcal = 420,
            createdAt = "2026-12-06T08:00:00Z",
            updatedAt = "2026-12-06T08:00:00Z",
        )

    fun plan(
        id: String,
        status: PlanStatus = PlanStatus.Planned,
    ) = Plan(
        id = id,
        clientRequestId = null,
        plannedOn = CalendarDate("2026-12-09"),
        title = "Push",
        notes = null,
        status = status,
        sessionId = null,
        exercises = emptyList(),
        createdAt = "2026-12-01T00:00:00Z",
        updatedAt = "2026-12-01T00:00:00Z",
    )

    fun template(id: String) =
        Template(
            id = id,
            clientRequestId = null,
            title = "Push",
            notes = null,
            weekdays = listOf(1, 4),
            weights = TemplateWeights.Progressive,
            paused = false,
            exercises = emptyList(),
            createdAt = "2026-12-01T00:00:00Z",
            updatedAt = "2026-12-01T00:00:00Z",
        )

    fun profile(name: String) = Profile(name, heightCm = 180, weeklyStrengthTarget = 3, latestBodyweight = null)

    fun endurancePlan(id: String) =
        EndurancePlan(
            id = id,
            plannedOn = CalendarDate("2026-12-09"),
            title = "Lauf",
            discipline = EnduranceDiscipline.Run,
            recipeVersion = 1,
            recipe =
                EnduranceRecipe(
                    version = 1,
                    discipline = EnduranceDiscipline.Run,
                    blocks = listOf(EnduranceBlock(1, listOf(EnduranceStep(role = "work", durationS = 600)))),
                ),
            revision = 1,
            createdAt = "2026-12-08T00:00:00Z",
            updatedAt = "2026-12-08T00:00:00Z",
        )

    fun bodyweight(id: String) = Bodyweight(id, CalendarDate("2026-12-08"), 82.4, null, "2026-12-08T07:00:00Z")

    val sessions: List<Session> = listOf(Session.Strength(strength("s1")), Session.Bike(bike("b1")))

    fun newStrength(clientRequestId: String) =
        NewStrengthSession(clientRequestId, CalendarDate("2026-12-08"), notes = null, exercises = emptyList())

    fun newBike(clientRequestId: String) =
        NewBikeSession(clientRequestId, CalendarDate("2026-12-08"), null, durationMin = 30, distanceKm = 10.0, null)
}
