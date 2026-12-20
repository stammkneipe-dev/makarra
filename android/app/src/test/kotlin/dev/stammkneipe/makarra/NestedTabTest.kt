package dev.stammkneipe.makarra

import androidx.compose.material3.Text
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsNotSelected
import androidx.compose.ui.test.assertIsSelected
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.navigation.NavHostController
import androidx.navigation.compose.rememberNavController
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.data.MirrorRepository
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.training.MemoryDraftStore
import dev.stammkneipe.makarra.training.TestClock
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.MakarraNav
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.TabContent
import dev.stammkneipe.makarra.ui.WidgetOpen
import dev.stammkneipe.makarra.ui.exercises.CatalogDeps
import dev.stammkneipe.makarra.ui.exercises.CatalogFakeApi
import dev.stammkneipe.makarra.ui.exercises.CatalogRoute
import dev.stammkneipe.makarra.ui.training.ExerciseSources
import dev.stammkneipe.makarra.ui.training.LiveWorkoutViewModel
import dev.stammkneipe.makarra.ui.training.kraftTab
import org.junit.After
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * The bar keeps the parent tab selected inside a nested route, and Profil is not a tab: its pages hide
 * the bar and back returns to the tab below. The selected tab comes from the back stack hierarchy.
 */
@RunWith(RobolectricTestRunner::class)
@Config(qualifiers = "de")
class NestedTabTest {
    @get:Rule
    val compose = createComposeRule()

    // The catalog list's refresh runs on Room's executors, and this test closes the DB in @After: inline
    // executors keep every write and read on the test thread, so no work can outlive the test and race close().
    private val inline = java.util.concurrent.Executor { it.run() }
    private val db =
        Room
            .inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), MakarraDatabase::class.java)
            .setQueryExecutor(inline)
            .setTransactionExecutor(inline)
            .build()
    private val api = CatalogFakeApi()
    private val catalog = CatalogDeps(MirrorRepository(db, api) { "de" }, api) {}

    private val profile =
        TabContent(
            start = {
                Text("Profil")
            },
        )

    @After
    fun close() {
        compose.waitForIdle()
        db.close()
    }

    /** The bar item with this label, which is the one that is selectable (the top bar title is not). */
    private val selectable = SemanticsMatcher.keyIsDefined(SemanticsProperties.Selected)

    private fun tab(label: String) = compose.onNode(hasText(label) and selectable)

    private fun selected(label: String) = tab(label).assertIsSelected()

    private fun notSelected(label: String) = tab(label).assertIsNotSelected()

    @Test
    fun theCatalogOpensUnderProfileWithoutABar() {
        lateinit var nav: NavHostController
        compose.setContent {
            nav = rememberNavController()
            MakarraTheme { MakarraNav(navController = nav, catalog = catalog, profile = profile) }
        }

        compose.runOnIdle { nav.navigate(CatalogRoute.LIST) }
        compose.waitForIdle()

        compose.onNodeWithText("Suchen").assertExists()
        tab("Heute").assertDoesNotExist()
        tab("Fortschritt").assertDoesNotExist()
    }

    @Test
    fun theProfileEntryOpensProfileAndHidesTheBar() {
        compose.setContent { MakarraTheme { MakarraNav(profile = profile) } }

        compose.onNodeWithContentDescription("Profil öffnen").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Profil").assertExists()
        tab("Heute").assertDoesNotExist()
    }

    @Test
    fun thePickerKeepsHeuteSelected() {
        val model = LiveWorkoutViewModel(MemoryDraftStore(), DefaultWorkoutReducer(), TestClock())
        model.startFree("Freies Training", CalendarDate("2026-12-09"))
        val heute = kraftTab(model, { CalendarDate("2026-12-09") }, ExerciseSources())
        compose.setContent {
            MakarraTheme { MakarraNav(catalog = catalog, screens = mapOf(AppDestination.Today to heute)) }
        }

        selected("Heute")
        compose.onNodeWithText("Übung hinzufügen").performClick()
        compose.waitForIdle()

        compose.onNodeWithText("Suchen").assertExists()
        selected("Heute")
        notSelected("Fortschritt")
    }

    @Test
    fun aWidgetTapStartsOnItsTab() {
        compose.setContent { MakarraTheme { MakarraNav(open = WidgetOpen(AppDestination.Progress, 1)) } }

        selected("Fortschritt")
        notSelected("Heute")
    }

    @Test
    fun aLaterWidgetTapOpensItsTab() {
        val open = mutableStateOf<WidgetOpen?>(null)
        compose.setContent { MakarraTheme { MakarraNav(open = open.value) } }

        compose.runOnIdle { open.value = WidgetOpen(AppDestination.Progress, 2) }
        compose.waitForIdle()

        selected("Fortschritt")
        notSelected("Heute")
    }
}
