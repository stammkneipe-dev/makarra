package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.WorkoutType
import dev.stammkneipe.makarra.ui.Dark
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.JournalTitle
import dev.stammkneipe.makarra.ui.SwipeAction
import dev.stammkneipe.makarra.ui.SwipeRow
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.planning.Load
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.planning.dayTitle

internal fun LazyListScope.sessionPage(
    state: HistoryState,
    weekStart: CalendarDate,
    actions: HistoryActions,
    onAdd: () -> Unit,
) {
    if (state.offline) item { TrackingNotice(stringResource(R.string.tracking_offline_list)) }
    state.failure?.let { failure ->
        item { TrackingNotice(failure.trackingText(), actions::dismissFailure, error = true) }
    }
    val cycling = state.filter == WorkoutType.Bike
    val sessions = state.sessions
    item {
        when (sessions) {
            Load.Loading -> TrackingLoading()
            is Load.Failed -> TrackingNotice(sessions.failure.trackingText(), error = true)
            is Load.Ready -> WeekMetrics(sessions.value, weekStart, cycling)
        }
    }
    item { TrackingAction(if (cycling) R.string.tracking_bike_new else R.string.tracking_swim_new, onAdd) }
    if (sessions is Load.Ready && sessions.value.isNotEmpty()) {
        item { JournalTitle(stringResource(R.string.tracking_sessions_title)) }
        items(sessions.value, key = { it.id }) { session ->
            EnduranceRow(session, actions)
            HorizontalDivider(color = dashColors().hairline)
        }
    }
}

/** Weekly counts come from the loaded page, including sessions with no recorded distance. */
@Composable
internal fun WeekMetrics(
    sessions: List<Session>,
    weekStart: CalendarDate,
    cycling: Boolean,
) {
    val week = sessions.filter { it.performedOn.iso >= weekStart.iso }
    val rides = week.filterIsInstance<Session.Bike>()
    val swims = week.filterIsInstance<Session.Swim>()
    val count = if (cycling) rides.size else swims.size
    JournalPanel {
        TrackingLead(
            label = stringResource(if (cycling) R.string.tracking_week_rides else R.string.tracking_week_swims),
            value = String.format(currentLocale(), "%d", count),
            labelColor = if (cycling) Dark.rad else Dark.wasser,
        )
        if (count > 0) {
            val minutes =
                if (cycling) rides.sumOf { it.session.durationMin } else swims.sumOf { it.session.durationMin }
            TrackingValue(stringResource(R.string.history_duration), stringResource(R.string.tracking_minutes, minutes))
            if (!cycling) {
                TrackingValue(
                    stringResource(R.string.history_distance),
                    stringResource(R.string.tracking_meters, swims.sumOf { it.session.distanceM ?: 0 }),
                )
            }
        }
        if (sessions.isEmpty()) Text(stringResource(R.string.tracking_history_empty))
    }
}

@Composable
private fun EnduranceRow(
    session: Session,
    actions: HistoryActions,
) {
    val day = dayTitle(session.performedOn, currentLocale())
    val delete = SwipeAction(stringResource(R.string.tracking_delete_session, day), { actions.delete(session) }, true)
    SwipeRow(end = delete) {
        Row(
            Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.background)
                .clickable(role = Role.Button) { actions.open(session) }
                .heightIn(min = Dash.largeTarget)
                .padding(bottom = Dash.gap),
            horizontalArrangement = Arrangement.spacedBy(Dash.row),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
                val facts = sessionFigures(session)
                TrackingValue(day, facts.primary)
                TrackingFacts(facts.details)
            }
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

internal data class SessionFigures(
    val primary: String,
    val details: List<String> = emptyList(),
)

@Composable
internal fun sessionFigures(session: Session): SessionFigures =
    when (session) {
        is Session.Strength ->
            SessionFigures(
                if (session.session.exercises.size == 1) {
                    stringResource(R.string.tracking_exercise_one)
                } else {
                    stringResource(R.string.tracking_exercise_count, session.session.exercises.size)
                },
            )
        is Session.Bike ->
            SessionFigures(
                stringResource(R.string.tracking_minutes, session.session.durationMin),
                listOfNotNull(
                    session.session.distanceKm?.let {
                        stringResource(R.string.tracking_km, oneDecimal(it, currentLocale()))
                    },
                    session.session.kcal?.let { stringResource(R.string.tracking_kcal, it) },
                ),
            )
        is Session.Swim ->
            SessionFigures(
                stringResource(R.string.tracking_minutes, session.session.durationMin),
                listOfNotNull(
                    session.session.distanceM?.let { stringResource(R.string.tracking_meters, it) },
                    session.session.poolLengthM?.let { stringResource(R.string.tracking_pool_length, it) }
                        ?: stringResource(R.string.tracking_pool_open),
                    session.session.kcal?.let { stringResource(R.string.tracking_kcal, it) },
                ),
            )
    }
