package dev.stammkneipe.makarra.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * A value a PATCH sends for a field the server can also clear: `Cleared(null)` sends JSON null, a null
 * `Cleared?` leaves the key out.
 */
@Serializable
data class Cleared<out T>(
    val value: T,
)

/**
 * `PATCH /api/sets/{id}` of a logged set with only the fields that changed. A null field is left out and the
 * server keeps the stored value (`mergeSet` in `src/routes/sets.ts`); [level], [rpe] and [rir] can also be
 * cleared through [Cleared]. Omitted [warmup] keeps the stored role. Serializable for the outbox only; the
 * wire body is built in `:core:network`.
 */
@Serializable
data class SetPatch(
    val reps: Int? = null,
    val weightKg: Double? = null,
    val durationS: Int? = null,
    val level: Cleared<Int?>? = null,
    val setType: SetType? = null,
    val rpe: Cleared<Double?>? = null,
    val rir: Cleared<Int?>? = null,
    val warmup: Boolean? = null,
) {
    /** Nothing to send. */
    val isEmpty: Boolean
        get() = this == SetPatch()
}

/** One entry of `exercise_order`: every entry of the session once, with its superset number in the new order. */
@Serializable
data class EntryOrder(
    val id: String,
    val superset: Int?,
)

/** One `PATCH /api/sessions/{id}` of a logged strength workout, like iOS `WorkoutChange`: one field per request. */
@Serializable
sealed interface SessionChange {
    @Serializable
    @SerialName("performed_on")
    data class PerformedOn(
        val date: CalendarDate,
    ) : SessionChange

    /** Null clears the notes. */
    @Serializable
    @SerialName("notes")
    data class Notes(
        val notes: String?,
    ) : SessionChange

    /** Issue #92: the new order of every entry, superset numbers included. */
    @Serializable
    @SerialName("order")
    data class Order(
        val entries: List<EntryOrder>,
    ) : SessionChange
}

/** One exercise as ordering and supersets see it: its superset number, and whether it is cardio. */
data class FlowEntry(
    val superset: Int?,
    val cardio: Boolean,
)

/** A new order as old indexes, and the superset numbers in that new order (iOS `ExerciseOrder.Reordered`). */
data class Reordering(
    val order: List<Int>,
    val supersets: List<Int?>,
)

/**
 * Ordering and superset links of any exercise list outside the live workout (a logged workout, a template),
 * with the live workout's rules: `ExerciseOrder` and `SupersetLinks` in `ios/Shared/WorkoutFlow.swift`. A
 * superset moves as one block; a cardio exercise never joins one; a group has at most four members.
 */
object ExerciseBlocks {
    private val letters = listOf("A", "B", "C", "D")

    /** Where [index] goes for [move], or null when it cannot move that way. */
    fun moved(
        entries: List<FlowEntry>,
        index: Int,
        move: ExerciseMove,
    ): Reordering? = ExerciseOrder.moved(standIns(entries), index, move)?.let { Reordering(it.order, it.supersets) }

    /** The numbers after joining [index] with the next entry; null when the link is refused or there is none. */
    fun linked(
        entries: List<FlowEntry>,
        index: Int,
    ): List<Int?>? {
        if (index !in entries.indices) return null
        val draft = draftOf(entries)
        val joined = LiveEdits.linkWithNext(draft, draft.exercises[index].id)
        return joined.exercises.map { it.superset }.takeIf { joined != draft }
    }

    /** The numbers after every member of [index]'s group left it. */
    fun unlinked(
        entries: List<FlowEntry>,
        index: Int,
    ): List<Int?> {
        if (index !in entries.indices) return entries.map { it.superset }
        val draft = draftOf(entries)
        return LiveEdits.unlink(draft, draft.exercises[index].id).exercises.map { it.superset }
    }

    /** "A" … "D" for a member of a superset, null for a plain entry or a lone number. */
    fun letter(
        entries: List<FlowEntry>,
        index: Int,
    ): String? {
        val block = DefaultWatchFlow.blocks(standIns(entries)).firstOrNull { index in it } ?: return null
        return if (block.size > 1) letters.getOrNull(block.indexOf(index)) else null
    }

    /** The live workout's rules read only kind and superset number; the stand-ins carry nothing else. */
    private fun standIns(entries: List<FlowEntry>): List<DraftExercise> =
        entries.mapIndexed { index, entry ->
            DraftExercise(
                id = LocalId(index.toString()),
                exerciseId = "",
                name = "",
                kind = if (entry.cardio) ExerciseKind.Cardio else ExerciseKind.Strength,
                measure = ExerciseMeasure.Reps,
                notes = null,
                sets = emptyList(),
                superset = entry.superset,
            )
        }

