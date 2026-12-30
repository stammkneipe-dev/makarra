package dev.stammkneipe.makarra.ui.settings

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.model.GymWrite
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.ui.planning.Call
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Test
import java.io.IOException
import java.lang.reflect.Proxy
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertIs
import kotlin.test.assertNull
import kotlin.test.assertTrue

private val unexpected: MakarraApi =
    // SAFETY: the proxy is created for exactly the MakarraApi interface, so the cast cannot fail.
    Proxy.newProxyInstance(MakarraApi::class.java.classLoader, arrayOf(MakarraApi::class.java)) { _, method, _ ->
        throw AssertionError("unexpected API call ${method.name}")
    } as MakarraApi

internal class GymFakeApi : MakarraApi by unexpected {
    var gyms = listOf<Gym>()
    var unauthorized = false
    var lastUpdate: GymWrite? = null
    var createFailure: ApiFailure? = null
    var gymsFailure: ApiFailure? = null
    var clearFailure: ApiFailure? = null
    var activateFailure: (String) -> ApiFailure? = { null }
    val activateGates = mutableMapOf<String, CompletableDeferred<Unit>>()
    var clearGate: CompletableDeferred<Unit>? = null
    val writes = mutableListOf<String>()

    override suspend fun gyms(): List<Gym> {
        gymsFailure?.let { throw it }
        if (unauthorized) throw ApiFailure.Unauthorized(null)
        return gyms
    }

    override suspend fun createGym(body: GymWrite): Gym {
        createFailure?.let { throw it }
        writes += "create ${body.name} ${body.equipment}"
        val gym =
            Gym(
                id = "g${gyms.size + 1}",
                name = body.name,
                equipment = body.equipment.orEmpty(),
                active = gyms.isEmpty(),
                createdAt = "2026-12-15T10:00:00Z",
            )
        gyms = gyms + gym
        return gym
    }

    override suspend fun updateGym(
        id: String,
        body: GymWrite,
    ): Gym {
        writes += "update $id ${body.name}"
        lastUpdate = body
        val previous = gyms.first { it.id == id }
        val gym = previous.copy(name = body.name, equipment = body.equipment ?: previous.equipment)
        gyms = gyms.map { if (it.id == id) gym else it }
        return gym
    }

    override suspend fun activateGym(id: String): Gym {
        writes += "activate $id"
        activateGates[id]?.await()
        activateFailure(id)?.let { throw it }
        gyms = gyms.map { it.copy(active = it.id == id) }
        return gyms.first { it.id == id }
    }

    override suspend fun clearActiveGym() {
        writes += "clearActiveGym"
        clearGate?.await()
        clearFailure?.let { throw it }
        gyms = gyms.map { it.copy(active = false) }
    }

