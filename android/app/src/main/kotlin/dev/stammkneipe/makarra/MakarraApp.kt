package dev.stammkneipe.makarra

import android.content.ActivityNotFoundException
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import dev.stammkneipe.makarra.auth.Handoff
import dev.stammkneipe.makarra.auth.SessionState
import dev.stammkneipe.makarra.auth.SessionViewModel
import dev.stammkneipe.makarra.data.KeystoreTokenStore
import dev.stammkneipe.makarra.model.ExerciseEquipment
import dev.stammkneipe.makarra.model.HomeEquipment
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.MakarraNav
import dev.stammkneipe.makarra.ui.MakarraTheme
import dev.stammkneipe.makarra.ui.RouteOpen
import dev.stammkneipe.makarra.ui.TabContent
import dev.stammkneipe.makarra.ui.UpdateRequiredScreen
import dev.stammkneipe.makarra.ui.WidgetOpen
import dev.stammkneipe.makarra.ui.ai.coachTab
import dev.stammkneipe.makarra.ui.exercises.CatalogDeps
import dev.stammkneipe.makarra.ui.exercises.GymScopeState
import dev.stammkneipe.makarra.ui.exercises.GymSelection
import dev.stammkneipe.makarra.ui.exercises.LocalGymEquipment
import dev.stammkneipe.makarra.ui.exercises.LocalGymScope
import dev.stammkneipe.makarra.ui.exercises.MachineSettingsDeps
import dev.stammkneipe.makarra.ui.home.LocalHomeEquipment
import dev.stammkneipe.makarra.ui.legacyTarget
import dev.stammkneipe.makarra.ui.login.LoginScreen
import dev.stammkneipe.makarra.ui.onboarding.OnboardingRoute
import dev.stammkneipe.makarra.ui.onboarding.OnboardingShow
import dev.stammkneipe.makarra.ui.planning.LocalTemplateSaver
import dev.stammkneipe.makarra.ui.planning.PlanStarter
import dev.stammkneipe.makarra.ui.planning.planTab
import dev.stammkneipe.makarra.ui.profile.profileTab
import dev.stammkneipe.makarra.ui.programs.ProgramRoute
import dev.stammkneipe.makarra.ui.progress.ProgressDeps
import dev.stammkneipe.makarra.ui.progress.progressTab
import dev.stammkneipe.makarra.ui.settings.GymStore
import dev.stammkneipe.makarra.ui.share.LocalShareSource
import dev.stammkneipe.makarra.ui.training.ExerciseSources
import dev.stammkneipe.makarra.ui.training.LiveWorkoutViewModel
import dev.stammkneipe.makarra.ui.training.kraftTab
import kotlinx.coroutines.launch

/** What every screen reads from the shell: the active gym's equipment (#291) and the share editor's data. */
@Composable
private fun AppLocals(
    equipment: List<ExerciseEquipment>?,
    scope: GymScopeState,
    graph: AppGraph,
    content: @Composable () -> Unit,
) {
    val home by graph.equipment.equipment.collectAsStateWithLifecycle(HomeEquipment())
    CompositionLocalProvider(
        dev.stammkneipe.makarra.ui.ai.LocalAiApi provides graph.api,
        LocalGymEquipment provides equipment,
        LocalGymScope provides scope,
        LocalHomeEquipment provides home,
        LocalShareSource provides graph.shareSource,
        LocalTemplateSaver provides graph.templateSaver,
        content = content,
    )
}

/** Keeps one [AppGraph] across configuration changes and closes it when the activity finishes for good. */
class GraphHolder(
    val graph: AppGraph,
) : ViewModel() {
    override fun onCleared() = graph.close()
}

/**
 * The one activity. It builds the [AppGraph] by hand (PLAN.md section 4, no Hilt) and receives
 * `makarra://auth/finish` (`singleTask`, so the Custom Tab returns here).
 */
@Composable
private fun WatchSession(
    state: SessionState,
    holder: GraphHolder,
) {
    LaunchedEffect(state) {
        when (state) {
            is SessionState.SignedIn -> {
                holder.graph.gyms.load(force = true)
                holder.graph.onboarding.check()
            }
            is SessionState.SignedOut -> {
                holder.graph.gyms.clear()
                holder.graph.onboarding.reset()
            }
            else -> Unit
        }
    }
}

/** The gym equipment and shared selector state of the app root, collected once per composition. */
@Composable
private fun rememberGymState(store: GymStore): Pair<List<ExerciseEquipment>?, GymScopeState> {
    val gyms by store.gyms.collectAsStateWithLifecycle()
    val onlyMine by store.onlyMine.collectAsStateWithLifecycle()
    val switching by store.switching.collectAsStateWithLifecycle()
    val failure by store.failure.collectAsStateWithLifecycle()
    val appScope = rememberCoroutineScope()
    val activeGym = gyms.firstOrNull { it.active }
    val equipment = activeGym?.equipment?.takeIf { it.isNotEmpty() }
    val scope =
        GymScopeState(
            active = activeGym != null,
            onlyMine = onlyMine,
            toggle = store::toggleOnlyMine,
            selection =
                GymSelection(
                    gyms = gyms,
                    activeGymId = activeGym?.id,
                    switching = switching,
                    failure = failure,
                    activate = { id -> appScope.launch { store.activate(id) } },
                    clearPreference = { appScope.launch { store.clearPreference() } },
                ),
        )
    return equipment to scope
}

