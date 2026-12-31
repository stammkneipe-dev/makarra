package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.model.hasEquipmentFreeData
import dev.stammkneipe.makarra.model.rankedAt
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalBar
import dev.stammkneipe.makarra.ui.dashColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ExerciseListScreen(
    state: ExerciseListState,
    actions: ExerciseListActions,
    onBack: () -> Unit,
) {
    Scaffold(
        topBar = {
            JournalBar(stringResource(R.string.catalog_title), onBack) {
                FilledIconButton(
                    onClick = actions.onNew,
                    modifier = Modifier.size(Dash.touchTarget),
                    colors = IconButtonDefaults.filledIconButtonColors(dashColors().kraftFill, Color.White),
                ) {
                    Icon(painterResource(R.drawable.ic_add), contentDescription = stringResource(R.string.catalog_new))
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing && state.exercises.isNotEmpty(),
            onRefresh = actions.onRefresh,
            modifier = Modifier.padding(padding).fillMaxSize().imePadding(),
        ) {
            if (state.exercises.isEmpty() && state.refreshing) {
                CatalogLoading()
            } else {
                CatalogList(state, actions)
            }
        }
    }
}

@Composable
private fun CatalogList(
    state: ExerciseListState,
    actions: ExerciseListActions,
) {
    val equipment = LocalGymEquipment.current
    val visible = remember(state.exercises, state.filters, state.query, equipment) { state.visible.rankedAt(equipment) }
    val own = remember(visible) { visible.filter(Exercise::isOwn) }
    var onlyOwn by rememberSaveable { mutableStateOf(false) }
    val failed = state.exercises.isEmpty() && state.failure != null
    val emptyOwn = onlyOwn && state.query.isBlank() && state.filters.isEmpty
    ExerciseRows(
        exercises = if (onlyOwn) own else visible,
        onPick = actions.onOpen,
        modifier = Modifier.fillMaxSize(),
        extras =
            RowExtras(
                emptyLabel =
                    when {
                        failed -> null
                        !state.filters.isEmpty -> R.string.catalog_filter_empty
                        emptyOwn -> R.string.catalog_empty_own
                        else -> R.string.catalog_empty
                    },
            ),
    ) {
        state.failure?.let { CatalogError(it, actions.onRefresh) }
        ExerciseSearchPanel(state.query, actions.onQuery)
        if (!failed) {
            ExerciseFilterBar(
                state.filters,
                actions.onFiltersChange,
                remember(state.exercises) { state.exercises.hasEquipmentFreeData },
                onClearFilters = actions.onClearFilters,
            )
            PrimaryTabRow(
                selectedTabIndex = if (onlyOwn) 1 else 0,
                containerColor = MaterialTheme.colorScheme.background,
            ) {
                CatalogTab(stringResource(R.string.catalog_tab_all, visible.size), !onlyOwn) { onlyOwn = false }
                CatalogTab(stringResource(R.string.catalog_tab_own, own.size), onlyOwn) { onlyOwn = true }
            }
        }
    }
}

@Composable
private fun CatalogTab(
    label: String,
    active: Boolean,
    onSelect: () -> Unit,
) {
    Tab(
        selected = active,
        onClick = onSelect,
        modifier = Modifier.heightIn(min = Dash.touchTarget),
        selectedContentColor = MaterialTheme.colorScheme.primary,
        unselectedContentColor = MaterialTheme.colorScheme.onSurfaceVariant,
    ) {
        Text(
            label,
            Modifier.padding(Dash.row),
            style = MaterialTheme.typography.titleSmall.copy(fontFeatureSettings = "tnum"),
            textAlign = TextAlign.Center,
        )
    }
}

@Composable
private fun CatalogError(
    failure: CatalogFailure,
    onRetry: () -> Unit,
) {
    Column(Modifier.fillMaxWidth().padding(horizontal = Dash.edge, vertical = Dash.gap)) {
        CatalogMessage(failure.text(), error = true)
        TextButton(onClick = onRetry, modifier = Modifier.heightIn(min = Dash.touchTarget)) {
            Text(stringResource(R.string.gym_retry))
        }
    }
}

@Composable
internal fun BackButton(onBack: () -> Unit) {
    IconButton(onClick = onBack) {
        Icon(painterResource(R.drawable.ic_back), contentDescription = stringResource(R.string.catalog_back))
    }
}
