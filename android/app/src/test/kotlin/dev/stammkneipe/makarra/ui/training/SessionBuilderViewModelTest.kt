package dev.stammkneipe.makarra.ui.training

import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.SessionProposalEntry
import dev.stammkneipe.makarra.training.exercise
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** Issue #285: the builder asks for the tapped muscles and edits the proposal before the live start. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class SessionBuilderViewModelTest {
    private val bench = exercise("bench").copy(displayName = "Bankdrücken")
    private val row = exercise("row").copy(displayName = "Rudern")
    private val fly = exercise("fly").copy(displayName = "Fliegende")
    private var asked: List<Muscle>? = null

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun model(
        reply: (List<Muscle>) -> List<SessionProposalEntry> = {
            listOf(SessionProposalEntry(bench), SessionProposalEntry(row))
        },
    ) = SessionBuilderViewModel { muscles ->
        asked = muscles
        reply(muscles)
    }

    @Test
    fun loadAsksInTaxonomyOrder() =
        runTest {
            val model = model()

            model.toggle(Muscle.Calves)
            model.toggle(Muscle.Chest)
            model.load()

            assertEquals(listOf(Muscle.Chest, Muscle.Calves), asked)
            assertEquals(
                listOf("bench", "row"),
                model.state.value.exercises
                    .map { it.id },
            )
            assertFalse(model.state.value.loading)
        }

    @Test
    fun noMuscleAsksNothing() =
        runTest {
            val model = model()

            model.load()

            assertEquals(null, asked)
        }

    @Test
    fun aFailureKeepsTheSelectionAndSaysSo() =
        runTest {
            val model = model { error("offline") }

            model.toggle(Muscle.Chest)
            model.load()

            assertTrue(model.state.value.failed)
            assertEquals(listOf(Muscle.Chest), model.state.value.selection.ordered)
        }

    @Test
    fun goingBackRetainsEditsOnlyForTheSameSelection() =
        runTest {
            val model = model()
            model.toggle(Muscle.Chest)
            model.load()
            model.remove("bench")
            model.editSelection()
            assertFalse(model.state.value.canStart)
            model.load()
            assertEquals(listOf(row), model.state.value.exercises)
            model.editSelection()
            model.toggle(Muscle.Back)
            model.load()
            assertEquals(listOf(Muscle.Chest, Muscle.Back), asked)
            assertEquals(listOf(bench, row), model.state.value.exercises)
        }

    @Test
    fun removeSwapAndAddEditTheList() =
        runTest {
            val model = model()

            model.toggle(Muscle.Chest)
            model.load()
            model.replace("bench", bench)
            assertEquals(listOf(bench, row), model.state.value.exercises)
            model.replace("row", fly)
            model.remove("bench")
            model.add(fly)
            model.add(row)

            assertEquals(
                listOf("fly", "row"),
                model.state.value.exercises
                    .map { it.id },
            )
        }
}
