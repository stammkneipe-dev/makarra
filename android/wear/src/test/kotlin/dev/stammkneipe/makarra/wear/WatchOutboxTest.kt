package dev.stammkneipe.makarra.wear

import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.SetTarget
import dev.stammkneipe.makarra.model.WatchCommand
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.Instant

/** The watch outbox (issue #168): ordered, durable, dropped only when the phone confirms. */
class WatchOutboxTest {
    private val at: Instant = Instant.parse("2026-12-02T18:10:00Z")
    private val target = SetTarget(LocalId("e1"), LocalId("s1"))

    private fun command(id: String) = WatchCommand(id, at, WatchCommand.Action.Complete(target, 8, 50.0))

    @Test
    fun enqueueKeepsListOrderAndSyncsTheWholeList() {
        val synced = mutableListOf<List<WatchCommand>>()
        val outbox = WatchOutbox(onChange = { synced.add(it) })

        outbox.enqueue(command("c1"))
        outbox.enqueue(command("c2"))

        assertEquals(listOf("c1", "c2"), outbox.pending().map { it.id })
        assertEquals(
            listOf(listOf("c1"), listOf("c1", "c2")),
            synced.map { list -> list.map { it.id } },
        )
    }

    @Test
    fun enqueueOfAPendingIdKeepsItOnce() {
        val outbox = WatchOutbox()
        outbox.enqueue(command("c1"))
        outbox.enqueue(command("c1"))
        assertEquals(listOf("c1"), outbox.pending().map { it.id })
    }

    @Test
    fun dropAppliedRemovesOnlyTheConfirmedIds() {
        val synced = mutableListOf<List<WatchCommand>>()
        val outbox = WatchOutbox(onChange = { synced.add(it) })
        outbox.enqueue(command("c1"))
        outbox.enqueue(command("c2"))
        outbox.enqueue(command("c3"))

        outbox.dropApplied(listOf("c1", "c3", "unknown"))

        assertEquals(listOf("c2"), outbox.pending().map { it.id })
        assertEquals(listOf("c2"), synced.last().map { it.id })
    }

    @Test
    fun dropAppliedWithoutEffectSyncsNothing() {
        val synced = mutableListOf<List<WatchCommand>>()
        val outbox = WatchOutbox(onChange = { synced.add(it) })
        outbox.enqueue(command("c1"))
        val calls = synced.size

        outbox.dropApplied(emptyList())
        outbox.dropApplied(listOf("unknown"))

        assertEquals(calls, synced.size)
        assertEquals(listOf("c1"), outbox.pending().map { it.id })
    }

    @Test
    fun pendingSurvivesALocalReload() {
        val store = WatchOutbox.MemoryStore()
        WatchOutbox(store).enqueue(command("c1"))

        val reopened = WatchOutbox(store)
        assertEquals(listOf("c1"), reopened.pending().map { it.id })
    }

    @Test
    fun pendingIsACopy() {
        val outbox = WatchOutbox()
        outbox.enqueue(command("c1"))
        outbox.pending().toMutableList().clear()
        assertEquals(listOf("c1"), outbox.pending().map { it.id })
    }
}
