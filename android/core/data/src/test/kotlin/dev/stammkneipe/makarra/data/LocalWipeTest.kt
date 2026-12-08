package dev.stammkneipe.makarra.data

import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertNull

/** #153 step 4: sign-out clears the draft, the mirror, and the outbox. */
@RunWith(RobolectricTestRunner::class)
class LocalWipeTest {
    private val db = inMemoryDatabase()
    private val api = FakeApi()

    @After
    fun close() = db.close()

    @Test
    fun wipeClearsDraftOutboxAndMirror() =
        runTest {
            val drafts = RoomDraftStore(db)
            val outbox = RoomOutbox(db)
            val mirror = MirrorRepository(db, api) { "de" }
            api.profileReply = { Rows.profile("Henry") }
            api.bodyweightReply = { listOf(Rows.bodyweight("bw1")) }
            drafts.save(DefaultWorkoutReducer().free(CalendarDate("2026-12-08"), "app-1", "Push", Instant.EPOCH))
            outbox.enqueue(OutboxEntry(LocalId("o1"), OutboxKind.CreateSession, "{}", Instant.EPOCH, 0))
            mirror.refreshProfile()
            mirror.refreshBodyweight()
            assertNotNull(drafts.load())

            db.wipe()

            assertNull(drafts.load())
            assertEquals(emptyList(), outbox.pending())
            assertNull(mirror.profile())
            assertEquals(emptyList(), mirror.bodyweight())
        }
}
