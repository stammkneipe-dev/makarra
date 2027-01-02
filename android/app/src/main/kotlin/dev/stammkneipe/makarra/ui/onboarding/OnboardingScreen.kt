package dev.stammkneipe.makarra.ui.onboarding

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.health.HealthAccess
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalLoading
import dev.stammkneipe.makarra.ui.JournalPage
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.JournalPanelHeading
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.ai.AiEntry
import dev.stammkneipe.makarra.ui.ai.LocalAiApi
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.journalPageWidth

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
 * The first-run onboarding (shared contract with iOS): welcome, Health, coach or self, frequency, background, plan.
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
        key(step) {
            JournalPage(stringResource(step.title), padding) {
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
    JournalPanel {
        JournalPanelHeading(stringResource(R.string.ai_title))
        Text(stringResource(R.string.onboarding_plan_choice_intro), style = MaterialTheme.typography.bodyLarge)
    }
    if (available == true) {
        AiEntry(kickoff = true, finish = callbacks.finishCoach)
        SecondaryButton(R.string.onboarding_self, self)
    } else {
        if (available == false) {
            Text(
                stringResource(R.string.onboarding_coach_unavailable),
                Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyLarge,
            )
        } else {
            JournalLoading(stringResource(R.string.skeleton_loading))
        }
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
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun StepBar(
    step: OnboardingStep,
    onBack: (OnboardingStep) -> Unit,
    onSkip: () -> Unit,
) {
    val previous = OnboardingStep.entries.getOrNull(step.ordinal - 1)
    Column(
        Modifier.fillMaxWidth().windowInsetsPadding(TopAppBarDefaults.windowInsets),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Row(
            Modifier
                .widthIn(max = journalPageWidth)
                .fillMaxWidth()
                .heightIn(min = Dash.largeTarget)
                .padding(vertical = Dash.unit)
                .padding(start = if (previous == null) Dash.edge else Dash.unit, end = Dash.row),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (previous != null) BackButton { onBack(previous) }
            Text(
                stringResource(R.string.onboarding_step_of, step.ordinal + 1, OnboardingStep.entries.size),
                Modifier.weight(1f),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (step.skippable) {
                TextButton(onClick = onSkip, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                    Text(stringResource(R.string.onboarding_skip))
                }
            }
        }
        Row(
            Modifier
                .widthIn(max = journalPageWidth)
                .fillMaxWidth()
                .padding(horizontal = Dash.edge)
                .padding(bottom = Dash.row),
            horizontalArrangement = Arrangement.spacedBy(Dash.unit),
        ) {
            OnboardingStep.entries.forEach { page ->
                val color = if (page <= step) MaterialTheme.colorScheme.primary else dashColors().hairline
                Spacer(Modifier.weight(1f).height(Dash.unit).background(color, Dash.chipRadius))
            }
        }
    }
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
private fun WelcomeStep(next: () -> Unit) {
    JournalPanel {
        JournalPanelHeading(stringResource(R.string.ai_title))
        Text(stringResource(R.string.onboarding_welcome_how), style = MaterialTheme.typography.bodyLarge)
    }
    Text(stringResource(R.string.onboarding_welcome_body), style = MaterialTheme.typography.bodyLarge)
    PrimaryButton(R.string.onboarding_next, next)
}

@Composable
internal fun PrimaryButton(
    label: Int,
    onClick: () -> Unit,
) {
    ProminentButton(onClick = onClick, modifier = Modifier.fillMaxWidth().heightIn(min = Dash.largeTarget)) {
        ButtonLabel(label)
    }
}

@Composable
internal fun SecondaryButton(
    label: Int,
    onClick: () -> Unit,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = Dash.largeTarget),
        shape = Dash.controlRadius,
    ) {
        ButtonLabel(label)
    }
}

@Composable
private fun ButtonLabel(label: Int) {
    Text(
        stringResource(label),
        style = MaterialTheme.typography.bodyLarge,
        fontWeight = FontWeight.SemiBold,
        textAlign = TextAlign.Center,
    )
}
