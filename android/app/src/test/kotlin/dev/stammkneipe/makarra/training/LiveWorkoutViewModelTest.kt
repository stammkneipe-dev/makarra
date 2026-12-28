package dev.stammkneipe.makarra.training

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.RestState
import dev.stammkneipe.makarra.model.WorkoutCommand
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.model.WorkoutEffect
import dev.stammkneipe.makarra.ui.training.LiveNotice
import dev.stammkneipe.makarra.ui.training.LiveState
import dev.stammkneipe.makarra.ui.training.LiveWorkoutViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Issue #155 acceptance with a memory [MemoryDraftStore] and the real [DefaultWorkoutReducer]. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still marked experimental.
class LiveWorkoutViewModelTest {
    private val store = MemoryDraftStore()
    private val clock = TestClock()
    private val effects = RecordingEffects()
    private val today = CalendarDate("2026-12-08")

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun model() = LiveWorkoutViewModel(store, DefaultWorkoutReducer(), clock, effects)

    private fun LiveWorkoutViewModel.draft(): WorkoutDraft = assertIs<LiveState.Active>(state.value).draft

    @Test
    fun everySavedDraftIsPublishedToTheWatch() {
        val published = mutableListOf<WorkoutDraft?>()
        val model =
            LiveWorkoutViewModel(store, DefaultWorkoutReducer(), clock, effects, onDraftChanged = { published.add(it) })

        model.startFree("A", today)
        model.addExercise(exercise())
        val exercise = model.draft().exercises.single()
        model.toggle(exercise.id, exercise.sets[0].id)

        // Initial sync (no draft), the start, and the toggle each publish; the last is the saved draft.
        assertNull(published.first())
        assertEquals(store.draft, published.last())
        assertTrue(published.size >= 3, published.toString())
    }

    @Test
    fun aWatchAppliedDraftRefreshesTheScreenWithoutRepublishing() {
        val published = mutableListOf<WorkoutDraft?>()
        val model =
            LiveWorkoutViewModel(store, DefaultWorkoutReducer(), clock, effects, onDraftChanged = { published.add(it) })
        model.startFree("A", today)
        model.addExercise(exercise())
        val exercise = model.draft().exercises.single()
        // The watch completes the set: the link saves that draft and hands it to the screen (#253).
        val applied =
            DefaultWorkoutReducer()
                .reduce(
                    assertNotNull(store.draft),
                    WorkoutCommand.CompleteSet(exercise.id, exercise.sets[0].id, 8, null),
                    clock.now,
                ).draft
        store.draft = applied
        val publishesBefore = published.size
        val effectsBefore = effects.seen.size

        runBlocking { model.refreshFromWatch(applied) }

        assertEquals(applied, model.draft())
        // No second publish and no new save: the store draft the link wrote is the one shown.
        assertEquals(publishesBefore, published.size)
        assertEquals(applied, effects.seen.last().second)
        assertEquals(WorkoutEffect.None, effects.seen.last().first)
        assertTrue(effects.seen.size > effectsBefore)
        // A refresh for another workout's draft cannot hijack this screen.
        runBlocking { model.refreshFromWatch(applied.copy(clientRequestId = "app-other")) }
        assertEquals(applied, model.draft())
    }

    @Test
    fun aFailedWatchPublishDoesNotBreakTheWorkout() {
        val failing: suspend (WorkoutDraft?) -> Unit = { throw IllegalStateException("no peer") }
        val model = LiveWorkoutViewModel(store, DefaultWorkoutReducer(), clock, effects, onDraftChanged = failing)

        model.startFree("A", today)
        model.addExercise(exercise())
        val exercise = model.draft().exercises.single()
        model.toggle(exercise.id, exercise.sets[0].id)

        assertEquals(true, assertNotNull(store.draft).exercises[0].sets[0].done)
        assertEquals(store.draft, model.draft())
    }

    @Test
    fun withoutADraftTheScreenIsIdle() {
        assertEquals(LiveState.Idle(), model().state.value)
    }

    @Test
    fun freeStartPersistsADraftWithAFreshAppId() {
        val model = model()
        model.startFree("Freies Training", today)

        val saved = assertNotNull(store.draft)
        assertTrue(saved.clientRequestId.startsWith("app-"), saved.clientRequestId)
        assertEquals("Freies Training", saved.title)
        assertEquals(today, saved.performedOn)
        assertEquals(clock.now, saved.startedAt)
        assertEquals(saved, model.draft())
    }

    @Test
    fun twoStartsGiveTwoIds() {
        model().startFree("A", today)
        val first = assertNotNull(store.draft).clientRequestId
        store.draft = null
        model().startFree("B", today)
        assertTrue(first != assertNotNull(store.draft).clientRequestId)
    }

    @Test
    fun aSecondStartIsRefused() {
        val model = model()
        model.startFree("A", today)
        val first = store.draft
        model.startFree("B", today)
        assertEquals(first, store.draft)
        assertEquals(1, store.saves)
    }

