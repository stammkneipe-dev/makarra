package dev.stammkneipe.makarra.maestro.shared

import dev.stammkneipe.makarra.model.DraftStore
import dev.stammkneipe.makarra.model.TokenStore
import dev.stammkneipe.makarra.model.WeeksResponse
import dev.stammkneipe.makarra.model.WorkoutDraft
import dev.stammkneipe.makarra.training.TrainingPrefs
import dev.stammkneipe.makarra.ui.settings.WeeklyReminder

/**
 * Minimal in-memory graph seam shared by the Maestro test variants. No fake API, scene fixtures or
 * persistent draft: the live variant must run against the real local Worker and start empty.
 */
class MemoryTokenStore(
    private var token: String? = null,
) : TokenStore {
    override suspend fun load(): String? = token

    override suspend fun save(token: String) {
        this.token = token
    }

    override suspend fun clear() {
        token = null
    }
}

class MemoryDraftStore(
    initial: WorkoutDraft? = null,
) : DraftStore {
    private var draft: WorkoutDraft? = initial

    override suspend fun load(): WorkoutDraft? = draft

    override suspend fun save(draft: WorkoutDraft?) {
        this.draft = draft
    }
}

/** In-memory TrainingPrefs so Settings switches persist within a flow but never in SharedPreferences. */
class MemoryTrainingPrefs : TrainingPrefs {
    private var warmups: Boolean = TrainingPrefs.SUGGEST_WARMUPS_DEFAULT
    private var keepOn: Boolean = TrainingPrefs.KEEP_SCREEN_ON_DEFAULT

    override suspend fun suggestWarmups(): Boolean = warmups

    override suspend fun setSuggestWarmups(on: Boolean) {
        warmups = on
    }

    override suspend fun keepScreenOn(): Boolean = keepOn

    override suspend fun setKeepScreenOn(on: Boolean) {
        keepOn = on
    }
}

/** In-memory Sunday reminder; no AlarmManager or notification permission is touched. */
class MemoryReminder : WeeklyReminder {
    private var on = false
    private var target: Int? = null

    override suspend fun enabled(): Boolean = on

    override suspend fun setEnabled(on: Boolean) {
        this.on = on
    }

    override suspend fun rememberTarget(target: Int) {
        this.target = target
    }

    override suspend fun rememberWeeks(weeks: WeeksResponse) = Unit
}
