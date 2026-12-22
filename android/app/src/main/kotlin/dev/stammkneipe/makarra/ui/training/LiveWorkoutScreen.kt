package dev.stammkneipe.makarra.ui.training

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.scrollBy
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.recalculateWindowInsets
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.keepScreenOn
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseMove
import dev.stammkneipe.makarra.model.ExerciseSetting
import dev.stammkneipe.makarra.model.FloatingAction
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.PlateSettings
import dev.stammkneipe.makarra.model.SetType
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.openSetCount
import dev.stammkneipe.makarra.training.KeepScreenOn
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashMuted
import dev.stammkneipe.makarra.ui.LocalProfileAccess
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.exercises.ExerciseInfoHost
import dev.stammkneipe.makarra.ui.exercises.rememberExerciseInfoController
import dev.stammkneipe.makarra.ui.planning.LocalTemplateSaver
import dev.stammkneipe.makarra.ui.planning.SaveAsTemplateDialog
import dev.stammkneipe.makarra.ui.share.ShareCard
import dev.stammkneipe.makarra.ui.share.ShareCardPreview

/** The Kraft tab: "Training starten" without a draft, the live workout with one (issue #155 step 1). */
@Composable
fun KraftScreen(
    model: LiveWorkoutViewModel,
    today: () -> CalendarDate,
    onAddExercise: () -> Unit,
    sources: ExerciseSources = ExerciseSources(),
    idle: @Composable (onStartFree: () -> Unit) -> Unit = {},
) {
    val state by model.state.collectAsStateWithLifecycle()
    val freeTitle = stringResource(R.string.training_free_title)
    when (val current = state) {
        LiveState.Loading -> Box(Modifier.fillMaxSize())
        is LiveState.Idle ->
            StartScreen(
                notice = current.notice,
                onStart = { model.startFree(freeTitle, today()) },
                onDismiss = model::dismissNotice,
                extra = idle,
            )
        is LiveState.Active -> {
            val plates by model.plateSettings.collectAsStateWithLifecycle()
            val keepScreenOn by model.keepScreenOn.collectAsStateWithLifecycle()
            LiveWorkoutScreen(
                state = current,
                actions = ViewModelLiveActions(model),
                sources = sources,
                onAddExercise = onAddExercise,
                plates = plates,
                options =
                    LiveScreenOptions(
                        keepScreenOn = keepScreenOn,
                        onKeepScreenOnChange = model::setKeepScreenOn,
                        onForeground = model::refreshKeepScreenOn,
                    ),
            )
        }
        is LiveState.Posted ->
            PostedScreen(
                state = current,
                onDismissShare = model::dismissShare,
                onDismissNotice = model::dismissNotice,
            )
    }
}

