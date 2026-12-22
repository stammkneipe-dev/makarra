package dev.stammkneipe.makarra.ui.programs

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.PlanningFakeApi
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test
import java.io.IOException
import kotlin.test.assertIs
import kotlin.test.assertTrue

/** Offline, the program load finishes as an empty/failed state instead of leaving the skeleton forever. */
@OptIn(ExperimentalCoroutinesApi::class) // setMain / UnconfinedTestDispatcher are still experimental.
class ProgramListOfflineTest {
    @Before
    fun main() = Dispatchers.setMain(UnconfinedTestDispatcher())

    @After
    fun reset() = Dispatchers.resetMain()

    @Test
    fun offlineLoadEndsTheLoadingState() =
        runTest {
            val api = PlanningFakeApi()
            api.programsReply = { throw ApiFailure.Network(IOException("offline")) }
            api.currentRunReply = { throw ApiFailure.Network(IOException("offline")) }
            val model = ProgramListViewModel(api, locale = { "de" })

            model.load()

            assertTrue(model.state.value.runLoaded, "runLoaded stays false offline")
            assertIs<Load.Failed>(model.state.value.programs)
        }
}
