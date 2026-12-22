package dev.stammkneipe.makarra.ui.training

import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** Issue #155 step 5: weight in 1 kg steps, bodyweight is null and never negative. */
class TrainingFormatTest {
    @Test
    fun weightMovesInOneKiloSteps() {
        assertEquals(1.0, heavier(null))
        assertEquals(81.0, heavier(80.0))
        assertEquals(79.0, lighter(80.0))
    }

    @Test
    fun aFractionalWeightKeepsItsFraction() {
        assertEquals(62.25, heavier(61.25))
        assertEquals(60.25, lighter(61.25))
    }

    @Test
    fun theFirstStepDownIsBodyweightAndBodyweightStays() {
        assertNull(lighter(1.0))
        assertNull(lighter(0.5))
        assertNull(lighter(null))
    }

    @Test
    fun formats() {
        assertEquals("80", kg(80.0, java.util.Locale.US))
        assertEquals("82.5", kg(82.5, java.util.Locale.US))
        assertEquals("82,5", kg(82.5, java.util.Locale.GERMANY))
        assertEquals("1:30", clock(90))
        assertEquals("600:00", clock(36_000))
    }
}
