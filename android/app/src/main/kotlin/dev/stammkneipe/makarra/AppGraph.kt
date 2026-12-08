package dev.stammkneipe.makarra

import android.content.Context
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.data.MirrorRepository
import dev.stammkneipe.makarra.data.RoomDraftStore
import dev.stammkneipe.makarra.data.RoomOutbox
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.DraftStore
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.Outbox
import dev.stammkneipe.makarra.model.TokenStore
import dev.stammkneipe.makarra.model.WorkoutReducer
import dev.stammkneipe.makarra.network.OkHttpMakarraApi
import java.util.Locale

/** The languages the app ships strings for. `values/` is German, the fallback. */
private val SHIPPED_LANGUAGES = setOf("de", "en", "es")
private const val FALLBACK_LANGUAGE = "de"

/**
 * PLAN.md section 11: the system language when it is `de`, `en`, or `es`, otherwise German. This code is
 * the `locale` query and the `Accept-Language` of every call.
 */
fun appLocale(system: Locale): String = system.language.takeIf { it in SHIPPED_LANGUAGES } ?: FALLBACK_LANGUAGE

/**
 * The whole object graph of the phone app, by hand (PLAN.md section 4, no Hilt). The activity builds it
 * once and passes [tokenStore], so tests can hand in a memory store. Only this file sees OkHttp and Room;
 * everything it hands out is an interface from `:core:model` or a `:core:data` repository.
 */
class AppGraph(
    context: Context,
    val tokenStore: TokenStore,
    baseUrl: String = BuildConfig.MAKARRA_BASE_URL,
) {
    val locale: String
        get() = appLocale(Locale.getDefault())

    private val db = MakarraDatabase.open(context.applicationContext)

    val api: MakarraApi = OkHttpMakarraApi(baseUrl, tokenStore::load, { locale })
    val drafts: DraftStore = RoomDraftStore(db)
    val outbox: Outbox = RoomOutbox(db)
    val mirror = MirrorRepository(db, api) { locale }
    val reducer: WorkoutReducer = DefaultWorkoutReducer()

    fun close() = db.close()
}
