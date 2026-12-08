package dev.stammkneipe.makarra.ui.exercises

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.data.MirrorRepository
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.ErrorBody
import dev.stammkneipe.makarra.model.ErrorCode
import dev.stammkneipe.makarra.model.ErrorDetails
import dev.stammkneipe.makarra.model.ExerciseSetting
import dev.stammkneipe.makarra.model.Muscle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/** #154 acceptance on the ViewModels, with Room in memory and a fake API. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
@RunWith(RobolectricTestRunner::class)
class CatalogViewModelTest {
    private val api = CatalogFakeApi()
    private lateinit var db: MakarraDatabase
    private lateinit var mirror: MirrorRepository
    private var signedOut = 0

    @Before
    fun start() {
        Dispatchers.setMain(UnconfinedTestDispatcher())
        db =
            Room
                .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MakarraDatabase::class.java)
                .build()
        mirror = MirrorRepository(db, api) { "de" }
    }

    @After
    fun stop() {
        db.close()
        Dispatchers.resetMain()
    }

    @Test
    fun openingTheListRefreshesThenReadsTheMirror() =
        runTest {
            api.exercisesReply = { listOf(exercise("bench", "Bankdrücken"), exercise("squat", "Kniebeuge")) }
            val model = ExerciseListViewModel(mirror) { signedOut++ }

            val loaded = model.state.await { !it.refreshing && it.exercises.isNotEmpty() }
            assertEquals(listOf("bench", "squat"), loaded.exercises.map { it.id })
            assertEquals(listOf("exercises"), api.calls)

            model.search("knie")
            assertEquals(
                listOf("squat"),
                model.state.value.visible
                    .map { it.id },
            )
        }

    @Test
    fun aFailedRefreshKeepsTheMirroredRows() =
        runTest {
            api.exercisesReply = { listOf(exercise("bench", "Bankdrücken")) }
            mirror.refreshExercises()
            api.exercisesReply = { throw ApiFailure.Network(java.io.IOException("offline")) }

            val model = ExerciseListViewModel(mirror) { signedOut++ }

            val failed = model.state.await { !it.refreshing && it.failure != null }
            assertEquals(CatalogFailure.Offline, failed.failure)
            assertEquals(listOf("bench"), failed.exercises.map { it.id })
        }

    @Test
    fun a401SignsOut() =
        runTest {
            api.exercisesReply = { throw ApiFailure.Unauthorized(null) }
            val model = ExerciseListViewModel(mirror) { signedOut++ }
            model.state.await { !it.refreshing && it.failure != null }
            assertEquals(1, signedOut)
        }

    @Test
    fun a409OnCreateKeepsTheFormOpenWithTheServerMessage() =
        runTest {
            val message = "Eine Übung mit diesem Namen gibt es schon."
            val details = ErrorDetails(id = "bench", reason = "catalog_name")
            api.createReply = { throw ApiFailure.Conflict(ErrorBody(ErrorCode.Conflict, message, details)) }
            val model = OwnExerciseEditorViewModel(OwnExerciseEditorState.create(), api, mirror) { signedOut++ }
            model.edit { it.copy(name = "Bankdrücken", muscle = Muscle.Chest) }

            model.save()

            val failed = model.state.await { it.status is EditorStatus.Failed }
            assertEquals(EditorStatus.Failed(CatalogFailure.Server(message)), failed.status)
            assertEquals("Bankdrücken", failed.name)
            assertEquals(Muscle.Chest, failed.muscle)
            assertTrue(failed.canSave)
            assertEquals(listOf("createExercise Bankdrücken"), api.calls)
        }

    @Test
    fun aSavedExerciseIsInTheMirror() =
        runTest {
            val created = exercise("own-1", "Beinpresse", userId = "u1")
            api.createReply = { created }
            api.exercisesReply = { listOf(created) }
            val model = OwnExerciseEditorViewModel(OwnExerciseEditorState.create(), api, mirror) { signedOut++ }
            model.edit { it.copy(name = "Beinpresse", muscle = Muscle.Quads) }

            model.save()

            assertEquals(EditorStatus.Saved(created), model.state.await { it.status is EditorStatus.Saved }.status)
            assertEquals(listOf("own-1"), mirror.exercises().map { it.id })
        }

    @Test
    fun strengthWithoutAMuscleCannotBeSaved() {
        val state = OwnExerciseEditorState.create().copy(name = "Beinpresse")
        assertFalse(state.canSave)
        assertTrue(state.copy(kind = EditorKind.Cardio).canSave)
    }

    @Test
    fun theSixthSettingRowIsRefusedBeforeAnyCall() =
        runTest {
            api.settingsReply = { (1..4).map { ExerciseSetting("L$it", "$it") } }
            val model = MachineSettingsViewModel("leg-press", api) { signedOut++ }
            model.state.await { it.status == SettingsStatus.Editing }

            assertTrue(model.add())
            val fifth =
                model.state.value.rows
                    .last()
                    .key
            model.change(fifth, "Sitz", "4")
            assertFalse(model.add())
            assertFalse(model.state.value.canAdd)
            assertEquals(5, model.state.value.rows.size)
            assertEquals(listOf("exerciseSettings leg-press"), api.calls)

            model.save()

            model.state.await { it.status == SettingsStatus.Saved }
            assertEquals(listOf("exerciseSettings leg-press", "putExerciseSettings leg-press"), api.calls)
            val sent = api.sentSettings.single()
            assertEquals(5, sent.size)
            assertEquals(ExerciseSetting("Sitz", "4"), sent.last())
        }

    @Test
    fun putReplacesTheList() =
        runTest {
            api.settingsReply = { listOf(ExerciseSetting("Sitz", "4"), ExerciseSetting("Lehne", "2")) }
            val model = MachineSettingsViewModel("leg-press", api) { signedOut++ }
            model.state.await { it.status == SettingsStatus.Editing }

            model.remove(
                model.state.value.rows
                    .first()
                    .key,
            )
            model.save()

            model.state.await { it.status == SettingsStatus.Saved }
            assertEquals(listOf(ExerciseSetting("Lehne", "2")), api.sentSettings.single())
        }

    @Test
    fun aRepeatedLabelIsNotSent() =
        runTest {
            api.settingsReply = { listOf(ExerciseSetting("Sitz", "4")) }
            val model = MachineSettingsViewModel("leg-press", api) { signedOut++ }
            model.state.await { it.status == SettingsStatus.Editing }
            model.add()
            model.change(
                model.state.value.rows
                    .last()
                    .key,
                "sitz",
                "5",
            )

            model.save()

            assertFalse(model.state.value.canSave)
            assertEquals(emptyList(), api.sentSettings)
        }

    /** Room answers on its own threads, so this waits in real time, not the test scheduler's. */
    private suspend fun <T> StateFlow<T>.await(predicate: (T) -> Boolean): T =
        withContext(Dispatchers.Default) { withTimeout(AWAIT_MS) { first(predicate) } }

    private companion object {
        const val AWAIT_MS = 5_000L
    }
}