    @Test
    fun toggleMarksTheSetDoneSavesAndStartsRest() {
        val model = model()
        model.startFree("A", today)
        model.addExercise(exercise())
        val exercise = model.draft().exercises.single()

        model.toggle(exercise.id, exercise.sets[0].id)

        val saved = assertNotNull(store.draft)
        assertEquals(true, saved.exercises[0].sets[0].done)
        assertEquals(saved, model.draft())
        assertEquals(RestState.Running(clock.now.plusSeconds(120), 120), saved.rest)
        assertEquals(WorkoutEffect.RestStarted(clock.now.plusSeconds(120), 120), effects.effects.last())
    }

    @Test
    fun aNewViewModelReloadsTheDraft() {
        val first = model()
        first.startFree("A", today)
        first.addExercise(exercise())
        val exercise = first.draft().exercises.single()
        first.toggle(exercise.id, exercise.sets[0].id)

        val second = model()

        assertEquals(store.draft, second.draft())
        assertEquals(
            true,
            second
                .draft()
                .exercises[0]
                .sets[0]
                .done,
        )
    }

    @Test
    fun bikeExercisesCannotBeAdded() {
        val model = model()
        model.startFree("A", today)
        val saves = store.saves

        model.addExercise(exercise("bike", kind = ExerciseKind.Bike))

        assertEquals(emptyList(), model.draft().exercises)
        assertEquals(saves, store.saves)
    }

    @Test
    fun editReplacesRepsAndWeight() {
        val model = model()
        model.startFree("A", today)
        model.addExercise(exercise())
        val exercise = model.draft().exercises.single()

        model.edit(exercise.id, exercise.sets[0].id, reps = 5, weightKg = 82.5)

        val set = assertNotNull(store.draft).exercises[0].sets[0]
        assertEquals(5, set.reps)
        assertEquals(82.5, set.weightKg)
    }

    @Test
    fun editsAcceptApiMaximaAndRejectTheWholeInvalidEdit() {
        val model = model()
        model.startFree("A", today)
        model.addExercise(exercise())
        val exercise = model.draft().exercises.single()
        val setId = exercise.sets.first().id
        model.edit(exercise.id, setId, reps = 100, weightKg = 500.0)
        val saved = assertNotNull(store.draft).exercises[0].sets[0]
        assertEquals(100, saved.reps)
        assertEquals(500.0, saved.weightKg)

        model.edit(exercise.id, setId, reps = 101, weightKg = 60.0)
        assertEquals(saved, assertNotNull(store.draft).exercises[0].sets[0])
        model.edit(exercise.id, setId, reps = 8, weightKg = 500.01)
        assertEquals(saved, assertNotNull(store.draft).exercises[0].sets[0])
    }

    @Test
    fun aNegativeWeightKeepsThePreviousValue() {
        val model = model()
        model.startFree("A", today)
        model.addExercise(exercise())
        val exercise = model.draft().exercises.single()
        model.edit(exercise.id, exercise.sets[0].id, reps = 8, weightKg = 60.0)

        model.edit(exercise.id, exercise.sets[0].id, reps = 8, weightKg = -2.5)

        assertEquals(60.0, assertNotNull(store.draft).exercises[0].sets[0].weightKg)
    }

    @Test
    fun removingAnOpenSetSavesAndPublishesTheShorterDraft() {
        val published = mutableListOf<WorkoutDraft?>()
        val model =
            LiveWorkoutViewModel(store, DefaultWorkoutReducer(), clock, effects, onDraftChanged = { published.add(it) })
        model.startFree("A", today)
        model.addExercise(exercise())
        val starter = model.draft().exercises.single()
        model.addWorkSet(starter.id)
        val two = model.draft().exercises.single()

        model.removeSet(two.id, two.sets[0].id)

        val one = model.draft().exercises.single()
        assertEquals(1, one.sets.size)
        assertEquals(one, store.draft?.exercises?.single())
        assertEquals(store.draft, published.last())
    }

    @Test
    fun theLastAndADoneSetStayWhileRestGoesOn() {
        val model = model()
        model.startFree("A", today)
        model.addExercise(exercise())
        val starter = model.draft().exercises.single()

        // The only set of the exercise cannot go.
        model.removeSet(starter.id, starter.sets[0].id)
        val kept = model.draft().exercises.single()
        assertEquals(1, kept.sets.size)

        model.addWorkSet(starter.id)
        val two = model.draft().exercises.single()
        model.toggle(two.id, two.sets[0].id)
        val resting = model.draft()
        assertIs<RestState.Running>(resting.rest)

        // A done set cannot go, and removing the open one leaves the rest running.
        model.removeSet(two.id, two.sets[0].id)
        val stillTwo = model.draft().exercises.single()
        assertEquals(2, stillTwo.sets.size)
        model.removeSet(two.id, two.sets[1].id)
        val shorter = model.draft()
        val entry = shorter.exercises.single()
        assertEquals(1, entry.sets.size)
        assertEquals(resting.rest, shorter.rest)
    }

