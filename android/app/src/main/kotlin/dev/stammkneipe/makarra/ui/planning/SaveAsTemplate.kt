package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.ProminentButton
import kotlinx.coroutines.launch

/** `POST /api/sessions/{id}/template` as the dialog needs it; the app graph signs out on a 401. */
fun interface TemplateSaver {
    suspend fun save(
        sessionId: String,
        title: String,
    ): Call<Template>
}

/**
 * The app's [TemplateSaver], provided once at the root like [dev.stammkneipe.makarra.ui.exercises.LocalGymEquipment].
 * Null (tests, previews, the demo) means "Als Vorlage speichern" is not offered.
 */
val LocalTemplateSaver = staticCompositionLocalOf<TemplateSaver?> { null }

/** `TemplateFromSession.title` length in openapi.json. */
private const val TITLE_MAX = 120

/** Where the dialog stands. */
internal sealed interface SaveStep {
    data object Editing : SaveStep

    data object Saving : SaveStep

    data class Saved(
        val template: Template,
    ) : SaveStep

    data class Failed(
        val failure: ApiFailure,
    ) : SaveStep
}

/**
 * "Als Vorlage speichern" for one logged strength [session], port of iOS `SaveAsTemplatePrompt`: asks for a name
 * (starting from the session's notes, like iOS), posts it, then says where the template is or why it failed.
 * [onSaved] runs after the user read the success; [onDismiss] after a cancel or a failure. Shared by the
 * finished-workout screen and the history (worker B, issue parity).
 */
@Composable
fun SaveAsTemplateDialog(
    session: StrengthSession,
    onSaved: (Template) -> Unit,
    onDismiss: () -> Unit,
) {
    val saver = LocalTemplateSaver.current ?: return
    val scope = rememberCoroutineScope()
    var title by rememberSaveable(session.id) { mutableStateOf(session.notes.orEmpty().take(TITLE_MAX)) }
    var step by remember(session.id) { mutableStateOf<SaveStep>(SaveStep.Editing) }
    when (val current = step) {
        SaveStep.Editing, SaveStep.Saving ->
            NameDialog(
                title = title,
                saving = current == SaveStep.Saving,
                onTitle = { title = it.take(TITLE_MAX) },
                onSave = {
                    step = SaveStep.Saving
                    scope.launch { step = saveTemplate(saver, session.id, title) }
                },
                onDismiss = onDismiss,
            )
        is SaveStep.Saved ->
            Outcome(
                title = stringResource(R.string.planning_template_saved),
                text = stringResource(R.string.planning_template_saved_text, current.template.title),
            ) { onSaved(current.template) }
        is SaveStep.Failed ->
            Outcome(stringResource(R.string.planning_template_not_saved), current.failure.planningText(), onDismiss)
    }
}

/** One save: the trimmed name to the server, the answer as the next step. */
internal suspend fun saveTemplate(
    saver: TemplateSaver,
    sessionId: String,
    title: String,
): SaveStep =
    when (val saved = saver.save(sessionId, title.trim())) {
        is Call.Ok -> SaveStep.Saved(saved.value)
        is Call.Err -> SaveStep.Failed(saved.failure)
    }

@Composable
private fun NameDialog(
    title: String,
    saving: Boolean,
    onTitle: (String) -> Unit,
    onSave: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = { if (!saving) onDismiss() },
        title = { PlanHeading(stringResource(R.string.planning_save_as_template)) },
        text = { SaveAsTemplateFields(title, saving, onTitle) },
        confirmButton = {
            ProminentButton(onClick = onSave, enabled = !saving && title.isNotBlank()) {
                Text(stringResource(R.string.planning_save))
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss, enabled = !saving) { Text(stringResource(R.string.programs_cancel)) }
        },
    )
}

/** The dialog's body, apart from the dialog so a Robolectric test can drive it (like `SwapExerciseContent`). */
@Composable
internal fun SaveAsTemplateFields(
    title: String,
    saving: Boolean,
    onTitle: (String) -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(Dash.gap)) {
        PlanCaption(stringResource(R.string.planning_template_from_session_hint))
        OutlinedTextField(
            value = title,
            onValueChange = onTitle,
            label = { Text(stringResource(R.string.planning_template_name)) },
            singleLine = true,
            enabled = !saving,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun Outcome(
    title: String,
    text: String,
    onDone: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDone,
        title = { Text(title) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onDone) { Text(stringResource(R.string.training_notice_ok)) } },
    )
}
