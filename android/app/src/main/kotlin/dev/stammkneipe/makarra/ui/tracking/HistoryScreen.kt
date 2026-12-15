package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.model.WorkoutType
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashMetric
import dev.stammkneipe.makarra.ui.effortLabel
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.planning.dayTitle
import dev.stammkneipe.makarra.ui.share.ShareCard

/** #162: chips for all, strength, bike, swim; newest first; delete per row; a strength row opens read-only. */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun HistoryScreen(
    state: HistoryState,
    actions: HistoryActions,
) {
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.destination_history)) }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(Dash.edge),
            verticalArrangement = Arrangement.spacedBy(Dash.gap),
        ) {
            item { FilterChips(state.filter, actions::select) }
            if (state.offline) item { Muted(stringResource(R.string.tracking_offline_list)) }
            state.failure?.let { failure ->
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { StatusText(FormStatus.Failed(failure)) }
                        TextButton(onClick = actions::dismissFailure, modifier = Modifier.heightIn(min = 48.dp)) {
                            Text(stringResource(R.string.tracking_ok))
                        }
                    }
                }
            }
            when (val sessions = state.sessions) {
                Load.Loading -> item { Spinner() }
                is Load.Failed -> item { StatusText(FormStatus.Failed(sessions.failure)) }
                is Load.Ready ->
                    if (sessions.value.isEmpty()) {
                        item { DashCard { Muted(stringResource(R.string.tracking_history_empty)) } }
                    } else {
                        items(sessions.value, key = { it.id }) { session ->
                            DashCard { SessionRow(session, actions) }
                        }
                    }
            }
        }
    }
}

private val filters: List<Pair<WorkoutType?, Int>> =
    listOf(
        null to R.string.tracking_filter_all,
        WorkoutType.Strength to R.string.tracking_filter_strength,
        WorkoutType.Bike to R.string.tracking_filter_bike,
        WorkoutType.Swim to R.string.tracking_filter_swim,
    )

@Composable
private fun FilterChips(
    selected: WorkoutType?,
    onSelect: (WorkoutType?) -> Unit,
) {
    FlowRow(
        Modifier.fillMaxWidth().selectableGroup(),
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
        verticalArrangement = Arrangement.spacedBy(Dash.row),
    ) {
        filters.forEach { (type, label) ->
            val active = type == selected
            FilterChip(
                selected = active,
                onClick = { onSelect(type) },
                label = { Text(stringResource(label)) },
                leadingIcon =
                    if (active) {
                        {
                            Icon(
                                painterResource(R.drawable.ic_check),
                                contentDescription = null,
                                modifier = Modifier.size(FilterChipDefaults.IconSize),
                            )
                        }
                    } else {
                        null
                    },
                modifier =
                    Modifier.heightIn(min = Dash.touchTarget).semantics {
                        role = Role.RadioButton
                        this.selected = active
                    },
            )
        }
    }
}

@Composable
internal fun SessionRow(
    session: Session,
    actions: HistoryActions,
) {
    val title = sessionTitle(session)
    val open =
        if (session is Session.Strength) {
            Modifier.clickable(role = Role.Button) { actions.open(session) }
        } else {
            Modifier
        }
    ListItem(
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        overlineContent = { Text(dayTitle(session.performedOn, currentLocale())) },
        headlineContent = { Text(title, style = MaterialTheme.typography.titleMedium) },
        supportingContent = { Text(sessionSummary(session)) },
        trailingContent = {
            IconButton(onClick = { actions.delete(session) }) {
                Icon(
                    painterResource(R.drawable.ic_close),
                    contentDescription = stringResource(R.string.tracking_delete_session, title),
                )
            }
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).then(open),
    )
}

@Composable
internal fun sessionTitle(session: Session): String =
    stringResource(
        when (session) {
            is Session.Strength -> R.string.tracking_filter_strength
            is Session.Bike -> R.string.tracking_filter_bike
            is Session.Swim -> R.string.tracking_filter_swim
        },
    )

