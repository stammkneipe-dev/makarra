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

    /** Chip "Nur mein Gym": default on. Off omits `gym=active` so the lists show everything. */
    val onlyMine: StateFlow<Boolean> = mutableOnlyMine.asStateFlow()

    val hasActiveGym: Boolean
        get() = mutableGyms.value.any { it.active }

    /** `active` when a gym is active and the chip is on; null omits the query. */
    fun gymQuery(): String? = gymScope(hasActiveGym, mutableOnlyMine.value)

    fun toggleOnlyMine() {
        mutableOnlyMine.value = !mutableOnlyMine.value
    }

    /** null when no gym is active or it saved no equipment: nothing is ranked down then. */
    val activeEquipment: List<ExerciseEquipment>?
        get() =
            mutableGyms.value
                .firstOrNull { it.active }
                ?.equipment
                ?.takeIf { it.isNotEmpty() }

    suspend fun load(force: Boolean = false) {
        if (mutableLoaded.value && !force) return
        when (val list = signedIn(onSignedOut) { api.gyms() }) {
            is Call.Ok -> {
                mutableGyms.value = list.value
                mutableLoaded.value = true
                mutableFailure.value = null
            }
            is Call.Err -> mutableFailure.value = list.failure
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

    suspend fun activate(id: String) = write { api.activateGym(id) }

    fun dismissFailure() {
        mutableFailure.value = null
    }

    /** After sign-out no gym of the old account stays in memory. */
    fun clear() {
        mutableGyms.value = emptyList()
        mutableLoaded.value = false
        mutableFailure.value = null
        mutableOnlyMine.value = true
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
