package dev.stammkneipe.makarra.ui.programs

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.NewProgram
import dev.stammkneipe.makarra.model.NewProgramWorkout
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.model.appRequestId
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashSectionTitle
import dev.stammkneipe.makarra.ui.Stepper
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.PlanningMirror
import dev.stammkneipe.makarra.ui.planning.signedIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * The composer's state without Compose, iOS `ProgramComposerDraft`: 1 to 7 own templates in order, rules from
 * the server. [requestId] is made once, so a retried save replays.
 */
data class ComposerDraft(
    val title: String = "",
    val sessionsPerWeek: Int = 3,
    val weeks: Int = 8,
    val hasDeload: Boolean = false,
    val deloadWeek: Int = 5,
    val templates: List<Template> = emptyList(),
    val requestId: String = appRequestId(),
) {
    val canSave: Boolean
        get() =
            title.isNotBlank() &&
                title.trim().length <= TITLE_MAX &&
                templates.size in WORKOUTS &&
                (!hasDeload || deloadWeek in 1..weeks)

    val body: NewProgram?
        get() =
            if (!canSave) {
                null
            } else {
                NewProgram(
                    clientRequestId = requestId,
                    title = title.trim(),
                    sessionsPerWeek = sessionsPerWeek,
                    weeks = weeks,
                    deloadWeek = if (hasDeload) deloadWeek else null,
                    workouts = templates.map { NewProgramWorkout(it.title, it.id) },
                )
            }

    fun sessions(delta: Int) = copy(sessionsPerWeek = (sessionsPerWeek + delta).coerceIn(SESSIONS))

    /** The lighter week stays inside the plan when it gets shorter. */
    fun weeks(delta: Int): ComposerDraft {
        val next = (weeks + delta).coerceIn(WEEKS)
        return copy(weeks = next, deloadWeek = deloadWeek.coerceAtMost(next))
    }

    fun deloadWeek(delta: Int) = copy(deloadWeek = (deloadWeek + delta).coerceIn(1, weeks))

    fun add(template: Template) = if (templates.size < WORKOUTS.last) copy(templates = templates + template) else this

    fun remove(index: Int) = copy(templates = templates.filterIndexed { i, _ -> i != index })

    fun move(
        index: Int,
        delta: Int,
    ): ComposerDraft {
        val target = index + delta
        if (index !in templates.indices || target !in templates.indices) return this
        val list = templates.toMutableList()
        list.add(target, list.removeAt(index))
        return copy(templates = list)
    }

    companion object {
        val WORKOUTS = 1..7
        val SESSIONS = 1..7
        val WEEKS = 1..26
        const val TITLE_MAX = 120
    }
}

data class ComposerState(
    val draft: ComposerDraft = ComposerDraft(),
    val templates: List<Template> = emptyList(),
    val saving: Boolean = false,
    val failure: ApiFailure? = null,
    val created: Program? = null,
)

/** "Aus Vorlagen zusammenstellen": `POST /api/programs` with the chosen own templates. Needs the server. */
class ProgramComposerViewModel(
    private val api: MakarraApi,
    private val mirror: PlanningMirror,
    private val onUnauthorized: suspend () -> Unit = {},
) : ViewModel() {
    private val mutableState = MutableStateFlow(ComposerState())
    val state: StateFlow<ComposerState> = mutableState.asStateFlow()

    /** Own templates: the mirror at once, refreshed when the server answers. */
    suspend fun loadTemplates() {
        mutableState.update { it.copy(templates = mirror.templates()) }
        if (signedIn(onUnauthorized) { mirror.refreshTemplates() } is Call.Ok) {
            mutableState.update { it.copy(templates = mirror.templates()) }
        }
    }

    fun edit(change: (ComposerDraft) -> ComposerDraft) =
        mutableState.update { if (it.saving) it else it.copy(draft = change(it.draft), failure = null) }

    fun save() {
        val current = mutableState.value
        val body = current.draft.body ?: return
        if (current.saving) return
        mutableState.update { it.copy(saving = true, failure = null) }
        viewModelScope.launch {
            when (val saved = signedIn(onUnauthorized) { api.createProgram(body).value }) {
                is Call.Ok -> mutableState.update { it.copy(saving = false, created = saved.value) }
                is Call.Err -> mutableState.update { it.copy(saving = false, failure = saved.failure) }
            }
        }
    }
}

