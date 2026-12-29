package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.background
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.WorkoutType
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashMetric
import dev.stammkneipe.makarra.ui.JournalHeader
import dev.stammkneipe.makarra.ui.SwipeAction
import dev.stammkneipe.makarra.ui.SwipeRow
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.planning.dayTitle

/** #162: chips for all, strength, bike, swim; newest first; swipe a row to delete it, tap to open its detail. */
@Composable
fun HistoryScreen(
    state: HistoryState,
    actions: HistoryActions,
) {
    Scaffold(
        topBar = { JournalHeader(stringResource(R.string.progress_history)) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding -> HistoryBody(state, actions, Modifier.padding(padding).fillMaxSize()) }
}

/** The history list without a top bar, for the Verlauf section of the Progress tab. */
@Composable
internal fun HistoryBody(
    state: HistoryState,
    actions: HistoryActions,
    modifier: Modifier = Modifier,
) {
    LazyColumn(
        modifier,
        contentPadding = PaddingValues(Dash.edge),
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
                        SessionRow(session, actions)
                        HorizontalDivider(color = dashColors().hairline)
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
                colors =
                    FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.onSurface,
                        selectedLabelColor = MaterialTheme.colorScheme.surface,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.surface,
                    ),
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

/** A session row like iOS `WorkoutRow`: tap opens the detail (every type), swipe from the end deletes. */
@Composable
internal fun SessionRow(
    session: Session,
    actions: HistoryActions,
) {
    val title = sessionTitle(session)
    val delete = SwipeAction(stringResource(R.string.tracking_delete_session, title), { actions.delete(session) }, true)
    val colors = MaterialTheme.colorScheme
    SwipeRow(end = delete) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(colors.background)
                .clickable(role = Role.Button) { actions.open(session) }
                .padding(vertical = Dash.pad),
            horizontalArrangement = Arrangement.spacedBy(Dash.gap),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
                Text(
                    dayTitle(session.performedOn, currentLocale()),
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurfaceVariant,
                )
                Text(title, style = MaterialTheme.typography.titleLarge)
                if (session is Session.Strength && session.session.exercises.isNotEmpty()) {
                    Text(
                        session.session.exercises.joinToString(" · ") { it.exerciseDisplayName },
                        style = MaterialTheme.typography.bodyLarge,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Text(
                    sessionSummary(session),
                    style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
                    color = colors.onSurfaceVariant,
                )
            }
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = colors.onSurfaceVariant,
            )
        }
    }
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
        is Session.Strength ->
            if (session.session.exercises.size == 1) {
                stringResource(R.string.tracking_exercise_one)
            } else {
                stringResource(R.string.tracking_exercise_count, session.session.exercises.size)
            }
        is Session.Bike ->
            listOfNotNull(
                stringResource(R.string.tracking_minutes, session.session.durationMin),
                session.session.distanceKm?.let {
                    stringResource(R.string.tracking_km, oneDecimal(it, currentLocale()))
                },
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
