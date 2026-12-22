package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.DashCard
import dev.stammkneipe.makarra.ui.exercises.text
import dev.stammkneipe.makarra.ui.exercises.toCatalogFailure

/**
 * Einstellungen → Studio. The row opens the gym list; equipment, weights and rules live on the gym.
 */
@Composable
fun GymsSection(
    store: GymStore,
    onOpen: () -> Unit,
) {
    val gyms by store.gyms.collectAsStateWithLifecycle()
    val noPreference by store.noPreference.collectAsStateWithLifecycle()
    val failure by store.failure.collectAsStateWithLifecycle()
    val active =
        when {
            gyms.isEmpty() -> stringResource(R.string.gym_none)
            noPreference -> stringResource(R.string.catalog_gym_no_preference)
            else -> gyms.firstOrNull { it.active }?.name ?: stringResource(R.string.catalog_gym_no_preference)
        }
    Column {
        Header(R.string.settings_gyms)
        DashCard {
            ListItem(
                colors = ListItemDefaults.colors(containerColor = Color.Transparent),
                headlineContent = { Text(stringResource(R.string.settings_gyms)) },
                supportingContent = { Text(active) },
                modifier = Modifier.heightIn(min = 48.dp).clickable(onClick = onOpen),
            )
        }
        Text(
            stringResource(R.string.settings_gyms_hint),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        failure?.let { problem ->
            Text(
                problem.toCatalogFailure().text(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
