package dev.stammkneipe.makarra.data

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.Outbox
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import java.time.Instant

@Entity(tableName = "outbox")
internal data class OutboxRow(
    @PrimaryKey val id: String,
    val kind: String,
    val payloadJson: String,
    /** Epoch millis. */
    val createdAt: Long,
    val attempts: Int,
)

@Dao
internal abstract class OutboxDao {
    @Query("SELECT * FROM outbox ORDER BY createdAt, id")
    abstract suspend fun pending(): List<OutboxRow>

    @Insert
    abstract suspend fun insert(row: OutboxRow)

    /** Returns the number of rows changed: 0 when [id] is not queued. */
    @Query("UPDATE outbox SET kind = :kind, payloadJson = :payloadJson WHERE id = :id")
    abstract suspend fun replacePayload(
        id: String,
        kind: String,
        payloadJson: String,
    ): Int

    @Query("UPDATE outbox SET attempts = :attempts WHERE id = :id")
    abstract suspend fun markAttempt(
        id: String,
        attempts: Int,
    )

    @Query("DELETE FROM outbox WHERE id = :id")
    abstract suspend fun remove(id: String)

    /** Not `REPLACE`: that would delete the row and reset [OutboxRow.attempts] and its queue position. */
    @Transaction
    open suspend fun enqueue(row: OutboxRow) {
        if (replacePayload(row.id, row.kind, row.payloadJson) == 0) insert(row)
    }
}

/**
 * [Outbox] in Room. [pending] is oldest first, by [OutboxEntry.createdAt] and then id.
 *
 * Callers create each entry with [LocalId.random], so an id is queued once. If an id is queued again,
 * its kind and payload are replaced; its `createdAt` and `attempts` stay.
 */
class RoomOutbox(
    db: MakarraDatabase,
) : Outbox {
    private val dao = db.outbox()

    override suspend fun enqueue(entry: OutboxEntry) =
        dao.enqueue(
            OutboxRow(
                id = entry.id.value,
                kind = entry.kind.name,
                payloadJson = entry.payloadJson,
                createdAt = entry.createdAt.toEpochMilli(),
                attempts = entry.attempts,
            ),
        )

    override suspend fun pending(): List<OutboxEntry> =
        dao.pending().map { row ->
            OutboxEntry(
                id = LocalId(row.id),
                kind = OutboxKind.valueOf(row.kind),
                payloadJson = row.payloadJson,
                createdAt = Instant.ofEpochMilli(row.createdAt),
                attempts = row.attempts,
            )
        }

    override suspend fun markAttempt(
        id: LocalId,
        attempts: Int,
    ) = dao.markAttempt(id.value, attempts)

    override suspend fun remove(id: LocalId) = dao.remove(id.value)
}
