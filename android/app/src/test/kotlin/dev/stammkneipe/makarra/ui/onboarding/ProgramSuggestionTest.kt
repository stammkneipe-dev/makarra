package dev.stammkneipe.makarra.ui.onboarding

import dev.stammkneipe.makarra.model.HomeEquipment
import dev.stammkneipe.makarra.model.HomeItem
import dev.stammkneipe.makarra.ui.planning.program
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull

/** The iOS `ProgramSuggestion.bestID` table, row by row, and the 5–6× target. */
class ProgramSuggestionTest {
    private fun best(
        equipment: Equipment,
        experience: Experience,
        frequency: Frequency,
    ) = ProgramSuggestion.bestId(ProgramAnswers(frequency, experience, equipment))

    @Test
    fun dumbbellsFollowFrequencyOnly() {
        Experience.entries.forEach { experience ->
            assertEquals("kurzhantel-ganzkoerper-1", best(Equipment.Dumbbells, experience, Frequency.One))
            assertEquals("kurzhantel-ganzkoerper-2", best(Equipment.Dumbbells, experience, Frequency.Two))
            listOf(Frequency.Three, Frequency.Four, Frequency.FiveToSix).forEach {
                assertEquals("kurzhantel-ganzkoerper-3", best(Equipment.Dumbbells, experience, it))
            }
        }
    }

    @Test
    fun homeFollowsFrequencyOnly() {
        Experience.entries.forEach { experience ->
            assertEquals("zuhause-ganzkoerper-1", best(Equipment.Home, experience, Frequency.One))
            assertEquals("zuhause-ganzkoerper-2", best(Equipment.Home, experience, Frequency.Two))
            listOf(Frequency.Three, Frequency.Four, Frequency.FiveToSix).forEach {
                assertEquals("zuhause-ganzkoerper-3", best(Equipment.Home, experience, it))
            }
        }
    }

    @Test
    fun homeOnAnOlderServerFallsBackToTheFirstBuiltin() {
        val picked = ProgramSuggestion.pick(ProgramAnswers(equipment = Equipment.Home), listOf(program("gzclp")))
        assertEquals("gzclp", picked?.id)
    }

    @Test
    fun theAnswerSeedsMeineAusstattung() {
        assertEquals(HomeEquipment.Bodyweight, Equipment.Home.homeEquipment)
        assertEquals(HomeEquipment(), Equipment.Gym.homeEquipment)
        assertEquals(setOf(HomeItem.Dumbbells), Equipment.Dumbbells.homeEquipment.items)
    }

    @Test
    fun gymOneOrTwoIsFullBodyForEveryone() {
        Experience.entries.forEach { experience ->
            assertEquals("ganzkoerper-einsteiger-1", best(Equipment.Gym, experience, Frequency.One))
            assertEquals("ganzkoerper-einsteiger-2", best(Equipment.Gym, experience, Frequency.Two))
        }
    }

    @Test
    fun gymThreePlusByExperience() {
        listOf(Frequency.Three, Frequency.Four, Frequency.FiveToSix).forEach {
            assertEquals("ganzkoerper-einsteiger-3", best(Equipment.Gym, Experience.New, it))
        }
        assertEquals("ganzkoerper-einsteiger-3", best(Equipment.Gym, Experience.UnderAYear, Frequency.Three))
        assertEquals("oberkoerper-unterkoerper-4", best(Equipment.Gym, Experience.UnderAYear, Frequency.Four))
        assertEquals("oberkoerper-unterkoerper-4", best(Equipment.Gym, Experience.UnderAYear, Frequency.FiveToSix))
        assertEquals("push-pull-beine-3", best(Equipment.Gym, Experience.OverAYear, Frequency.Three))
        assertEquals("oberkoerper-unterkoerper-4", best(Equipment.Gym, Experience.OverAYear, Frequency.Four))
        assertEquals("push-pull-beine-6", best(Equipment.Gym, Experience.OverAYear, Frequency.FiveToSix))
    }

    @Test
    fun defaultsAreTwoNewGym() = assertEquals("ganzkoerper-einsteiger-2", ProgramSuggestion.bestId(ProgramAnswers()))

    @Test
    fun pickFallsBackToFirstBuiltinAndSkipsOwnPrograms() {
        val own = program("ganzkoerper-einsteiger-2", builtin = false)
        val first = program("gzclp")
        val listed = listOf(own, first, program("push-pull-beine-3"))
        assertEquals("gzclp", ProgramSuggestion.pick(ProgramAnswers(), listed)?.id)
        assertEquals(
            "push-pull-beine-3",
            ProgramSuggestion.pick(ProgramAnswers(Frequency.Three, Experience.OverAYear), listed)?.id,
        )
        assertNull(ProgramSuggestion.pick(ProgramAnswers(), listOf(own)))
    }

    @Test
    fun weeklyTargetIsTheAnswerAndFiveToSixSendsFive() {
        assertEquals(listOf(1, 2, 3, 4, 5), Frequency.entries.map(Frequency::weeklyTarget))
    }

    @Test
    fun healthIsTheOnlyStepWithoutSkip() {
        assertEquals(listOf(OnboardingStep.Health), OnboardingStep.entries.filterNot(OnboardingStep::skippable))
    }
}