open class MakarraActivity : ComponentActivity() {
    /** A widget tap waiting for the shell; [widgetTaps] makes tapping the same tab again a new event. */
    private var widgetOpen by mutableStateOf<WidgetOpen?>(null)
    private var widgetTaps = 0L

    companion object {
        /** The tab a widget tap opens; the value is an [AppDestination] name. Consumed once. */
        const val EXTRA_WIDGET_TAB = "dev.stammkneipe.makarra.extra.WIDGET_TAB"
    }

    private val holder: GraphHolder by viewModels {
        viewModelFactory {
            initializer { GraphHolder(createGraph()) }
        }
    }

    /** The production graph; the isolated Maestro harness subclasses the activity and overrides this. */
    protected open fun createGraph(): AppGraph = AppGraph(applicationContext, KeystoreTokenStore(applicationContext))

    private val session: SessionViewModel by viewModels {
        viewModelFactory { initializer { SessionViewModel(holder.graph.session) } }
    }

    private val live: LiveWorkoutViewModel by viewModels {
        viewModelFactory { initializer { holder.graph.liveWorkout() } }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        // A recreated activity gets the same intent again; Session ignores a code it already handled.
        handle(intent)
        setContent {
            MakarraTheme {
                val state by session.state.collectAsStateWithLifecycle()
                val update by holder.graph.updateRequired.collectAsStateWithLifecycle()
                val (equipment, gymScope) = rememberGymState(holder.graph.gyms)
                val onboardingShow by holder.graph.onboarding.show
                    .collectAsStateWithLifecycle()
                WatchSession(state, holder)
                val outdated = update
                AppLocals(equipment, gymScope, holder.graph) {
                    if (outdated != null) {
                        UpdateRequiredScreen(outdated) { store -> openStore(store) }
                    } else {
                        MakarraRoot(
                            state,
                            onBrowser = ::openLogin,
                            onPaste = session::pasted,
                            shell =
                                ShellOptions(
                                    catalog = holder.graph.catalog,
                                    screens =
                                        mapOf(
                                            AppDestination.Today to today,
                                            AppDestination.Plan to plan,
                                            AppDestination.Coach to coach,
                                            AppDestination.Progress to progress,
                                        ),
                                    profile = profile,
                                    profileName = {
                                        holder.graph.mirror
                                            .profile()
                                            ?.displayName
                                    },
                                    widgetOpen = widgetOpen,
                                    onboarding = onboardingContent(onboardingShow),
                                    routeOpen = routeOpen,
                                ),
                        )
                    }
                }
            }
        }
    }

    private val today by lazy {
        kraftTab(
            live,
            holder.graph::today,
            ExerciseSources(
                holder.graph::pickableExercises,
                holder.graph::similarExercises,
                holder.graph::proposeSession,
                info = { id ->
                    holder.graph
                        .catalog
                        .mirror
                        .exercises()
                        .firstOrNull { it.id == id }
                },
                settings = MachineSettingsDeps(holder.graph.api) { holder.graph.session.signOut() },
                create = holder.graph.catalog,
            ),
            holder.graph.planning,
            holder.graph.stats,
        )
    }

    /** The Plan tab owns planning and programs; Today hands off to it instead of keeping a copy. */
    private val plan by lazy {
        planTab(
            holder.graph.planning,
            PlanStarter(live, holder.graph::today),
            holder.graph::pickableExercises,
            { id ->
                holder.graph.catalog.mirror
                    .exercises()
                    .firstOrNull { it.id == id }
            },
        )
    }

    private val coach by lazy { coachTab(holder.graph.api) }

    /** #162, #163, #164: overview, history and body under one Progress tab. */
    private val progress by lazy {
        progressTab(
            ProgressDeps(
                stats = holder.graph.stats,
                tracking = holder.graph.tracking,
                measurements = holder.graph.api,
                import = holder.graph.healthImport,
                widgets = holder.graph.widgets,
                loadExercises = holder.graph::pickableExercises,
            ),
        )
    }

    private val profile by lazy {
        profileTab(holder.graph.settings, holder.graph.tracking, holder.graph.onboarding::replay)
    }

    /** A plan the onboarding opened; [routeTaps] makes the same plan twice a new event. */
    private var routeOpen by mutableStateOf<RouteOpen?>(null)
    private var routeTaps = 0L

