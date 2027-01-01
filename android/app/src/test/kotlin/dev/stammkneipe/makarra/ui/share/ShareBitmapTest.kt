package dev.stammkneipe.makarra.ui.share

import android.app.Application
import android.content.Intent
import android.content.res.Configuration
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.filter
import androidx.compose.ui.test.hasClickAction
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.core.content.FileProvider
import androidx.test.core.app.ApplicationProvider
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.TrainingDay
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.ui.DarkColors
import dev.stammkneipe.makarra.ui.LightColors
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.stats.MonthlyRecap
import dev.stammkneipe.makarra.ui.stats.assertKeysShip
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.time.YearMonth
import java.util.Locale
import kotlin.test.assertEquals
import kotlin.test.assertNotNull
import kotlin.test.assertTrue

private const val EDITOR_RENDER_MS = 10_000L

/** AndroidX caches roots by authority; Robolectric gives each test a different cache directory. */
internal fun shareTestApp(): Application {
    val app = ApplicationProvider.getApplicationContext<Application>()
    val info = requireNotNull(app.packageManager.resolveContentProvider(app.packageName + ".files", 0))
    FileProvider().attachInfo(app, info)
    return app
}

/** #172 acceptance: a real bitmap, no ring for a null week, and no external asset call. */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de")
class ShareBitmapTest {
    @get:Rule
    val compose = createComposeRule()

    private val week =
        WeekStat(
            weekStart = CalendarDate("2026-12-07"),
            weekEnd = CalendarDate("2026-12-13"),
            strengthSessions = 2,
            bikeSessions = 0,
            swimSessions = 0,
            metTarget = false,
        )

    private fun session(exercises: List<SessionExercise> = listOf(bench())) =
        StrengthSession(
            id = "s1",
            clientRequestId = "app-1",
            performedOn = CalendarDate("2026-12-09"),
            notes = null,
            exercises = exercises,
            createdAt = "2026-12-09T18:00:00Z",
            updatedAt = "2026-12-09T18:00:00Z",
        )

    private fun bench() =
        SessionExercise(
            id = "e1",
            exerciseId = "bench",
            exerciseName = "Bench Press",
            exerciseNameDe = "Bankdrücken",
            exerciseDisplayName = "Bankdrücken",
            position = 0,
            notes = null,
            superset = null,
            warmupSets = emptyList(),
            sets = emptyList(),
        )

    @Test
    fun oneExerciseSessionRendersABitmapWiderThanZero() {
        val bitmap = shareBitmap(session(), week)

        assertTrue(bitmap.width > 0, "width=${bitmap.width}")
        assertTrue(bitmap.height > 0, "height=${bitmap.height}")
    }

    @Test
    fun emptySessionRendersTitleAndDateOnly() {
        val bitmap = shareBitmap(session(emptyList()), week = null)

        assertTrue(bitmap.width > 0)
        compose.setContent { MakarraTheme { ShareCardPreview(session(emptyList()), week = null) } }
        compose.onNodeWithText("Mittwoch, 9. Dezember 2026").assertExists()
        compose.onAllNodesWithText("Bankdrücken").assertCountEquals(0)
    }

    @Test
    fun aNullWeekOmitsTheRingAndNeverShowsZeroOfZero() {
        compose.setContent { MakarraTheme { ShareCardPreview(session(), week = null) } }

        compose.onNodeWithText("Bankdrücken").assertExists()
        compose.onAllNodesWithText("0/0").assertCountEquals(0)
        compose.onAllNodesWithContentDescription("2× Kraft diese Woche").assertCountEquals(0)
    }

    @Test
    fun aWeekShowsItsCountInTheRing() {
        val bitmap = shareBitmap(session(), week)
        assertTrue(bitmap.width > 0)

        compose.setContent { MakarraTheme { ShareCardPreview(session(), week) } }
        compose.onNodeWithText("2").assertExists()
        compose.onNodeWithContentDescription("2× Kraft diese Woche").assertExists()
    }

