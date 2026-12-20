package dev.stammkneipe.makarra.ui

import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R

internal data class StepperValue(
    val text: String,
    val state: String? = null,
)

@Composable
internal fun effortValue(
    @StringRes format: Int,
    rating: String?,
): StepperValue =
    StepperValue(
        text = stringResource(format, rating.orEmpty()).trimEnd(),
        state = if (rating == null) stringResource(R.string.training_effort_unset) else null,
    )
