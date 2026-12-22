package dev.stammkneipe.makarra

import android.content.Context
import android.os.Build
import androidx.health.connect.client.records.ExerciseSessionRecord
import androidx.health.connect.client.records.WeightRecord
import dev.stammkneipe.makarra.auth.Session
import dev.stammkneipe.makarra.auth.SignOut
import dev.stammkneipe.makarra.auth.deviceName
import dev.stammkneipe.makarra.data.CancelPlanPayload
import dev.stammkneipe.makarra.data.MakarraDatabase
import dev.stammkneipe.makarra.data.MirrorRepository
import dev.stammkneipe.makarra.data.OutboxFlusher
import dev.stammkneipe.makarra.data.RoomDraftStore
import dev.stammkneipe.makarra.data.RoomOutbox
import dev.stammkneipe.makarra.data.encodeOutboxPayload
import dev.stammkneipe.makarra.data.wipe
import dev.stammkneipe.makarra.health.ChangesTokenStore
import dev.stammkneipe.makarra.health.HealthAccess
import dev.stammkneipe.makarra.health.HealthConnect
import dev.stammkneipe.makarra.health.HealthConnectSource
import dev.stammkneipe.makarra.health.HealthImporter
import dev.stammkneipe.makarra.health.HealthWritingApi
import dev.stammkneipe.makarra.health.SharedChangesTokenStore
import dev.stammkneipe.makarra.health.canRead
import dev.stammkneipe.makarra.health.recorder
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultCalendarRules
import dev.stammkneipe.makarra.model.DefaultWorkoutReducer
import dev.stammkneipe.makarra.model.DraftStore
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.HealthSink
import dev.stammkneipe.makarra.model.LocalId
import dev.stammkneipe.makarra.model.Muscle
import dev.stammkneipe.makarra.model.Outbox
import dev.stammkneipe.makarra.model.OutboxEntry
import dev.stammkneipe.makarra.model.OutboxKind
import dev.stammkneipe.makarra.model.TokenStore
import dev.stammkneipe.makarra.model.WatchEnding
import dev.stammkneipe.makarra.model.WorkoutReducer
import dev.stammkneipe.makarra.model.suggestedWeightKg
import dev.stammkneipe.makarra.network.AppApi
import dev.stammkneipe.makarra.network.ClientVersion
import dev.stammkneipe.makarra.network.OkHttpMakarraApi
import dev.stammkneipe.makarra.training.EffectHandler
import dev.stammkneipe.makarra.training.FinishHealth
import dev.stammkneipe.makarra.training.FinishWorkout
import dev.stammkneipe.makarra.training.Finisher
import dev.stammkneipe.makarra.training.PlanLockQueue
import dev.stammkneipe.makarra.training.RestAlarm
import dev.stammkneipe.makarra.training.ServerPlanLock
import dev.stammkneipe.makarra.training.SharedTrainingPrefs
import dev.stammkneipe.makarra.training.SignedInFinisher
import dev.stammkneipe.makarra.training.TrainingPrefs
import dev.stammkneipe.makarra.training.WorkoutEffects
import dev.stammkneipe.makarra.training.WorkoutService
import dev.stammkneipe.makarra.training.WorkoutStore
import dev.stammkneipe.makarra.ui.exercises.CatalogDeps
import dev.stammkneipe.makarra.ui.home.DataStoreEquipmentStore
import dev.stammkneipe.makarra.ui.home.EquipmentStore
import dev.stammkneipe.makarra.ui.onboarding.OnboardingController
import dev.stammkneipe.makarra.ui.onboarding.OnboardingGate
import dev.stammkneipe.makarra.ui.onboarding.SharedOnboardingSeenStore
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.MirrorPlanning
import dev.stammkneipe.makarra.ui.planning.PlanEditingCache
import dev.stammkneipe.makarra.ui.planning.PlanningDeps
import dev.stammkneipe.makarra.ui.planning.PlanningQueue
import dev.stammkneipe.makarra.ui.planning.TemplateSaver
import dev.stammkneipe.makarra.ui.planning.signedIn
import dev.stammkneipe.makarra.ui.settings.DiagnosticsSnapshot
import dev.stammkneipe.makarra.ui.settings.GymStore
import dev.stammkneipe.makarra.ui.settings.LastSyncStore
import dev.stammkneipe.makarra.ui.settings.ProfileMirror
import dev.stammkneipe.makarra.ui.settings.SettingsDeps
import dev.stammkneipe.makarra.ui.settings.SettingsExtras
import dev.stammkneipe.makarra.ui.settings.SettingsLocal
import dev.stammkneipe.makarra.ui.settings.SystemWeeklyReminder
import dev.stammkneipe.makarra.ui.settings.WeeklyReminder
import dev.stammkneipe.makarra.ui.settings.diagnosticsHost
import dev.stammkneipe.makarra.ui.settings.signInKindFor
import dev.stammkneipe.makarra.ui.share.ShareSource
import dev.stammkneipe.makarra.ui.stats.StatsDeps
import dev.stammkneipe.makarra.ui.tracking.MirrorTracking
import dev.stammkneipe.makarra.ui.tracking.TrackerPage
import dev.stammkneipe.makarra.ui.tracking.TrackingDeps
import dev.stammkneipe.makarra.ui.tracking.TrackingImport
import dev.stammkneipe.makarra.ui.training.LiveWorkoutViewModel
import dev.stammkneipe.makarra.wear.PhoneWatchLink
import dev.stammkneipe.makarra.wear.WatchLinkStore
import dev.stammkneipe.makarra.wear.WatchReportingFinisher
import dev.stammkneipe.makarra.wear.defaultWatchTransport
import dev.stammkneipe.makarra.widget.GlanceWidgetRefresher
import kotlinx.coroutines.flow.MutableStateFlow
import okhttp3.OkHttpClient
import java.time.Instant
import java.util.Locale

