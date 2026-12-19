package dev.stammkneipe.makarra.ui.home

import dev.stammkneipe.makarra.model.HomeEquipment
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.ReadyWorkout
import dev.stammkneipe.makarra.model.WorkoutCategory
import dev.stammkneipe.makarra.model.WorkoutFit

/** One titled block of a list: a category and its items, in the app's order. */
data class CategorySection<T>(
    val category: WorkoutCategory,
    val items: List<T>,
)

/**
 * Sections and the equipment filter of ADR-037. The app owns the order: places first (gym, home,
 * dumbbells), then body parts. Server order is kept inside a section.
 */
object HomeCatalog {
    val order: List<WorkoutCategory> =
        listOf(
            WorkoutCategory.Gym,
            WorkoutCategory.Home,
            WorkoutCategory.Dumbbells,
            WorkoutCategory.FullBody,
            WorkoutCategory.UpperBody,
            WorkoutCategory.LowerBody,
            WorkoutCategory.Core,
            WorkoutCategory.Mobility,
        )

    private val places = setOf(WorkoutCategory.Gym, WorkoutCategory.Home, WorkoutCategory.Dumbbells)

    /** Built-in programs that fit [equipment], by their first category. */
    fun programSections(
        programs: List<Program>,
        equipment: HomeEquipment,
    ): List<CategorySection<Program>> =
        sections(programs.filter { WorkoutFit.fits(WorkoutFit.requires(it), equipment.available) }, WorkoutFit::section)

    /**
     * Ready workouts that fit [equipment]. All of them live at home, so the section is the focus:
     * the first category that is not a place, else the first one.
     */
    fun readySections(
        workouts: List<ReadyWorkout>,
        equipment: HomeEquipment,
    ): List<CategorySection<ReadyWorkout>> = sections(workouts.filter { fits(it, equipment) }, ::focus)

    fun fits(
        workout: ReadyWorkout,
        equipment: HomeEquipment,
    ): Boolean = WorkoutFit.fits(workout.requires, equipment.available)

    private fun focus(workout: ReadyWorkout): WorkoutCategory? =
        workout.categories.firstOrNull { it !in places } ?: workout.categories.firstOrNull()

    private fun <T> sections(
        items: List<T>,
        section: (T) -> WorkoutCategory?,
    ): List<CategorySection<T>> {
        val grouped = items.groupBy(section)
        return order.mapNotNull { category -> grouped[category]?.let { CategorySection(category, it) } }
    }
}
