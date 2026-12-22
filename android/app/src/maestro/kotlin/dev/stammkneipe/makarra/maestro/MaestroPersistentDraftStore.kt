package dev.stammkneipe.makarra.maestro

import android.content.Context
import dev.stammkneipe.makarra.model.DraftStore
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.network.MakarraJson
import kotlinx.serialization.SerializationException

/**
 * [DraftStore] in the test app's private SharedPreferences, so stopping and relaunching
 * [MaestroActivity] restores the saved draft. `clearState: true` wipes it with the scene;
 * a cleared draft is stored as an empty marker so the scene's initial draft does not return.
 */
class MaestroPersistentDraftStore(
    context: Context,
    initial: WorkoutDraft? = null,
) : DraftStore {
    private val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    init {
        if (!prefs.contains(KEY_DRAFT) && initial != null) {
            prefs.edit().putString(KEY_DRAFT, encode(initial)).commit()
        }
    }

    /** Throws [IllegalStateException] when the stored JSON does not decode in this version. */
    override suspend fun load(): WorkoutDraft? {
        val json = prefs.getString(KEY_DRAFT, null)?.takeIf { it.isNotEmpty() } ?: return null
        return try {
            MakarraJson.decodeFromString(WorkoutDraft.serializer(), json)
        } catch (failure: SerializationException) {
            throw IllegalStateException("stored Maestro draft does not decode", failure)
        }
    }

    /** `null` clears the draft and leaves the cleared marker. */
    override suspend fun save(draft: WorkoutDraft?) {
        prefs.edit().putString(KEY_DRAFT, draft?.let(::encode).orEmpty()).commit()
    }

    private fun encode(draft: WorkoutDraft): String = MakarraJson.encodeToString(WorkoutDraft.serializer(), draft)

    private companion object {
        const val FILE_NAME = "maestro-draft"
        const val KEY_DRAFT = "draft"
    }
}