/** One line under the title: what the server stored, unchanged. */
@Composable
internal fun sessionSummary(session: Session): String =
    when (session) {
        is Session.Strength -> stringResource(R.string.tracking_exercise_count, session.session.exercises.size)
        is Session.Bike ->
            listOfNotNull(
                stringResource(R.string.tracking_minutes, session.session.durationMin),
                session.session.distanceKm?.let { stringResource(R.string.tracking_km, oneDecimal(it)) },
                session.session.kcal?.let { stringResource(R.string.tracking_kcal, it) },
            ).joinToString(" · ")
        is Session.Swim ->
            listOfNotNull(
                stringResource(R.string.tracking_minutes, session.session.durationMin),
                session.session.distanceM?.let { stringResource(R.string.tracking_meters, it) },
                session.session.poolLengthM?.let { stringResource(R.string.tracking_pool_length, it) }
                    ?: stringResource(R.string.tracking_pool_open),
                session.session.kcal?.let { stringResource(R.string.tracking_kcal, it) },
            ).joinToString(" · ")
    }

/**
 * A past strength session, read-only (#162: editing is out of scope). #172: "Teilen" opens the same
 * share card as after posting. Only strength sessions reach this screen; bike and swim show no action.
 */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun StrengthDetailScreen(
    session: Session.Strength?,
    week: WeekStat? = null,
    onBack: () -> Unit,
) {
    var showShare by rememberSaveable { mutableStateOf(false) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(session?.let { dayTitle(it.performedOn, currentLocale()) }.orEmpty()) },
                navigationIcon = { BackButton(onBack) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        LazyColumn(
            Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            if (session == null) {
                item { Muted(stringResource(R.string.tracking_session_gone)) }
                return@LazyColumn
            }
            item {
                OutlinedButton(
                    onClick = { showShare = true },
                    modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
                ) { Text(stringResource(R.string.share_share)) }
            }
            session.session.notes?.let { notes -> item { Text(notes, style = MaterialTheme.typography.bodyMedium) } }
            items(session.session.exercises, key = { it.id }) { entry ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(entry.exerciseDisplayName, style = MaterialTheme.typography.titleMedium)
                    entry.warmupSets.forEach { set ->
                        Muted(stringResource(R.string.tracking_warmup_set, setLine(set)))
                    }
                    entry.sets.forEach { set -> Text(setLine(set), style = MaterialTheme.typography.bodyMedium) }
                }
            }
        }
    }
    if (showShare && session != null) {
        ShareCard(session.session, week) { showShare = false }
    }
}

@Composable
private fun setLine(set: SetEntry): String {
    val line =
        when (val seconds = set.durationS) {
            null -> stringResource(R.string.tracking_set_reps, set.setNumber, set.reps, oneDecimal(set.weightKg))
            else -> stringResource(R.string.tracking_set_time, set.setNumber, seconds)
        }
    return effortLabel(set)?.let { "$line · $it" } ?: line
}

@Composable
internal fun Muted(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

@Composable
internal fun Spinner() {
    Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

/** This week's rides/swims and minutes (and swim meters), from the loaded sessions only. */
@Composable
internal fun WeekMetrics(
    sessions: List<Session>,
    weekStart: CalendarDate,
) {
    val thisWeek = sessions.filter { it.performedOn.iso >= weekStart.iso }
    DashCard {
        androidx.compose.foundation.layout.Row(horizontalArrangement = Arrangement.spacedBy(Dash.gap)) {
            when (thisWeek.firstOrNull()) {
                is Session.Bike -> {
                    val rides = thisWeek.filterIsInstance<Session.Bike>()
                    DashMetric(
                        value = rides.size.toString(),
                        label = stringResource(R.string.tracking_week_rides),
                        modifier = Modifier.weight(1f),
                    )
                    DashMetric(
                        value = rides.sumOf { it.session.durationMin }.toString(),
                        label = stringResource(R.string.tracking_week_minutes),
                        modifier = Modifier.weight(1f),
                    )
                }
                is Session.Swim -> {
                    val swims = thisWeek.filterIsInstance<Session.Swim>()
                    DashMetric(
                        value = swims.size.toString(),
                        label = stringResource(R.string.tracking_week_swims),
                        modifier = Modifier.weight(1f),
                    )
                    DashMetric(
                        value = swims.sumOf { it.session.durationMin }.toString(),
                        label = stringResource(R.string.tracking_week_minutes_short),
                        modifier = Modifier.weight(1f),
                    )
                    DashMetric(
                        value = swims.sumOf { it.session.distanceM ?: 0 }.toString(),
                        label = stringResource(R.string.tracking_week_meters),
                        modifier = Modifier.weight(1f),
                    )
                }
                else -> {
                    DashMetric(
                        value = thisWeek.size.toString(),
                        label = stringResource(R.string.tracking_sessions_title),
                        modifier = Modifier.weight(1f),
                    )
                }
            }
        }
    }
}