/** iOS `ProgramComposer` ("Eigener Plan"): title, frequency, lighter week, templates in rotation. */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun ProgramComposerScreen(
    state: ComposerState,
    onEdit: ((ComposerDraft) -> ComposerDraft) -> Unit,
    onSave: () -> Unit,
    onClose: () -> Unit,
) {
    val draft = state.draft
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.programs_compose_title)) },
                navigationIcon = {
                    IconButton(onClick = onClose) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.programs_cancel))
                    }
                },
                actions = {
                    TextButton(
                        onClick = onSave,
                        enabled = draft.canSave && !state.saving,
                        modifier = Modifier.heightIn(min = Dash.touchTarget),
                    ) { Text(stringResource(R.string.planning_save)) }
                },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(Dash.edge),
            verticalArrangement = Arrangement.spacedBy(Dash.gap),
        ) {
            state.failure?.let { failure -> item { FailureText(failure) } }
            item {
                OutlinedTextField(
                    value = draft.title,
                    onValueChange = { text -> onEdit { it.copy(title = text.take(ComposerDraft.TITLE_MAX)) } },
                    label = { Text(stringResource(R.string.programs_field_title)) },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            item { Frequency(draft, onEdit) }
            item { DashSectionTitle(stringResource(R.string.programs_compose_workouts)) }
            itemsIndexed(draft.templates, key = { index, template -> "$index-${template.id}" }) { index, template ->
                WorkoutRow(index, template, draft.templates.size, onEdit)
            }
            item { AddWorkout(draft, state.templates, onEdit) }
            item {
                Text(
                    stringResource(R.string.programs_compose_hint),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun Frequency(
    draft: ComposerDraft,
    onEdit: ((ComposerDraft) -> ComposerDraft) -> Unit,
) {
    DashCard {
        val sessions = stringResource(R.string.programs_compose_sessions)
        StepLine(sessions, draft.sessionsPerWeek.toString()) { delta -> onEdit { it.sessions(delta) } }
        val weeks = stringResource(R.string.programs_compose_weeks)
        StepLine(weeks, draft.weeks.toString()) { delta -> onEdit { it.weeks(delta) } }
        Row(Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget), verticalAlignment = Alignment.CenterVertically) {
            Text(stringResource(R.string.programs_compose_deload), Modifier.weight(1f))
            Switch(checked = draft.hasDeload, onCheckedChange = { on -> onEdit { it.copy(hasDeload = on) } })
        }
        if (draft.hasDeload) {
            val week = stringResource(R.string.programs_compose_deload_week)
            StepLine(week, draft.deloadWeek.toString()) { delta -> onEdit { it.deloadWeek(delta) } }
        }
        Text(
            stringResource(R.string.programs_compose_deload_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
private fun StepLine(
    label: String,
    value: String,
    onStep: (Int) -> Unit,
) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Stepper(
            value,
            stringResource(R.string.planning_less, value, label) to
                stringResource(R.string.planning_more, value, label),
            onStep = onStep,
        )
    }
}

@Composable
private fun WorkoutRow(
    index: Int,
    template: Template,
    count: Int,
    onEdit: ((ComposerDraft) -> ComposerDraft) -> Unit,
) {
    val name = template.title
    DashCard {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
            if (index > 0) {
                IconButton(onClick = { onEdit { it.move(index, -1) } }) {
                    Icon(painterResource(R.drawable.ic_move_up), stringResource(R.string.training_move_up_label, name))
                }
            }
            if (index < count - 1) {
                IconButton(onClick = { onEdit { it.move(index, 1) } }) {
                    Icon(
                        painterResource(R.drawable.ic_move_down),
                        stringResource(R.string.training_move_down_label, name),
                    )
                }
            }
            IconButton(onClick = { onEdit { it.remove(index) } }) {
                Icon(painterResource(R.drawable.ic_close), stringResource(R.string.planning_remove_exercise, name))
            }
        }
    }
}

/** "Training hinzufügen": a menu of the own templates, up to seven workouts. */
@Composable
private fun AddWorkout(
    draft: ComposerDraft,
    templates: List<Template>,
    onEdit: ((ComposerDraft) -> ComposerDraft) -> Unit,
) {
    if (draft.templates.size >= ComposerDraft.WORKOUTS.last || templates.isEmpty()) return
    var open by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(
            onClick = { open = true },
            modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
        ) { Text(stringResource(R.string.programs_compose_add)) }
        DropdownMenu(expanded = open, onDismissRequest = { open = false }) {
            templates.forEach { template ->
                DropdownMenuItem(
                    text = { Text(template.title) },
                    onClick = {
                        open = false
                        onEdit { it.add(template) }
                    },
                )
            }
        }
    }
}
