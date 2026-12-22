package dev.stammkneipe.makarra.ui.tracking

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.BikeSession
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultSwimRules
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.ExerciseKind
import dev.stammkneipe.makarra.model.ExerciseMove
import dev.stammkneipe.makarra.model.Session
import dev.stammkneipe.makarra.model.SessionExercise
import dev.stammkneipe.makarra.model.SwimSession
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.exercises.ExercisePicker
import dev.stammkneipe.makarra.ui.planning.Call
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.planning.signedIn
import java.time.Duration
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.time.format.FormatStyle

// The ride and swim cards of the workout detail (iOS `RideSection`, `SwimSection`) and its "bearbeitet am".

@Composable
internal fun RideCard(ride: BikeSession) {
    DashCard {
        Labeled(R.string.history_duration, stringResource(R.string.tracking_minutes, ride.durationMin))
        ride.distanceKm?.let {
            Labeled(R.string.history_distance, stringResource(R.string.tracking_km, oneDecimal(it, currentLocale())))
        }
        ride.kcal?.let { Labeled(R.string.history_energy, stringResource(R.string.tracking_kcal, it)) }
        ride.notes?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
internal fun SwimCard(swim: SwimSession) {
    DashCard {
        Labeled(R.string.history_duration, stringResource(R.string.tracking_minutes, swim.durationMin))
        swim.distanceM?.let { Labeled(R.string.history_distance, stringResource(R.string.tracking_meters, it)) }
        DefaultSwimRules.pace(swim.durationMin, swim.distanceM)?.let {
            Labeled(R.string.history_pace, stringResource(R.string.history_pace_value, it))
        }
        Labeled(
            R.string.history_pool,
            swim.poolLengthM?.let { stringResource(R.string.tracking_meters, it) }
                ?: stringResource(R.string.history_pool_open),
        )
        swim.kcal?.let { Labeled(R.string.history_energy, stringResource(R.string.tracking_kcal, it)) }
        swim.notes?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
    }
}

@Composable
private fun Labeled(
    label: Int,
    value: String,
) {
    Row(Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget), verticalAlignment = Alignment.CenterVertically) {
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Text(value, style = MaterialTheme.typography.bodyLarge)
    }
}

/** iOS `WorkoutEdits`: an edit counts when the server stored it more than a minute after creating the row. */
internal fun editedAt(
    createdAt: String,
    updatedAt: String,
): Instant? =
    try {
        val created = Instant.parse(createdAt)
        val updated = Instant.parse(updatedAt)
        updated.takeIf { Duration.between(created, it) > EDIT_THRESHOLD }
    } catch (ignored: DateTimeParseException) {
        null
    }

private const val EDIT_THRESHOLD_SECONDS = 60L
private val EDIT_THRESHOLD: Duration = Duration.ofSeconds(EDIT_THRESHOLD_SECONDS)

@Composable
internal fun editedOn(session: Session): String? {
    val (created, updated) =
        when (session) {
            is Session.Strength -> session.session.createdAt to session.session.updatedAt
            is Session.Bike -> session.session.createdAt to session.session.updatedAt
            is Session.Swim -> session.session.createdAt to session.session.updatedAt
        }
    val at = editedAt(created, updated) ?: return null
    val formatter = DateTimeFormatter.ofLocalizedDate(FormatStyle.SHORT).withLocale(currentLocale())
    return at.atZone(ZoneId.of("Europe/Berlin")).toLocalDate().format(formatter)
}

/** What the detail needs besides its state: Berlin today for the date picker, the share week, navigation. */
data class DetailContext(
    val today: CalendarDate,
    val week: WeekStat?,
    val onAddExercise: () -> Unit,
    val onBack: () -> Unit,
    /** The Strava export entry; null in previews and tests without the API. */
    val strava: StravaExportHandle? = null,
)

/** A read-only exercise: its name, the superset letter, and one line per set. */
@Composable
internal fun ExerciseCard(
    entry: SessionExercise,
    letter: String?,
) {
    DashCard {
        Text(
            listOfNotNull(letter, entry.exerciseDisplayName).joinToString(" · "),
            style = MaterialTheme.typography.titleMedium,
        )
        entry.warmupSets.forEach { set -> Muted(stringResource(R.string.tracking_warmup_set, setLine(set, entry))) }
        entry.sets.forEach { set -> Text(setLine(set, entry), style = MaterialTheme.typography.bodyMedium) }
    }
}

/** "Reihenfolge": the exercises with their move buttons; a superset moves as one (iOS `ExerciseOrderList`). */
@OptIn(ExperimentalMaterial3Api::class) // ModalBottomSheet is still experimental in Material 3.
@Composable
internal fun OrderSheet(
    entries: List<SessionExercise>,
    saving: Boolean,
    actions: WorkoutEditorActions,
    onDismiss: () -> Unit,
) {
    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(Modifier.padding(horizontal = Dash.edge).padding(bottom = Dash.section)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    stringResource(R.string.history_order),
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.titleLarge,
                )
                TextButton(onClick = onDismiss) { Text(stringResource(R.string.history_done)) }
            }
            entries.forEach { entry ->
                ListItem(
                    colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                    headlineContent = {
                        Text(listOfNotNull(actions.letter(entry.id), entry.exerciseDisplayName).joinToString(" · "))
                    },
                    trailingContent = { MoveButtons(entry, saving, actions) },
                )
            }
            Muted(stringResource(R.string.history_order_footer))
        }
    }
}

@Composable
internal fun MoveButtons(
    entry: SessionExercise,
    saving: Boolean,
    actions: WorkoutEditorActions,
) {
    Row {
        moves.forEach { (move, icon, label) ->
            if (actions.canMove(entry.id, move)) {
                IconButton(onClick = { actions.move(entry.id, move) }, enabled = !saving) {
                    val spoken = "${entry.exerciseDisplayName}: ${stringResource(label)}"
                    Icon(painterResource(icon), contentDescription = spoken)
                }
            }
        }
    }
}

internal val moves =
    listOf(
        Triple(ExerciseMove.Top, R.drawable.ic_move_top, R.string.training_menu_move_top),
        Triple(ExerciseMove.Up, R.drawable.ic_move_up, R.string.training_menu_move_up),
        Triple(ExerciseMove.Down, R.drawable.ic_move_down, R.string.training_menu_move_down),
    )

@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
internal fun ExercisePickScreen(
    load: suspend () -> List<Exercise>,
    onPick: (Exercise) -> Unit,
    onBack: () -> Unit,
) {
    val onlyMine =
        dev.stammkneipe.makarra.ui.exercises.LocalGymScope.current
            ?.onlyMine
    val exercises by produceState(emptyList<Exercise>(), load, onlyMine) {
        value = load().filter { it.kind != ExerciseKind.Bike }
    }
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.history_add_exercise)) },
                navigationIcon = { BackButton(onBack) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding -> ExercisePicker(exercises, onPick, Modifier.padding(padding).fillMaxSize()) }
}

/** The server's week holding [date] for the share card (#172); null when unread, then no ring. */
internal suspend fun weekOf(
    deps: TrackingDeps,
    date: CalendarDate,
): WeekStat? =
    when (val weeks = signedIn(deps.onUnauthorized) { deps.api.weeks() }) {
        is Call.Ok -> weeks.value.weeks.firstOrNull { date.iso in it.weekStart.iso..it.weekEnd.iso }
        is Call.Err -> null
    }
