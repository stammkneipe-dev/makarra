package dev.stammkneipe.makarra.ui.share

import androidx.compose.runtime.staticCompositionLocalOf
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ExerciseHistory
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.PersonalBest
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.WorkoutType
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.signedIn
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.format.DateTimeParseException
import java.time.temporal.IsoFields

/** Server default page of `GET /api/exercises/:id/history`; a full page means older sessions may exist. */
internal const val SHARE_HISTORY_LIMIT = 20
internal const val SHARE_TOP_LIMIT = 3
private const val WEEK_SESSION_LIMIT = 50
private const val DAYS_IN_WEEK = 7

/**
 * The numbers on a shared workout image, as iOS `WorkoutShareStats` (ADR-007). Built from the saved
 * session at once; [records] and [week] arrive after [ShareSource.load]. Gold is not part of Android.
 */
data class WorkoutShareStats(
    val date: CalendarDate,
    /** Weight times reps over every strength set, as iOS `ShareStats.volume`. */
    val volumeKg: Double,
    /** Every strength exercise in workout order, for the Minimal picker; cardio and holds are left out. */
    val exercises: List<TopExercise>,
    val top: List<TopExercise>,
    val records: List<Record> = emptyList(),
    val week: Week? = null,
) {
    data class TopExercise(
        val id: String,
        val name: String,
        val best: SetEntry,
    )

    /** A set that beats every earlier set of the exercise: more weight, or equal weight and more reps. */
    data class Record(
        val id: String,
        val name: String,
        val set: SetEntry,
        val previous: SetEntry,
        /** The history page was full, so older sessions were not compared. */
        val bounded: Boolean,
    )

    data class Day(
        val date: LocalDate,
        val strength: Boolean,
        /** After the workout's day: drawn faded, still to come. */
        val future: Boolean,
    )

    data class Week(
        val days: List<Day>,
        val done: Int,
        val target: Int?,
        /** True when the workout's week is this week ("diese Woche"), else "in KW n". */
        val current: Boolean,
        val isoWeek: Int,
    )

    /** The exercise Minimal shows: the picked one, else the one with the most volume. */
    fun featured(chosen: String?): TopExercise? = exercises.firstOrNull { it.id == chosen } ?: top.firstOrNull()

    companion object {
        fun of(session: StrengthSession): WorkoutShareStats =
            WorkoutShareStats(
                date = session.performedOn,
                volumeKg = session.exercises.flatMap(::strengthSets).sumOf { it.weightKg * it.reps },
                exercises = strengthExercises(session),
                top = topExercises(session),
            )
    }
}

/** Sets of strength exercises; cardio intervals and holds carry a duration instead of a load. */
internal fun strengthSets(exercise: SessionExercise): List<SetEntry> = exercise.sets.filter { it.durationS == null }

/** The heaviest set; on equal weight the one with more reps. */
internal fun heaviest(sets: List<SetEntry>): SetEntry? = sets.maxWithOrNull(setOrder)

private val setOrder = compareBy<SetEntry>({ it.weightKg }, { it.reps })

private fun strengthExercises(session: StrengthSession): List<WorkoutShareStats.TopExercise> =
    session.exercises.mapNotNull { exercise ->
        heaviest(strengthSets(exercise))?.let { best ->
            WorkoutShareStats.TopExercise(exercise.id, exercise.exerciseDisplayName, best)
        }
    }

/** The strength exercises with the most volume; equal volume keeps workout order. */
internal fun topExercises(
    session: StrengthSession,
    limit: Int = SHARE_TOP_LIMIT,
): List<WorkoutShareStats.TopExercise> =
    session.exercises
        .mapNotNull { exercise ->
            val sets = strengthSets(exercise)
            heaviest(sets)?.let { best ->
                sets.sumOf { it.weightKg * it.reps } to
                    WorkoutShareStats.TopExercise(exercise.id, exercise.exerciseDisplayName, best)
            }
        }.sortedByDescending { it.first }
        .take(limit)
        .map { it.second }

/**
 * Records as iOS `ShareStats.records`: the heaviest set must beat every earlier session in [histories]
 * (newest first, keyed by exercise id), and the server's all-time best in [allTimeBests] rejects a
 * record that an older session outside the page already reached. A first session has nothing to beat.
 */
