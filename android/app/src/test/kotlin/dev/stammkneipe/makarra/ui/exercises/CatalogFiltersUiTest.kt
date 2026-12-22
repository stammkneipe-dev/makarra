package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.DraftExercise
import dev.stammkneipe.makarra.model.DraftSet
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMeasure
import dev.stammkneipe.makarra.model.ExerciseMuscle
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.model.GymWrite
import dev.stammkneipe.makarra.model.HealthRecorder
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.MuscleRole
import dev.stammkneipe.makarra.model.RestState
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.settings.GymStore
import dev.stammkneipe.makarra.ui.training.SwapActions
import dev.stammkneipe.makarra.ui.training.SwapExerciseContent
import kotlinx.coroutines.launch
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.lang.reflect.Proxy
import java.time.Instant
import kotlin.test.assertEquals
import kotlin.test.assertTrue

private val unexpectedGymApi: MakarraApi =
    // SAFETY: the proxy is created for exactly the MakarraApi interface, so the cast cannot fail.
    Proxy.newProxyInstance(MakarraApi::class.java.classLoader, arrayOf(MakarraApi::class.java)) { _, method, _ ->
        throw AssertionError("unexpected API call ${method.name}")
    } as MakarraApi

private class GymTestApi : MakarraApi by unexpectedGymApi {
    var gyms = listOf<Gym>()
    var activateFailure: ApiFailure? = null
    var clearFailure: ApiFailure? = null
    val writes = mutableListOf<String>()

    override suspend fun gyms(): List<Gym> = gyms

    override suspend fun createGym(body: GymWrite): Gym = throw AssertionError("createGym")

    override suspend fun updateGym(
        id: String,
        body: GymWrite,
    ): Gym = throw AssertionError("updateGym")

    override suspend fun deleteGym(id: String) {
        writes += "delete $id"
        gyms = gyms.filterNot { it.id == id }
    }

    override suspend fun activateGym(id: String): Gym {
        writes += "activate $id"
        activateFailure?.let { throw it }
        gyms = gyms.map { it.copy(active = it.id == id) }
        return gyms.first { it.id == id }
    }

    override suspend fun clearActiveGym() {
        writes += "clearActiveGym"
        clearFailure?.let { throw it }
        gyms = gyms.map { it.copy(active = false) }
    }
}

private fun gym(
    id: String,
    name: String,
    equipment: List<ExerciseEquipment>,
    active: Boolean,
) = Gym(
    id = id,
    name = name,
    equipment = equipment,
    active = active,
    createdAt = "2026-12-15T10:00:00Z",
)

@Composable
private fun GymHost(
    store: GymStore,
    content: @Composable () -> Unit,
) {
    val gyms by store.gyms.collectAsStateWithLifecycle()
    val onlyMine by store.onlyMine.collectAsStateWithLifecycle()
    val switching by store.switching.collectAsStateWithLifecycle()
    val failure by store.failure.collectAsStateWithLifecycle()
    val scope = rememberCoroutineScope()
    val activeGym = gyms.firstOrNull { it.active }
    val equipment = activeGym?.equipment?.takeIf { it.isNotEmpty() }
    val gymScope =
        GymScopeState(
            active = activeGym != null,
            onlyMine = onlyMine,
            toggle = store::toggleOnlyMine,
            selection =
                GymSelection(
                    gyms = gyms,
                    activeGymId = activeGym?.id,
                    switching = switching,
                    failure = failure,
                    activate = { id -> scope.launch { store.activate(id) } },
                    clearPreference = { scope.launch { store.clearPreference() } },
                ),
        )
    LaunchedEffect(store) { store.load() }
    CompositionLocalProvider(
        LocalGymEquipment provides equipment,
        LocalGymScope provides gymScope,
        content = content,
    )
}

