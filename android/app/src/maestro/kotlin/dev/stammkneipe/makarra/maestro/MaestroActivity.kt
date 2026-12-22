package dev.stammkneipe.makarra.maestro

import android.content.Context
import android.content.res.Configuration
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.DraftStore
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.NewStrengthSession
import dev.stammkneipe.makarra.model.WorkoutCommand
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.WorkoutEffect
import dev.stammkneipe.makarra.model.WorkoutReducer
import dev.stammkneipe.makarra.training.EffectHandler
import dev.stammkneipe.makarra.training.FinishOutcome
import dev.stammkneipe.makarra.training.Finisher
import dev.stammkneipe.makarra.training.TrainingPrefs
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.training.KraftScreen
import dev.stammkneipe.makarra.ui.training.LiveState
import dev.stammkneipe.makarra.ui.training.LiveWorkoutViewModel
import java.time.Instant
import java.util.Locale

private val fixedInstant: Instant = Instant.parse("2026-12-08T18:00:00Z")
private val fixedToday = CalendarDate("2026-12-08")

/**
 * Test-only host for the local Maestro suite (docs/android/maestro.md). It renders the real
 * [KraftScreen] / live workout composables with the real ViewModel and reducer, but a fresh
 * in-memory draft, a fixed clock and a [MaestroFinisher] instead of the app graph: no account,
 * no token store, no network and no Room/Health Connect writes. Lives only in src/maestro and
 * only in the opt-in "maestro" build type.
 */
class MaestroActivity : ComponentActivity() {
    private val drafts = MemoryStore(seedDraft())
    private val receipt = mutableStateOf<NewStrengthSession?>(null)

    private val model: LiveWorkoutViewModel by viewModels {
        viewModelFactory {
            initializer {
                val reducer = DefaultWorkoutReducer()
                val clock: () -> Instant = { fixedInstant }
                LiveWorkoutViewModel(
                    drafts = drafts,
                    reducer = reducer,
                    clock = clock,
                    effects = EffectHandler.None,
                    prefs = TrainingPrefs.Defaults,
                    finisher =
                        MaestroFinisher(drafts, reducer, clock) { body ->
                            receipt.value = body
                        },
                )
            }
        }
    }

    override fun attachBaseContext(newBase: Context) {
        Locale.setDefault(Locale.GERMANY)
        val config = Configuration(newBase.resources.configuration)
        config.setLocale(Locale.GERMANY)
        super.attachBaseContext(newBase.createConfigurationContext(config))
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            MakarraTheme(darkTheme = false) {
                val state by model.state.collectAsStateWithLifecycle()
                MaestroRoot(state, model, receipt.value)
            }
        }
    }
}

@Composable
private fun MaestroRoot(
    state: LiveState,
    model: LiveWorkoutViewModel,
    receipt: NewStrengthSession?,
) {
    if (state is LiveState.Posted) {
        ReceiptScreen(receipt)
    } else {
        KraftScreen(
            model = model,
            today = { fixedToday },
            onAddExercise = {},
        )
    }
}

@Composable
private fun ReceiptScreen(receipt: NewStrengthSession?) {
    Column(
        Modifier.fillMaxSize().safeDrawingPadding().padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text("Maestro-Beleg")
        if (receipt == null) {
            Text("MAESTRO-RECEIPT-MISSING")
            return@Column
        }
        Text("MAESTRO-SAVED exercises=${receipt.exercises.size}")
        receipt.exercises.forEach { exercise ->
            Text("MAESTRO-SAVED exercise=${exercise.exerciseId} sets=${exercise.sets.size}")
            (exercise.warmupSets + exercise.sets).forEachIndexed { index, set ->
                Text("MAESTRO-SAVED set=${index + 1} reps=${set.reps} kg=${set.weightKg}")
            }
        }
    }
}

/** In-memory draft store for the harness; never touches Room or a real app sandbox. */
private class MemoryStore(
    initial: WorkoutDraft,
) : DraftStore {
    private var draft: WorkoutDraft? = initial

    override suspend fun load(): WorkoutDraft? = draft

    override suspend fun save(draft: WorkoutDraft?) {
        this.draft = draft
    }
}

/**
 * A local [Finisher] replacement for FinishWorkout: runs the same Finish command, captures the
 * exact NewStrengthSession the app would POST as the receipt, clears the store and posts nothing.
 */
private class MaestroFinisher(
    private val drafts: DraftStore,
    private val reducer: WorkoutReducer,
    private val clock: () -> Instant,
    private val onPosted: (NewStrengthSession) -> Unit,
) : Finisher {
    override suspend fun finish(): FinishOutcome {
        val draft = drafts.load() ?: return FinishOutcome.NothingToPost
        val result = reducer.reduce(draft, WorkoutCommand.Finish, clock())
        val ready = result.effect
        if (ready !is WorkoutEffect.ReadyToPost) return FinishOutcome.NothingToPost
        onPosted(ready.body)
        drafts.save(null)
        return FinishOutcome.Posted
    }

    override suspend fun discard() {
        drafts.save(null)
    }

    override fun takePlanNotice(): String? = null
}

private fun seedDraft(): WorkoutDraft {
    val exercise =
        Exercise(
            id = "bench-press",
            userId = null,
            name = "bench-press",
            muscleGroup = "chest",
            kind = ExerciseKind.Strength,
            videoUrl = null,
            nameDe = "Bankdrücken",
            instructions = emptyList(),
            instructionsDe = emptyList(),
            displayName = "Bankdrücken",
            displayInstructions = emptyList(),
            imageCount = 0,
            createdAt = "2026-01-01T00:00:00Z",
            muscles = emptyList(),
            equipment = ExerciseEquipment.Barbell,
            notes = null,
            archivedAt = null,
            measure = ExerciseMeasure.Reps,
        )
    val reducer = DefaultWorkoutReducer()
    val started = reducer.free(fixedToday, "maestro-fixture", "Maestro-Training", fixedInstant)
    val withExercise = reducer.addExercise(started, exercise)
    val target = withExercise.exercises.single()
    val set = target.sets.single()
    return reducer
        .reduce(
            withExercise,
            WorkoutCommand.EditSet(target.id, set.id, reps = 8, weightKg = 60.0),
            fixedInstant,
        ).draft
}
