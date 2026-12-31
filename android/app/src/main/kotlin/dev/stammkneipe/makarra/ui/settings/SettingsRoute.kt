package dev.stammkneipe.makarra.ui.settings

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.browser.customtabs.CustomTabsIntent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.net.toUri
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.health.HealthAccess
import dev.stammkneipe.makarra.health.HealthConnect
import dev.stammkneipe.makarra.health.HealthPermissions
import dev.stammkneipe.makarra.model.HomeEquipment
import dev.stammkneipe.makarra.model.MakarraApi
import dev.stammkneipe.makarra.model.PlateSettings
import dev.stammkneipe.makarra.model.Profile
import dev.stammkneipe.makarra.model.ProfilePatch
import dev.stammkneipe.makarra.ui.TabContent
import dev.stammkneipe.makarra.ui.exercises.CatalogEntry
import dev.stammkneipe.makarra.ui.exercises.CatalogRoute
import dev.stammkneipe.makarra.ui.home.EquipmentSection
import dev.stammkneipe.makarra.ui.home.EquipmentStore
import dev.stammkneipe.makarra.ui.onboarding.OnboardingEntry
import kotlinx.coroutines.launch

/** Where a new API token is minted: the web dashboard, never the app (#165). */
const val DASHBOARD_URL = "https://makarra.stammkneipe.dev/dashboard"

/** Optional parts the settings tab reads: Health Connect availability and "Über & Diagnose". */
class SettingsExtras(
    /** #166: Health Connect availability and grants, read when the tab opens and after the sheet. */
    val health: suspend () -> HealthAccess = { HealthAccess.Unavailable },
    /** "Über & Diagnose": the snapshot the app graph builds from BuildConfig, the token kind and the outbox. */
    val diagnostics: suspend () -> DiagnosticsSnapshot? = { null },
    /** ADR-037 "Meine Ausstattung"; null hides the section. */
    val equipment: EquipmentStore? = null,
)

/** What the settings tab needs from the app graph. [onSignedOut] is the one sign-out of PLAN.md section 10. */
@Suppress("LongParameterList") // One dependency per settings concern; the route binds them all.
class SettingsDeps(
    val api: MakarraApi,
    /** The Worker origin for browser pages; the app never holds a session itself. */
    val baseUrl: String,
    val profiles: ProfileMirror,
    val local: SettingsLocal,
    val onSignedOut: suspend () -> Unit,
    /** #291: gym profiles, shared with the pickers through `LocalGymEquipment`. */
    val gyms: GymStore,
    val extras: SettingsExtras = SettingsExtras(),
)

/**
 * The Einstellungen tab with the #212 catalog row in Training; [dev.stammkneipe.makarra.ui.MakarraNav] adds the
 * catalog routes to the same graph.
 */
fun settingsTab(
    deps: SettingsDeps,
    onReplayOnboarding: () -> Unit = {},
): TabContent =
    TabContent(
        start = { nav ->
            SettingsRoute(
                deps,
                SettingsEntries(
                    catalog = { CatalogEntry { nav.navigate(CatalogRoute.LIST) } },
                    onboarding = { OnboardingEntry(onReplayOnboarding) },
                    onOpenStudio = { nav.navigate(StudioRoute.LIST) },
                    equipment = deps.extras.equipment?.let { store -> { EquipmentEntry(store) } },
                    onBack = { nav.popBackStack() },
                ),
            )
        },
        routes = { nav -> studioRoutes(nav, deps) },
    )

@Composable
private fun EquipmentEntry(store: EquipmentStore) {
    val scope = rememberCoroutineScope()
    val value by store.equipment.collectAsStateWithLifecycle(HomeEquipment())
    EquipmentSection(value) { next -> scope.launch { store.save(next) } }
}

