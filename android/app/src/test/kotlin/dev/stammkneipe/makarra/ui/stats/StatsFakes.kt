package dev.stammkneipe.makarra.ui.stats

import dev.stammkneipe.makarra.model.ExerciseHistory
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.MuscleVolume
import dev.stammkneipe.makarra.model.PersonalBest
import dev.stammkneipe.makarra.model.ProgressionOverview
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.network.MakarraJson
import java.lang.reflect.Proxy

/** Every route the stats do not use fails the test. */
private val unexpected: MakarraApi =
    // SAFETY: the proxy is created for exactly the MakarraApi interface, so the cast cannot fail.
    Proxy.newProxyInstance(MakarraApi::class.java.classLoader, arrayOf(MakarraApi::class.java)) { _, method, _ ->
        throw AssertionError("unexpected API call ${method.name}")
    } as MakarraApi

/** The stats routes, recorded in [calls], answering with the fixture JSON below unless a reply is set. */
internal class StatsFakeApi : MakarraApi by unexpected {
    val calls = mutableListOf<String>()

    var weeksReply: suspend () -> WeeksResponse = { decode(WEEKS_JSON) }
    var progressionReply: () -> ProgressionOverview = { decode(PROGRESSION_JSON) }
    var muscleReply: () -> MuscleVolume = { decode(MUSCLES_JSON) }
    var historyReply: (String) -> ExerciseHistory = { throw AssertionError("history $it") }
    var bestReply: (String) -> PersonalBest = { decode(BEST_JSON) }

    override suspend fun weeks(weeks: Int): WeeksResponse {
        calls += "weeks"
        return weeksReply()
    }

    override suspend fun progression(): ProgressionOverview {
        calls += "progression"
        return progressionReply()
    }

    override suspend fun muscleVolume(weeks: Int): MuscleVolume {
        calls += "muscleVolume $weeks"
        return muscleReply()
    }

    override suspend fun history(exerciseId: String): ExerciseHistory {
        calls += "history $exerciseId"
        return historyReply(exerciseId)
    }

    override suspend fun personalBest(exerciseId: String): PersonalBest {
        calls += "personalBest $exerciseId"
        return bestReply(exerciseId)
    }
}

internal inline fun <reified T> decode(json: String): T = MakarraJson.decodeFromString(json)

internal const val WEEKS_JSON = """
{"target":3,"weeks":[
 {"week_start":"2026-11-23","week_end":"2026-11-29","strength_sessions":3,"bike_sessions":1,"met_target":true},
 {"week_start":"2026-11-30","week_end":"2026-12-06","strength_sessions":1,"bike_sessions":0,
  "swim_sessions":1,"swim_minutes":30,"swim_distance_m":1000,"met_target":false},
 {"week_start":"2026-12-07","week_end":"2026-12-13","strength_sessions":2,"bike_sessions":2,
  "swim_sessions":1,"swim_minutes":40,"swim_distance_m":1500,"met_target":false}
]}
"""

internal const val PROGRESSION_JSON = """
{"exercises":[
 {"exercise_id":"bench","exercise_name":"Bench press","exercise_name_de":"Bankdrücken",
  "exercise_display_name":"Bankdrücken","muscle_group":"chest","last_performed_on":"2026-12-08",
  "last_best":{"weight_kg":80,"reps":5,"duration_s":null},"first_best_in_window":null,"sessions_in_window":4,
  "suggestion":{"kind":"add_weight","weight_kg":82.5,"reps":5,"sets":3},"last_e1rm_kg":93.3},
 {"exercise_id":"plank","exercise_name":"Plank","exercise_name_de":null,"exercise_display_name":"Plank",
  "muscle_group":"core","last_performed_on":"2026-12-07",
  "last_best":{"weight_kg":0,"reps":1,"duration_s":60},"first_best_in_window":null,"sessions_in_window":2,
  "suggestion":{"kind":"repeat","sets":[{"set_number":1,"reps":1,"weight_kg":0,"duration_s":60}]},
  "last_e1rm_kg":null}
]}
"""

internal const val MUSCLES_JSON = """
{"weeks":[],"summary":[
 {"muscle":"chest","current_sets":9.5,"average_sets":8.0,"weeks_averaged":7},
 {"muscle":"neck","current_sets":2,"average_sets":null,"weeks_averaged":0},
 {"muscle":"triceps","current_sets":4.5,"average_sets":null,"weeks_averaged":0}
]}
"""

internal const val BEST_JSON = """
{"exercise_id":"bench",
 "best_weight":{"weight_kg":85,"reps":3,"duration_s":null,"performed_on":"2026-11-30","session_id":"s1","set_number":1},
 "best_reps":{"weight_kg":60,"reps":12,"duration_s":null,"performed_on":"2026-11-02","session_id":"s0","set_number":2},
 "best_epley":{"weight_kg":80,"reps":6,"duration_s":null,"performed_on":"2026-12-08","session_id":"s2",
  "set_number":1,"epley_1rm":96},
 "best_duration":null}
"""
