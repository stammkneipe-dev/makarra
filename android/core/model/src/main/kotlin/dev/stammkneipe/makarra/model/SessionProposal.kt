package dev.stammkneipe.makarra.model

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable

/**
 * One exercise of `GET /api/session-proposal` (issue #285): the exercise, the tapped muscles it
 * trains, and when the user last trained it.
 */
@Serializable
data class SessionProposalEntry(
    val exercise: Exercise,
    @Serializable(with = KnownElementsSerializer::class)
    @SerialName("matched_muscles")
    val matchedMuscles: List<Muscle> = emptyList(),
    @SerialName("last_used_on")
    val lastUsedOn: String? = null,
)

/** The ranked proposal of a built session, best first. */
@Serializable
data class SessionProposal(
    val proposal: List<SessionProposalEntry>,
)
