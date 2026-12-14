package dev.stammkneipe.makarra.ui.planning

import dev.stammkneipe.makarra.data.OutboxFlusher
import dev.stammkneipe.makarra.data.PatchTemplatePayload
import dev.stammkneipe.makarra.data.encodeOutboxPayload
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.TemplateWrite
import dev.stammkneipe.makarra.training.MemoryOutbox
import dev.stammkneipe.makarra.training.TestClock
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.time.Instant
import kotlin.test.assertFalse
import kotlin.test.assertIs

/**
 * The newer-write guarantee under an in-flight old send: the flusher may finish the old pause after the
 * new resume returned but before supersede reads the queue. The resume must still be the final value.
 */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class PlanningInflightRaceTest {
    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    @Test
    fun anInFlightOlderPauseCannotOverwriteANewerResume() =
        runTest {
            val outbox = MemoryOutbox()
            val api = PlanningFakeApi()
            val routine = template("t1", "Beine", weekdays = listOf(1))
            var serverPaused = false
            val oldPauseStarted = CompletableDeferred<Unit>()
            val releaseOldPause = CompletableDeferred<Unit>()
            val allowResumeReturn = CompletableDeferred<Unit>()
            val racing =
                object : MakarraApi by api {
                    override suspend fun updateTemplate(
                        id: String,
                        body: TemplateWrite,
                    ): Template {
                        if (body.paused) {
                            oldPauseStarted.complete(Unit)
                            releaseOldPause.await()
                            serverPaused = true
                            return template(id, body.title, paused = true, weekdays = body.weekdays)
                        }
                        serverPaused = false
                        allowResumeReturn.await()
                        return template(id, body.title, paused = false, weekdays = body.weekdays)
                    }
                }
            api.templatesReply = { listOf(template("t1", "Beine", paused = serverPaused, weekdays = listOf(1))) }
            val flusher = OutboxFlusher(outbox, racing) {}
            val model =
                PlanListViewModel(
                    racing,
                    PlanningFakeMirror(racing),
                    planningQueue(outbox, exclusive = { block -> flusher.exclusive(block) }),
                    TestClock(),
                )
            outbox.enqueue(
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
            model.load()
            val shown =
                assertIs<Load.Ready<List<Template>>>(model.state.value.templates)
                    .value
                    .first { it.id == "t1" }

            val flushJob = launch { flusher.flush() }
            oldPauseStarted.await()
            model.setPaused(shown, paused = false)
            runCurrent()
            releaseOldPause.complete(Unit)
            flushJob.join()
            allowResumeReturn.complete(Unit)
            advanceUntilIdle()

            assertFalse(serverPaused, "the in-flight older pause must not overwrite the newer resume")
        }
}
