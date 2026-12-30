package dev.stammkneipe.makarra.ui.settings

import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.Gym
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
    val loaded: StateFlow<Boolean> = mutableLoaded.asStateFlow()

    private val mutableOnlyMine = MutableStateFlow(true)
    private val mutableSwitching = MutableStateFlow(false)

    /** Chip "Nur mein Gym": default on. Off omits `gym=active` so the lists show everything. */
    val onlyMine: StateFlow<Boolean> = mutableOnlyMine.asStateFlow()

    /** Derived from the one gym list: saved gyms exist but none is active (confirmed by server). */
    val noPreference: Boolean
        get() = mutableGyms.value.isNotEmpty() && mutableGyms.value.none { it.active }

    /** True while a gym switch is in flight; switching again starts a newer request. */
    val switching: StateFlow<Boolean> = mutableSwitching.asStateFlow()

    private var accountGeneration = 0L
    private var loadGeneration = 0L
    private var activationGeneration = 0L

    /** The effective active gym (#363), derived only from the authoritative gym list. */
    val activeGym: Gym?
        get() = mutableGyms.value.firstOrNull { it.active }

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
        try {
            val result = signedIn(onSignedOut) { api.clearActiveGym() }
            if (token != activationGeneration) return
            when (result) {
                is Call.Ok -> {
                    mutableGyms.value = mutableGyms.value.map { it.copy(active = false) }
                    load(force = true)
                }
                is Call.Err -> mutableFailure.value = result.failure
            }
        } finally {
            if (token == activationGeneration) mutableSwitching.value = false
        }
    }

    suspend fun delete(id: String) = commit({ api.deleteGym(id) }) { mutableGyms.value.filterNot { it.id == id } }

    /**
     * Switches the active gym (#363). A newer activation wins over a stale response; on failure the
     * previous active gym and its equipment stay visible and [failure] says why.
     */
    suspend fun activate(id: String) {
        val token = ++activationGeneration
        mutableSwitching.value = true
        mutableFailure.value = null
        try {
            val result = signedIn(onSignedOut) { api.activateGym(id) }
            if (token != activationGeneration) return
            when (result) {
                is Call.Ok -> {
                    mutableGyms.value = mutableGyms.value.map { it.copy(active = it.id == id) }
                    mutableFailure.value = null
                    load(force = true)
                }
                is Call.Err -> mutableFailure.value = result.failure
            }
        } finally {
            if (token == activationGeneration) mutableSwitching.value = false
        }
    }

    /** After sign-out no gym of the old account stays in memory. */
    fun clear() {
        accountGeneration++
        loadGeneration++
        activationGeneration++
        mutableGyms.value = emptyList()
        mutableLoaded.value = false
        mutableFailure.value = null
        mutableOnlyMine.value = true
        mutableSwitching.value = false
    }

    internal suspend fun write(block: suspend () -> Gym): Call<Gym> =
        commit(block) { saved ->
            val previous = mutableGyms.value
            if (previous.any { it.id == saved.id }) {
                previous.map { if (it.id == saved.id) saved else it }
            } else {
                previous + saved
            }
        }

    /** The write response is authoritative if the follow-up GET fails. Never restore a signed-out gym. */
    private suspend fun <T> commit(
        block: suspend () -> T,
        confirmed: (T) -> List<Gym>,
    ): Call<T> {
        val session = accountGeneration
        val result = signedIn(onSignedOut, block)
        if (result is Call.Ok && session == accountGeneration) {
            load(force = true)
            if (session == accountGeneration && mutableFailure.value != null) {
                mutableGyms.value = confirmed(result.value)
            }
        }
        return result
    }
}
