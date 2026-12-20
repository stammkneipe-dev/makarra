package dev.stammkneipe.makarra.ui.planning

/** The unit actions the plan-editing capability allows: move a unit, edit it before it starts. */
data class UnitActions(
    val move: Boolean,
    val edit: Boolean,
)
