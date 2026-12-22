package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.hasEquipmentFreeData
import dev.stammkneipe.makarra.model.rankedAt

/** #154: search field, the filtered mirror, pull to refresh, and a button for a new own exercise. */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar and PullToRefreshBox are still experimental in Material 3.
@Composable
fun ExerciseListScreen(
    state: ExerciseListState,
    actions: ExerciseListActions,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(stringResource(R.string.catalog_title)) },
                navigationIcon = { BackButton(onBack) },
            )
        },
        floatingActionButton = {
            FloatingActionButton(onClick = actions.onNew) {
                Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.catalog_new))
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = actions.onRefresh,
            modifier = Modifier.padding(padding).fillMaxSize(),
        ) {
            Column(Modifier.fillMaxSize()) {
                val equipment = LocalGymEquipment.current
                val visible = remember(state.visible, equipment) { state.visible.rankedAt(equipment) }
                ExerciseGymSelector()
                ExerciseSearchField(state.query, actions.onQuery)
                ExerciseFilterBar(
                    filters = state.filters,
                    onFiltersChange = actions.onFiltersChange,
                    equipmentFreeAvailable = state.exercises.hasEquipmentFreeData,
                )
                state.failure?.let { failure ->
                    Text(
                        failure.text(),
                        Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
                ExerciseRows(
                    visible,
                    actions.onOpen,
                    Modifier.weight(1f),
                    equipment = equipment,
                    extras =
                        RowExtras(
                            onClearFilters = if (state.filters.isEmpty) null else actions.onClearFilters,
                        ),
                )
            }
        }
    }
}

@Composable
internal fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.catalog_back))
    }
}
