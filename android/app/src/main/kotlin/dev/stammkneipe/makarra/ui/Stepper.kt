package dev.stammkneipe.makarra.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import dev.stammkneipe.makarra.R

@Composable
internal fun Stepper(
    value: String,
    labels: Pair<String, String>,
    canDecrease: Boolean = true,
    canIncrease: Boolean = true,
    onStep: (Int) -> Unit,
) = Stepper(StepperValue(value), labels, canDecrease, canIncrease, onStep)

/** Reserve both touch targets before wrapping the value. The caller owns units, limits and step size. */
@Composable
internal fun Stepper(
    value: StepperValue,
    labels: Pair<String, String>,
    canDecrease: Boolean = true,
    canIncrease: Boolean = true,
    onStep: (Int) -> Unit,
) = StepperFrame(labels, canDecrease, canIncrease, onStep) {
    Text(
        value.text,
        Modifier.widthIn(min = Dash.section).semantics {
            value.state?.let { stateDescription = it }
        },
        style = MaterialTheme.typography.titleMedium.copy(fontFeatureSettings = "tnum"),
        textAlign = TextAlign.Center,
    )
}

/**
 * The same row with [field] in place of the read-only value, for direct entry between the buttons.
 * It fills the width it is given, so a typed value is never narrower than its text.
 */
@Composable
internal fun EditableStepper(
    labels: Pair<String, String>,
    canDecrease: Boolean = true,
    canIncrease: Boolean = true,
    onStep: (Int) -> Unit,
    field: @Composable () -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .background(dashColors().stepper, MaterialTheme.shapes.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepButton(R.drawable.ic_remove, labels.first, canDecrease) { onStep(-1) }
        Box(Modifier.weight(1f).widthIn(min = Dash.section), contentAlignment = Alignment.Center) { field() }
        StepButton(R.drawable.ic_add, labels.second, canIncrease) { onStep(1) }
    }
}

@Composable
private fun StepperFrame(
    labels: Pair<String, String>,
    canDecrease: Boolean,
    canIncrease: Boolean,
    onStep: (Int) -> Unit,
    field: @Composable () -> Unit,
) {
    Row(
        Modifier
            .width(IntrinsicSize.Max)
            .background(dashColors().stepper, MaterialTheme.shapes.medium),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StepButton(R.drawable.ic_remove, labels.first, canDecrease) { onStep(-1) }
        Box(Modifier.weight(1f).widthIn(min = Dash.section), contentAlignment = Alignment.Center) { field() }
        StepButton(R.drawable.ic_add, labels.second, canIncrease) { onStep(1) }
    }
}

@Composable
private fun StepButton(
    icon: Int,
    description: String,
    enabled: Boolean,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(Dash.touchTarget)) {
        Icon(
            painterResource(icon),
            contentDescription = description,
            tint = if (enabled) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
        )
    }
}