    private fun draftOf(entries: List<FlowEntry>): WorkoutDraft =
        WorkoutDraft(
            clientRequestId = "",
            planId = null,
            title = "",
            performedOn = CalendarDate("2000-01-01"),
            exercises = standIns(entries),
            rest = RestState.Idle,
            startedAt = null,
            recorder = HealthRecorder.Off,
            stopwatch = null,
        )
}

/** A time exercise (ADR-016): its sets hold seconds. */
val SessionExercise.isTimed: Boolean
    get() = exerciseMeasure == ExerciseMeasure.Time

/** A cardio entry: its sets are intervals with a duration, and it is not a time exercise. */
val SessionExercise.isCardio: Boolean
    get() = !isTimed && (sets + warmupSets).any { it.durationS != null }

/** The ordering view of a logged workout's entries. */
fun List<SessionExercise>.flowEntries(): List<FlowEntry> = map { FlowEntry(it.superset, it.isCardio) }

/** [this] with [patch] applied the way the server merges it; the role moves through [StrengthSession.withSet]. */
fun SetEntry.patched(patch: SetPatch): SetEntry =
    copy(
        reps = patch.reps ?: reps,
        weightKg = patch.weightKg ?: weightKg,
        durationS = patch.durationS ?: durationS,
        level = patch.level?.value ?: level.takeIf { patch.level == null },
        setType = patch.setType ?: setType,
        rpe = patch.rpe?.value ?: rpe.takeIf { patch.rpe == null },
        rir = patch.rir?.value ?: rir.takeIf { patch.rir == null },
        warmup = patch.warmup ?: warmup,
    )

/**
 * The session with [patch] applied to set [setId] where it is stored. A set whose role changes moves to the
 * end of the other list, like the server's renumbering. An unknown id changes nothing.
 */
fun StrengthSession.withSet(
    setId: String,
    patch: SetPatch,
): StrengthSession =
    copy(
        exercises =
            exercises.map { entry ->
                val current = (entry.warmupSets + entry.sets).firstOrNull { it.id == setId }
                if (current == null) {
                    entry
                } else {
                    val next = current.patched(patch)
                    val warmups = entry.warmupSets.filterNot { it.id == setId }
                    val work = entry.sets.filterNot { it.id == setId }
                    when {
                        next.warmup == current.warmup ->
                            entry.copy(
                                warmupSets = entry.warmupSets.map { if (it.id == setId) next else it },
                                sets = entry.sets.map { if (it.id == setId) next else it },
                            )
                        next.warmup -> entry.copy(warmupSets = (warmups + next).numbered(), sets = work.numbered())
                        else -> entry.copy(warmupSets = warmups.numbered(), sets = (work + next).numbered())
                    }
                }
            },
    )

fun StrengthSession.withoutSet(setId: String): StrengthSession =
    copy(
        exercises =
            exercises.map { entry ->
                entry.copy(
                    warmupSets = entry.warmupSets.filterNot { it.id == setId }.numbered(),
                    sets = entry.sets.filterNot { it.id == setId }.numbered(),
                )
            },
    )

fun StrengthSession.withoutEntry(entryId: String): StrengthSession =
    copy(exercises = exercises.filterNot { it.id == entryId }.mapIndexed { i, entry -> entry.copy(position = i + 1) })

/** The session after [change]; an order that does not list every entry once changes nothing, like the server. */
fun StrengthSession.changed(change: SessionChange): StrengthSession =
    when (change) {
        is SessionChange.PerformedOn -> copy(performedOn = change.date)
        is SessionChange.Notes -> copy(notes = change.notes)
        is SessionChange.Order -> {
            val byId = exercises.associateBy { it.id }
            val ordered = change.entries.mapNotNull { order -> byId[order.id]?.copy(superset = order.superset) }
            val complete = ordered.size == exercises.size && ordered.map { it.id }.toSet().size == ordered.size
            if (complete) copy(exercises = ordered.mapIndexed { i, entry -> entry.copy(position = i + 1) }) else this
        }
    }

/** Every entry once in its new order with its new number, for [SessionChange.Order]. */
fun List<SessionExercise>.orderOf(reordering: Reordering): List<EntryOrder> =
    reordering.order.mapIndexed { position, index -> EntryOrder(this[index].id, reordering.supersets[position]) }

/** The entries in their current order with [numbers] as superset numbers, for a link or unlink. */
fun List<SessionExercise>.orderWith(numbers: List<Int?>): List<EntryOrder> {
    val entries = this
    return entries.mapIndexed { i, entry -> EntryOrder(entry.id, numbers[i]) }
}

private fun List<SetEntry>.numbered(): List<SetEntry> = mapIndexed { i, set -> set.copy(setNumber = i + 1) }
