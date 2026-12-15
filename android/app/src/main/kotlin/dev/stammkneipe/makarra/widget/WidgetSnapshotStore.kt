package dev.stammkneipe.makarra.widget

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONException
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.nio.file.Files

/**
 * What the week and weight widgets show. It holds only the numbers the widgets draw: never the bearer
 * token, the API client, or anything else the app process owns.
 *
 * A [target] of zero means no week has been written yet (the server target is positive), so the week
 * widget can show its placeholder instead of `0/0` after a weight-only refresh.
 *
 * [weekStart] is the Monday (`YYYY-MM-DD`) the count belongs to. Null on a file written before
 * that Monday was stored: the widget keeps the stored count until the next refresh.
 */
data class WidgetSnapshot(
    val strengthSessions: Int,
    val target: Int,
    val weightKg: Double?,
    val deltaKg: Double?,
    val weekStart: String? = null,
)

/**
 * The one bridge between the app and the widget process: `widget-snapshot.json` in the app files dir,
 * not the token DataStore. The widgets read this file and nothing else.
 *
 * A missing, unreadable, or corrupt file reads as `null`, so a widget never throws over bad data.
 */
class WidgetSnapshotStore(
    private val context: Context,
) {
    private val file: File
        get() = File(context.filesDir, FILE_NAME)

    suspend fun write(snapshot: WidgetSnapshot) =
        withContext(Dispatchers.IO) {
            val json =
                JSONObject()
                    .put(KEY_STRENGTH_SESSIONS, snapshot.strengthSessions)
                    .put(KEY_TARGET, snapshot.target)
            snapshot.weightKg?.let { json.put(KEY_WEIGHT_KG, it) }
            snapshot.deltaKg?.let { json.put(KEY_DELTA_KG, it) }
            snapshot.weekStart?.let { json.put(KEY_WEEK_START, it) }
            // Write then rename, so a widget never reads half a file.
            val temp = File(context.filesDir, "$FILE_NAME.tmp")
            temp.writeText(json.toString())
            if (!temp.renameTo(file)) {
                file.writeText(temp.readText())
                temp.delete()
            }
        }

    suspend fun read(): WidgetSnapshot? =
        withContext(Dispatchers.IO) {
            try {
                if (!file.isFile) return@withContext null
                val json = JSONObject(file.readText())
                WidgetSnapshot(
                    strengthSessions = json.getInt(KEY_STRENGTH_SESSIONS),
                    target = json.getInt(KEY_TARGET),
                    weightKg = json.number(KEY_WEIGHT_KG),
                    deltaKg = json.number(KEY_DELTA_KG),
                    weekStart = json.weekStart(),
                )
            } catch (ignored: JSONException) {
                null
            } catch (ignored: IOException) {
                null
            }
        }

    suspend fun clear() =
        withContext(Dispatchers.IO) {
            Files.deleteIfExists(file.toPath())
            Files.deleteIfExists(File(context.filesDir, "$FILE_NAME.tmp").toPath())
            Unit
        }

    /** A missing or non-numeric value is `null`, not a thrown [JSONException]. */
    private fun JSONObject.number(key: String): Double? = optDouble(key).takeUnless { it.isNaN() }

    /** A missing or non-date value is `null`. The widget then keeps the stored count. */
    private fun JSONObject.weekStart(): String? = optString(KEY_WEEK_START, "").takeIf { WEEK_START.matches(it) }

    companion object {
        const val FILE_NAME = "widget-snapshot.json"

        private const val KEY_STRENGTH_SESSIONS = "strength_sessions"
        private const val KEY_TARGET = "target"
        private const val KEY_WEIGHT_KG = "weight_kg"
        private const val KEY_DELTA_KG = "delta_kg"
        private const val KEY_WEEK_START = "week_start"

        private val WEEK_START = Regex("""\d{4}-\d{2}-\d{2}""")
    }
}