/** Just posted (#172): the card, "Teilen", "Als Vorlage speichern" once the server has the session, and OK. */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
internal fun PostedScreen(
    state: LiveState.Posted,
    onDismissShare: () -> Unit,
    onDismissNotice: () -> Unit,
) {
    var showShare by rememberSaveable { mutableStateOf(false) }
    var savingTemplate by rememberSaveable { mutableStateOf(false) }
    val canSaveTemplate = state.savedOnServer && LocalTemplateSaver.current != null
    Scaffold(
        topBar = { TopAppBar(title = { Text(state.title) }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(EDGE),
        ) {
            state.notice?.let { NoticeBanner(it, onDismissNotice) }
            Surface(color = MaterialTheme.colorScheme.background, modifier = Modifier.fillMaxWidth()) {
                ShareCardPreview(state.session, state.week, state.title)
            }
            Spacer(Modifier.height(GAP))
            ProminentButton(
                onClick = { showShare = true },
                modifier = Modifier.fillMaxWidth().heightIn(min = TOUCH_TARGET),
            ) { Text(stringResource(R.string.share_share)) }
            // iOS FinishedWorkoutSection: "Als Vorlage speichern" right after sharing.
            if (canSaveTemplate) {
                Spacer(Modifier.height(GAP))
                OutlinedButton(
                    onClick = { savingTemplate = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = TOUCH_TARGET),
                ) { Text(stringResource(R.string.planning_save_as_template)) }
            }
            Spacer(Modifier.height(GAP))
            OutlinedButton(
                onClick = onDismissShare,
                modifier = Modifier.fillMaxWidth().heightIn(min = TOUCH_TARGET),
            ) { Text(stringResource(R.string.training_notice_ok)) }
        }
    }
    if (showShare) {
        ShareCard(state.session, state.week, state.title) { showShare = false }
    }
    if (savingTemplate) {
        SaveAsTemplateDialog(
            state.session,
            onSaved = { savingTemplate = false },
            onDismiss = { savingTemplate = false },
        )
    }
}

/**
 * What the rows can do, so the rows take no ViewModel. An interface so the
 * debug-only demo activity (store screenshots) can supply no-ops.
 */
@Suppress("TooManyFunctions") // One method per user action of LiveWorkoutViewModel.
interface LiveActions {
    fun toggle(
        exercise: LocalId,
        set: LocalId,
    )

    fun edit(
        exercise: LocalId,
        set: LocalId,
        reps: Int,
        weightKg: Double?,
    )

    /** Set type, RPE and RIR of one set (issue #288). */
    fun editEffort(
        exercise: LocalId,
        set: LocalId,
        setType: SetType,
        rpe: Double?,
        rir: Int?,
    )

    fun add(exercise: Exercise)

    /** Removes one open set; a done set or the exercise's last set is kept. */
    fun removeSet(
        exercise: LocalId,
        set: LocalId,
    )

    fun skipRest()

    fun startStopwatch(
        exercise: LocalId,
        set: LocalId,
    )

    fun completeStopwatch()

    /** The floating bar's one button (iOS `TrainingModel.perform`); a tap the draft has moved past does nothing. */
    fun perform(action: FloatingAction)

    fun linkWithNext(exercise: LocalId)

    fun unlink(exercise: LocalId)

    fun suggestWarmups(exercise: LocalId)

    fun addWorkSet(exercise: LocalId)

    fun addWarmupSet(exercise: LocalId)

    fun setRest(
        exercise: LocalId,
        seconds: Int,
    )

    fun copyPrevious(
        exercise: LocalId,
        set: LocalId,
    )

    fun toggleWarmup(
        exercise: LocalId,
        set: LocalId,
    )

    fun moveExercise(
        exercise: LocalId,
        move: ExerciseMove,
    )

    fun swap(
        exercise: LocalId,
        replacement: Exercise,
    )

    fun dismissNotice()

    fun finish()

    fun discard()
}

/** The production [LiveActions]: every call forwards to the [LiveWorkoutViewModel]. */
@Suppress("TooManyFunctions") // One forwarder per user action of LiveWorkoutViewModel.
class ViewModelLiveActions(
    private val model: LiveWorkoutViewModel,
) : LiveActions {
    override fun toggle(
        exercise: LocalId,
        set: LocalId,
    ) = model.toggle(exercise, set)

    override fun edit(
        exercise: LocalId,
        set: LocalId,
        reps: Int,
        weightKg: Double?,
    ) = model.edit(exercise, set, reps, weightKg)

    override fun editEffort(
        exercise: LocalId,
        set: LocalId,
        setType: SetType,
        rpe: Double?,
        rir: Int?,
    ) = model.editEffort(exercise, set, setType, rpe, rir)

    override fun add(exercise: Exercise) = model.addExercise(exercise)

    override fun removeSet(
        exercise: LocalId,
        set: LocalId,
    ) = model.removeSet(exercise, set)

    override fun skipRest() = model.skipRest()

    override fun startStopwatch(
        exercise: LocalId,
        set: LocalId,
    ) = model.startStopwatch(exercise, set)

    override fun completeStopwatch() = model.completeStopwatch()

    override fun perform(action: FloatingAction) = model.perform(action)

    override fun linkWithNext(exercise: LocalId) = model.linkWithNext(exercise)

    override fun unlink(exercise: LocalId) = model.unlink(exercise)

    override fun suggestWarmups(exercise: LocalId) = model.suggestWarmups(exercise)

    override fun addWorkSet(exercise: LocalId) = model.addWorkSet(exercise)

    override fun addWarmupSet(exercise: LocalId) = model.addWarmupSet(exercise)

    override fun setRest(
        exercise: LocalId,
        seconds: Int,
    ) = model.setRest(exercise, seconds)

    override fun copyPrevious(
        exercise: LocalId,
        set: LocalId,
    ) = model.copyPrevious(exercise, set)

    override fun toggleWarmup(
        exercise: LocalId,
        set: LocalId,
    ) = model.toggleWarmup(exercise, set)

    override fun moveExercise(
        exercise: LocalId,
        move: ExerciseMove,
    ) = model.moveExercise(exercise, move)

    override fun swap(
        exercise: LocalId,
        replacement: Exercise,
    ) = model.swapExercise(exercise, replacement)

    override fun dismissNotice() = model.dismissNotice()

    override fun finish() = model.finish()

    override fun discard() = model.discard()
}

/**
 * Whether [requestedPermissions] explicitly declares POST_NOTIFICATIONS. A null list means the package
 * manager gave no answer, so production keeps asking; only an explicit list without it skips the ask.
 */
internal fun hasDeclaredNotificationPermission(requestedPermissions: List<String>?): Boolean =
    requestedPermissions == null || Manifest.permission.POST_NOTIFICATIONS in requestedPermissions

/**
 * Whether the app declares POST_NOTIFICATIONS. A failed package-manager lookup keeps the production
 * behaviour and asks for the permission; the live Maestro variant removes it and skips the request.
 */
internal fun notificationPermissionDeclared(lookup: () -> List<String>?): Boolean =
    runCatching(lookup).getOrNull()?.let(::hasDeclaredNotificationPermission) ?: true

/**
 * "Training starten". The first start asks for the notification permission the workout notification needs;
 * the workout starts whatever the answer, a refusal only hides the notification.
 */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun StartScreen(
    notice: LiveNotice?,
    onStart: () -> Unit,
    onDismiss: () -> Unit,
    extra: @Composable (onStartFree: () -> Unit) -> Unit,
) {
    val context = LocalContext.current
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { onStart() }
    // A variant without POST_NOTIFICATIONS (the live Maestro app) must start without a permission request;
    // a lookup error keeps asking, as production always did.
    val declaresNotifications =
        remember(context) {
            notificationPermissionDeclared {
                context.packageManager
                    .getPackageInfo(
                        context.packageName,
                        PackageManager.PackageInfoFlags.of(PackageManager.GET_PERMISSIONS.toLong()),
                    ).requestedPermissions
                    ?.toList()
            }
        }
    val start = {
        val granted =
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
        if (granted || !declaresNotifications) onStart() else ask.launch(Manifest.permission.POST_NOTIFICATIONS)
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.destination_today)) },
                actions = { LocalProfileAccess.current?.invoke() },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (notice != null) NoticeBanner(notice, onDismiss)
            Box(Modifier.weight(1f).fillMaxWidth()) { extra(start) }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Suppress("LongParameterList", "LongMethod") // State, actions, callbacks, plates, sources, options and dialogs.
