package dev.stammkneipe.makarra.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Upsert
import dev.stammkneipe.makarra.model.DraftStore
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.network.MakarraJson
import kotlinx.serialization.SerializationException

/** The table holds at most this one row. */
internal const val DRAFT_ROW_ID = 0

@Entity(tableName = "draft")
internal data class DraftRow(
    @PrimaryKey val id: Int,
    val json: String,
)

@Dao
internal interface DraftDao {
    @Query("SELECT * FROM draft WHERE id = $DRAFT_ROW_ID")
    suspend fun get(): DraftRow?

    @Upsert
    suspend fun put(row: DraftRow)

    @Query("DELETE FROM draft")
    suspend fun clear()
}

/** [DraftStore] as one JSON row, encoded with the model's serializers through [MakarraJson]. */
class RoomDraftStore(
    db: MakarraDatabase,
) : DraftStore {
    private val dao = db.drafts()

    /**
     * Throws [IllegalStateException] when the stored JSON does not decode in this version.
     * The row stays; the caller decides whether to discard it.
     */
    override suspend fun load(): WorkoutDraft? {
        val row = dao.get() ?: return null
        return try {
            MakarraJson.decodeFromString(WorkoutDraft.serializer(), row.json)
        } catch (failure: SerializationException) {
            throw IllegalStateException("stored workout draft does not decode", failure)
        }
    }

    /** `null` deletes the draft. */
    override suspend fun save(draft: WorkoutDraft?) {
        if (draft == null) {
            dao.clear()
        } else {
            dao.put(DraftRow(DRAFT_ROW_ID, MakarraJson.encodeToString(WorkoutDraft.serializer(), draft)))
        }
    }
}
