package dev.stammkneipe.makarra.ui.planning

/** What the unit editor can do: edit the draft, add an exercise, pick the scope, save, leave. */
class UnitEditorActions(
    val edit: ((PlanDraft) -> PlanDraft) -> Unit,
    val addExercise: () -> Unit,
    val chooseScope: (EditScope) -> Unit,
    val save: () -> Unit,
    val applyPreview: () -> Unit,
    val back: () -> Unit,
)
