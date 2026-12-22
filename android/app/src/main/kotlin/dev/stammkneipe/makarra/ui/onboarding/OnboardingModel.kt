package dev.stammkneipe.makarra.ui.onboarding

import dev.stammkneipe.makarra.model.HomeEquipment
import dev.stammkneipe.makarra.model.HomeItem
import dev.stammkneipe.makarra.model.Program

/** How often the person wants to train, as asked in the onboarding. Mirrors iOS `ProgramAnswers.Frequency`. */
enum class Frequency {
    One,
    Two,
    Three,
    Four,
    FiveToSix,
    ;

    /** The `weekly_strength_target` this answer sends: the count, and 5–6× sends 5, the lower end of what was said. */
    val weeklyTarget: Int
        get() = ordinal + 1
}

enum class Experience { New, UnderAYear, OverAYear }

/** The third answer is ADR-037's "Zuhause ohne Geräte"; Einstellungen refines it later. */
enum class Equipment {
    Gym,
    Dumbbells,
    Home,
    ;

    /** The first "Meine Ausstattung" this answer stands for. */
    val homeEquipment: HomeEquipment
        get() =
            when (this) {
                Gym -> HomeEquipment(gym = true)
                Dumbbells -> HomeEquipment(gym = false, items = setOf(HomeItem.Dumbbells))
                Home -> HomeEquipment.Bodyweight
            }
}

/** The onboarding answers. Two, not three: a newcomer should start with a week they can keep. */
data class ProgramAnswers(
    val frequency: Frequency = Frequency.Two,
    val experience: Experience = Experience.New,
    val equipment: Equipment = Equipment.Gym,
)

/** The onboarding pages in order (shared contract with iOS). */
enum class OnboardingStep {
    Welcome,
    Health,
    PlanChoice,
    Frequency,
    Background,
    Plan,
    ;

    /** Health has no skip: the system sheet follows one neutral "Weiter", like Fennra's primer. */
    val skippable: Boolean
        get() = this != Health
}

/** Picks a built-in plan from the answers. A port of iOS `ProgramSuggestion`; ids are the built-in slugs. */
object ProgramSuggestion {
    const val FULL_BODY_1 = "ganzkoerper-einsteiger-1"
    const val FULL_BODY_2 = "ganzkoerper-einsteiger-2"
    const val FULL_BODY_3 = "ganzkoerper-einsteiger-3"
    const val DUMBBELLS_1 = "kurzhantel-ganzkoerper-1"
    const val DUMBBELLS_2 = "kurzhantel-ganzkoerper-2"
    const val DUMBBELLS_3 = "kurzhantel-ganzkoerper-3"
    const val UPPER_LOWER_4 = "oberkoerper-unterkoerper-4"
    const val PUSH_PULL_LEGS_3 = "push-pull-beine-3"
    const val PUSH_PULL_LEGS_6 = "push-pull-beine-6"
    const val HOME_1 = "zuhause-ganzkoerper-1"
    const val HOME_2 = "zuhause-ganzkoerper-2"
    const val HOME_3 = "zuhause-ganzkoerper-3"

    fun bestId(answers: ProgramAnswers): String =
        when (answers.equipment) {
            Equipment.Dumbbells ->
                when (answers.frequency) {
                    Frequency.One -> DUMBBELLS_1
                    Frequency.Two -> DUMBBELLS_2
                    else -> DUMBBELLS_3
                }
            Equipment.Home ->
                when (answers.frequency) {
                    Frequency.One -> HOME_1
                    Frequency.Two -> HOME_2
                    else -> HOME_3
                }
            Equipment.Gym -> gym(answers.experience, answers.frequency)
        }

    private fun gym(
        experience: Experience,
        frequency: Frequency,
    ): String =
        when {
            frequency == Frequency.One -> FULL_BODY_1
            frequency == Frequency.Two -> FULL_BODY_2
            experience == Experience.New -> FULL_BODY_3
            experience == Experience.UnderAYear -> if (frequency == Frequency.Three) FULL_BODY_3 else UPPER_LOWER_4
            else ->
                when (frequency) {
                    Frequency.Three -> PUSH_PULL_LEGS_3
                    Frequency.Four -> UPPER_LOWER_4
                    else -> PUSH_PULL_LEGS_6
                }
        }

    /** The suggested built-in program; one missing on the server (an older Worker) falls back to the first built-in. */
    fun pick(
        answers: ProgramAnswers,
        programs: List<Program>,
    ): Program? {
        val builtin = programs.filter(Program::builtin)
        val id = bestId(answers)
        return builtin.firstOrNull { it.id == id } ?: builtin.firstOrNull()
    }
}

/** What the server says about the account, read once after sign-in. */
sealed interface AccountHistory {
    /** No session and no program run: a fresh account. */
    data object Fresh : AccountHistory

    /** At least one session or a program run: someone who used Makarra before this update. */
    data object Used : AccountHistory

    /** The check failed (offline, 5xx). */
    data object Unknown : AccountHistory
}

/**
 * The first-run rule: show once per account, only to a fresh one. A "seen" flag on this device wins;
 * otherwise only an account the server reports as [AccountHistory.Fresh] sees it. Unknown never shows,
 * so an existing user who updates while offline is not greeted like a newcomer.
 */
fun shouldShowOnboarding(
    seen: Boolean,
    history: AccountHistory,
): Boolean = !seen && history == AccountHistory.Fresh
