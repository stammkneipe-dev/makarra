package dev.stammkneipe.makarra.ui.planning

import dev.stammkneipe.makarra.data.PatchTemplatePayload
import dev.stammkneipe.makarra.data.encodeOutboxPayload
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.Outbox
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.training.MemoryOutbox
import dev.stammkneipe.makarra.training.TestClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

/** The plan list must use the atomic Outbox.supersede port, never the old remove+enqueue path. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class PlanningAtomicPortTest {
    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    @Test
    fun aDirectWriteSupersedesTheQueuedRowThroughTheAtomicPort() =
        runTest {
            val delegate = MemoryOutbox()
            var supersedes = 0
            var enqueues = 0
            val recording =
                object : Outbox by delegate {
                    override suspend fun enqueue(entry: OutboxEntry) {
                        enqueues += 1
                        delegate.enqueue(entry)
                    }

                    override suspend fun supersede(
                        matches: (OutboxEntry) -> Boolean,
                        replacement: OutboxEntry,
                    ): Boolean {
                        supersedes += 1
                        return delegate.supersede(matches, replacement)
                    }
                }
            val api = PlanningFakeApi()
            val routine = template("t1", "Beine", weekdays = listOf(1))
            api.templatesReply = { listOf(routine) }
            val model = PlanListViewModel(api, PlanningFakeMirror(api), planningQueue(recording) {}, TestClock())
            model.load()
            delegate.enqueue(
                OutboxEntry(
                    LocalId("1"),
                    OutboxKind.PatchTemplate,
                    encodeOutboxPayload(
                        PatchTemplatePayload.serializer(),
                        PatchTemplatePayload.of("t1", routine.toWrite().copy(paused = true)),
                    ),
                    Instant.parse("2026-12-08T18:00:01Z"),
                    attempts = 0,
                ),
            )
            val shown =
                assertIs<Load.Ready<List<Template>>>(model.state.value.templates)
                    .value
                    .first { it.id == "t1" }

            model.setPaused(shown, paused = false)

            // The old remove+enqueue path would show 0 supersedes and 1 enqueue here.
            assertEquals(1, supersedes)
            assertEquals(0, enqueues)
            val pending = delegate.pending().single()
            assertEquals(OutboxKind.PatchTemplate, pending.kind)
            val replacement = assertNotNull(decodeOutboxPayload(PatchTemplatePayload.serializer(), pending.payloadJson))
            assertFalse(replacement.paused)
            assertTrue(delegate.pending().none { it.id == LocalId("1") })
        }
}
