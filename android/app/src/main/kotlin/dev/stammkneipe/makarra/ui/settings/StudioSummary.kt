package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.TextStyle
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Gym
import dev.stammkneipe.makarra.model.takesRanges
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashMuted
import dev.stammkneipe.makarra.ui.exercises.label

@Composable
internal fun ActiveGymLabel() {
    Row(horizontalArrangement = Arrangement.spacedBy(Dash.row), verticalAlignment = Alignment.CenterVertically) {
        Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Text(
            stringResource(R.string.gym_active),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

@Composable
internal fun StudioLink(
    title: String,
    caption: String? = null,
    style: TextStyle = MaterialTheme.typography.titleMedium,
    onClick: () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .heightIn(min = Dash.touchTarget)
            .clickable(role = Role.Button, onClick = onClick)
            .padding(vertical = Dash.row),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
            Text(title, style = style)
            caption?.let { DashMuted(it) }
        }
        Icon(
            painterResource(R.drawable.ic_chevron_right),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@Composable
internal fun Gym.equipmentCaption(limit: Int = Int.MAX_VALUE): String {
    val resources = LocalResources.current
    val labels = equipmentDetail.map { it.label() }.ifEmpty { equipment.map { it.label() } }
    if (labels.isEmpty()) return stringResource(R.string.gym_unfiltered)
    val preview = labels.take(limit).joinToString(" · ") { resources.getString(it) }
    return if (labels.size > limit) stringResource(R.string.gym_more, preview, labels.size - limit) else preview
}

@Composable
internal fun Gym.weightCaption(): String {
    val supported = equipmentDetail.filter { it.takesRanges() }
    if (supported.isEmpty()) return stringResource(R.string.gym_weights_empty)
    val configured = weights.map { it.equipment }.toSet()
    return stringResource(R.string.gym_weights_count, supported.count { it in configured }, supported.size)
}
