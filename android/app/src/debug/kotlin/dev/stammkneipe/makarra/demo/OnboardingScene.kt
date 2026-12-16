package dev.stammkneipe.makarra.demo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.stammkneipe.makarra.health.HealthAccess
import dev.stammkneipe.makarra.health.HealthPermissions
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.model.ProgramEquipment
import dev.stammkneipe.makarra.model.ProgramExperience
import dev.stammkneipe.makarra.ui.onboarding.OnboardingCallbacks
import dev.stammkneipe.makarra.ui.onboarding.OnboardingFlow
import dev.stammkneipe.makarra.ui.onboarding.OnboardingInputs
import dev.stammkneipe.makarra.ui.onboarding.OnboardingStep
import dev.stammkneipe.makarra.ui.onboarding.ProgramSuggestion

/** A built-in program as the server lists it; only the fields the plan step shows matter. */
internal fun demoProgram(
    id: String,
    title: String,
    perWeek: Int,
): Program =
    Program(
        id = id,
        builtin = true,
        clientRequestId = null,
        title = title,
        description = null,
        experience = ProgramExperience.entries.first(),
        equipment = ProgramEquipment.entries.first(),
        sessionsPerWeek = perWeek,
        weeks = 8,
        deloadWeek = null,
        deloadLoadPercent = 0.0,
        displayTitle = title,
        displayDescription =
            if (demoEn) "Full body, the basics, one step at a time." else "Ganzkörper, die Grundübungen, Schritt für Schritt.",
        nextProgramId = null,
        workouts = emptyList(),
        createdAt = "2026-12-01T00:00:00Z",
        updatedAt = "2026-12-01T00:00:00Z",
    )

/**
 * The onboarding offline (`scene=onboarding`, optional `step` = welcome|frequency|background|health|plan).
 * The Health step's sheet is faked: "Weiter" reads as granted, so the status line can be captured too.
 */
@Composable
internal fun OnboardingScene(step: String?) {
    var health by remember { mutableStateOf<HealthAccess?>(HealthAccess.NotGranted) }
    val start = OnboardingStep.entries.firstOrNull { it.name.equals(step, ignoreCase = true) } ?: OnboardingStep.Welcome
    OnboardingFlow(
        OnboardingInputs(
            programs =
                listOf(
                    demoProgram(
                        ProgramSuggestion.FULL_BODY_2,
                        if (demoEn) "Full body for beginners, 2×" else "Ganzkörper Einsteiger 2×",
                        2,
                    ),
                    demoProgram(
                        ProgramSuggestion.FULL_BODY_3,
                        if (demoEn) "Full body for beginners, 3×" else "Ganzkörper Einsteiger 3×",
                        3,
                    ),
                ),
            health = health,
        ),
        OnboardingCallbacks(
            requestHealth = { health = HealthAccess.Granted(HealthPermissions.writable, HealthPermissions.readable) },
            skip = {},
            finish = {},
        ),
        start = start,
    )
}
