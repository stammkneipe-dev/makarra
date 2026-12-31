package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.res.stringResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.JournalLink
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
    val failure by store.failure.collectAsStateWithLifecycle()
    val active =
        when {
            gyms.isEmpty() -> stringResource(R.string.gym_none)
            else -> gyms.firstOrNull { it.active }?.name ?: stringResource(R.string.catalog_gym_no_preference)
        }
    Column {
        Header(R.string.settings_gyms)
        JournalLink(active, supporting = stringResource(R.string.settings_gyms_hint), onClick = onOpen)
        failure?.let { problem ->
            Text(
                problem.toCatalogFailure().text(),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
            )
        }
    }
}