@Composable
fun LiveWorkoutScreen(
    state: LiveState.Active,
    actions: LiveActions,
    onAddExercise: () -> Unit,
    modifier: Modifier = Modifier,
    plates: PlateSettings = PlateSettings(),
    sources: ExerciseSources = ExerciseSources(),
    options: LiveScreenOptions = LiveScreenOptions(),
) {
    val draft = state.draft
    val finishing = state.finishing
    val notice = state.notice
    var confirmDiscard by rememberSaveable { mutableStateOf(false) }
    var confirmFinish by rememberSaveable { mutableStateOf(false) }
    var swapping by remember { mutableStateOf<LocalId?>(null) }
    var resting by remember { mutableStateOf<LocalId?>(null) }
    var remembering by remember { mutableStateOf<LocalId?>(null) }
    var ordering by rememberSaveable { mutableStateOf(false) }
    // Bumped when the settings editor closes, so the line under the exercise name rereads what was saved.
    var settingsVersion by remember { mutableIntStateOf(0) }
    val info = rememberExerciseInfoController(sources::exercise)
    val editor = remember { SetEditor() }
    val listState = rememberLazyListState()
    val density = LocalDensity.current
    val window = LocalWindowInfo.current
    val margin = with(density) { EDGE.toPx() }
    val row = editor.editedRow
    // The bar grows with its buttons and the keyboard; keep the edited row above it instead of
    // aligning the whole exercise, which hides a late set of a card taller than the space left.
    LaunchedEffect(editor.current, editor.barHeight, row, window.containerSize) {
        val selected = editor.current ?: return@LaunchedEffect
        val bounds = row?.takeIf { it.set == selected.set }?.bounds ?: return@LaunchedEffect
        val barTop = window.containerSize.height - editor.barHeight
        val overflow = bounds.bottom - (barTop - margin)
        if (overflow > 0f) listState.scrollBy(overflow)
    }
    val settings = sources.settings
    val handlers =
        ExerciseListHandlers(
            editor = editor,
            add = onAddExercise,
            swap = { swapping = it },
            info = info::show,
            rest = { resting = it },
            settings = { remembering = it },
            canRememberSettings = settings != null,
            settingsLine = settings?.let(::settingsReader),
            settingsVersion = settingsVersion,
        )
    // #214: the phone gong of a watch-recorded workout sounds only while this screen is resumed.
    // #373: the screen stays on only while it is resumed too; the flag goes with the composition.
    val resumed = rememberResumed(options.onForeground)
    val keepOn =
        KeepScreenOn.shouldKeepScreenOn(
            settingOn = options.keepScreenOn,
            workoutRunning = true,
            foreground = resumed,
        )
    Scaffold(
        // The tab host already occupies the system bars; standalone windows still need their insets.
        modifier = (if (keepOn) modifier.keepScreenOn() else modifier).fillMaxSize().recalculateWindowInsets(),
        topBar = {
            // iOS LiveTrainingView: the options menu leads, "Übung hinzufügen" trails.
            TopAppBar(
                title = {
                    Text(draft.title, Modifier.semantics { heading() }, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = {
                    WorkoutOptionsMenu(
                        draft = draft,
                        enabled = !finishing,
                        options = options,
                        choices =
                            WorkoutOptionChoices(
                                order = { ordering = true },
                                finishEarly = { confirmFinish = true },
                                discard = { confirmDiscard = true },
                            ),
                    )
                },
                actions = {
                    IconButton(
                        onClick = onAddExercise,
                        enabled = !finishing,
                        modifier = Modifier.size(Dash.largeTarget),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_add),
                            contentDescription = stringResource(R.string.training_add_exercise),
                        )
                    }
                },
            )
        },
        bottomBar = {
            Box(
                Modifier
                    // Outside the animation, so every frame of the bar growing reaches the rows.
                    .onSizeChanged { editor.barHeight = it.height }
                    .animateContentSize(tween(SET_TRANSITION_MS), alignment = Alignment.BottomStart),
            ) {
                SetAdjustmentBar(editor, draft, actions) {
                    LiveBottomBar(
                        draft = draft,
                        finishing = finishing,
                        onPerform = actions::perform,
                        onSkipRest = actions::skipRest,
                        onFinish = { confirmFinish = true },
                    )
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (notice != null) NoticeBanner(notice, onDismiss = actions::dismissNotice)
            ExerciseList(draft, actions, handlers, plates, listState)
        }
    }
    if (confirmDiscard) {
        DiscardDialog(
            onDiscard = {
                confirmDiscard = false
                actions.discard()
            },
            onCancel = { confirmDiscard = false },
        )
    }
    if (confirmFinish) {
        FinishDialog(
            openSets = draft.openSetCount,
            onFinish = {
                confirmFinish = false
                actions.finish()
            },
            onCancel = { confirmFinish = false },
        )
    }
    SwapDialog(swapping, draft, actions, sources) { swapping = null }
    draft.exercises.firstOrNull { it.id == resting }?.let { exercise ->
        RestDialog(
            exercise = exercise,
            onSave = { seconds ->
                actions.setRest(exercise.id, seconds)
                resting = null
            },
            onDismiss = { resting = null },
        )
    }
    if (settings != null) {
        draft.exercises.firstOrNull { it.id == remembering }?.let { exercise ->
            MachineSettingsDialog(exercise, settings) {
                remembering = null
                settingsVersion += 1
            }
        }
    }
    if (ordering) {
        OrderDialog(
            draft = draft,
            onMove = actions::moveExercise,
            onDismiss = { ordering = false },
        )
    }
    ExerciseInfoHost(info)
}

/** The swap sheet of the exercise [swapping] names, if any. */
@Composable
private fun SwapDialog(
    swapping: LocalId?,
    draft: WorkoutDraft,
    actions: LiveActions,
    sources: ExerciseSources,
    onClose: () -> Unit,
) {
    val swap = swapping?.let { id -> draft.exercises.firstOrNull { it.id == id } }

    if (swap != null) {
        val swapActions =
            SwapActions(
                pick = { replacement ->
                    onClose()
                    actions.swap(swap.id, replacement)
                },
                addNew = { replacement ->
                    onClose()
                    actions.add(replacement)
                },
            )
        SwapExerciseDialog(
            exercise = swap,
            actions = swapActions,
            onDismiss = onClose,
            loadExercises = sources.load,
            loadSimilar = sources.similar,
        )
    }
}

/** The row callbacks of the live list, bundled to keep the composable signatures short. */
internal data class ExerciseListHandlers(
    val add: () -> Unit,
    val swap: (LocalId) -> Unit,
    val info: (String) -> Unit,
    val editor: SetEditor = SetEditor(),
    val rest: (LocalId) -> Unit = {},
    val settings: (LocalId) -> Unit = {},
    val canRememberSettings: Boolean = false,
    /** Reads the stored machine settings of a catalog id for the line under the name; null shows none. */
    val settingsLine: (suspend (String) -> List<ExerciseSetting>)? = null,
    /** Changes after the settings editor closes, so the line reads again. */
    val settingsVersion: Int = 0,
)

@Composable
private fun ExerciseList(
    draft: WorkoutDraft,
    actions: LiveActions,
    handlers: ExerciseListHandlers,
    plates: PlateSettings = PlateSettings(),
    state: LazyListState = rememberLazyListState(),
) {
    LazyColumn(
        Modifier.fillMaxSize(),
        state = state,
        contentPadding = PaddingValues(EDGE),
        verticalArrangement = Arrangement.spacedBy(Dash.gap),
    ) {
        if (draft.exercises.isEmpty()) {
            item {
                DashCard {
                    DashMuted(stringResource(R.string.training_no_exercises))
                    ProminentButton(
                        onClick = handlers.add,
                        modifier = Modifier.fillMaxWidth().heightIn(min = TOUCH_TARGET),
                    ) { Text(stringResource(R.string.training_add_exercise)) }
                }
            }
        }
        itemsIndexed(draft.exercises, key = { _, exercise -> exercise.id.value }) { index, _ ->
            ExerciseCard(index, draft, actions, plates, handlers)
        }
    }
}

/** A message shown once: a refused superset link in the domain's English (issue #158), or why finish stopped. */
@Composable
private fun NoticeBanner(
    notice: LiveNotice,
    onDismiss: () -> Unit,
) {
    val text =
        when (notice) {
            is LiveNotice.LinkRefused -> notice.message
            is LiveNotice.PlanNotUpdated -> stringResource(R.string.training_plan_not_updated, notice.message)
            LiveNotice.NothingToPost -> stringResource(R.string.training_nothing_to_post)
            is LiveNotice.FinishFailed ->
                stringResource(
                    when (notice.failure) {
                        is ApiFailure.Network, is ApiFailure.Unavailable -> R.string.training_finish_offline
                        else -> R.string.training_finish_failed
                    },
                )
        }
    Surface(color = MaterialTheme.colorScheme.errorContainer, modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.padding(horizontal = EDGE, vertical = GAP), verticalAlignment = Alignment.CenterVertically) {
            Text(
                text,
                Modifier.weight(1f).semantics { liveRegion = LiveRegionMode.Polite },
                color = MaterialTheme.colorScheme.onErrorContainer,
            )
            TextButton(onClick = onDismiss, modifier = Modifier.heightIn(min = TOUCH_TARGET)) {
                Text(stringResource(R.string.training_notice_ok))
            }
        }
    }
}

@Composable
private fun DiscardDialog(
    onDiscard: () -> Unit,
    onCancel: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onCancel,
        title = { Text(stringResource(R.string.training_discard_title)) },
        text = { Text(stringResource(R.string.training_discard_text)) },
        confirmButton = { TextButton(onClick = onDiscard) { Text(stringResource(R.string.training_discard)) } },
        dismissButton = { TextButton(onClick = onCancel) { Text(stringResource(R.string.training_cancel)) } },
    )
}
