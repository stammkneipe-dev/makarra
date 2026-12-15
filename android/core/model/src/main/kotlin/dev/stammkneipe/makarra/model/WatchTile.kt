package dev.stammkneipe.makarra.model

import kotlinx.serialization.json.Json

/**
 * How many of a stored week's sessions to show once Berlin has moved on.
 *
 * The home widget and the watch tile keep the last published count until the next refresh.
 * iOS already drops that count when the stored Monday is not this Berlin Monday
 * (`WidgetSnapshot.Week.current`). A missing or unreadable start keeps the stored count:
 * files written before the Monday was stored have nothing to compare.
 */
object WeekDisplay {
    fun displayedSessions(
        strengthSessions: Int,
        weekStart: CalendarDate?,
        today: CalendarDate,
        rules: CalendarRules = DefaultCalendarRules,
    ): Int {
        val storedMonday =
            if (weekStart == null) {
                null
            } else {
                try {
                    rules.isoWeekStart(weekStart)
                } catch (ignored: IllegalArgumentException) {
                    // A corrupt start must not blank the tile; the next refresh replaces the file.
                    null
                }
            }
        val sameWeek = storedMonday != null && storedMonday.iso == rules.isoWeekStart(today).iso
        return if (storedMonday == null || sameWeek) strengthSessions else 0
    }
}

/** What the one tile shows (issue #170): the running workout, the week count, or only the app name. */
sealed interface TilePresentation {
    /** A workout is open on the phone: its [title] is running; a tap opens the watch workout. */
    data class Workout(
        val title: String,
    ) : TilePresentation

    /** No workout: the current week's strength sessions against the target. */
    data class Week(
        val strengthSessions: Int,
        val target: Int,
    ) : TilePresentation {
        /** The tile's main line. The layout prints this instead of formatting the count itself. */
        val countLabel: String
            get() = strengthSessions.toString() + "/" + target.toString()
    }

    /** Nothing to show (no workout, no week data yet): the app name alone, never a fake 0/0. */
    data object AppName : TilePresentation
}

/**
 * The tile's pure presentation and week mapping (issue #170, ADR-021). The server owns weeks,
 * targets and progression; the phone copies the current week into [WatchWeek] and the watch only
 * renders it. Invalid week data (a target below 1, a negative count) renders as no data.
 */
object WatchTileRules {
    /** The week's strength target range the server accepts: 1 to 14 sessions (PLAN.md). */
    const val MIN_TARGET = 1
    const val MAX_TARGET = 14

    /** The current week of a stats refresh: the last one the server sent, like the stats screen. */
    fun weekFrom(response: WeeksResponse): WatchWeek? =
        response.weeks.lastOrNull()?.let { week ->
            WatchWeek(
                strengthSessions = week.strengthSessions,
                target = response.target,
                weekStart = week.weekStart,
            )
        }

    /** True when [week] can be shown: a sane count against a sane target. */
    fun isValid(week: WatchWeek): Boolean = week.strengthSessions >= 0 && week.target in MIN_TARGET..MAX_TARGET

    /**
     * The tile for [context] and the week's data on [today] (a Berlin calendar date): a workout
     * snapshot wins (title shown, tap opens the workout), otherwise the week rolled to [today],
     * otherwise the app name alone.
     */
    fun present(
        context: WatchContext?,
        week: WatchWeek?,
        today: CalendarDate,
    ): TilePresentation =
        when {
            context is WatchContext.Workout -> TilePresentation.Workout(context.snapshot.title)
            week != null && isValid(week) ->
                TilePresentation.Week(
                    WeekDisplay.displayedSessions(week.strengthSessions, week.weekStart, today),
                    week.target,
                )
            else -> TilePresentation.AppName
        }
}

/**
 * The tile update throttle of issue #170: at most one requested update per minute. Two clocks are
 * persisted because each lies alone — the wall clock survives a reboot but can jump backwards,
 * the elapsed clock never jumps but resets at reboot — so an update is due when either clock has
 * advanced a full minute since the last one. Exactly [MIN_INTERVAL_SECONDS] counts as due.
 */
object TileUpdateThrottle {
    const val MIN_INTERVAL_SECONDS = 60L
    const val MIN_INTERVAL_MILLIS = MIN_INTERVAL_SECONDS * 1000L

    fun due(
        lastWallMillis: Long?,
        lastElapsedMillis: Long?,
        nowWallMillis: Long,
        nowElapsedMillis: Long,
    ): Boolean {
        if (lastWallMillis == null && lastElapsedMillis == null) return true
        val wallDue = lastWallMillis != null && nowWallMillis - lastWallMillis >= MIN_INTERVAL_MILLIS
        val elapsedDue =
            lastElapsedMillis != null && nowElapsedMillis - lastElapsedMillis >= MIN_INTERVAL_MILLIS
        return wallDue || elapsedDue
    }
}

/** The `/makarra/week` JSON codec (issue #170), beside the snapshot/outbox codec in [WatchWire]. */
object WatchWeekWire {
    private val json =
        Json {
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    fun encode(week: WatchWeek): ByteArray = json.encodeToString(week).encodeToByteArray()

    fun decode(bytes: ByteArray): WatchWeek = json.decodeFromString(bytes.decodeToString())
}
