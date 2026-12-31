package dev.stammkneipe.makarra.ui.exercises

import androidx.annotation.StringRes
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.MuscleRole
import dev.stammkneipe.makarra.model.isAvailableAt
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.dashColors

/** The picker is also used in a short dialog. Keep every control reachable as text grows. */
@Composable
internal fun ExerciseRows(
    exercises: List<Exercise>,
    onPick: (Exercise) -> Unit,
    modifier: Modifier,
    extras: RowExtras,
    controls: @Composable () -> Unit,
) {
    LazyColumn(modifier, contentPadding = PaddingValues(bottom = Dash.section)) {
        item { Column { controls() } }
        if (exercises.isEmpty() && extras.emptyLabel != null) {
            item {
                Text(
                    stringResource(extras.emptyLabel),
                    Modifier.padding(Dash.edge).semantics { liveRegion = LiveRegionMode.Polite },
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        items(exercises, key = Exercise::id) { exercise ->
            ExerciseRow(exercise, extras.onInfo) { onPick(exercise) }
            HorizontalDivider(Modifier.padding(horizontal = Dash.edge), color = dashColors().hairline)
        }
        extras.create?.let { offer -> item { CreateRow(offer) } }
    }
}

internal class RowExtras(
    @StringRes val emptyLabel: Int?,
    val onInfo: ((Exercise) -> Unit)? = null,
    val create: CreateOffer? = null,
)

internal class CreateOffer(
    val name: String,
    val onClick: () -> Unit,
)

@Composable
private fun CreateRow(offer: CreateOffer) {
    TextButton(
        onClick = offer.onClick,
        modifier = Modifier.fillMaxWidth().heightIn(min = Dash.largeTarget).padding(horizontal = Dash.pad),
    ) {
        Icon(painterResource(R.drawable.ic_add), contentDescription = null)
        Text(stringResource(R.string.catalog_create_own, offer.name), Modifier.padding(start = Dash.row))
    }
}

private val Exercise.hasHowTo: Boolean
    get() = imageCount > 0 || !notes.isNullOrBlank() || !videoUrl.isNullOrBlank()

@Composable
private fun ExerciseRow(
    exercise: Exercise,
    onInfo: ((Exercise) -> Unit)?,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Dash.largeTarget)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(horizontal = Dash.edge, vertical = Dash.gap),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
            Text(
                exercise.displayName,
                style =
                    MaterialTheme.typography.titleMedium.copy(
                        fontWeight = FontWeight.Bold,
                        textDirection = TextDirection.Content,
                    ),
            )
            val available = exercise.isAvailableAt(LocalGymEquipment.current)
            val unavailable = if (available) null else stringResource(R.string.catalog_unavailable)
            ExerciseCaption(exercise, unavailable)
        }
        if (onInfo == null) {
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        } else if (exercise.hasHowTo) {
            IconButton(onClick = { onInfo(exercise) }, modifier = Modifier.size(Dash.touchTarget)) {
                Icon(
                    painterResource(R.drawable.ic_info),
                    contentDescription = stringResource(R.string.training_info_label, exercise.displayName),
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

@Composable
internal fun ExerciseCaption(
    exercise: Exercise,
    unavailable: String? = null,
) {
    val primary = exercise.muscles.firstOrNull { it.role == MuscleRole.Primary }
    val labels =
        listOfNotNull(
            if (exercise.isOwn) stringResource(R.string.catalog_own_badge) else null,
            primary?.let { stringResource(it.muscle.label()) },
            exercise.equipment?.let { stringResource(it.label()) },
            unavailable,
        )
    if (labels.isNotEmpty()) {
        Text(
            labels.joinToString(" · "),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}
