package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.material3.ListItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Gym

class StudioDetail(
    val onEquipment: () -> Unit,
    val onWeights: () -> Unit,
    val onRules: () -> Unit,
    val onDelete: () -> Unit,
    val onBack: () -> Unit,
)

/** One gym: name, then equipment, available weights and allow/hide. */
@Composable
fun StudioDetailScreen(
    gym: Gym,
    links: StudioDetail,
) {
    StudioScaffold(gym.name, links.onBack) { modifier ->
        LazyColumn(modifier.fillMaxSize()) {
            item { DetailRow(R.string.gym_equipment_title, gym.equipmentDetail.size, links.onEquipment) }
            item { DetailRow(R.string.gym_weights, gym.weights.size, links.onWeights) }
            item { DetailRow(R.string.gym_rules, gym.exerciseAllow.size + gym.exerciseDeny.size, links.onRules) }
            item {
                TextButton(onClick = links.onDelete, modifier = Modifier.heightIn(min = 48.dp)) {
                    Text(stringResource(R.string.gym_delete))
                }
            }
        }
    }
}

@Composable
private fun DetailRow(
    title: Int,
    count: Int,
    onClick: () -> Unit,
) {
    ListItem(
        headlineContent = { Text(stringResource(title)) },
        supportingContent = { Text(count.toString()) },
        modifier = Modifier.heightIn(min = 48.dp).clickable(onClick = onClick),
    )
}