    @Test
    fun recapLabelsUseTheMonthNameAndWorkoutCountForTheLocale() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val recap = MonthlyRecap.from(emptyList(), YearMonth.of(2026, 12))
        val ukrainian = Locale.forLanguageTag("uk")
        val resources = app.createConfigurationContext(Configuration().apply { setLocale(ukrainian) }).resources
        assertEquals("грудень 2026", recap.title(ukrainian))
        assertEquals("1 Training", app.resources.getQuantityString(R.plurals.recap_sessions, 1, 1))
        assertEquals("2 Trainings", app.resources.getQuantityString(R.plurals.recap_sessions, 2, 2))
        assertEquals("3 тренування", resources.getQuantityString(R.plurals.recap_sessions, 3, 3))
        assertEquals("14 тренувань", resources.getQuantityString(R.plurals.recap_sessions, 14, 14))
    }

    @Test
    fun theRecapLayoutStaysInsideTheSafeZone() {
        val layout = MonthlyRecapLayout()

        assertEquals(ShareSafeZone.rect(RECAP_WIDTH, RECAP_HEIGHT), layout.safeRect)
        listOf(layout.titleRect, layout.sessionsRect, layout.statsRect, layout.gridRect, layout.lockupRect)
            .forEach { rect -> assertTrue(layout.safeRect.contains(rect), rect.toString()) }
        assertTrue(layout.titleRect.bottom <= layout.sessionsRect.top)
        assertTrue(layout.sessionsRect.bottom <= layout.statsRect.top)
        assertTrue(layout.statsRect.bottom <= layout.gridRect.top)
        assertTrue(layout.gridRect.bottom <= layout.lockupRect.top)
    }

    @Test
    fun theRecapRendersAStorySizedBitmap() {
        val context = ApplicationProvider.getApplicationContext<Application>()
        val days =
            listOf(
                TrainingDay(CalendarDate("2026-12-02"), 1, 1, 0, 0, 45, 0, 1),
                TrainingDay(CalendarDate("2026-12-04"), 2, 0, 2, 0, 60, 0, 2),
            )
        val recap = MonthlyRecap.from(days, YearMonth.of(2026, 12))
        val bitmap = monthlyRecapBitmap(context, recap, days).asAndroidBitmap()

        assertEquals(RECAP_WIDTH, bitmap.width)
        assertEquals(RECAP_HEIGHT, bitmap.height)
    }

    @Test
    fun noExternalAssetIsCalledFromTheNewFiles() {
        val folder = File("src/main/kotlin/dev/stammkneipe/makarra/ui/share")
        val sources = folder.listFiles().orEmpty()
        assertTrue(sources.isNotEmpty())
        sources.forEach { file ->
            val text = file.readText().lowercase()
            assertTrue("entitlement" !in text, file.name)
            assertTrue("assets/gold" !in text, file.name)
            assertTrue("http://" !in text && "https://" !in text, file.name)
        }
    }

    @Test
    fun everyShareKeyShipsInAllThreeLanguages() = assertKeysShip("share_")

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theFirstShareKeepsItsPngUntilTheEditorCloses() {
        val app = shareTestApp()
        val png = File(app.cacheDir, "shared/workout-share.png")
        png.delete()
        compose.setContent { MakarraTheme { ShareCard(session(), week, onDismiss = {}) } }
        val share = compose.onAllNodesWithText("Teilen").filter(hasClickAction()).onFirst()
        compose.waitUntil(EDITOR_RENDER_MS) { SemanticsProperties.Disabled !in share.fetchSemanticsNode().config }

        share.performScrollTo().assertIsDisplayed().performClick()
        compose.waitUntil(EDITOR_RENDER_MS) { compose.runOnIdle { shadowOf(app).peekNextStartedActivity() != null } }

        val chooser = assertNotNull(shadowOf(app).nextStartedActivity)
        assertEquals(Intent.ACTION_CHOOSER, chooser.action)
        val send = assertNotNull(chooser.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java))
        assertEquals(Intent.ACTION_SEND, send.action)
        assertEquals("image/png", send.type)
        assertTrue(send.flags and Intent.FLAG_GRANT_READ_URI_PERMISSION != 0)
        val stream = assertNotNull(send.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java))
        assertEquals("content", stream.scheme)
        assertEquals(app.packageName + ".files", stream.authority)
        assertTrue(png.exists(), "First-share PNG was deleted while the recipient still needs it")

        compose
            .onNodeWithContentDescription("Schließen")
            .performScrollTo()
            .assertIsDisplayed()
            .performClick()
        compose.waitForIdle()
        assertTrue(!png.exists(), "Closing the editor must clean up its PNG")
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun changingToFeedSharesTheNewPngAtFeedSize() {
        val app = shareTestApp()
        compose.setContent { MakarraTheme { ShareCard(session(), week, onDismiss = {}) } }
        compose.onNodeWithContentDescription("Format: Story 9:16").performClick()
        compose.onNodeWithText("Feed 4:5").performClick()
        val share = compose.onNodeWithText("Teilen")
        compose.waitUntil(EDITOR_RENDER_MS) { SemanticsProperties.Disabled !in share.fetchSemanticsNode().config }
        share.performScrollTo().performClick()
        compose.waitUntil(EDITOR_RENDER_MS) { compose.runOnIdle { shadowOf(app).peekNextStartedActivity() != null } }
        val png = File(app.cacheDir, "shared/workout-share.png")
        val image = assertNotNull(BitmapFactory.decodeFile(png.path))
        assertEquals(1080 to 1350, image.width to image.height)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun theArabicCalendarMirrorsDatesAndRetainsHeatLevelsOnBothPapers() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        val arabic = app.createConfigurationContext(Configuration().apply { setLocale(Locale.forLanguageTag("ar")) })
        val days = listOf(TrainingDay(CalendarDate("2026-06-01"), 1, 1, 0, 0, 45, 0, 4))
        val recap = MonthlyRecap.from(days, YearMonth.of(2026, 6))
        val grid = MonthlyRecapLayout().gridRect
        val left = grid.left.toInt() + 24
        val right = grid.right.toInt() - 24
        val y = grid.top.toInt() + 24
        listOf(false, true).forEach { dark ->
            val colors = if (dark) DarkColors else LightColors
            val ltr = monthlyRecapBitmap(app, recap, days, dark).asAndroidBitmap()
            val rtl = monthlyRecapBitmap(arabic, recap, days, dark).asAndroidBitmap()
            assertEquals(colors.background.toArgb(), rtl.getPixel(0, 0))
            assertEquals(colors.primary.toArgb(), ltr.getPixel(left, y))
            assertEquals(colors.primary.toArgb(), rtl.getPixel(right, y))
            assertEquals(colors.outlineVariant.toArgb(), rtl.getPixel(left, y))
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun anEmptyMonthCanStillBeSharedOnDarkPaper() {
        val app = shareTestApp()
        val empty = MonthlyRecap.from(emptyList(), YearMonth.of(2026, 12))
        compose.setContent { MakarraTheme { MonthlyRecapDialog(empty, emptyList()) {} } }
        compose
            .onNodeWithText("Dunkel")
            .performScrollTo()
            .performClick()
            .assertIsSelected()
        val share = compose.onNodeWithText("Teilen")
        compose.waitUntil(EDITOR_RENDER_MS) { SemanticsProperties.Disabled !in share.fetchSemanticsNode().config }
        compose.onNodeWithContentDescription("0 Trainings. Trainingstage: 0", substring = true).assertExists()
        share.performScrollTo().performClick()
        compose.waitUntil(EDITOR_RENDER_MS) { compose.runOnIdle { shadowOf(app).peekNextStartedActivity() != null } }
        val image = assertNotNull(BitmapFactory.decodeFile(File(app.cacheDir, "shared/monthly-recap.png").path))
        assertEquals(1080 to 1920, image.width to image.height)
        assertEquals(DarkColors.background.toArgb(), image.getPixel(0, 0))
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aLongTitleReservesMoreHeightWithoutDroppingTheExercises() {
        val short = shareBitmap(session(), week, "Push", java.util.Locale.GERMAN)
        val long = shareBitmap(session(), week, "Sehr langes Training ".repeat(6), java.util.Locale.GERMAN)
        assertTrue(long.height > short.height, "Long title height ${long.height}, short title height ${short.height}")
    }

    @Test
    fun safeZoneIsTheStoryChromeFractions() {
        assertEquals(0.11f, ShareSafeZone.TOP_FRACTION)
        assertEquals(0.13f, ShareSafeZone.BOTTOM_FRACTION)
        assertEquals(0.05f, ShareSafeZone.SIDE_FRACTION)
        val rect = ShareSafeZone.rect(1080, 1920)
        assertTrue(kotlin.math.abs(rect.left - 54f) < 0.01f, "left=${rect.left}")
        assertTrue(kotlin.math.abs(rect.top - 211.2f) < 0.01f, "top=${rect.top}")
        assertTrue(kotlin.math.abs(rect.right - 1026f) < 0.01f, "right=${rect.right}")
        assertTrue(kotlin.math.abs(rect.bottom - 1670.4f) < 0.01f, "bottom=${rect.bottom}")
    }

    private fun exercise(
        id: String,
        name: String,
        position: Int,
    ) = SessionExercise(
        id = id,
        exerciseId = id,
        exerciseName = name,
        exerciseNameDe = name,
        exerciseDisplayName = name,
        position = position,
        notes = null,
        superset = null,
        warmupSets = emptyList(),
        sets = emptyList(),
    )

    private fun assertInsideSafeZone(layout: ShareImageLayout) {
        assertEquals(ShareSafeZone.rect(layout.canvasWidth, layout.canvasHeight).toString(), layout.safeRect.toString())
        val frames =
            listOfNotNull(layout.headingRect, layout.dateRect, layout.ringRect) + layout.exercises.map { it.rect }
        frames.forEach { rect ->
            val safe = layout.safeRect
            assertTrue(rect.left >= safe.left - 0.01f, "left ${rect.left} < ${safe.left}: $rect")
            assertTrue(rect.top >= safe.top - 0.01f, "top ${rect.top} < ${safe.top}: $rect")
            assertTrue(rect.right <= safe.right + 0.01f, "right ${rect.right} > ${safe.right}: $rect")
            assertTrue(rect.bottom <= safe.bottom + 0.01f, "bottom ${rect.bottom} > ${safe.bottom}: $rect")
        }
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun everyFrameStaysInTheSafeZone() {
        val many = session((0 until 30).map { exercise("e$it", "Übung $it", it) })
        val layouts =
            listOf(
                shareLayout(session(), week, null, java.util.Locale.GERMAN),
                shareLayout(session(), null, null, java.util.Locale.GERMAN),
                shareLayout(session(emptyList()), week, null, java.util.Locale.GERMAN),
                shareLayout(session(), week, "Sehr langes Training ".repeat(6), java.util.Locale.GERMAN),
                shareLayout(many, week, null, java.util.Locale.GERMAN),
                shareLayout(many, null, "Push", java.util.Locale.GERMAN),
            )
        layouts.forEach { assertInsideSafeZone(it) }
        assertEquals(30, layouts[4].exercises.size)
    }

    @Test
    @GraphicsMode(GraphicsMode.Mode.NATIVE)
    fun aListPastTheHeightCapTruncatesInsideTheSafeZone() {
        val many = session((0 until 100).map { exercise("e$it", "Übung $it", it) })

        val layout = shareLayout(many, week, null, java.util.Locale.GERMAN)

        assertEquals(8192, layout.canvasHeight)
        assertTrue(layout.exercises.size < 100, "exercises=${layout.exercises.size}")
        assertInsideSafeZone(layout)
    }
}
