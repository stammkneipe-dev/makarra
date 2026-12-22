package dev.stammkneipe.makarra.ui.settings

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.model.GymWrite
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.gymScope
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.signedIn
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * The gym profiles of one sign-in (#291), shared by Einstellungen and, through a composition local, the
 * pickers. A write reloads the list, so the active equipment is right everywhere at once.
 */
class GymStore(
    internal val api: MakarraApi,
    private val onSignedOut: suspend () -> Unit,
) {
    private val mutableGyms = MutableStateFlow<List<Gym>>(emptyList())
    val gyms: StateFlow<List<Gym>> = mutableGyms.asStateFlow()

    private val mutableFailure = MutableStateFlow<ApiFailure?>(null)
    val failure: StateFlow<ApiFailure?> = mutableFailure.asStateFlow()

    private val mutableLoaded = MutableStateFlow(false)
    private val mutableOnlyMine = MutableStateFlow(true)
    private val mutableNoPreference = MutableStateFlow(false)
    private val mutableSwitching = MutableStateFlow(false)

    /** Chip "Nur mein Gym": default on. Off omits `gym=active` so the lists show everything. */
    val onlyMine: StateFlow<Boolean> = mutableOnlyMine.asStateFlow()

    /** "Keine Präferenz" from the server (`DELETE /api/gyms/active`): hides no exercise. */
    val noPreference: StateFlow<Boolean> = mutableNoPreference.asStateFlow()

    /** True while a gym switch is in flight; switching again starts a newer request. */
    val switching: StateFlow<Boolean> = mutableSwitching.asStateFlow()

    private var loadGeneration = 0L
    private var activationGeneration = 0L

    /** The effective active gym (#363), null after "Keine Präferenz" or without any active gym. */
    val activeGym: Gym?
        get() = if (mutableNoPreference.value) null else mutableGyms.value.firstOrNull { it.active }

    val hasActiveGym: Boolean
        get() = activeGym != null

    /** `active` when a gym is active and the chip is on; null omits the query. */
    fun gymQuery(): String? = gymScope(hasActiveGym, mutableOnlyMine.value)

    fun toggleOnlyMine() {
        mutableOnlyMine.value = !mutableOnlyMine.value
    }

    /** null when no gym is active or it saved no equipment: nothing is ranked down then. */
    val activeEquipment: List<ExerciseEquipment>?
        get() = activeGym?.equipment?.takeIf { it.isNotEmpty() }

    suspend fun load(force: Boolean = false) {
        if (mutableLoaded.value && !force) return
        val token = ++loadGeneration
        when (val list = signedIn(onSignedOut) { api.gyms() }) {
            is Call.Ok ->
                if (token == loadGeneration) {
                    mutableGyms.value = list.value
                    mutableLoaded.value = true
                    mutableFailure.value = null
                }
            is Call.Err -> if (token == loadGeneration) mutableFailure.value = list.failure
        }
    }

    /**
     * Chooses "Keine Präferenz" through `DELETE /api/gyms/active`; no gym is deleted and [onlyMine]
     * is untouched. A newer request wins; on failure the previous choice stays and [failure] says
     * why. After a successful write the confirmed choice stays even if the reload then fails.
     */
    suspend fun clearPreference() {
        val token = ++activationGeneration
        mutableSwitching.value = true
        mutableFailure.value = null
        val result = signedIn(onSignedOut) { api.clearActiveGym() }
        if (token != activationGeneration) return
        when (result) {
            is Call.Ok -> {
                mutableNoPreference.value = true
                mutableGyms.value = mutableGyms.value.map { it.copy(active = false) }
                mutableSwitching.value = false
                load(force = true)
            }
            is Call.Err -> {
                mutableFailure.value = result.failure
                mutableSwitching.value = false
            }
        }
    }

    suspend fun create(
        name: String,
        equipment: List<ExerciseEquipment>,
    ) = write { api.createGym(GymWrite(name.trim(), equipment)) }

    suspend fun update(
        id: String,
        name: String,
        equipment: List<ExerciseEquipment>,
    ) = write { api.updateGym(id, GymWrite(name.trim(), equipment)) }

    suspend fun delete(id: String) = write { api.deleteGym(id) }

    /**
     * Switches the active gym (#363). A newer activation wins over a stale response; on failure the
     * previous active gym and its equipment stay visible and [failure] says why.
     */
    suspend fun activate(id: String) {
        val token = ++activationGeneration
        mutableSwitching.value = true
        mutableFailure.value = null
        val result = signedIn(onSignedOut) { api.activateGym(id) }
        if (token != activationGeneration) return
        when (result) {
            is Call.Ok -> {
                mutableNoPreference.value = false
                mutableGyms.value = mutableGyms.value.map { it.copy(active = it.id == id) }
                mutableFailure.value = null
                mutableSwitching.value = false
                load(force = true)
            }
            is Call.Err -> {
                mutableFailure.value = result.failure
                mutableSwitching.value = false
            }
        }
    }

    /** After sign-out no gym of the old account stays in memory. */
    fun clear() {
        loadGeneration++
        activationGeneration++
        mutableGyms.value = emptyList()
        mutableLoaded.value = false
        mutableFailure.value = null
        mutableOnlyMine.value = true
        mutableNoPreference.value = false
        mutableSwitching.value = false
    }

    internal suspend fun write(block: suspend () -> Unit) {
        when (val result = signedIn(onSignedOut) { block() }) {
            is Call.Ok -> {
                mutableFailure.value = null
                load(force = true)
            }
            is Call.Err -> mutableFailure.value = result.failure
        }
    }
}