    @Test
    fun actionsWithoutADraftDoNothing() {
        val model = model()
        model.addExercise(exercise())
        assertNull(store.draft)
        assertEquals(0, store.saves)
    }
}

/** Issue #159 through the ViewModel: the effect handler sees the end, the screen goes idle or says why. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still marked experimental.
class FinishFromScreenTest {
    private val store = MemoryDraftStore()
    private val effects = RecordingEffects()

    private class ScriptedFinisher(
        private val store: MemoryDraftStore,
        var next: FinishOutcome,
        var notice: String? = null,
    ) : Finisher {
        override suspend fun finish(): FinishOutcome = next.also { if (it == FinishOutcome.Posted) store.save(null) }

        override suspend fun discard() = store.save(null)

        override fun takePlanNotice(): String? = notice.also { notice = null }
    }

    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    private fun started(finisher: Finisher): LiveWorkoutViewModel =
        LiveWorkoutViewModel(store, DefaultWorkoutReducer(), TestClock(), effects, finisher = finisher)
            .also { it.startFree("Frei", CalendarDate("2026-12-08")) }

    @Test
    fun postedGoesIdleAndStopsTheService() {
        val model = started(ScriptedFinisher(store, FinishOutcome.Posted))
        model.finish()
        assertEquals(LiveState.Idle(), model.state.value)
        assertEquals(WorkoutEffect.DraftCleared to null, effects.seen.last())
    }

    @Test
    fun aPostedWorkoutWithDoneSetsStaysForSharing() {
        val model = started(ScriptedFinisher(store, FinishOutcome.Posted))
        model.addExercise(exercise())
        val draft = assertIs<LiveState.Active>(model.state.value).draft
        model.toggle(draft.exercises[0].id, draft.exercises[0].sets[0].id)

        model.finish()

        val posted = assertIs<LiveState.Posted>(model.state.value)
        assertEquals("Frei", posted.title)
        assertEquals(listOf("bench"), posted.session.exercises.map { it.exerciseDisplayName })
        assertEquals(null, posted.week)
        model.dismissShare()
        assertEquals(LiveState.Idle(), model.state.value)
    }

    @Test
    fun aPlanConflictIsShownOnceAfterPosting() {
        val model = started(ScriptedFinisher(store, FinishOutcome.Posted, notice = "Plan is already done."))
        model.finish()
        assertEquals(LiveState.Idle(LiveNotice.PlanNotUpdated("Plan is already done.")), model.state.value)
        model.dismissNotice()
        assertEquals(LiveState.Idle(), model.state.value)
    }

    @Test
    fun aFailureKeepsTheWorkoutAndSaysSo() {
        val failure = ApiFailure.Unavailable(null)
        val model = started(ScriptedFinisher(store, FinishOutcome.Failed(failure)))
        model.finish()
        val active = assertIs<LiveState.Active>(model.state.value)
        assertEquals(LiveNotice.FinishFailed(failure), active.notice)
        assertEquals(false, active.finishing)
        assertNotNull(store.draft)
    }

    @Test
    fun discardGoesIdleAndStopsTheService() {
        val model = started(ScriptedFinisher(store, FinishOutcome.Posted))
        model.discard()
        assertNull(store.draft)
        assertEquals(LiveState.Idle(), model.state.value)
        assertEquals(WorkoutEffect.Discarded to null, effects.seen.last())
    }

    @Test
    fun keepScreenOnIsReadPersistedAndRereadFromThePrefs() {
        val prefs = MemoryTrainingPrefs()
        val model = LiveWorkoutViewModel(store, DefaultWorkoutReducer(), TestClock(), effects, prefs)
        model.startFree("A", CalendarDate("2026-12-08"))
        assertFalse(model.keepScreenOn.value)

        model.setKeepScreenOn(true)

        assertEquals(true, prefs.keepScreenOn)
        assertEquals(true, model.keepScreenOn.value)
        // Changed in Einstellungen while the workout runs: the next resume rereads it.
        prefs.keepScreenOn = false
        model.refreshKeepScreenOn()
        assertFalse(model.keepScreenOn.value)
    }
}

/** The device-only switches in memory; the default of #373 is off. */
private class MemoryTrainingPrefs : TrainingPrefs {
    var keepScreenOn = TrainingPrefs.KEEP_SCREEN_ON_DEFAULT

    override suspend fun suggestWarmups() = TrainingPrefs.SUGGEST_WARMUPS_DEFAULT

    override suspend fun setSuggestWarmups(on: Boolean) = Unit

    override suspend fun keepScreenOn() = keepScreenOn

    override suspend fun setKeepScreenOn(on: Boolean) {
        keepScreenOn = on
    }
}