    override suspend fun deleteGym(id: String) {
        writes += "delete $id"
        gyms = gyms.filterNot { it.id == id }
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

/** Issue #291: the shared store reloads after every write and exposes the active equipment. */
class GymStoreTest {
    @Test
    fun everyWriteReloadsAndTheActiveEquipmentFollows() =
        runTest {
            val api = GymFakeApi()
            val store = GymStore(api) { error("signed out") }

            store.load()
            assertEquals(emptyList(), store.gyms.value)
            assertEquals(null, store.activeEquipment)

            store.create("Home", emptyList())
            assertEquals(null, store.activeEquipment) // no equipment list is no preference
            val home = store.gyms.value.single()
            assertEquals("Home", home.name)

            store.update("g1", "Home", listOf(ExerciseEquipment.Barbell))
            assertEquals(listOf(ExerciseEquipment.Barbell), store.activeEquipment)

            store.create("Studio", emptyList())
            store.activate("g2")
            val active = store.gyms.value.first { it.active }
            assertEquals("Studio", active.name)

            store.delete("g2")
            assertEquals(listOf("g1"), store.gyms.value.map { it.id })
        }

    @Test
    fun renameOnlyPatchesNameAndKeepsTheConfirmedGymIfRefreshingFails() =
        runTest {
            val api = GymFakeApi()
            val original =
                gym("g1", "Studio", listOf(ExerciseEquipment.Barbell), active = true)
                    .copy(exerciseDeny = listOf("decline-press"))
            api.gyms = listOf(original)
            val store = GymStore(api) { error("signed out") }
            store.load()
            api.gymsFailure = ApiFailure.Network(IOException("offline"))

            val result = store.rename("g1", "  Nord  ")

            assertEquals(GymWrite("Nord"), api.lastUpdate)
            assertEquals(Call.Ok(original.copy(name = "Nord")), result)
            assertEquals(original.copy(name = "Nord"), store.activeGym)
            assertIs<ApiFailure.Network>(store.failure.value)
        }

    @Test
    fun failedCreateDoesNotOpenAnExistingGymWithTheSameName() =
        runTest {
            val api = GymFakeApi()
            api.gyms = listOf(gym("old", "Home", emptyList(), active = true))
            val store = GymStore(api) { error("signed out") }
            store.load()
            val failure = ApiFailure.Network(IOException("offline"))
            api.createFailure = failure

            assertEquals(Call.Err(failure), store.createNamed("Home"))
            assertEquals(
                "old",
                store.gyms.value
                    .single()
                    .id,
            )
        }

    @Test
    fun completingAnEditAfterSignOutCannotRestoreThePreviousAccount() =
        runTest {
            val api = GymFakeApi()
            val store = GymStore(api) { error("signed out") }
            store.load()
            val pending = CompletableDeferred<Gym>()
            val edit = launch { store.write { pending.await() } }
            runCurrent()
            store.clear()
            pending.complete(gym("old", "Home", emptyList(), active = true))
            edit.join()
            assertTrue(store.gyms.value.isEmpty())
            assertFalse(store.loaded.value)
        }

    @Test
    fun anUnauthorizedLoadSignsOut() =
        runTest {
            val api = GymFakeApi().apply { unauthorized = true }
            var signedOut = false
            val store = GymStore(api) { signedOut = true }

            store.load()

            assertTrue(signedOut)
            assertIs<ApiFailure.Unauthorized>(store.failure.value)
        }

    @Test
    fun switchingTwoGymsReranksAndNoPreferenceClearsThroughTheServer() =
        runTest {
            val api = GymFakeApi()
            api.gyms =
                listOf(
                    gym("g1", "Studio", listOf(ExerciseEquipment.Barbell), active = true),
                    gym("g2", "Zuhause", listOf(ExerciseEquipment.Dumbbell), active = false),
                )
            val store = GymStore(api) { error("signed out") }
            store.load()
            assertEquals("Studio", store.activeGym?.name)
            assertEquals(listOf(ExerciseEquipment.Barbell), store.activeEquipment)

            store.activate("g2")
            assertEquals("Zuhause", store.activeGym?.name)
            assertEquals(listOf(ExerciseEquipment.Dumbbell), store.activeEquipment)

            store.clearPreference()
            assertTrue(api.writes.contains("clearActiveGym"))
            assertFalse(api.writes.any { it.startsWith("delete") })
            assertTrue(store.noPreference)
            assertNull(store.activeGym)
            assertNull(store.activeEquipment)
            assertNull(store.gymQuery())
            assertEquals(listOf("g1", "g2"), store.gyms.value.map { it.id })
            assertTrue(store.onlyMine.value) // never inferred from the chip
        }

    @Test
    fun aFailedActivateKeepsThePreviousGymAndShowsTheFailure() =
        runTest {
            val api = GymFakeApi()
            api.gyms =
                listOf(
                    gym("g1", "Studio", listOf(ExerciseEquipment.Barbell), active = true),
                    gym("g2", "Zuhause", listOf(ExerciseEquipment.Dumbbell), active = false),
                )
            val store = GymStore(api) { error("signed out") }
            store.load()
            api.activateFailure = { ApiFailure.Network(IOException("offline")) }

            store.activate("g2")

            assertEquals("Studio", store.activeGym?.name)
            assertEquals(listOf(ExerciseEquipment.Barbell), store.activeEquipment)
            assertIs<ApiFailure.Network>(store.failure.value)
            assertFalse(store.switching.value)
        }

    @Test
    fun aFailedClearPreferenceKeepsThePreviousGymAndShowsTheFailure() =
        runTest {
            val api = GymFakeApi()
            api.gyms = listOf(gym("g1", "Studio", listOf(ExerciseEquipment.Barbell), active = true))
            val store = GymStore(api) { error("signed out") }
            store.load()
            api.clearFailure = ApiFailure.Network(IOException("offline"))

            store.clearPreference()

            assertEquals("Studio", store.activeGym?.name)
            assertFalse(store.noPreference)
            assertIs<ApiFailure.Network>(store.failure.value)
            assertFalse(store.switching.value)
        }

    @Test
    fun reloadFailureAfterSuccessfulWriteKeepsConfirmedSelectionAndSignalsFailure() =
        runTest {
            val api = GymFakeApi()
            api.gyms =
                listOf(
                    gym("g1", "Studio", listOf(ExerciseEquipment.Barbell), active = true),
                    gym("g2", "Zuhause", listOf(ExerciseEquipment.Dumbbell), active = false),
                )
            val store = GymStore(api) { error("signed out") }
            store.load()
            api.gymsFailure = ApiFailure.Network(IOException("offline"))

            store.activate("g2")
            assertEquals("Zuhause", store.activeGym?.name)
            assertEquals(listOf(ExerciseEquipment.Dumbbell), store.activeEquipment)
            assertIs<ApiFailure.Network>(store.failure.value)

            api.gymsFailure = null
            store.load(force = true)
            api.gymsFailure = ApiFailure.Network(IOException("offline"))
            store.clearPreference()
            assertTrue(store.noPreference)
            assertNull(store.activeGym)
            assertIs<ApiFailure.Network>(store.failure.value)
        }

    @Test
    fun aLaterRefreshReconcilesNoPreferenceWithTheServerActiveGym() =
        runTest {
            val api = GymFakeApi()
            api.gyms =
                listOf(
                    gym("g1", "Studio", listOf(ExerciseEquipment.Barbell), active = true),
                    gym("g2", "Zuhause", listOf(ExerciseEquipment.Dumbbell), active = false),
                )
            val store = GymStore(api) { error("signed out") }
            store.load()
            store.clearPreference()
            assertTrue(store.noPreference)
            assertNull(store.activeGym)

            // Another device picks Zuhause; the next refresh must reflect it, not stay on no preference.
            api.gyms = api.gyms.map { it.copy(active = it.id == "g2") }
            store.load(force = true)
            assertEquals("Zuhause", store.activeGym?.name)
            assertFalse(store.noPreference)
            assertEquals(listOf(ExerciseEquipment.Dumbbell), store.activeEquipment)

            // Deleting the last gym and creating a new first one activates it server-side too.
            api.gyms = emptyList()
            store.load(force = true)
            assertNull(store.activeGym)
            store.create("Neu", listOf(ExerciseEquipment.Cable))
            assertEquals("Neu", store.activeGym?.name)
            assertEquals(listOf(ExerciseEquipment.Cable), store.activeEquipment)
        }

    @Test
    fun aCancelledSelectionDoesNotLeaveSwitchingStuck() =
        runTest {
            val api = GymFakeApi()
            api.gyms =
                listOf(
                    gym("g1", "Studio", listOf(ExerciseEquipment.Barbell), active = true),
                    gym("g2", "Zuhause", listOf(ExerciseEquipment.Dumbbell), active = false),
                )
            val store = GymStore(api) { error("signed out") }
            store.load()
            val activateGate = CompletableDeferred<Unit>()
            api.activateGates["g2"] = activateGate
            val selection = launch { store.activate("g2") }
            runCurrent()
            assertTrue(store.switching.value)
            selection.cancelAndJoin()
            assertFalse(store.switching.value)
            assertEquals("Studio", store.activeGym?.name)

            api.clearGate = CompletableDeferred()
            val clear = launch { store.clearPreference() }
            runCurrent()
            assertTrue(store.switching.value)
            clear.cancelAndJoin()
            assertFalse(store.switching.value)
            assertEquals("Studio", store.activeGym?.name)
        }

    @Test
    fun aStaleActivationResponseDoesNotOverrideTheNewerGym() =
        runTest {
            val api = GymFakeApi()
            api.gyms =
                listOf(
                    gym("g1", "Studio", listOf(ExerciseEquipment.Barbell), active = true),
                    gym("g2", "Zuhause", listOf(ExerciseEquipment.Dumbbell), active = false),
                )
            val store = GymStore(api) { error("signed out") }
            store.load()
            val firstGate = CompletableDeferred<Unit>()
            val secondGate = CompletableDeferred<Unit>()
            api.activateGates["g1"] = firstGate
            api.activateGates["g2"] = secondGate

            val first = launch { store.activate("g1") }
            runCurrent()
            val second = launch { store.activate("g2") }
            runCurrent()
            assertTrue(store.switching.value)

            secondGate.complete(Unit)
            runCurrent()
            assertEquals("Zuhause", store.activeGym?.name)
            assertFalse(store.switching.value)

            firstGate.complete(Unit)
            first.join()
            second.join()
            assertEquals("Zuhause", store.activeGym?.name)
            assertEquals(listOf(ExerciseEquipment.Dumbbell), store.activeEquipment)
            assertNull(store.failure.value)
        }
}