    private fun onboardingContent(show: OnboardingShow): (@Composable () -> Unit)? =
        if (show == OnboardingShow.Hidden) {
            null
        } else {
            {
                OnboardingRoute(holder.graph.onboarding, holder.graph.healthAccess) { id ->
                    routeTaps += 1
                    routeOpen = RouteOpen(AppDestination.Today, ProgramRoute.detail(id), routeTaps)
                }
            }
        }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        handle(intent)
    }

    override fun onResume() {
        super.onResume()
        session.reconnect()
    }

    private fun handle(intent: Intent?) {
        intent?.data?.let(Handoff::codeFrom)?.let(session::handoff)
        widgetTab(intent)?.let { open ->
            widgetTaps += 1
            widgetOpen = open.copy(id = widgetTaps)
        }
    }

    /**
     * Reads and removes the widget's tab extra, so a rotation does not open the tab again. Old widget
     * names still work (Kraft → Heute, Tracking → Fortschritt/Körper, Verlauf → Fortschritt/Verlauf,
     * Einstellungen → Profil/Einstellungen).
     */
    private fun widgetTab(intent: Intent?): WidgetOpen? {
        val name = intent?.getStringExtra(EXTRA_WIDGET_TAB)
        if (name != null) intent.removeExtra(EXTRA_WIDGET_TAB)
        return name?.let(::legacyTarget)?.let { WidgetOpen(it.destination, 0L, it.route) }
    }

    private fun openLogin() {
        try {
            CustomTabsIntent.Builder().build().launchUrl(this, Handoff.startUrl(holder.graph.baseUrl).toUri())
        } catch (ignored: ActivityNotFoundException) {
            // No browser can show the login; the paste fallback stays available.
            session.browserMissing()
        }
    }

    /** Opens the update page from the 426 body, or the GitHub releases fallback (ADR-027). */
    private fun openStore(url: String) {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, url.toUri()))
        } catch (ignored: ActivityNotFoundException) {
            // No browser: the blocking screen stays, the session and the outbox are untouched.
        }
    }
}

/** What the signed-in shell shows: the catalog, each tab's content, and a widget tap waiting to open. */
@Suppress("LongParameterList") // Everything the shell can show; every part is optional.
class ShellOptions(
    val catalog: CatalogDeps? = null,
    val screens: Map<AppDestination, TabContent> = emptyMap(),
    /** Profil is not a tab: its graph holds the profile page, Einstellungen and the catalog. */
    val profile: TabContent? = null,
    /** The display name for the profile entry's initials; null shows the neutral person. */
    val profileName: suspend () -> String? = { null },
    val widgetOpen: WidgetOpen? = null,
    /** The first-run onboarding over the shell; null in tests that show the shell alone. */
    val onboarding: (@Composable () -> Unit)? = null,
    val routeOpen: RouteOpen? = null,
)

/** Login or the shell, from the one [SessionState]. [shell] goes to [MakarraNav]. */
@Composable
fun MakarraRoot(
    state: SessionState,
    onBrowser: () -> Unit,
    onPaste: (String) -> Unit,
    shell: ShellOptions = ShellOptions(),
) {
    when (state) {
        SessionState.Restoring -> Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {}
        is SessionState.SignedOut -> LoginScreen(state.error, busy = false, onBrowser, onPaste)
        SessionState.SigningIn -> LoginScreen(null, busy = true, onBrowser, onPaste)
        is SessionState.SignedIn -> Shell(shell)
        SessionState.Offline ->
            Column(Modifier.fillMaxSize()) {
                OfflineBanner()
                // The banner already pads above the status bar; the header below must not add it again.
                Box(Modifier.weight(1f).consumeWindowInsets(WindowInsets.statusBars)) { Shell(shell) }
            }
    }
}

/**
 * The tabs, with the onboarding on top while it shows. The shell stays composed underneath, so its back
 * stack is ready for the plan the onboarding opens; TalkBack does not reach it meanwhile.
 */
@Composable
private fun Shell(shell: ShellOptions) {
    val onboarding = shell.onboarding
    Box(Modifier.fillMaxSize()) {
        Box(if (onboarding != null) Modifier.clearAndSetSemantics {} else Modifier) {
            MakarraNav(
                catalog = shell.catalog,
                screens = shell.screens,
                profile = shell.profile,
                profileName = shell.profileName,
                open = shell.widgetOpen,
                route = shell.routeOpen,
            )
        }
        onboarding?.invoke()
    }
}

@Composable
private fun OfflineBanner() {
    Surface(color = MaterialTheme.colorScheme.tertiaryContainer, modifier = Modifier.fillMaxWidth()) {
        Text(
            stringResource(R.string.offline_banner),
            Modifier.statusBarsPadding().padding(horizontal = 20.dp, vertical = 8.dp),
            style = MaterialTheme.typography.bodyMedium,
        )
    }
}
