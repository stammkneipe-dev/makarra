package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Dp
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.kraftSegmentColors

@Composable
internal fun widestPlanLabel(labels: Collection<String>): Dp {
    val measurer = rememberTextMeasurer()
    val style = MaterialTheme.typography.labelLarge
    val widest = labels.maxOf { measurer.measure(it, style, softWrap = false).size.width }
    return with(LocalDensity.current) { widest.toDp() }
}

/** Keep all segments the same height. A wrapped label gets a full-width radio row instead. */
@Composable
internal fun <T> PlanChoices(
    options: List<T>,
    selected: T,
    label: (T) -> Int,
    onChoose: (T) -> Unit,
) {
    val labels = options.map { stringResource(label(it)) }
    val minimum = widestPlanLabel(labels) + Dash.pad + Dash.section
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (maxWidth / options.size >= minimum) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                options.forEachIndexed { index, option ->
                    SegmentedButton(
                        selected = selected == option,
                        onClick = { onChoose(option) },
                        shape = SegmentedButtonDefaults.itemShape(index, options.size),
                        colors = kraftSegmentColors(),
                        modifier = Modifier.heightIn(min = Dash.touchTarget),
                    ) { Text(labels[index]) }
                }
            }
        } else {
            Column(Modifier.selectableGroup()) {
                options.forEachIndexed { index, option ->
                    val checked = selected == option
                    Row(
                        Modifier
                            .fillMaxWidth()
                            .heightIn(min = Dash.touchTarget)
                            .selectable(checked, role = Role.RadioButton) { onChoose(option) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        RadioButton(selected = checked, onClick = null)
                        Text(labels[index], Modifier.padding(start = Dash.gap))
                    }
                }
            }
        }
    }
}
