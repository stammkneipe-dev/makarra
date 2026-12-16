package dev.stammkneipe.makarra.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class BodyMapTest {
    @Test
    fun everyMuscleIsOnTheMap() {
        val all = BodySide.entries.flatMap { BodyMapSelection.groups(it) }

        assertEquals(Muscle.entries.toSet(), all.toSet())
        // Shoulders, forearms, and calves show front and back, as on a body.
        assertTrue(all.size <= Muscle.entries.size * 2)
    }

    @Test
    fun selectionKeepsTaxonomyOrderWhateverTheTapOrder() {
        val selection =
            BodyMapSelection()
                .toggle(Muscle.Calves)
                .toggle(Muscle.Chest)
                .toggle(Muscle.Back)

        assertEquals(listOf(Muscle.Chest, Muscle.Back, Muscle.Calves), selection.ordered)
        assertTrue(selection.isSelected(Muscle.Back))
        assertFalse(selection.isSelected(Muscle.Abs))
    }

    @Test
    fun togglingTwiceRemovesAndRemoveIsIdempotent() {
        val selection =
            BodyMapSelection()
                .toggle(Muscle.Chest)
                .toggle(Muscle.Chest)
                .toggle(Muscle.Abs)
                .remove(Muscle.Abs)
                .remove(Muscle.Abs)

        assertTrue(selection.isEmpty)
    }

    @Test
    fun sideIsIndependentOfTheSelection() {
        val selection = BodyMapSelection().toggle(Muscle.Chest).copy(side = BodySide.Back)

        assertEquals(BodySide.Back, selection.side)
        assertEquals(listOf(Muscle.Chest), selection.ordered)
    }
}
