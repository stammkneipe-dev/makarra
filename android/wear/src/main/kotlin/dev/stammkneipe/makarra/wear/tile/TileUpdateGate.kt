package dev.stammkneipe.makarra.wear.tile

import android.content.Context
import android.os.SystemClock
import androidx.wear.tiles.TileService
import dev.stammkneipe.makarra.model.TileUpdateThrottle

/** The persisted instants of the last requested tile update: wall clock and elapsed clock. */
interface TileClockStore {
    fun loadWallMillis(): Long?

    fun loadElapsedMillis(): Long?

    fun save(
        wallMillis: Long,
        elapsedMillis: Long,
    )
}

/** [TileClockStore] over a private SharedPreferences file; commit, so a reboot keeps the instants. */
class PrefsTileClockStore(
    context: Context,
) : TileClockStore {
    private val prefs = context.applicationContext.getSharedPreferences(FILE, Context.MODE_PRIVATE)

    override fun loadWallMillis(): Long? = if (prefs.contains(KEY_WALL)) prefs.getLong(KEY_WALL, 0L) else null

    override fun loadElapsedMillis(): Long? = if (prefs.contains(KEY_ELAPSED)) prefs.getLong(KEY_ELAPSED, 0L) else null

    override fun save(
        wallMillis: Long,
        elapsedMillis: Long,
    ) {
        prefs
            .edit()
            .putLong(KEY_WALL, wallMillis)
            .putLong(KEY_ELAPSED, elapsedMillis)
            .commit()
    }

    private companion object {
        const val FILE = "makarra-watch-tile"
        const val KEY_WALL = "last_wall_millis"
        const val KEY_ELAPSED = "last_elapsed_millis"
    }
}

/**
 * The one-minute gate of issue #170: data changes (a workout snapshot, a fresh week) ask for a
 * tile update through here, and at most one request lands per minute by [TileUpdateThrottle].
 * Renders the system asks for are recorded through [recordRender] under the same rule, so a
 * render and a proactive request cannot chase each other faster than the minute. A change the
 * gate drops inside the minute is not lost: the tile's 60s freshness interval makes the system
 * re-render after the minute, and that render re-reads the newest items.
 */
class TileUpdateGate(
    private val store: TileClockStore,
    private val requestUpdate: () -> Unit,
    private val wallMillis: () -> Long = System::currentTimeMillis,
    private val elapsedMillis: () -> Long = SystemClock::elapsedRealtime,
) {
    /** Requests a tile update when the minute has passed; true when the system was asked. */
    fun maybeRequest(): Boolean {
        val wall = wallMillis()
        val elapsed = elapsedMillis()
        if (!due(wall, elapsed)) return false
        store.save(wall, elapsed)
        requestUpdate()
        return true
    }

    /** Records a system-requested render under the same rule, without requesting anything. */
    fun recordRender() {
        val wall = wallMillis()
        val elapsed = elapsedMillis()
        if (due(wall, elapsed)) store.save(wall, elapsed)
    }

    private fun due(
        wall: Long,
        elapsed: Long,
    ): Boolean =
        TileUpdateThrottle.due(
            store.loadWallMillis(),
            store.loadElapsedMillis(),
            wall,
            elapsed,
        )

    companion object {
        /** The gate on the real store and the real tile-update request of [context]. */
        fun forContext(context: Context): TileUpdateGate {
            val appContext = context.applicationContext
            return TileUpdateGate(
                PrefsTileClockStore(appContext),
                requestUpdate = {
                    try {
                        TileService.getUpdater(appContext).requestUpdate(MakarraTileService::class.java)
                    } catch (ignored: Exception) {
                        // The tile is not in the carousel (yet); the next due change asks again.
                    }
                },
            )
        }

        /** Asks for a tile update when the minute has passed; the data listeners call this. */
        fun requestIfDue(context: Context): Boolean = forContext(context).maybeRequest()
    }
}
