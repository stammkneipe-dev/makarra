package dev.stammkneipe.makarra.ui.planning
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.PlanEditing

/**
 * The plan-editing capability, cached for the process like the contract asks: one probe per API base
 * URL. A `404` (or a null answer) is remembered as "no"; an offline failure is not, so the next visit
 * asks again instead of hiding the actions for the rest of the run.
 */
class PlanEditingCache(
    private val api: MakarraApi,
) {
    private var loaded = false
    private var value: PlanEditing? = null

    // A 404 and an offline failure both mean "no new actions now"; the failure itself is not shown here,
    // the screens show their own failure when an action actually runs.
    @Suppress("SwallowedException")
    suspend fun get(): PlanEditing? {
        if (loaded) return value
        return try {
            val answer = api.planEditing()
            value = answer
            loaded = true
            answer
        } catch (missing: ApiFailure.NotFound) {
            loaded = true
            null
        } catch (offline: ApiFailure) {
            null
        }
    }
}
