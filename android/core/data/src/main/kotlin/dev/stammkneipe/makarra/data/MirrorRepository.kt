package dev.stammkneipe.makarra.data

import dev.stammkneipe.makarra.model.Bodyweight
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.EndurancePlan
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Plan
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.network.MakarraJson
import kotlinx.serialization.KSerializer
import kotlinx.serialization.SerializationException

/**
 * The local mirror of server lists (PLAN.md section 7). The UI reads it; each `refresh*` replaces one
 * table with the server's answer. The GET runs first, so a failed GET throws its `ApiFailure` and leaves
 * the previous rows. A refresh never touches the draft or the outbox.
 *
 * Rows are the API JSON, encoded with the same serializers as the API. A row that no longer decodes
 * (an older mirror after an app update) is left out of the read, like an unknown list element of the API.
 */
@Suppress("TooManyFunctions") // Issue #151 fixes this surface: one refresh and one read per mirrored list.
class MirrorRepository(
    db: MakarraDatabase,
    private val api: MakarraApi,
    /** Called after a refresh landed: the diagnostics' last-sync stamp. */
    private val onSynced: () -> Unit = {},
    private val locale: suspend () -> String,
) {
    private val exerciseRows = db.exercises()
    private val sessionRows = db.sessions()
    private val planRows = db.plans()
    private val templateRows = db.templates()
    private val bodyweightRows = db.bodyweight()
    private val enduranceRows = db.endurance()
    private val profileRow = db.profile()

    suspend fun refreshExercises(gym: String? = null) {
        val exercises = api.exercises(locale(), gym = gym)
        exerciseRows.replace(
            exercises.mapIndexed { i, row -> ExerciseRow(row.id, i, encode(Exercise.serializer(), row)) },
        )
        onSynced()
    }

    /** The newest [SESSION_PAGE] sessions of every type, swim included. Older pages are not mirrored. */
    suspend fun refreshSessions() {
        val sessions = api.sessions(type = null, includeSwim = true, limit = SESSION_PAGE, before = null)
        sessionRows.replace(
            sessions.mapIndexed { i, row -> SessionRow(row.id, i, encode(Session.serializer(), row)) },
        )
        onSynced()
    }

    suspend fun refreshPlans(
        from: CalendarDate,
        to: CalendarDate,
    ) {
        val plans = api.plans(from, to)
        planRows.replace(plans.mapIndexed { i, row -> PlanRow(row.id, i, encode(Plan.serializer(), row)) })
        onSynced()
    }

    suspend fun refreshEndurance(
        from: CalendarDate,
        to: CalendarDate,
    ) {
        val plans = api.endurancePlans(from, to)
        enduranceRows.replace(
            plans.mapIndexed { i, row -> EnduranceRow(row.id, i, encode(EndurancePlan.serializer(), row)) },
        )
        onSynced()
    }

    suspend fun refreshTemplates() {
        val templates = api.templates()
        templateRows.replace(
            templates.mapIndexed { i, row -> TemplateRow(row.id, i, encode(Template.serializer(), row)) },
        )
        onSynced()
    }

    suspend fun refreshProfile() {
        val profile = api.profile()
        profileRow.put(ProfileRow(PROFILE_ROW_ID, encode(Profile.serializer(), profile)))
        onSynced()
    }

    suspend fun refreshBodyweight() {
        val entries = api.bodyweight()
        bodyweightRows.replace(
            entries.mapIndexed { i, row -> BodyweightRow(row.id, i, encode(Bodyweight.serializer(), row)) },
        )
        onSynced()
    }

    suspend fun exercises(): List<Exercise> = exerciseRows.rows().decodeAll(Exercise.serializer())

    suspend fun sessions(): List<Session> = sessionRows.rows().decodeAll(Session.serializer())

    suspend fun plans(): List<Plan> = planRows.rows().decodeAll(Plan.serializer())

    suspend fun templates(): List<Template> = templateRows.rows().decodeAll(Template.serializer())

    suspend fun endurancePlans(): List<EndurancePlan> = enduranceRows.rows().decodeAll(EndurancePlan.serializer())

    suspend fun profile(): Profile? = profileRow.row()?.let { decode(Profile.serializer(), it.json) }

    suspend fun bodyweight(): List<Bodyweight> = bodyweightRows.rows().decodeAll(Bodyweight.serializer())

    private companion object {
        /** The largest `limit` `GET /api/sessions` accepts. */
        const val SESSION_PAGE = 100
    }
}

private fun <T> encode(
    serializer: KSerializer<T>,
    value: T,
): String = MakarraJson.encodeToString(serializer, value)

/** Rows that no longer decode are left out. */
private fun <T> List<MirrorJson>.decodeAll(codec: KSerializer<T>): List<T> = mapNotNull { decode(codec, it.json) }

private fun <T> decode(
    serializer: KSerializer<T>,
    json: String,
): T? =
    try {
        MakarraJson.decodeFromString(serializer, json)
    } catch (ignored: SerializationException) {
        null
    }
