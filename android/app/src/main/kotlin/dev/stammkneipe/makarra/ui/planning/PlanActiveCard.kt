package dev.stammkneipe.makarra.ui.planning
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ProgramRun
import dev.stammkneipe.makarra.model.Template
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.DashNavRow
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.programs.currentWeek
import java.util.Locale

/**
 * The top of the Plan tab, independent of the shown week: the running program with its week and days,
 * the next session, and the way into "Anpassen" and the routines. Without a program the routines that
 * plan stand here; without either, the two ways to start one.
 */

@Composable
fun PlanActiveCard(
    program: ProgramRun?,
    routines: List<Template>,
    actions: PlanActiveActions,
) {
    val nothing = program == null && routines.isEmpty()
    DashCard {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(
                stringResource(R.string.plan_mine),
                Modifier.weight(1f).semantics { heading() },
                style = MaterialTheme.typography.titleMedium,
            )
            if (!nothing) {
                TextButton(
                    onClick = actions.adjust,
                    modifier = Modifier.heightIn(min = Dash.touchTarget),
                ) { Text(stringResource(R.string.plan_adjust)) }
            }
        }
        if (program != null) {
            ProgramLines(program)
        } else {
            routines.forEach { routine -> RoutineLine(routine) }
            if (nothing) {
                Text(
                    stringResource(R.string.plan_none_yet),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        if (nothing) {
            ProminentButton(
                onClick = actions.chooseProgram,
                modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
            ) { Text(stringResource(R.string.plan_choose)) }
            TextButton(
                onClick = actions.createRoutine,
                modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
            ) { Text(stringResource(R.string.plan_create_routine)) }
        } else if (routines.isNotEmpty()) {
            DashNavRow(
                title = stringResource(R.string.plan_routines_count, routines.size),
                onClick = actions.routines,
            )
        } else {
            DashNavRow(
                title = stringResource(R.string.plan_create_routine),
                onClick = actions.createRoutine,
            )
        }
    }
}

@Composable
private fun ProgramLines(program: ProgramRun) {
    val locale = currentLocale()
    Column(verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
        Text(program.title, style = MaterialTheme.typography.titleLarge)
        Text(
            stringResource(R.string.plan_week_of, program.currentWeek, program.weeks) +
                daysSuffix(program.weekdays, locale),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        program.next?.let { next ->
            Text(
                stringResource(R.string.plan_next_unit, next.workoutTitle),
                style = MaterialTheme.typography.bodyLarge,
            )
            next.plannedOn?.let { day ->
                Text(
                    dayTitle(day, locale),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

@Composable
private fun RoutineLine(routine: Template) {
    Text(
        routine.title + daysSuffix(routine.weekdays, currentLocale()),
        style = MaterialTheme.typography.bodyLarge,
    )
}

/** " · Mo Mi Fr", the compact days of the header line. */
private fun daysSuffix(
    days: List<Int>,
    locale: Locale,
): String =
    days
        .filter(Weekdays::isValid)
        .distinct()
        .sorted()
        .joinToString(" ") { weekdayShort(it, locale) }
        .takeIf { it.isNotEmpty() }
        ?.let { " · $it" }
        .orEmpty()

/** A routine editor row's days, for the "Routinen" list inside the adjust sheet. */
@Composable
internal fun RoutineDays(template: Template) {
    val locale = currentLocale()
    Text(
        template.weekdays.sorted().joinToString(" · ") { weekdayShort(it, locale) },
        Modifier.padding(start = Dash.unit),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