internal fun shareRecords(
    session: StrengthSession,
    histories: Map<String, ExerciseHistory>,
    allTimeBests: Map<String, PersonalBest> = emptyMap(),
): List<WorkoutShareStats.Record> =
    session.exercises.mapNotNull { exercise ->
        val best = heaviest(strengthSets(exercise)) ?: return@mapNotNull null
        val entries = histories[exercise.exerciseId]?.entries ?: return@mapNotNull null
        val date = session.performedOn.iso
        val index = entries.indexOfFirst { it.sessionId == session.id }
        val earlier =
            when {
                index >= 0 -> entries.drop(index + 1).filter { it.performedOn.iso <= date }
                // Without the session's own position a same-day session cannot be ordered: no record.
                entries.any { it.performedOn.iso == date } -> return@mapNotNull null
                else -> entries.filter { it.performedOn.iso < date }
            }
        val previous = heaviest(earlier.flatMap { it.sets }) ?: return@mapNotNull null
        if (setOrder.compare(best, previous) <= 0) return@mapNotNull null
        val allTime = allTimeBests[exercise.exerciseId]?.bestWeight
        if (allTime != null) {
            val byWeight = allTime.weightKg.compareTo(best.weightKg)
            val serverOrder = if (byWeight != 0) byWeight else allTime.reps.compareTo(best.reps)
            val olderTie = serverOrder == 0 && allTime.sessionId != session.id && allTime.performedOn.iso <= date
            if (serverOrder > 0 || olderTie) return@mapNotNull null
        }
        WorkoutShareStats.Record(
            exercise.id,
            exercise.exerciseDisplayName,
            best,
            previous,
            bounded = entries.size >= SHARE_HISTORY_LIMIT,
        )
    }

/**
 * The workout's ISO week up to its day, as iOS `ShareStats.week`. [sessions] may miss the workout itself;
 * it is counted anyway. [today] decides "diese Woche".
 */
internal fun shareWeek(
    session: StrengthSession,
    sessions: List<Session>,
    target: Int?,
    today: LocalDate,
): WorkoutShareStats.Week? {
    val day = parse(session.performedOn) ?: return null
    val monday = day.with(DayOfWeek.MONDAY)
    val inWeek =
        sessions.filter { other ->
            parse(other.performedOn)?.let { it >= monday && it <= day } == true
        }
    val strength = inWeek.filter { it.type == WorkoutType.Strength }
    val strengthDays = (strength.map { it.performedOn.iso } + session.performedOn.iso).toSet()
    val done = strength.count { it.id != session.id } + 1
    val days =
        (0 until DAYS_IN_WEEK).map { offset ->
            val date = monday.plusDays(offset.toLong())
            WorkoutShareStats.Day(date, date.toString() in strengthDays, future = date > day)
        }
    return WorkoutShareStats.Week(
        days = days,
        done = done,
        target = target,
        current = today.with(DayOfWeek.MONDAY) == monday,
        isoWeek = day.get(IsoFields.WEEK_OF_WEEK_BASED_YEAR),
    )
}

private fun parse(date: CalendarDate): LocalDate? =
    try {
        LocalDate.parse(date.iso)
    } catch (ignored: DateTimeParseException) {
        null
    }

/**
 * Loads what the overlay needs beyond the session: each exercise's history and best for records, and
 * the week's sessions and target for the day dots. A failed request leaves its style out; a 401 signs out.
 */
class ShareSource(
    private val api: MakarraApi,
    private val onUnauthorized: suspend () -> Unit,
) {
    suspend fun load(
        session: StrengthSession,
        today: LocalDate = LocalDate.now(),
    ): WorkoutShareStats {
        val base = WorkoutShareStats.of(session)
        val ids =
            session.exercises
                .filter { strengthSets(it).isNotEmpty() }
                .map { it.exerciseId }
                .distinct()
        val contexts =
            coroutineScope {
                ids
                    .map { id -> async { Triple(id, call { api.history(id) }, call { api.personalBest(id) }) } }
                    .awaitAll()
            }
        val histories = contexts.mapNotNull { (id, history, _) -> history?.let { id to it } }.toMap()
        val bests = contexts.mapNotNull { (id, _, best) -> best?.let { id to it } }.toMap()
        val before = parse(session.performedOn)?.plusDays(1)?.toString()
        val sessions = call { api.sessions(null, includeSwim = true, limit = WEEK_SESSION_LIMIT, before = before) }
        val target = call { api.profile().weeklyStrengthTarget }
        return base.copy(
            records = shareRecords(session, histories, bests),
            week = sessions?.let { shareWeek(session, it, target, today) },
        )
    }

    /** A failed request leaves its style out, like iOS `try?`; a 401 also signs out. */
    private suspend fun <T> call(block: suspend () -> T): T? =
        when (val result = signedIn(onUnauthorized, block)) {
            is Call.Ok -> result.value
            is Call.Err -> null
        }
}

/** Provided by the app shell; null in previews and tests, where records and the week are left out. */
val LocalShareSource = staticCompositionLocalOf<ShareSource?> { null }
