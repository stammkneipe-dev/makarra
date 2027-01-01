package dev.stammkneipe.makarra.ui.share

import android.app.Activity
import android.app.Application
import android.content.Intent
import android.graphics.RectF
import android.net.Uri
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasContentDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isSelectable
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.swipeLeft
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.unit.Density
import androidx.core.app.ActivityOptionsCompat
import androidx.test.core.app.ApplicationProvider
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.ExerciseHistory
import dev.stammkneipe.makarra.model.HistoryEntry
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.stats.assertKeysShip
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.LocalDate
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** The photo editor: iOS formats and styles, the layout inside the story chrome, and the controls' order. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de-w411dp-h891dp")
class ShareEditorTest {
    @get:Rule
    val compose = createComposeRule()

    private fun set(
        id: String,
        weight: Double,
        reps: Int,
        duration: Int? = null,
    ) = SetEntry(id, 1, reps, weight, duration, null, null, false)

    private fun exercise(
        id: String,
        name: String,
        sets: List<SetEntry>,
    ) = SessionExercise(
        id,
        id,
        name,
        name,
        name,
        position = 0,
        notes = null,
        superset = null,
        warmupSets = emptyList(),
        sets = sets,
    )

    private val session =
        StrengthSession(
            id = "s3",
            performedOn = CalendarDate("2026-12-09"),
            notes = null,
            exercises =
                listOf(
                    exercise("bench", "Bankdrücken", listOf(set("a", 80.0, 5), set("b", 85.0, 3))),
                    exercise("squat", "Kniebeuge", listOf(set("c", 100.0, 5), set("d", 100.0, 5))),
                    exercise("plank", "Plank", listOf(set("e", 0.0, 1, duration = 60))),
                ),
            createdAt = "2026-12-09T18:00:00Z",
            updatedAt = "2026-12-09T18:00:00Z",
        )

    private fun texts(): ShareTexts {
        val app = ApplicationProvider.getApplicationContext<Application>()
        return ShareTexts(app.resources, Locale.GERMAN)
    }

