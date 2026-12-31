package dev.stammkneipe.makarra.ui.settings

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalBar
import dev.stammkneipe.makarra.ui.JournalTitle
import dev.stammkneipe.makarra.ui.ai.AiEntry
import dev.stammkneipe.makarra.ui.planning.FailureText
import dev.stammkneipe.makarra.ui.planning.Load
import kotlinx.coroutines.launch

/** The visible rows also define the menu indices, including optional integrations and variable token counts. */
internal class SettingsItem(
    val key: String,
    @StringRes val shortcut: Int? = null,
    val content: @Composable () -> Unit,
)

@Composable
fun SettingsScreen(
    state: SettingsState,
    actions: SettingsActions,
    entries: SettingsEntries = SettingsEntries(),
    services: SettingsServices = SettingsServices(),
) {
    val rows = settingsItems(state, services, actions, entries)
    val list = rememberLazyListState()
    val scope = rememberCoroutineScope()
    val focus = LocalFocusManager.current
    Scaffold(
        topBar = {
            JournalBar(stringResource(R.string.destination_settings), entries.onBack) {
                SectionMenu(rows) { index ->
                    focus.clearFocus()
                    scope.launch { list.scrollToItem(index) }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            // A failed delete at the bottom of the list stays visible.
            state.failure?.let { failure ->
                Row(Modifier.padding(horizontal = Dash.edge), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) { FailureText(failure) }
                    TextButton(onClick = actions::dismiss, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
                        Text(stringResource(R.string.planning_ok))
                    }
                }
            }
            LazyColumn(
                modifier = Modifier.fillMaxWidth().weight(1f),
                state = list,
                contentPadding = PaddingValues(horizontal = Dash.edge, vertical = Dash.row),
            ) {
                itemsIndexed(rows, key = { _, row -> row.key }) { index, row ->
                    val gap = if (rows.getOrNull(index + 1)?.shortcut != null) Dash.section else Dash.row
                    Column(Modifier.fillMaxWidth().padding(bottom = gap)) {
                        row.content()
                    }
                }
            }
        }
    }
}

@Composable
private fun SectionMenu(
    rows: List<SettingsItem>,
    onSelect: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { open = true }) {
            Icon(painterResource(R.drawable.ic_more), stringResource(R.string.settings_sections))
        }
        DropdownMenu(
            expanded = open,
            onDismissRequest = { open = false },
            shape = MaterialTheme.shapes.medium,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
        ) {
            rows.forEachIndexed { index, row ->
                row.shortcut?.let { label ->
                    DropdownMenuItem(
                        text = { Text(stringResource(label)) },
                        onClick = {
                            open = false
                            onSelect(index)
                        },
                    )
                }
            }
        }
    }
}

private fun settingsItems(
    state: SettingsState,
    services: SettingsServices,
    actions: SettingsActions,
    entries: SettingsEntries,
): List<SettingsItem> =
    buildList {
        add(SettingsItem("profile", R.string.settings_profile) { ProfileSettings(state, actions) })
        val profile = state.profile
        if (profile is Load.Ready) {
            add(
                SettingsItem("joints", R.string.settings_limitations) {
                    JointSettings(profile.value.limitedJoints, actions::saveLimitations)
                },
            )
        }
        add(
            SettingsItem("training", R.string.settings_training) {
                Header(R.string.settings_training)
                TrainingSettings(state, actions, entries.catalog)
            },
        )
        entries.equipment?.let { add(SettingsItem("equipment", R.string.home_equipment_title, it)) }
        if (profile is Load.Ready) {
            add(
                SettingsItem("plates", R.string.settings_plates_title) {
                    PlatesSettingsItem(profile.value, state.profileSaved, actions::savePlates)
                },
            )
        }
        services.gyms?.let { store ->
            add(SettingsItem("gym", R.string.settings_gyms) { GymsSection(store, entries.onOpenStudio) })
        }
        add(
            SettingsItem("reminder", R.string.settings_reminder_title) {
                Header(R.string.settings_reminder_title)
                ReminderSetting(state, actions)
            },
        )
        add(
            SettingsItem("health", R.string.health_title) {
                Header(R.string.health_title)
                HealthRow(services.health, actions::connectHealth)
            },
        )
        add(SettingsItem("account", R.string.settings_account) { AccountSettings(state, actions) })
        tokens(state.tokens, actions)
        state.diagnostics?.let { snapshot ->
            add(
                SettingsItem("diagnostics", R.string.settings_diag_title) {
                    Header(R.string.settings_diag_title)
                    DiagnosticsContent(snapshot)
                },
            )
        }
        add(SettingsItem("intro") { entries.onboarding() })
        add(SettingsItem("coach") { AiEntry() })
        add(SettingsItem("signOut") { SignOut(actions::signOut) })
    }

class SettingsEntries(
    val catalog: @Composable () -> Unit = {},
    val onboarding: @Composable () -> Unit = {},
    val onOpenStudio: () -> Unit = {},
    val equipment: (@Composable () -> Unit)? = null,
    val onBack: () -> Unit = {},
)

@Composable
internal fun Header(
    @StringRes title: Int,
) {
    JournalTitle(stringResource(title), Modifier.padding(bottom = Dash.row))
}

@Composable
internal fun SettingsValue(
    label: String,
    value: String,
) {
    FlowRow(
        Modifier.fillMaxWidth().semantics(mergeDescendants = true) {},
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalArrangement = Arrangement.spacedBy(Dash.unit),
        itemVerticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            label,
            Modifier.padding(end = Dash.gap),
            style = MaterialTheme.typography.bodyLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Text(
            value,
            style =
                MaterialTheme.typography.bodyLarge.copy(
                    fontWeight = FontWeight.SemiBold,
                    fontFeatureSettings = "tnum",
                    textDirection = TextDirection.ContentOrLtr,
                ),
        )
    }
}

@Composable
internal fun WideButton(
    label: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    OutlinedButton(
        onClick = onClick,
        modifier = modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
        shape = MaterialTheme.shapes.medium,
    ) {
        Text(stringResource(label), textAlign = TextAlign.Center)
    }
}
