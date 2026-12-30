package dev.stammkneipe.makarra.ui.settings

import dev.stammkneipe.makarra.model.EquipmentId
import dev.stammkneipe.makarra.model.GymWeights
import dev.stammkneipe.makarra.model.WeightRange
import org.junit.Test
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertNull

class RangeDraftTest {
    @Test
    fun acceptsLocalNumbersAndTheExactStepLimit() {
        assertEquals(WeightRange(0.0, 100.0, 0.25), RangeDraft("0", "100", "0,25").parsed())
        assertEquals(WeightRange(2.5, 50.0, 1.25), RangeDraft("٢٫٥", "٥٠", "١٫٢٥").parsed())
        assertEquals(WeightRange(500.0, 500.0, 100.0), RangeDraft("500", "500", "100").parsed())
    }

    @Test
    fun draftRetainsFractionalStepsWithoutRounding() {
        val range = WeightRange(0.125, 10.25, 1.125)
        val draft = RangeDraft(range, Locale.GERMAN)
        assertEquals("1,125", draft.step)
        assertEquals(range, draft.parsed())
    }

    @Test
    fun rejectsMissingBoundsInvalidStepsAndOversizedLadders() {
        val range = RangeDraft("0", "100", "0.25")
        listOf("", " ", "-1", "NaN", "1.2.3", "101").forEach { assertNull(range.copy(from = it).parsed()) }
        listOf("0", "0.249", "100.01", "∞").forEach { assertNull(range.copy(step = it).parsed()) }
        assertNull(range.copy(to = "100.25").parsed())
        assertNull(range.copy(to = "501", step = "5").parsed())
    }

    @Test
    fun perExerciseLoadsInheritTheGymDefaultAndNeverOverwriteAnotherEntry() {
        val base = GymWeights(EquipmentId.Cable, null, listOf(WeightRange(2.0, 48.0, 2.0)))
        val override = GymWeights(EquipmentId.Cable, "curl", listOf(WeightRange(1.0, 12.0, 1.0)))
        val hidden = override.copy(equipment = EquipmentId.Dumbbells)
        val rows = listOf(base, override, hidden)
        assertEquals(base.copy(exerciseId = "row"), rows.forExercise(EquipmentId.Cable, "row"))
        assertEquals(override, rows.forExercise(EquipmentId.Cable, "curl"))
        val changed = override.copy(ranges = listOf(WeightRange(2.0, 20.0, 2.0)))
        assertEquals(listOf(base, changed, hidden), upsert(rows, changed))
    }
}
