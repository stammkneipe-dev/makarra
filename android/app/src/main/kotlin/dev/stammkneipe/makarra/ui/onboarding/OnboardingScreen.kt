package dev.stammkneipe.makarra.ui.onboarding

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.health.HealthAccess
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.ai.AiEntry
import dev.stammkneipe.makarra.ui.ai.LocalAiApi
import dev.stammkneipe.makarra.ui.exercises.BackButton

/** What the flow reads from outside: the programs (null while loading) and Health Connect. */
class OnboardingInputs(
    val programs: List<Program>?,
    /** Null until read; read again after the permission sheet closes. */
    val health: HealthAccess?,
)

/** [access] null while unread; [asked] once the sheet was opened from this step. */
class HealthStepState(
    val access: HealthAccess?,
    val asked: Boolean,
)

/** What the flow can do outside itself. [requestHealth] opens the Health Connect permission sheet. */
class OnboardingCallbacks(
    val requestHealth: () -> Unit,
    val skip: () -> Unit,
    val finish: (OnboardingResult) -> Unit,
    val finishCoach: () -> Unit,
)

/**
 * The first-run onboarding (shared contract with iOS): welcome, frequency, background, Health Connect, plan.
 * Every step but Health has "Überspringen"; each step title is a TalkBack heading.
 */
@Composable
fun OnboardingFlow(
    inputs: OnboardingInputs,
    callbacks: OnboardingCallbacks,
    start: OnboardingStep = OnboardingStep.Welcome,
) {
    var step by rememberSaveable { mutableStateOf(start) }
    var frequency by rememberSaveable { mutableStateOf(Frequency.Two) }
    var experience by rememberSaveable { mutableStateOf(Experience.New) }
    var equipment by rememberSaveable { mutableStateOf(Equipment.Gym) }
    var healthAsked by rememberSaveable { mutableStateOf(false) }
    val answers = ProgramAnswers(frequency, experience, equipment)
    val next: () -> Unit = { OnboardingStep.entries.getOrNull(step.ordinal + 1)?.let { step = it } }
    Scaffold(
        topBar = { StepBar(step, onBack = { step = it }, onSkip = callbacks.skip) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dash.edge, vertical = Dash.pad),
            verticalArrangement = Arrangement.spacedBy(Dash.gap),
        ) {
            Text(
                stringResource(R.string.onboarding_step_of, step.ordinal + 1, OnboardingStep.entries.size),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                stringResource(step.title),
                style = MaterialTheme.typography.headlineMedium,
                modifier = Modifier.semantics { heading() },
            )
            when (step) {
                OnboardingStep.Welcome -> WelcomeStep(next)
                OnboardingStep.Health ->
                    HealthStep(
                        HealthStepState(inputs.health, healthAsked),
                        request = {
                            healthAsked = true
                            callbacks.requestHealth()
                        },
                        next = next,
                    )
                OnboardingStep.PlanChoice -> PlanChoiceStep(callbacks, next)
                OnboardingStep.Frequency -> FrequencyStep(frequency, { frequency = it }, next)
                OnboardingStep.Background ->
                    BackgroundStep(experience to equipment, { experience = it }, { equipment = it }, next)
                OnboardingStep.Plan -> SelfPlanStep(answers, inputs, callbacks)
            }
        }
    }
}

/** "Wie willst du planen?": the coach first, self-planning always available, never stranded. */
@Composable
private fun PlanChoiceStep(
    callbacks: OnboardingCallbacks,
    self: () -> Unit,
) {
    val api = LocalAiApi.current
    var available by remember(api) { mutableStateOf<Boolean?>(if (api == null) false else null) }
    LaunchedEffect(api) {
        available =
            try {
                api?.aiStatus()?.let { it.available && it.provider != null } == true
            } catch (ignored: ApiFailure) {
                false
            } catch (ignored: IllegalArgumentException) {
                false
            }
    }
    Paragraphs(R.string.onboarding_plan_choice_intro)
    if (available == true) {
        AiEntry(kickoff = true, finish = callbacks.finishCoach)
        TextButton(self, Modifier.fillMaxWidth()) { Text(stringResource(R.string.onboarding_self)) }
    } else {
        if (available == false) Text(stringResource(R.string.onboarding_coach_unavailable))
        PrimaryButton(R.string.onboarding_self, self)
    }
}

/** The self path's last page: the local suggestion, no coach entry. */
@Composable
private fun SelfPlanStep(
    answers: ProgramAnswers,
    inputs: OnboardingInputs,
    callbacks: OnboardingCallbacks,
) {
    val later = { callbacks.finish(OnboardingResult(answers.frequency, null, answers.equipment)) }
    PlanStep(
        inputs.programs?.let { ProgramSuggestion.pick(answers, it) },
        loading = inputs.programs == null,
        onOpen = { id -> callbacks.finish(OnboardingResult(answers.frequency, id, answers.equipment)) },
        onLater = later,
    )
}

/** Back to the previous step, and "Überspringen" on every step but Health. */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun StepBar(
    step: OnboardingStep,
    onBack: (OnboardingStep) -> Unit,
    onSkip: () -> Unit,
) {
    TopAppBar(
        title = {},
        navigationIcon = {
            OnboardingStep.entries.getOrNull(step.ordinal - 1)?.let { previous -> BackButton { onBack(previous) } }
        },
        actions = {
            if (step.skippable) {
                TextButton(onClick = onSkip, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                    Text(stringResource(R.string.onboarding_skip))
                }
            }
        },
    )
}

private val OnboardingStep.title: Int
    get() =
        when (this) {
            OnboardingStep.Welcome -> R.string.onboarding_welcome_title
            OnboardingStep.Health -> R.string.onboarding_health_title
            OnboardingStep.PlanChoice -> R.string.onboarding_plan_choice_title
            OnboardingStep.Frequency -> R.string.onboarding_frequency_title
            OnboardingStep.Background -> R.string.onboarding_background_title
            OnboardingStep.Plan -> R.string.onboarding_plan_title
        }

@Composable
private fun ColumnScope.WelcomeStep(next: () -> Unit) {
    Text(stringResource(R.string.onboarding_welcome_body), style = MaterialTheme.typography.bodyLarge)
    Text(stringResource(R.string.onboarding_welcome_how), style = MaterialTheme.typography.bodyLarge)
    PrimaryButton(R.string.onboarding_next, next)
}

/** The one filled button of a step, full width and at least 56dp so a big font scale grows it. */
@Composable
internal fun PrimaryButton(
    label: Int,
    onClick: () -> Unit,
) {
    ProminentButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = Dash.largeTarget)) {
        Text(stringResource(label))
    }
}