    @Test
    fun theFormatsAreStoryAndFeedAtIosPixelSizes() {
        assertEquals(1080 to 1920, ShareFormat.Story.width to ShareFormat.Story.height)
        assertEquals(1080 to 1350, ShareFormat.Feed.width to ShareFormat.Feed.height)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun everyStyleAndFormatRendersAtItsExactSize() {
        val stats =
            WorkoutShareStats.of(session).copy(
                records = shareRecords(session, mapOf("bench" to history(listOf(set("x", 80.0, 5))))),
                week = shareWeek(session, emptyList(), target = 3, today = LocalDate.of(2026, 12, 9)),
            )
        assertEquals(ShareStyle.entries, ShareStyle.available(stats))
        val backgrounds = listOf(ShareBackground.Dark, ShareBackground.Paper, ShareBackground.Photo(photo()))
        ShareFormat.entries.forEach { format ->
            ShareStyle.entries.forEach { style ->
                backgrounds.forEach { background ->
                    val bitmap = renderShare(background, stats, ShareOptions(style = style, format = format), texts())
                    assertEquals(format.width to format.height, bitmap.width to bitmap.height, "$format $style")
                }
            }
        }
    }

    @Test
    fun statsAndLockupStayInTheSafeZoneInEveryCornerAndNeverOverlap() {
        val layouts =
            ShareFormat.entries.flatMap { format ->
                OverlayEdge.entries.flatMap { edge ->
                    LockupCorner.entries.map { corner -> ShareLayout(format.width, format.height, edge, corner) }
                }
            }
        assertEquals(16, layouts.size)
        layouts.forEach { layout ->
            val name = "${layout.width}x${layout.height} ${layout.edge} ${layout.corner}"
            assertTrue(contains(layout.safeRect, layout.statsFrame), "$name stats ${layout.statsFrame}")
            assertTrue(contains(layout.safeRect, layout.lockupFrame), "$name lockup ${layout.lockupFrame}")
            assertTrue(!RectF.intersects(layout.statsFrame, layout.lockupFrame), "$name overlap")
        }
        assertEquals(LockupCorner.TopLeading, ShareOptions(edge = OverlayEdge.Bottom).corner)
        assertEquals(LockupCorner.BottomTrailing, ShareOptions(edge = OverlayEdge.Top).corner)
    }

    @Test
    fun stylesWithoutDataAreLeftOutAndHoldsAreNoStrengthSets() {
        val stats = WorkoutShareStats.of(session)

        assertEquals(listOf(ShareStyle.Minimal, ShareStyle.Exercises), ShareStyle.available(stats))
        // Squat moved 1000 kg, bench 655 kg: the most volume first; the plank hold is left out.
        assertEquals(listOf("Kniebeuge", "Bankdrücken"), stats.top.map { it.name })
        assertEquals("squat", stats.featured(null)?.id)
        assertEquals("bench", stats.featured("bench")?.id)
    }

    @Test
    fun aRecordBeatsEveryEarlierSessionAndTheServersAllTimeBest() {
        val earlier = history(listOf(set("x", 80.0, 5)))
        val records = shareRecords(session, mapOf("bench" to earlier, "squat" to history(listOf(set("y", 100.0, 5)))))

        assertEquals(listOf("Bankdrücken"), records.map { it.name })
        assertEquals(80.0, records.single().previous.weightKg)
        // A first session has nothing to beat.
        assertTrue(shareRecords(session, mapOf("bench" to history(emptyList()))).isEmpty())
    }

    @Test
    fun theWeekCountsTheWorkoutEvenWhenTheListMissesIt() {
        val bike = Session.Strength(session.copy(id = "s1", performedOn = CalendarDate("2026-12-07")))
        val week = shareWeek(session, listOf(bike), target = 3, today = LocalDate.of(2026, 12, 9))

        assertEquals(2, week?.done)
        assertEquals(listOf(true, false, true, false, false, false, false), week?.days?.map { it.strength })
        assertEquals(listOf(false, false, false, true, true, true, true), week?.days?.map { it.future })
        assertTrue(week?.current == true)
        val broken = session.copy(performedOn = CalendarDate("kaputt"))
        assertNull(shareWeek(broken, emptyList(), 3, LocalDate.of(2026, 12, 9)))
    }

    private var options = ShareOptions()
    private var picked = 0

    private fun showControls() {
        val stats = WorkoutShareStats.of(session)
        compose.setContent {
            MakarraTheme(darkTheme = true) {
                EditorScaffold(
                    state = EditorState(stats, options, ShareStyle.available(stats), rendered = null),
                    preview = {},
                    actions =
                        EditorActions(
                            change = { options = it },
                            close = {},
                            background = BackgroundActions(camera = {}, pick = { picked += 1 }, plain = {}),
                            save = {},
                            share = {},
                        ),
                )
            }
        }
    }

    @Test
    fun theControlsSitInTheIosOrder() {
        showControls()
        val top =
            listOf("Schließen", "Übung: Kniebeuge", "Format: Story 9:16", "Textfarbe: Weiß", "Logo-Ecke: Oben links")
                .map {
                    compose
                        .onNode(hasContentDescription(it))
                        .fetchSemanticsNode()
                        .positionInRoot.x
                }
        assertEquals(top.sorted(), top, "top bar order")
        val bottom =
            listOf("Hintergrund", "Foto wählen")
                .map {
                    compose
                        .onNode(hasContentDescription(it))
                        .fetchSemanticsNode()
                        .positionInRoot.x
                }
        assertEquals(bottom.sorted(), bottom, "bottom bar order")
        val edgeX =
            compose
                .onNodeWithText("Oben")
                .fetchSemanticsNode()
                .positionInRoot.x
        assertTrue(edgeX > bottom.last(), "the stats edge follows the photo buttons")
        val saveY =
            compose
                .onNodeWithText("In Galerie sichern")
                .fetchSemanticsNode()
                .positionInRoot.y
        val edgeY =
            compose
                .onNodeWithText("Oben")
                .fetchSemanticsNode()
                .positionInRoot.y
        assertTrue(saveY > edgeY, "save and share sit below the stats edge")
    }

    @Test
    fun selectionsUseTheBrandFillAndMarkTheCurrentChoice() {
        showControls()
        compose.onNodeWithText("Unten").assertIsSelected()
        compose.onNode(hasContentDescription("Format: Story 9:16")).performClick()
        compose.onNode(hasText("Story 9:16") and isSelectable()).assertIsSelected()
        compose.onNode(hasText("Feed 4:5") and isSelectable()).assertIsNotSelected()
        val source = java.io.File("src/main/kotlin/dev/stammkneipe/makarra/ui/share/ShareEditorControls.kt").readText()
        val segments = Regex("SegmentedButton\\(").findAll(source).count()
        val branded = Regex("colors = kraftSegmentColors\\(\\)").findAll(source).count()
        assertEquals(segments, branded, "every segmented button uses the brand selection")
    }

    @Test
    fun theFormatMenuAndThePhotoPickerAnswer() {
        showControls()
        compose.onNode(hasContentDescription("Format: Story 9:16")).performClick()
        compose.onNodeWithText("Feed 4:5").performClick()
        assertEquals(ShareFormat.Feed, options.format)
        compose.onNode(hasContentDescription("Foto wählen")).performClick()
        assertEquals(1, picked)
    }

    @Test
    fun aSwipeAfterAFormatChangeKeepsTheFormat() {
        var current by androidx.compose.runtime.mutableStateOf(ShareOptions())
        val stats = WorkoutShareStats.of(session)
        compose.setContent {
            MakarraTheme(darkTheme = true) {
                EditorScaffold(
                    state = EditorState(stats, current, ShareStyle.available(stats), rendered = null),
                    preview = {
                        androidx.compose.foundation.layout
                            .Box(
                                androidx.compose.ui.Modifier
                                    .fillMaxSize(),
                            )
                    },
                    actions =
                        EditorActions(
                            change = { current = it },
                            close = {},
                            background = BackgroundActions(camera = null, pick = {}, plain = {}),
                            save = {},
                            share = {},
                        ),
                )
            }
        }
        compose.onNode(hasContentDescription("Format: Story 9:16")).performClick()
        compose.onNodeWithText("Feed 4:5").performClick()
        compose.onRoot().performTouchInput { swipeLeft() }
        compose.waitForIdle()

        assertEquals(ShareStyle.Exercises, current.style)
        assertEquals(ShareFormat.Feed, current.format)
    }

    @Test
    fun exportsAreDisabledUntilTheCurrentPreviewIsReady() {
        showControls()
        compose.onNodeWithText("Teilen").assertIsNotEnabled()
        compose.onNodeWithText("In Galerie sichern").assertIsNotEnabled()
        compose.onNodeWithText("Bestleistung").assertDoesNotExist()
        compose.onNodeWithText("Woche").assertDoesNotExist()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun tabsPreserveTheChosenExerciseAndExposeTheActualFigures() {
        shareTestApp()
        compose.setContent { MakarraTheme { ShareEditor(session) {} } }
        compose.onNode(hasContentDescription("Übung: Kniebeuge")).performClick()
        compose.onNodeWithText("Bankdrücken").performClick()
        compose.onNodeWithText("Übungen").performClick().assertIsSelected()
        compose.onNodeWithText("Minimal").performClick().assertIsSelected()
        compose.onNode(hasContentDescription("Übung: Bankdrücken")).assertExists()
        val featured = hasContentDescription("Bankdrücken. 85 kg × 3", substring = true)
        compose.waitUntil(10_000) { compose.onAllNodes(featured).fetchSemanticsNodes().isNotEmpty() }
        compose.onNode(featured).assertIsDisplayed()
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun anUnreadablePhotoReportsFailureAndKeepsTheLastUsableBackground() {
        val missing = Uri.fromFile(File(shareTestApp().cacheDir, "missing.png"))
        val registry =
            object : ActivityResultRegistry() {
                override fun <I, O> onLaunch(
                    requestCode: Int,
                    contract: ActivityResultContract<I, O>,
                    input: I,
                    options: ActivityOptionsCompat?,
                ) {
                    dispatchResult(requestCode, Activity.RESULT_OK, Intent().setData(missing))
                }
            }
        val owner =
            object : ActivityResultRegistryOwner {
                override val activityResultRegistry = registry
            }
        compose.setContent {
            CompositionLocalProvider(LocalActivityResultRegistryOwner provides owner) {
                MakarraTheme { ShareEditor(session) {} }
            }
        }
        compose.onNode(hasContentDescription("Hintergrund")).performClick()
        compose.onNodeWithText("Papier").performClick()
        compose.onNode(hasContentDescription("Foto wählen")).performClick()
        val error = hasText("Das Foto konnte nicht geöffnet werden.", substring = true)
        compose.waitUntil(10_000) { compose.onAllNodes(error).fetchSemanticsNodes().isNotEmpty() }
        compose.onNodeWithText("OK").performClick()
        compose.onNode(hasContentDescription("Textfarbe: Schwarz")).assertExists()
        compose.onNodeWithText("Papier").assertIsDisplayed()
        compose.onNodeWithText("Teilen").assertIsEnabled()
    }

    @Test
    @Config(qualifiers = "de-w320dp-h640dp")
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun largeTypeLeavesBothActionsReachableWithoutClipping() {
        compose.setContent {
            val density = LocalDensity.current
            CompositionLocalProvider(LocalDensity provides Density(density.density, 1.6f)) {
                MakarraTheme {
                    ShareFrame(header = {}, preview = {}, footer = { stacked ->
                        ExportButtons(stacked = stacked, enabled = true, save = {}, share = {})
                    })
                }
            }
        }
        val save = compose.onNodeWithText("In Galerie sichern").assertIsDisplayed()
        val share = compose.onNodeWithText("Teilen").assertIsDisplayed()
        val layouts = mutableListOf<TextLayoutResult>()
        save.performSemanticsAction(SemanticsActions.GetTextLayoutResult) { assertTrue(it(layouts)) }
        val result = layouts.single()
        val lastLine = result.lineCount - 1
        assertEquals("In Galerie sichern".length, result.getLineEnd(lastLine, visibleEnd = true))
        repeat(result.lineCount) { line ->
            assertTrue(!result.isLineEllipsized(line))
            assertTrue(result.getLineLeft(line) >= 0f && result.getLineRight(line) <= result.size.width)
            assertTrue(result.getLineBottom(line) <= result.size.height)
        }
        assertTrue(save.fetchSemanticsNode().boundsInRoot.bottom <= share.fetchSemanticsNode().boundsInRoot.top)
    }

    @Test
    fun noBroadStoragePermissionIsDeclared() {
        val manifest = java.io.File("src/main/AndroidManifest.xml").readText()
        listOf("READ_EXTERNAL_STORAGE", "WRITE_EXTERNAL_STORAGE", "READ_MEDIA_IMAGES", "android.permission.CAMERA")
            .forEach { assertTrue(it !in manifest, it) }
    }

    @Test
    fun everyShareKeyShipsInAllLanguages() = assertKeysShip("share_")

    private fun history(sets: List<SetEntry>) =
        ExerciseHistory(
            exercise =
                dev.stammkneipe.makarra.ui.stats
                    .decode<ExerciseHistory>(dev.stammkneipe.makarra.ui.stats.HISTORY_JSON)
                    .exercise,
            entries =
                if (sets.isEmpty()) {
                    emptyList()
                } else {
                    listOf(HistoryEntry("s1", CalendarDate("2026-12-02"), emptyList(), sets, null))
                },
        )

    private fun photo() = android.graphics.Bitmap.createBitmap(400, 300, android.graphics.Bitmap.Config.ARGB_8888)

    private fun contains(
        outer: RectF,
        inner: RectF,
    ) = inner.left >= outer.left - 0.5f &&
        inner.top >= outer.top - 0.5f &&
        inner.right <= outer.right + 0.5f &&
        inner.bottom <= outer.bottom + 0.5f
}
