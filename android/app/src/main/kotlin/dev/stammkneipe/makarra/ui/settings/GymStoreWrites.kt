package dev.stammkneipe.makarra.ui.settings

import dev.stammkneipe.makarra.model.EquipmentId
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.ExerciseRules
import dev.stammkneipe.makarra.model.GymWeights
import dev.stammkneipe.makarra.model.GymWrite

suspend fun GymStore.create(
    name: String,
    equipment: List<ExerciseEquipment>,
) = write { api.createGym(GymWrite(name.trim(), equipment)) }

suspend fun GymStore.update(
    id: String,
    name: String,
    equipment: List<ExerciseEquipment>,
) = write { api.updateGym(id, GymWrite(name.trim(), equipment)) }

/** A new gym starts with an empty detail list, which means no filter. */
suspend fun GymStore.createNamed(name: String) =
    write {
        val body = GymWrite(name.trim(), equipmentDetail = emptyList())
        api.createGym(body)
    }

suspend fun GymStore.rename(
    id: String,
    name: String,
) = write { api.updateGym(id, GymWrite(name.trim())) }

suspend fun GymStore.saveDetail(
    id: String,
    name: String,
    detail: List<EquipmentId>,
) = write { api.updateGym(id, GymWrite(name, equipmentDetail = detail)) }

suspend fun GymStore.saveWeights(
    id: String,
    name: String,
    weights: List<GymWeights>,
) = write { api.updateGym(id, GymWrite(name, weights = weights)) }

suspend fun GymStore.saveRules(
    id: String,
    name: String,
    rules: ExerciseRules,
) = write { api.updateGym(id, GymWrite(name, exerciseAllow = rules.allow, exerciseDeny = rules.deny)) }