@Composable
private fun SettingsRoute(
    deps: SettingsDeps,
    entries: SettingsEntries,
) {
    val model =
        viewModel {
            SettingsViewModel(
                deps.api,
                deps.onSignedOut,
                deps.profiles,
                deps.local,
                diagnostics = deps.extras.diagnostics,
            )
        }
    val state by model.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var deleting by remember { mutableStateOf(false) }
    // Turning the reminder on asks for notifications; a denial leaves the switch off.
    val ask =
        rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            if (granted) scope.launch { model.setReminder(true) }
        }
    // #166: the Health Connect sheet; whatever the user granted is read back right after.
    var health by remember { mutableStateOf<HealthAccess?>(null) }
    val healthSheet =
        rememberLauncherForActivityResult(HealthConnect.permissionContract()) {
            scope.launch { health = deps.extras.health() }
        }
    LaunchedEffect(Unit) { health = deps.extras.health() }
    LaunchedEffect(Unit) { model.load() }
    // Back from the Strava browser page: read the connection again without leaving settings.
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { scope.launch { model.load() } }
    val actions =
        object : SettingsActions {
            override fun saveProfile(
                original: Profile,
                displayName: String,
                heightText: String,
                target: Int,
            ) {
                scope.launch { model.saveProfile(profilePatch(original, displayName, heightText, target)) }
            }

            override fun saveLimitations(joints: List<String>) {
                scope.launch { model.saveProfile(ProfilePatch(limitedJoints = joints.sorted())) }
            }

            override fun savePlates(settings: PlateSettings) {
                scope.launch {
                    model.saveProfile(
                        ProfilePatch(
                            barWeightKg = settings.barKg,
                            enabledPlatesKg = settings.enabledPlatesKg,
                            plateColors = settings.plateColors,
                        ),
                    )
                }
            }

            override fun warmups(on: Boolean) {
                scope.launch { model.setSuggestWarmups(on) }
            }

            override fun keepScreenOn(on: Boolean) {
                scope.launch { model.setKeepScreenOn(on) }
            }

            override fun reminder(on: Boolean) {
                if (on && !notificationsGranted(context)) {
                    ask.launch(Manifest.permission.POST_NOTIFICATIONS)
                } else {
                    scope.launch { model.setReminder(on) }
                }
            }

            override fun connectHealth() = healthSheet.launch(HealthPermissions.all)

            override fun revoke(id: String) {
                scope.launch { model.revoke(id) }
            }

            override fun createToken() = openTab(context, DASHBOARD_URL)

            override fun export() {
                scope.launch { model.export()?.let { share(context, it) } }
            }

            override fun redeem(code: String) {
                // A program code adds the program on the server; the program list reads it when opened.
                scope.launch { model.redeem(code)?.let(::linkToOpen)?.let { openTab(context, it) } }
            }

            override fun connectStrava() = openTab(context, deps.baseUrl + "/strava/connect?client=android")

            override fun disconnectStrava() {
                scope.launch { model.disconnectStrava() }
            }

            override fun delete() {
                deleting = true
            }

            override fun signOut() {
                scope.launch { model.signOut() }
            }

            override fun dismiss() = model.dismiss()
        }
    SettingsScreen(
        state = state,
        actions = actions,
        entries = entries,
        services = SettingsServices(health = health, gyms = deps.gyms),
    )
    if (deleting) {
        DeleteAccountDialog(
            onConfirm = { email ->
                deleting = false
                scope.launch { model.deleteAccount(email) }
            },
            onCancel = { deleting = false },
        )
    }
}

private fun notificationsGranted(context: Context): Boolean =
    context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

/** The export goes to the share sheet as text; nothing is uploaded (#165). */
private fun share(
    context: Context,
    json: String,
) {
    val send =
        Intent(Intent.ACTION_SEND)
            .setType("application/json")
            .putExtra(Intent.EXTRA_TEXT, json)
            .putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.settings_export_subject))
    context.startActivity(Intent.createChooser(send, context.getString(R.string.settings_export)))
}

private fun openTab(
    context: Context,
    url: String,
) {
    try {
        CustomTabsIntent.Builder().build().launchUrl(context, url.toUri())
    } catch (ignored: ActivityNotFoundException) {
        // No browser on the device: nothing can show the page.
    }
}
