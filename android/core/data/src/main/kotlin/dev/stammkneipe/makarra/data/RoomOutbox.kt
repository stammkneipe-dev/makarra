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
import dev.stammkneipe.makarra.model.ParkedEntry
import java.time.Instant

@Entity(tableName = "outbox")
internal data class OutboxRow(
    @PrimaryKey val id: String,
    val kind: String,
    val payloadJson: String,
    /** Epoch millis. */
    val createdAt: Long,
    val attempts: Int,
    /** Null while the row is pending. Set when the server refused it for good; see [Outbox.park]. */
    val parkedReason: String? = null,
)

@Dao
internal abstract class OutboxDao {
    @Query("SELECT * FROM outbox WHERE parkedReason IS NULL ORDER BY createdAt, id")
    abstract suspend fun pending(): List<OutboxRow>

    @Query("SELECT * FROM outbox WHERE parkedReason IS NOT NULL ORDER BY createdAt, id")
    abstract suspend fun parked(): List<OutboxRow>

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

    @Query("UPDATE outbox SET parkedReason = :reason WHERE id = :id")
    abstract suspend fun park(
        id: String,
        reason: String,
    )

    @Query("DELETE FROM outbox WHERE id = :id")
    abstract suspend fun remove(id: String)

    /** Not `REPLACE`: that would delete the row and reset [OutboxRow.attempts] and its queue position. */
    @Transaction
    open suspend fun enqueue(row: OutboxRow) {
        if (replacePayload(row.id, row.kind, row.payloadJson) == 0) insert(row)
    }

    /**
     * One transaction: the rows matching [matches] are read, removed, and [replacement] is queued. A throw
     * from [matches] rolls everything back, so no matched row is lost without its replacement.
     */
    @Transaction
    open suspend fun supersede(
        matches: (OutboxRow) -> Boolean,
        replacement: OutboxRow,
    ): Boolean {
        val stale = pending().filter(matches)
        if (stale.isEmpty()) return false
        stale.forEach { remove(it.id) }
        if (replacePayload(replacement.id, replacement.kind, replacement.payloadJson) == 0) insert(replacement)
        return true
    }
}

/**
 * [Outbox] in Room. [pending] and [parked] are oldest first, by [OutboxEntry.createdAt] and then id.
 *
 * Callers create each entry with [LocalId.random], so an id is queued once. If an id is queued again,
 * its kind and payload are replaced; its `createdAt`, `attempts` and parked state stay.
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

    override suspend fun pending(): List<OutboxEntry> = dao.pending().map(::entryOf)

    override suspend fun markAttempt(
        id: LocalId,
        attempts: Int,
    ) = dao.markAttempt(id.value, attempts)

    override suspend fun remove(id: LocalId) = dao.remove(id.value)

    override suspend fun park(
        id: LocalId,
        reason: String,
    ) = dao.park(id.value, reason)

    override suspend fun supersede(
        matches: (OutboxEntry) -> Boolean,
        replacement: OutboxEntry,
    ): Boolean =
        dao.supersede(
            { row -> matches(entryOf(row)) },
            OutboxRow(
                id = replacement.id.value,
                kind = replacement.kind.name,
                payloadJson = replacement.payloadJson,
                createdAt = replacement.createdAt.toEpochMilli(),
                attempts = replacement.attempts,
            ),
        )

    override suspend fun parked(): List<ParkedEntry> =
        dao.parked().mapNotNull { row -> row.parkedReason?.let { ParkedEntry(entryOf(row), it) } }

    private fun entryOf(row: OutboxRow) =
        OutboxEntry(
            id = LocalId(row.id),
            kind = OutboxKind.valueOf(row.kind),
            payloadJson = row.payloadJson,
            createdAt = Instant.ofEpochMilli(row.createdAt),
            attempts = row.attempts,
        )
}
