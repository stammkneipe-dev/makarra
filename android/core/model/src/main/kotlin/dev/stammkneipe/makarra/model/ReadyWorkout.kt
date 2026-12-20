package dev.stammkneipe.makarra.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/** One built-in workout (`GET /api/ready-workouts`). Extra fields are ignored. */
@Serializable
data class ReadyWorkout(
    val id: String,
    val title: String = "",
    @SerialName("display_title") val displayTitle: String = "",
)

@Serializable
data class ReadyWorkoutList(
    @SerialName("ready_workouts") val readyWorkouts: List<ReadyWorkout>,
)
