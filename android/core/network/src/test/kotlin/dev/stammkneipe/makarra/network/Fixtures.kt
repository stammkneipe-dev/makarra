package dev.stammkneipe.makarra.network

/** JSON in the shapes of openapi.json, written by hand so a test does not trust the encoder it checks. */
internal object Fixtures {
    fun exercise(
        id: String,
        kind: String = "strength",
        equipment: String? = null,
        measure: String? = "reps",
    ): String {
        val equipmentJson = equipment?.let { "\"$it\"" } ?: "null"
        val measureJson = measure?.let { ",\"measure\":\"$it\"" }.orEmpty()
        return """
            {"id":"$id","user_id":null,"name":"Bench Press","muscle_group":"chest","kind":"$kind",
             "video_url":null,"name_de":"Bankdrücken","instructions":["Lie down."],"instructions_de":["Hinlegen."],
             "display_name":"Bankdrücken","display_instructions":["Hinlegen."],"image_count":2,
             "created_at":"2026-01-01T00:00:00Z",
             "muscles":[{"muscle":"chest","role":"primary"},{"muscle":"serratus","role":"secondary"}],
             "equipment":$equipmentJson,"notes":null,"archived_at":null$measureJson}
            """.trimIndent()
    }

    val strengthSession =
        """
        {"id":"s1","type":"strength","client_request_id":"app-1","performed_on":"2026-12-07","notes":"Push",
         "created_at":"2026-12-07T10:00:00Z","updated_at":"2026-12-07T11:00:00Z",
         "exercises":[{"id":"e1","exercise_id":"bench","exercise_name":"Bench Press","exercise_name_de":"Bankdrücken",
           "exercise_display_name":"Bankdrücken","exercise_measure":"reps","position":1,"notes":null,"superset":null,
           "warmup_sets":[{"id":"w1","set_number":1,"reps":5,"weight_kg":40.0,"duration_s":null,"distance_m":null,
             "level":null,"warmup":true}],
           "sets":[{"id":"t1","set_number":1,"reps":8,"weight_kg":80.5,"duration_s":null,"distance_m":null,
             "level":null,"warmup":false,"set_type":"failure","rpe":9.5,"rir":1}]}]}
        """.trimIndent()

    val bikeSession =
        """
        {"id":"b1","type":"bike","client_request_id":null,"performed_on":"2026-12-06","notes":null,
         "duration_min":45,"distance_km":18.2,"kcal":420,
         "created_at":"2026-12-06T08:00:00Z","updated_at":"2026-12-06T08:00:00Z"}
        """.trimIndent()

    val swimSession =
        """
        {"id":"w1","type":"swim","client_request_id":"hc-abc","performed_on":"2026-12-05","notes":null,
         "duration_min":30,"distance_m":1500,"pool_length_m":25,"kcal":null,
         "created_at":"2026-12-05T18:00:00Z","updated_at":"2026-12-05T18:00:00Z"}
        """.trimIndent()

    val plan =
        """
        {"id":"p1","client_request_id":null,"planned_on":"2026-12-09","title":"Push","notes":null,"status":"planned",
         "session_id":null,"created_at":"2026-12-01T00:00:00Z","updated_at":"2026-12-01T00:00:00Z",
         "program_run_id":"r1","program_session":3,
         "exercises":[{"id":"pe1","exercise_id":"plank","exercise_name":"Plank","exercise_name_de":"Unterarmstütz",
           "exercise_display_name":"Unterarmstütz","exercise_measure":"time","position":1,"notes":null,"superset":2,
           "warmup_sets":[],
           "sets":[{"id":"ps1","set_number":1,"reps":1,"weight_kg":null,"rest_seconds":60,"duration_s":45,
             "distance_m":null,"level":null,"warmup":false}]}]}
        """.trimIndent()

    fun programRun(id: String = "r1") =
        """
        {"id":"$id","client_request_id":"app-r","program_id":"gzclp","title":"GZCLP","status":"active",
         "weekdays":[1,3,5],"progressive":true,"sessions_per_week":3,"weeks":12,"deload_week":null,
         "sessions_done":4,"sessions_total":36,"started_on":"2026-11-30","finished_on":null,
         "next":{"number":5,"week":2,"workout_title":"A2","deload":false,"plan_id":null,"planned_on":null},
         "workouts":[{"title":"A1","exercise_ids":["squat","bench"],"supersets":[null,null]}],
         "exercises":[{"exercise_id":"squat","exercise_name":"Squat","exercise_name_de":"Kniebeuge",
           "exercise_display_name":"Kniebeuge","sets":5,"reps":3,"rest_seconds":180,"duration_s":null,
           "distance_m":null,"level":null,"main":true,
           "progression":{"kind":"linear","increment_kg":2.5,"deload_after":3,"deload_percent":10.0},
           "warmup_sets":[{"reps":5,"weight_kg":20.0,"rest_seconds":60}],"start_weight_kg":60.0,"weight_kg":65.0,
           "last_lifted_kg":62.5,"fail_streak":0}],
         "summary":null,"created_at":"2026-11-30T00:00:00Z","updated_at":"2026-12-07T00:00:00Z"}
        """.trimIndent()

    fun error(
        code: String,
        message: String,
        details: String? = null,
    ): String {
        val detailsJson = details?.let { ",\"details\":$it" }.orEmpty()
        return """{"error":{"code":"$code","message":"$message"$detailsJson}}"""
    }
}
