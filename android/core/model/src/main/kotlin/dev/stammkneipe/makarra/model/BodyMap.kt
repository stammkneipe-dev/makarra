package dev.stammkneipe.makarra.model

/** Which view of the body map shows (issue #285). A muscle can be on both sides. */
enum class BodySide {
    Front,
    Back,
}

/**
 * The tapped muscles of the session builder, in taxonomy order whatever the tap order. Pure, so the
 * screen, the ViewModel, and a unit test share one rule.
 */
data class BodyMapSelection(
    val side: BodySide = BodySide.Front,
    val muscles: Set<Muscle> = emptySet(),
) {
    val ordered: List<Muscle> get() = Muscle.entries.filter { it in muscles }

    val isEmpty: Boolean
        get() = muscles.isEmpty()

    fun isSelected(muscle: Muscle): Boolean = muscle in muscles

    fun toggle(muscle: Muscle): BodyMapSelection {
        val next = if (muscle in muscles) muscles - muscle else muscles + muscle
        return copy(muscles = next)
    }

    fun remove(muscle: Muscle): BodyMapSelection = copy(muscles = muscles - muscle)

    companion object {
        /** The groups drawn on each side; shoulders, forearms, and calves show on both. */
        fun groups(side: BodySide): List<Muscle> =
            when (side) {
                BodySide.Front ->
                    listOf(
                        Muscle.Shoulders,
                        Muscle.Chest,
                        Muscle.Biceps,
                        Muscle.Forearms,
                        Muscle.Abs,
                        Muscle.Quads,
                        Muscle.Calves,
                    )
                BodySide.Back ->
                    listOf(
                        Muscle.Shoulders,
                        Muscle.Back,
                        Muscle.Triceps,
                        Muscle.Forearms,
                        Muscle.Glutes,
                        Muscle.Hamstrings,
                        Muscle.Calves,
                    )
            }
    }
}
