package dev.stammkneipe.makarra.ui.planning

class PlanActiveActions(
    val adjust: () -> Unit = {},
    val routines: () -> Unit = {},
    val chooseProgram: () -> Unit = {},
    val createRoutine: () -> Unit = {},
)