/** #363 and #436: compact filters, temporary home shortcut, shared gym switching on pickers. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class CatalogFiltersUiTest {
    @get:Rule
    val compose = createComposeRule()

    private val bench =
        exercise("bench", "Bankdrücken").copy(
            equipment = ExerciseEquipment.Barbell,
            equipmentFree = false,
            muscleGroup = "chest",
            muscles = listOf(ExerciseMuscle(Muscle.Chest, MuscleRole.Primary)),
        )
    private val curl =
        exercise("curl", "Kurzhantel-Curl").copy(
            equipment = ExerciseEquipment.Dumbbell,
            equipmentFree = false,
            muscleGroup = "biceps",
            muscles = listOf(ExerciseMuscle(Muscle.Biceps, MuscleRole.Primary)),
        )
    private val pushup =
        exercise("pushup", "Liegestütze").copy(
            equipment = ExerciseEquipment.Bodyweight,
            equipmentFree = true,
            muscleGroup = "chest",
            muscles = listOf(ExerciseMuscle(Muscle.Chest, MuscleRole.Primary)),
        )
    private val legacy =
        exercise("legacy", "Alt ohne Feld").copy(
            equipment = ExerciseEquipment.Bodyweight,
            equipmentFree = null,
            muscleGroup = "chest",
            muscles = listOf(ExerciseMuscle(Muscle.Chest, MuscleRole.Primary)),
        )

    private fun showPicker(
        exercises: List<Exercise>,
        store: GymStore? = null,
    ) {
        compose.setContent {
            MakarraTheme {
                if (store == null) {
                    ExercisePicker(exercises, onPick = {})
                } else {
                    GymHost(store) { ExercisePicker(exercises, onPick = {}) }
                }
            }
        }
    }

    private fun waitForText(text: String) {
        compose.waitUntil(5_000) {
            compose
                .onAllNodes(
                    androidx.compose.ui.test
                        .hasText(text),
                ).fetchSemanticsNodes()
                .isNotEmpty()
        }
    }

    private fun pickEquipment(
        first: String,
        second: String? = null,
    ) {
        compose.onNodeWithText("Gerät").performClick()
        compose.onNodeWithText(first).performClick()
        if (second != null) {
            compose.onNodeWithText("Gerät: $first").performClick()
            compose.onNodeWithText(second).performClick()
        }
    }

    @Test
    fun equipmentAndMuscleFiltersCombineAndResetKeepsQuery() {
        showPicker(listOf(bench, curl, pushup, legacy))
        compose.waitForIdle()

        pickEquipment("Kurzhantel", "Langhantel")
        compose.onNodeWithText("Bankdrücken").assertIsDisplayed()
        compose.onNodeWithText("Kurzhantel-Curl").assertIsDisplayed()
        compose.onNodeWithText("Liegestütze").assertDoesNotExist()

        compose.onNodeWithText("Muskelgruppe").performClick()
        compose.onNodeWithText("Brust").performClick()
        compose.onNodeWithText("Bankdrücken").assertIsDisplayed()
        compose.onNodeWithText("Kurzhantel-Curl").assertDoesNotExist()
        compose.onNodeWithText("Liegestütze").assertDoesNotExist()

        compose.onNode(hasSetTextAction()).performTextInput("bank")
        compose.waitForIdle()
        compose.onNodeWithText("Bankdrücken").assertIsDisplayed()

        compose.onNodeWithText("Filter zurücksetzen").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Gerät").assertIsDisplayed()
        compose.onNodeWithText("Muskelgruppe").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assertTextContains("bank")
        compose.onNodeWithText("Bankdrücken").assertIsDisplayed()
        compose.onNodeWithText("Kurzhantel-Curl").assertDoesNotExist()
    }

    @Test
    fun homeShortcutFiltersOnlyExplicitEquipmentFreeAndTogglesOff() {
        showPicker(listOf(bench, curl, pushup, legacy))
        compose.waitForIdle()

        compose.onNodeWithText("Ohne Geräte").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Liegestütze").assertIsDisplayed()
        compose.onNodeWithText("Bankdrücken").assertDoesNotExist()
        compose.onNodeWithText("Kurzhantel-Curl").assertDoesNotExist()
        compose.onNodeWithText("Alt ohne Feld").assertDoesNotExist()
        compose.onNodeWithText("Ohne Geräte").assertIsSelected()
        compose.onNodeWithText("Gerät: Ohne Geräte").assertDoesNotExist()
        compose.onNodeWithText("Gerät").assertIsDisplayed()

        compose.onNodeWithText("Ohne Geräte").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Bankdrücken").assertIsDisplayed()
        compose.onNodeWithText("Kurzhantel-Curl").assertIsDisplayed()
        compose.onNodeWithText("Liegestütze").assertIsDisplayed()
    }

    @Test
    fun missingEquipmentFreeDisablesOhneGeraeteAndShowsRefreshHint() {
        showPicker(listOf(bench.copy(equipmentFree = null), legacy))
        compose.waitForIdle()

        compose.onNodeWithText("Ohne Geräte").assertIsNotEnabled()
        compose
            .onNodeWithText("Katalog aktualisieren, um nach „Ohne Geräte“ zu filtern.")
            .assertIsDisplayed()
        compose.onNodeWithText("Alt ohne Feld").assertIsDisplayed()
    }

    @Test
    fun emptyStateForFiltersExplainsAndResetsWithoutClearingQuery() {
        showPicker(listOf(bench, pushup))
        compose.waitForIdle()

        compose.onNode(hasSetTextAction()).performTextInput("bank")
        compose.onNodeWithText("Ohne Geräte").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Keine Übung passt zu den Filtern").assertIsDisplayed()

        compose
            .onAllNodes(
                androidx.compose.ui.test
                    .hasText("Filter zurücksetzen"),
            ).onFirst()
            .performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertTextContains("bank")
        compose.onNodeWithText("Bankdrücken").assertIsDisplayed()
        compose.onNodeWithText("Liegestütze").assertDoesNotExist()
    }

    @Test
    fun switchingTwoGymsReranksHintsAndKeepsQueryAndFilters() {
        val api = GymTestApi()
        api.gyms =
            listOf(
                gym("g1", "Studio", listOf(ExerciseEquipment.Barbell), active = true),
                gym("g2", "Zuhause", listOf(ExerciseEquipment.Dumbbell), active = false),
            )
        val store = GymStore(api) { error("signed out") }
        showPicker(listOf(bench, curl, pushup), store)
        waitForText("Gym: Studio")

        compose.onNode(hasSetTextAction()).performTextInput("ü")
        compose.onNodeWithText("Muskelgruppe").performClick()
        compose.onNodeWithText("Brust").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Bankdrücken").assertIsDisplayed()
        compose.onNodeWithText("Liegestütze").assertIsDisplayed()
        val benchTop =
            compose
                .onNodeWithText("Bankdrücken")
                .fetchSemanticsNode()
                .boundsInRoot.top
        val pushTop =
            compose
                .onNodeWithText("Liegestütze")
                .fetchSemanticsNode()
                .boundsInRoot.top
        assertTrue(benchTop < pushTop)

        compose.onNodeWithText("Gym: Studio").performClick()
        compose.onNodeWithText("Zuhause").performClick()
        waitForText("Gym: Zuhause")
        compose.waitUntil(5_000) { api.writes.contains("activate g2") }
        compose.waitForIdle()

        compose.onNodeWithText("Bankdrücken").assertIsDisplayed()
        compose.onNodeWithText("Liegestütze").assertIsDisplayed()
        compose
            .onNode(
                androidx.compose.ui.test
                    .hasText("Gerät nicht im Gym", substring = true),
            ).assertIsDisplayed()
        val newPushTop =
            compose
                .onNodeWithText("Liegestütze")
                .fetchSemanticsNode()
                .boundsInRoot.top
        val newBenchTop =
            compose
                .onNodeWithText("Bankdrücken")
                .fetchSemanticsNode()
                .boundsInRoot.top
        assertTrue(newPushTop < newBenchTop)
        compose.onNode(hasSetTextAction()).assertTextContains("ü")
        compose.onNodeWithText("Muskelgruppe: Brust").assertIsDisplayed()
    }

    @Test
    fun failedSwitchKeepsOldGymAndShowsError() {
        val api = GymTestApi()
        api.gyms =
            listOf(
                gym("g1", "Studio", listOf(ExerciseEquipment.Barbell), active = true),
                gym("g2", "Zuhause", listOf(ExerciseEquipment.Dumbbell), active = false),
            )
        api.activateFailure = ApiFailure.Network(IOException("offline"))
        val store = GymStore(api) { error("signed out") }
        showPicker(listOf(bench, pushup), store)
        waitForText("Gym: Studio")

        compose.onNode(hasSetTextAction()).performTextInput("ü")
        compose.onNodeWithText("Gym: Studio").performClick()
        compose.onNodeWithText("Zuhause").performClick()
        waitForText("Der Server ist nicht erreichbar. Prüfe die Verbindung.")

        compose.onNodeWithText("Gym: Studio").assertIsDisplayed()
        compose.onNodeWithText("Bankdrücken").assertIsDisplayed()
        compose.onNodeWithText("Liegestütze").assertIsDisplayed()
        compose.onNode(hasSetTextAction()).assertTextContains("ü")
    }

    @Test
    fun noGymShowsNoPreferenceAndSearchStillWorks() {
        val api = GymTestApi()
        val store = GymStore(api) { error("signed out") }
        showPicker(listOf(bench.copy(equipmentFree = null), curl.copy(equipmentFree = null)), store)
        waitForText("Gym: Keine Präferenz")

        compose.onNode(hasSetTextAction()).performTextInput("bank")
        compose.waitForIdle()
        compose.onNodeWithText("Bankdrücken").assertIsDisplayed()
        compose.onNodeWithText("Kurzhantel-Curl").assertDoesNotExist()
        compose.onNodeWithText("Ohne Geräte").assertIsNotEnabled()
    }

    private fun draftOfSets(): WorkoutDraft {
        fun set(
            id: String,
            done: Boolean,
        ) = DraftSet(LocalId(id), 8, 50.0, 90, done, null, false, null)
        return WorkoutDraft(
            clientRequestId = "app-test",
            planId = null,
            title = "Test",
            performedOn = CalendarDate("2026-12-08"),
            exercises =
                listOf(
                    DraftExercise(
                        LocalId("e1"),
                        "bench",
                        "Bankdrücken",
                        ExerciseKind.Strength,
                        ExerciseMeasure.Reps,
                        null,
                        listOf(set("s1", true), set("s2", true), set("s3", false)),
                        1,
                    ),
                ),
            rest = RestState.Idle,
            startedAt = Instant.parse("2026-12-08T18:00:00Z"),
            recorder = HealthRecorder.Off,
            stopwatch = null,
        )
    }

    @Test
    fun swapFiltersCombineResetAndKeepSearch() {
        val draft = draftOfSets()
        compose.setContent {
            MakarraTheme {
                SwapExerciseContent(
                    exercise = draft.exercises[0],
                    actions = SwapActions(pick = {}),
                    loadExercises = { listOf(bench, curl, pushup) },
                    loadSimilar = { emptyList() },
                )
            }
        }
        compose.waitForIdle()

        compose.onNodeWithText("Übung suchen").performTextInput("r")
        compose.onNodeWithText("Gerät").performClick()
        compose.onNodeWithText("Kurzhantel").performClick()
        compose.onNodeWithText("Muskelgruppe").performClick()
        compose.onNodeWithText("Bizeps").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Kurzhantel-Curl").assertIsDisplayed()
        compose.onNodeWithText("Bankdrücken").assertDoesNotExist()
        compose.onNodeWithText("Liegestütze").assertDoesNotExist()

        compose
            .onAllNodes(
                androidx.compose.ui.test
                    .hasText("Filter zurücksetzen"),
            ).onFirst()
            .performClick()
        compose.waitForIdle()
        compose.onNode(hasSetTextAction()).assertTextContains("r")
        compose.onNodeWithText("Bankdrücken").assertIsDisplayed()
        compose.onNodeWithText("Kurzhantel-Curl").assertIsDisplayed()
    }

    private fun twoGymsApi(): GymTestApi =
        GymTestApi().apply {
            gyms =
                listOf(
                    gym("g1", "Studio", listOf(ExerciseEquipment.Barbell), active = true),
                    gym("g2", "Zuhause", listOf(ExerciseEquipment.Dumbbell), active = false),
                )
        }

    private fun assertSwappedSetsPreserved(swapped: WorkoutDraft?) {
        val switched = swapped?.exercises?.get(1)
        assertEquals("pushup", switched?.exerciseId)
        assertEquals(listOf(false), switched?.sets?.map { it.done })
        assertEquals(
            listOf(true, true),
            swapped
                ?.exercises
                ?.get(0)
                ?.sets
                ?.map { it.done },
        )
    }

    @Test
    fun swapGymSwitchRefreshesSimilarKeepsQueryFiltersAndSets() {
        val api = twoGymsApi()
        val store = GymStore(api) { error("signed out") }
        val draft = draftOfSets()
        val reducer = DefaultWorkoutReducer()
        val similarCalls = mutableListOf<String>()
        var swapped: WorkoutDraft? = null
        compose.setContent {
            MakarraTheme {
                GymHost(store) {
                    SwapExerciseContent(
                        exercise = draft.exercises[0],
                        actions =
                            SwapActions(
                                pick = { swapped = reducer.swapExercise(draft, draft.exercises[0].id, it) },
                            ),
                        loadExercises = { listOf(bench, curl, pushup) },
                        loadSimilar = {
                            val active = api.gyms.firstOrNull { it.active }?.id ?: "none"
                            similarCalls += active
                            if (active == "g2") listOf(pushup, curl) else listOf(pushup)
                        },
                    )
                }
            }
        }
        waitForText("Gym: Studio")
        compose.waitUntil(5_000) { similarCalls.isNotEmpty() && similarCalls.last() == "g1" }
        val callsBeforeSwitch = similarCalls.size

        compose.onNodeWithText("Übung suchen").performTextInput("u")
        compose.onNodeWithText("Muskelgruppe").performClick()
        compose.onNodeWithText("Brust").performClick()
        compose.waitForIdle()
        compose.onNodeWithText("Liegestütze").assertIsDisplayed()

        compose.onNodeWithText("Gym: Studio").performClick()
        compose.onNodeWithText("Zuhause").performClick()
        waitForText("Gym: Zuhause")
        compose.waitUntil(5_000) { similarCalls.size > callsBeforeSwitch && similarCalls.last() == "g2" }
        compose.waitForIdle()

        compose.onNode(hasSetTextAction()).assertTextContains("u")
        compose.onNodeWithText("Muskelgruppe: Brust").assertIsDisplayed()
        compose.onNodeWithText("Gym: Zuhause").assertIsDisplayed()

        compose
            .onNode(
                androidx.compose.ui.test
                    .hasText("Liegestütze") and hasClickAction(),
            ).performClick()
        compose.waitForIdle()
        assertSwappedSetsPreserved(swapped)
    }

    @Test
    fun swapSimilarFailureUsesOfflineFallback() {
        val alternative = bench.copy(id = "incline", displayName = "Schrägbank", name = "Schrägbank")
        val draft = draftOfSets()
        compose.setContent {
            MakarraTheme {
                SwapExerciseContent(
                    exercise = draft.exercises[0],
                    actions = SwapActions(pick = {}),
                    loadExercises = { listOf(bench, alternative, curl) },
                    loadSimilar = { throw ApiFailure.Network(IOException("offline")) },
                )
            }
        }
        compose.waitForIdle()
        compose
            .onNodeWithText("Offline: Übungen mit demselben Hauptmuskel aus dem gespeicherten Katalog.")
            .assertIsDisplayed()
        compose.onNodeWithText("Schrägbank").assertIsDisplayed()
        compose.onNodeWithText("Kurzhantel-Curl").assertDoesNotExist()
    }

    @Test
    fun noPreferenceUsesDeleteActiveAndNeverDeletesAGym() {
        val api = GymTestApi()
        api.gyms =
            listOf(
                gym("g1", "Studio", listOf(ExerciseEquipment.Barbell), active = true),
                gym("g2", "Zuhause", listOf(ExerciseEquipment.Dumbbell), active = false),
            )
        val store = GymStore(api) { error("signed out") }
        showPicker(listOf(bench, pushup), store)
        waitForText("Gym: Studio")

        compose.onNodeWithText("Gym: Studio").performClick()
        compose.onNodeWithText("Keine Präferenz").performClick()
        waitForText("Gym: Keine Präferenz")

        assertTrue(api.writes.contains("clearActiveGym"))
        assertEquals(emptyList(), api.writes.filter { it.startsWith("delete") })
        assertEquals(listOf("g1", "g2"), api.gyms.map { it.id })
        compose.onNodeWithText("Bankdrücken").assertIsDisplayed()
        compose.onNodeWithText("Liegestütze").assertIsDisplayed()
        compose.onNodeWithText("Gerät nicht im Gym", substring = true).assertDoesNotExist()
        assertTrue(store.onlyMine.value)
    }
}
