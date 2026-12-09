package dev.stammkneipe.makarra.health

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** The three imports, each with its own changes token (#167). */
enum class HealthFeed(
    val key: String,
) {
    Rides("rides"),
    Swims("swims"),
    Weights("weights"),
}

/** Where the changes token of each [HealthFeed] lives between imports. */
interface ChangesTokenStore {
    suspend fun load(feed: HealthFeed): String?

    suspend fun save(
        feed: HealthFeed,
        token: String,
    )

    suspend fun clear(feed: HealthFeed)

    /** Sign-out: the next account starts with a fresh 30-day read. */
    suspend fun clearAll() = HealthFeed.entries.forEach { clear(it) }
}

/**
 * [ChangesTokenStore] in a private `SharedPreferences` file. Not DataStore: three strings, read once per
 * screen resume, and `SharedTrainingPrefs` already set that pattern. `commit` so a token is on disk before the
 * import returns; a crash right after a POST then only replays it.
 */
class SharedChangesTokenStore(
    context: Context,
) : ChangesTokenStore {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override suspend fun load(feed: HealthFeed): String? {
        val key = feed.key
        return withContext(Dispatchers.IO) { prefs.getString(key, null) }
    }

    override suspend fun save(
        feed: HealthFeed,
        token: String,
    ) {
        withContext(Dispatchers.IO) { prefs.edit().putString(feed.key, token).commit() }
    }

    override suspend fun clear(feed: HealthFeed) {
        withContext(Dispatchers.IO) { prefs.edit().remove(feed.key).commit() }
    }

    private companion object {
        const val FILE = "health_changes"
    }
}
