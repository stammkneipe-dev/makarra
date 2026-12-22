package dev.stammkneipe.makarra.maestro

import android.content.Context
import dev.stammkneipe.makarra.model.DraftStore
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.network.MakarraJson
import kotlinx.serialization.SerializationException

/**
 * [DraftStore] in the test app's private SharedPreferences, so stopping and relaunching
 * [MaestroActivity] restores the saved draft. A launch that passes a scene resets the store
 * to that scene's draft (or the cleared marker), so flows stay order-independent without
 * relying on `clearState`; a plain relaunch keeps what the running draft saved last.
 */
class MaestroPersistentDraftStore(
    context: Context,
    initial: WorkoutDraft? = null,
    reset: Boolean = false,
) : DraftStore {
    private val prefs = context.getSharedPreferences(FILE_NAME, Context.MODE_PRIVATE)

    init {
        if (reset || !prefs.contains(KEY_DRAFT)) {
            prefs.edit().putString(KEY_DRAFT, initial?.let(::encode).orEmpty()).commit()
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
