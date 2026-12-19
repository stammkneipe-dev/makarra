package dev.stammkneipe.makarra.ui.home

import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseEquipment.Band
import dev.stammkneipe.makarra.model.ExerciseEquipment.Barbell
import dev.stammkneipe.makarra.model.ExerciseEquipment.Dumbbell
import dev.stammkneipe.makarra.model.ExerciseEquipment.Kettlebell
import dev.stammkneipe.makarra.model.HomeEquipment
import dev.stammkneipe.makarra.model.HomeItem
import dev.stammkneipe.makarra.model.ProgramEquipment
import dev.stammkneipe.makarra.model.ReadyWorkout
import dev.stammkneipe.makarra.model.WorkoutCategory
import dev.stammkneipe.makarra.model.WorkoutCategory.Core
import dev.stammkneipe.makarra.model.WorkoutCategory.FullBody
import dev.stammkneipe.makarra.model.WorkoutCategory.Home
import dev.stammkneipe.makarra.model.WorkoutCategory.LowerBody
import dev.stammkneipe.makarra.model.WorkoutFit
import dev.stammkneipe.makarra.ui.planning.program
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** ADR-037: `requires ⊆ available`, the app's section order, and the fallbacks for an older server. */
class HomeCatalogTest {
    private val gymProgram = program("gzclp").copy(categories = listOf(WorkoutCategory.Gym), requires = listOf(Barbell))
    private val homeProgram =
        program("zuhause-ganzkoerper-1", equipment = ProgramEquipment.Home)
            .copy(categories = listOf(Home), requires = emptyList())
    private val dumbbellProgram =
        program("kurzhantel-ganzkoerper-1", equipment = ProgramEquipment.Dumbbells)
            .copy(categories = listOf(WorkoutCategory.Dumbbells), requires = listOf(Dumbbell, Kettlebell))

    @Test
    fun bodyweightIsAlwaysThereAndEverythingElseMustBeChosen() {
        val none = HomeEquipment.Bodyweight.available
        assertTrue(WorkoutFit.fits(emptyList(), none))
        assertTrue(WorkoutFit.fits(listOf(ExerciseEquipment.Bodyweight), none))
        assertFalse(WorkoutFit.fits(listOf(Band), none))
        val band = HomeEquipment(gym = false, items = setOf(HomeItem.Band)).available
        assertTrue(WorkoutFit.fits(listOf(Band), band))
        assertFalse(WorkoutFit.fits(listOf(Band, Kettlebell), band))
        val both = HomeEquipment(gym = false, items = setOf(HomeItem.Band, HomeItem.Kettlebell)).available
        assertTrue(WorkoutFit.fits(listOf(Band, Kettlebell), both))
        assertFalse(WorkoutFit.fits(listOf(ExerciseEquipment.Other), both))
    }

    @Test
    fun theGymHasEverything() = assertTrue(WorkoutFit.fits(ExerciseEquipment.entries, HomeEquipment().available))

    @Test
    fun sectionsFollowTheAppOrderNotTheServerOrder() {
        val sections = HomeCatalog.programSections(listOf(dumbbellProgram, homeProgram, gymProgram), HomeEquipment())
        assertEquals(listOf(WorkoutCategory.Gym, Home, WorkoutCategory.Dumbbells), sections.map { it.category })
    }

    @Test
    fun bodyweightOnlySeesOnlyHomePrograms() {
        val all = listOf(gymProgram, homeProgram, dumbbellProgram)
        val sections = HomeCatalog.programSections(all, HomeEquipment.Bodyweight)
        assertEquals(listOf("zuhause-ganzkoerper-1"), sections.flatMap { it.items }.map { it.id })
    }

    @Test
    fun dumbbellProgramsNeedTheKettlebellTooBecauseOfTheGobletSquat() {
        val dumbbells = HomeEquipment(gym = false, items = setOf(HomeItem.Dumbbells))
        assertTrue(HomeCatalog.programSections(listOf(dumbbellProgram), dumbbells).isEmpty())
        val withBell = dumbbells.copy(items = setOf(HomeItem.Dumbbells, HomeItem.Kettlebell))
        assertEquals(1, HomeCatalog.programSections(listOf(dumbbellProgram), withBell).size)
    }

    @Test
    fun anOlderServerFallsBackToTheEquipmentTag() {
        val old = program("old-dumbbells", equipment = ProgramEquipment.Dumbbells)
        assertEquals(WorkoutCategory.Dumbbells, WorkoutFit.section(old))
        assertFalse(WorkoutFit.fits(WorkoutFit.requires(old), HomeEquipment.Bodyweight.available))
        assertTrue(WorkoutFit.fits(WorkoutFit.requires(program("old-gym")), HomeEquipment().available))
    }

    @Test
    fun readyWorkoutsGroupByFocusAndHideWhatTheEquipmentCannotDo() {
        val list =
            listOf(
                ready("core-10", listOf(Home, Core)),
                ready("band-15", listOf(Home, FullBody), listOf(Band)),
                ready("legs-15", listOf(Home, LowerBody)),
                ready("full-15", listOf(Home, FullBody)),
            )
        val bodyweight = HomeCatalog.readySections(list, HomeEquipment.Bodyweight)
        assertEquals(listOf(FullBody, LowerBody, Core), bodyweight.map { it.category })
        assertEquals(listOf("full-15"), bodyweight.first().items.map { it.id })
        val band = HomeCatalog.readySections(list, HomeEquipment(gym = false, items = setOf(HomeItem.Band)))
        assertEquals(listOf("band-15", "full-15"), band.first().items.map { it.id })
    }

    private fun ready(
        id: String,
        categories: List<WorkoutCategory>,
        requires: List<ExerciseEquipment> = emptyList(),
    ) = ReadyWorkout(id, id, null, categories, requires, 15, emptyList())
}
