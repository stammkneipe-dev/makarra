package dev.stammkneipe.makarra.demo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import dev.stammkneipe.makarra.health.HealthAccess
import dev.stammkneipe.makarra.health.HealthPermissions
import dev.stammkneipe.makarra.model.Program
import dev.stammkneipe.makarra.network.MakarraJson
import dev.stammkneipe.makarra.ui.onboarding.OnboardingCallbacks
import dev.stammkneipe.makarra.ui.onboarding.OnboardingFlow
import dev.stammkneipe.makarra.ui.onboarding.OnboardingInputs
import dev.stammkneipe.makarra.ui.onboarding.OnboardingStep
import kotlinx.serialization.builtins.ListSerializer

/**
 * `GET /api/programs` as the live server answers it for the two low-frequency full-body plans
 * (migrations/0038), decoded with the app's own JSON so the scene shows what the real card shows.
 */
private fun programsFixture(): String {
    val de = !demoEn

    fun one(
        id: String,
        perWeek: Int,
        title: String,
        description: String,
    ) = """{"id":"$id","builtin":true,"client_request_id":null,"title":"$title","description":"$description",
        |"experience":"beginner","equipment":"gym","sessions_per_week":$perWeek,"weeks":8,"deload_week":null,
        |"deload_load_percent":70,"display_title":"$title","display_description":"$description",
        |"next_program_id":null,"workouts":[],"created_at":"2026-12-16T21:00:00.000Z",
        |"updated_at":"2026-12-16T21:00:00.000Z"}
        """.trimMargin()
    val two =
        if (de) {
            one(
                "ganzkoerper-einsteiger-2",
                2,
                "Ganzkörper Einsteiger 2×",
                "Zwei Ganzkörper-Trainings im Wechsel, zweimal pro Woche. Wenige Grundübungen, jede Einheit " +
                    "etwas mehr Gewicht. Für den Einstieg, wenn zweimal die Woche realistisch ist.",
            )
        } else {
            one(
                "ganzkoerper-einsteiger-2",
                2,
                "Full Body Beginner 2×",
                "Two full-body workouts in rotation, twice a week. A few compound lifts, a little more weight " +
                    "every session. For getting started when twice a week is realistic.",
            )
        }
    val single =
        one("ganzkoerper-einsteiger-1", 1, if (de) "Ganzkörper Start 1×" else "Full Body Start 1×", "")
    return "[$two,$single]"
}

/**
 * The onboarding offline (`scene=onboarding`, optional `step` = welcome|frequency|background|health|plan).
 * The Health step's sheet is faked: "Weiter" reads as granted, so the status line can be captured too.
 */
@Composable
internal fun OnboardingScene(step: String?) {
    var health by remember { mutableStateOf<HealthAccess?>(HealthAccess.NotGranted) }
    val programs = remember { MakarraJson.decodeFromString(ListSerializer(Program.serializer()), programsFixture()) }
    val start = OnboardingStep.entries.firstOrNull { it.name.equals(step, ignoreCase = true) } ?: OnboardingStep.Welcome
    OnboardingFlow(
        OnboardingInputs(programs = programs, health = health),
        OnboardingCallbacks(
            requestHealth = { health = HealthAccess.Granted(HealthPermissions.writable, HealthPermissions.readable) },
            skip = {},
            finish = {},
            finishCoach = {},
        ),
        start = start,
    )
}
