package dev.stammkneipe.makarra.ui.training

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Issue #155 step 5: weight in 2.5 kg steps, bodyweight is null and never negative. */
class TrainingFormatTest {
    @Test
    fun weightMovesInTwoAndAHalfKiloSteps() {
        assertEquals(2.5, heavier(null))
        assertEquals(82.5, heavier(80.0))
        assertEquals(77.5, lighter(80.0))
    }

    @Test
    fun theFirstStepDownIsBodyweightAndBodyweightStays() {
        assertNull(lighter(2.5))
        assertNull(lighter(null))
    }

    @Test
    fun formats() {
        assertEquals("80", kg(80.0))
        assertEquals("82.5", kg(82.5))
        assertEquals("1:30", clock(90))
        assertEquals("600:00", clock(36_000))
    }
}