/** The languages the app ships strings for. `values/` is German, the fallback. */
private val SHIPPED_LANGUAGES = setOf("de", "en", "es", "pt", "uk", "ar")
private const val FALLBACK_LANGUAGE = "de"

/**
 * PLAN.md section 11: the system language when it is `de`, `en`, `es`, `pt`, `uk` or `ar`, otherwise
 * German. This code is the `locale` query and the `Accept-Language` of every call.
 */
fun appLocale(system: Locale): String = system.language.takeIf { it in SHIPPED_LANGUAGES } ?: FALLBACK_LANGUAGE

/**
 * The whole object graph of the phone app, by hand (PLAN.md section 4, no Hilt). The activity builds it
 * once and passes [tokenStore], so tests can hand in a memory store; tests also pass [db] in memory and an
 * [http] client. Only this file sees OkHttp and Room;
 * everything it hands out is an interface from `:core:model` or a `:core:data` repository.
 */
@Suppress("LongParameterList") // Optional seams replace each platform side effect for the Maestro harness.
class AppGraph(
    context: Context,
    val tokenStore: TokenStore,
    val baseUrl: String = BuildConfig.MAKARRA_BASE_URL,
    db: MakarraDatabase = MakarraDatabase.open(context.applicationContext),
    private val http: OkHttpClient = OkHttpClient(),
    apiOverride: AppApi? = null,
    draftsOverride: DraftStore? = null,
    clockOverride: (() -> Instant)? = null,
    prefsOverride: TrainingPrefs? = null,
    reminderOverride: WeeklyReminder? = null,
    equipmentOverride: EquipmentStore? = null,
    effectsOverride: EffectHandler? = null,
    healthOverride: HealthSink? = null,
    healthAccessOverride: (suspend () -> HealthAccess)? = null,
    healthImportOverride: TrackingImport? = null,
) {
    val locale: String
        get() = appLocale(Locale.getDefault())

    private val database = db
    private val language: suspend () -> String = { locale }

    /** ADR-027: a 426 from any call blocks the UI; the token, the outbox, and drafts stay. */
    val updateRequired = MutableStateFlow<ApiFailure.ClientOutdated?>(null)

    private val clientVersion = ClientVersion.phone(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE.toString())
    private val onOutdated: (ApiFailure.ClientOutdated) -> Unit = { updateRequired.value = it }

    /** The diagnostics' last-sync stamp, written by the mirror and the outbox flusher on success. */
    val lastSyncStore = LastSyncStore(context.applicationContext)

    /** The API with the stored token, read before every call. */
    val api: AppApi =
        apiOverride ?: OkHttpMakarraApi(baseUrl, tokenStore::load, language, clientVersion, onOutdated, http)

    /** One capability probe per process, shared by the Plan tab and the live workout's start/cancel lock. */
    private val planEditing = PlanEditingCache(api)
    val drafts: DraftStore = draftsOverride ?: RoomDraftStore(database)
    val outbox: Outbox = RoomOutbox(database)
    val mirror = MirrorRepository(database, api, onSynced = { lastSyncStore.record() }, locale = language)
    val reducer: WorkoutReducer = DefaultWorkoutReducer()

    /** #171: the widgets read only a snapshot file; this writes it after a stats or weight refresh. */
    val widgets = GlanceWidgetRefresher(context.applicationContext, signedIn = { tokenStore.load() != null })

    private val changesTokens: ChangesTokenStore = SharedChangesTokenStore(context.applicationContext)

    /** The one sign-out: token, draft, mirror, outbox, and the Health Connect changes tokens (PLAN.md section 10). */
    val signOut =
        SignOut(tokenStore) {
            database.wipe()
            changesTokens.clearAll()
            widgets.clear()
        }

    val session =
        Session(
            tokens = tokenStore,
            api = api,
            apiWith = { token -> OkHttpMakarraApi(baseUrl, { token }, language, clientVersion, onOutdated, http) },
            signOutAll = signOut,
            deviceName = deviceName(Build.MODEL),
        )

    /** #291: gym profiles and the active equipment, shared by Einstellungen and the pickers. */
    val gyms = GymStore(api) { session.signOut() }

    /** The share editor's records and week (iOS `WorkoutShareModel`); a 401 signs out through [session]. */
    val shareSource = ShareSource(api) { session.signOut() }

    /** #154: the catalog screens read the unfiltered mirror (#363); a 401 signs out through [session]. */
    val catalog = CatalogDeps(mirror, api, { null }) { session.signOut() }

    /** A 401 while flushing signs out through [session], like any other signed-in call. */
    val flusher = OutboxFlusher(outbox, api, onSynced = { lastSyncStore.record() }) { session.signOut() }

    /** #160, #161, #217: plans and templates read the mirror; offline writes queue in the outbox. */
    val planning =
        PlanningDeps(
            api = api,
            mirror = MirrorPlanning(mirror),
            queue = PlanningQueue(outbox, { flusher.flush() }, { block -> flusher.exclusive(block) }),
            clock = { clock() },
            locale = { locale },
        ) { session.signOut() }.also {
            it.gym = gyms::gymQuery
            it.capabilities = planEditing::get
        }

    /** The wall clock of the live workout; tests build the ViewModel with their own. */
    val clock: () -> Instant = clockOverride ?: Instant::now

    private val appContext = context.applicationContext

    /**
     * #168: the phone end of the watch data layer. `WatchOutboxListenerService` applies watch
     * commands through it (registered in [WatchLinkStore] below), and the live-workout view model
     * publishes every draft change through it.
     */
    val watchLink: PhoneWatchLink = PhoneWatchLink(drafts, reducer, clock, defaultWatchTransport(appContext))

    /** #166 and #167: Health Connect; on a device without it every call is a no-op. */
    val healthConnect = HealthConnect(appContext)
    val health: HealthSink = healthOverride ?: healthConnect.sink { clock() }

    /** Health access for Settings and onboarding; an injected graph can keep it unavailable without binding. */
    val healthAccess: suspend () -> HealthAccess = healthAccessOverride ?: healthConnect::access

    /** #167: other apps' rides, swims, and weigh-ins, posted through the plain API (never written back). */
    private val importer = HealthImporter(HealthConnectSource(healthConnect) { clock() }, api, changesTokens)

    /** The import of one Tracking page, after its read permission is granted; a 401 signs out via the screen. */
    val healthImport: TrackingImport =
        healthImportOverride ?: TrackingImport { page ->
            val access = healthConnect.access()
            when (page) {
                TrackerPage.Weight -> if (access.canRead(WeightRecord::class)) importer.importWeights()
                TrackerPage.Measurements -> Unit
                TrackerPage.Bike -> if (access.canRead(ExerciseSessionRecord::class)) importer.importRides()
                TrackerPage.Swim -> if (access.canRead(ExerciseSessionRecord::class)) importer.importSwims()
            }
        }

    /** #162 and #163: history, bike, swim, and weight read the mirror offline and queue writes in the outbox. */
    val tracking =
        TrackingDeps(
            api = HealthWritingApi(api, health) { clock() },
            mirror = MirrorTracking(mirror),
            outbox = outbox,
            flush = { flusher.flush() },
            clock = { clock() },
        ) { session.signOut() }

    /** Rest alarm and foreground service, the side effects of the live workout (PLAN.md section 7). */
    val workoutEffects: EffectHandler =
        effectsOverride ?: WorkoutEffects(RestAlarm(appContext), WorkoutService.Control(appContext), clock)

    /** ADR-037 "Meine Ausstattung": device only; the onboarding seeds it, Einstellungen edits it. */
    val equipment: EquipmentStore = equipmentOverride ?: DataStoreEquipmentStore(appContext)

    val trainingPrefs: TrainingPrefs =
        prefsOverride ?: SharedTrainingPrefs(appContext) { healthConnect.access().recorder }

    /** #164 and #165: stats and settings; a 401 or a deleted account signs out through [session]. */
    val reminder: WeeklyReminder = reminderOverride ?: SystemWeeklyReminder(appContext)

    /** #164/#165 stats, plus #170: a fresh week also lands on the watch tile (the week publisher never throws). */
    val stats =
        StatsDeps(
            api,
            { session.signOut() },
            onWeeks = { response ->
                reminder.rememberWeeks(response)
                watchLink.weekPublisher.publish(response)
            },
            widgets,
        )
    val settings =
        SettingsDeps(
            api = api,
            baseUrl = baseUrl,
            profiles =
                object : ProfileMirror {
                    override suspend fun refresh() = mirror.refreshProfile()

                    override suspend fun profile() = mirror.profile()
                },
            local = SettingsLocal(trainingPrefs, reminder),
            onSignedOut = { session.signOut() },
            gyms = gyms,
            extras =
                SettingsExtras(
                    equipment = equipment,
                    health = healthAccess,
                    diagnostics = {
                        val presence = watchLink.transport.presence()
                        DiagnosticsSnapshot(
                            appVersion = clientVersion.versionName,
                            appBuild = clientVersion.build.toIntOrNull() ?: 0,
                            watchVersion = watchLink.lastWatchVersion,
                            watchSupported = presence.supported,
                            watchConnected = presence.connected,
                            serverHost = diagnosticsHost(baseUrl),
                            lastSuccessfulSync = lastSyncStore.last(),
                            pendingOutboxCount = outbox.pending().size,
                            parkedOutboxCount = outbox.parked().size,
                            signInKind = signInKindFor(tokenStore.load()),
                            osVersion = "${Build.VERSION.RELEASE ?: "?"} (API ${Build.VERSION.SDK_INT})",
                            deviceModel =
                                listOf(Build.MANUFACTURER, Build.MODEL)
                                    .mapNotNull { part -> part?.takeIf(String::isNotBlank) }
                                    .joinToString(" "),
                        )
                    },
                ),
        )

    /** The first-run onboarding: shown once to a fresh account; the weekly target goes through [settings]. */
    val onboarding =
        OnboardingController(OnboardingGate(api, SharedOnboardingSeenStore(appContext)), settings, equipment) {
            locale
        }

    /**
     * Finish posts, then flushes the outbox (PLAN.md section 7). A 401 signs out like any signed-in call.
     * #169: a watch-recorded finish publishes `Saved` first (the watch then sends its heart series),
     * and writes Health Connect at the watch version with that series.
     */
    val finisher: Finisher =
        WatchReportingFinisher(
            SignedInFinisher(
                FinishWorkout(
                    drafts,
                    reducer,
                    api,
                    outbox,
                    clock,
                    FinishHealth(
                        health,
                        heartSeries = { draft -> watchLink.seriesAtFinish(draft.clientRequestId) },
                        beforeHealth = { draft -> watchLink.publishEnded(WatchEnding.Saved(clock())) },
                    ),
                ),
                session,
                flusher,
            ),
            watchLink.watchFinish,
        )

    fun liveWorkout(): LiveWorkoutViewModel {
        val effects = workoutEffects
        return LiveWorkoutViewModel(
            drafts,
            reducer,
            clock,
            effects,
            trainingPrefs,
            finisher,
            onDraftChanged = watchLink::publish,
            onEnded = watchLink::publishEnded,
            lock = watchLink.applyLock,
            plates = {
                mirror.profile()?.plateSettings() ?: dev.stammkneipe.makarra.model
                    .PlateSettings()
            },
            suggestedWeight = ::suggestedWeight,
            planLock =
                ServerPlanLock(
                    api = api,
                    capabilities = planEditing::get,
                    queueCancel = { planId, startedAt ->
                        outbox.enqueue(
                            OutboxEntry(
                                id = LocalId.random(),
                                kind = OutboxKind.CancelPlan,
                                payloadJson =
                                    encodeOutboxPayload(
                                        CancelPlanPayload.serializer(),
                                        CancelPlanPayload(planId, startedAt),
                                    ),
                                createdAt = clock(),
                                attempts = 0,
                            ),
                        )
                    },
                    onUnauthorized = { session.signOut() },
                    beforeStart = PlanLockQueue(outbox, flusher::exclusive)::beforeStart,
                ),
        ).also { model ->
            // #253: a draft the watch applied (or the ack settled) refreshes this screen in place.
            watchLink.onDraftApplied = model::refreshFromWatch
            // A finish tapped on the watch runs the screen's own finish (#406 semantics).
            watchLink.watchFinish.onRequested = model::finish
            // #172: the week of the posted session for the share card; unreadable means no ring.
            model.loadWeek = { date ->
                when (val weeks = signedIn({ session.signOut() }) { api.weeks() }) {
                    is Call.Ok -> weeks.value.weeks.firstOrNull { date.iso in it.weekStart.iso..it.weekEnd.iso }
                    is Call.Err -> null
                }
            }
        }
    }

    /**
     * #125: the weight the progression hint suggests for [exerciseId]. Offline, without history, or for a hint
     * this build cannot read there is none, and the sets stay empty, like iOS `try?`. A 401 signs out.
     */
    private suspend fun suggestedWeight(exerciseId: String): Double? =
        when (val hint = signedIn({ session.signOut() }) { api.exerciseProgression(exerciseId) }) {
            is Call.Ok -> hint.value?.suggestedWeightKg
            is Call.Err -> null
        }

    /** "Als Vorlage speichern" (#ios parity): a 401 signs out; a saved template refreshes the mirror, best effort. */
    val templateSaver =
        TemplateSaver { sessionId, title ->
            signedIn({ session.signOut() }) { api.templateFromSession(sessionId, title) }.also { saved ->
                if (saved is Call.Ok) {
                    try {
                        mirror.refreshTemplates()
                    } catch (ignored: ApiFailure) {
                        // The template is stored; the plan list refreshes again when it opens.
                    }
                }
            }
        }

    /** The performed day of a workout started now (PLAN.md section 5). */
    fun today(): CalendarDate = DefaultCalendarRules.berlinToday(clock())

    /**
     * The mirrored exercises, refreshed first when the server answers; offline the last mirror. 401
     * signs out. Always unfiltered (#363): switching gyms reranks and hints locally, never hides rows.
     */
    suspend fun pickableExercises(): List<Exercise> {
        try {
            session.authorized { mirror.refreshExercises() }
        } catch (ignored: ApiFailure) {
            // Offline, or signed out by `authorized`: the previous mirror is what the picker shows.
        }
        return mirror.exercises()
    }

    /**
     * Ranked swap candidates from the server (issue #276), which owns the ranking. Offline the
     * caller filters its mirror by primary muscle instead.
     */
    suspend fun similarExercises(id: String): List<Exercise> =
        // /similar ignores a gym query and always ranks by the server's active gym.
        session.authorized { api.similarExercises(id) }

    /** The ranked session for the tapped muscles (issue #285); the server owns the ranking. */
    suspend fun proposeSession(muscles: List<Muscle>) = session.authorized { api.sessionProposal(muscles) }

    init {
        WorkoutStore.current = drafts
        WatchLinkStore.current = watchLink
    }

    fun close() {
        if (WorkoutStore.current === drafts) WorkoutStore.current = null
        if (WatchLinkStore.current === watchLink) WatchLinkStore.current = null
        database.close()
    }
}
