package dev.stammkneipe.makarra.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** What a person can train with besides the body (ADR-037, "Meine Ausstattung"). Kept on the device only. */
@Serializable
enum class HomeItem {
    @SerialName("band")
    Band,

    @SerialName("kettlebell")
    Kettlebell,

    @SerialName("dumbbells")
    Dumbbells,
    ;

    val equipment: ExerciseEquipment
        get() =
            when (this) {
                Band -> ExerciseEquipment.Band
                Kettlebell -> ExerciseEquipment.Kettlebell
                Dumbbells -> ExerciseEquipment.Dumbbell
            }
}

/**
 * The local equipment setting. [gym] means a studio, which has everything. No gym and no item is
 * bodyweight only. The default is the gym, so a person who never answered sees every program.
 */
@Serializable
data class HomeEquipment(
    val gym: Boolean = true,
    val items: Set<HomeItem> = emptySet(),
) {
    /** The equipment [WorkoutFit.fits] checks against; bodyweight is always there. */
    val available: Set<ExerciseEquipment>
        get() =
            if (gym) {
                ExerciseEquipment.entries.toSet()
            } else {
                items.mapTo(mutableSetOf(ExerciseEquipment.Bodyweight)) { it.equipment }
            }

    val bodyweightOnly: Boolean
        get() = !gym && items.isEmpty()

    companion object {
        val Bodyweight = HomeEquipment(gym = false)
    }
}
