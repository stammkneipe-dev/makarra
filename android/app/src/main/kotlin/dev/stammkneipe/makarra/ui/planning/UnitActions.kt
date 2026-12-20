package dev.stammkneipe.makarra.ui.planning

/** The unit actions the plan-editing capability allows: move a unit, edit it before it starts. */
data class UnitActions(
    val move: Boolean,
    val edit: Boolean,
)

/** What the week list shows beyond its rows: the day filter, the new unit actions, the auto-plan note. */
data class PlanListFlags(
    val selectedDay: dev.stammkneipe.makarra.model.CalendarDate? = null,
    val unitActions: UnitActions = UnitActions(move = true, edit = true),
    /** A routine or program plans this window automatically: an empty week is not "nothing to do". */
    val autoPlans: Boolean = false,
)
