package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise

private const val IMAGE_ASPECT = 4f / 3f

/**
 * #154 step 3: [Exercise.displayInstructions] and the images `0 until imageCount` from [Exercise.imageUrl]. An image
 * that fails to load leaves its box empty.
 */
@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun ExerciseDetailScreen(
    state: ExerciseDetailState,
    onBack: () -> Unit,
    onEdit: (Exercise) -> Unit,
    onSettings: (Exercise) -> Unit,
) {
    val shown =
        when (state) {
            is ExerciseDetailState.Shown -> state.exercise
            ExerciseDetailState.Loading, ExerciseDetailState.Missing -> null
        }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    FlowRow(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        itemVerticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(shown?.displayName.orEmpty())
                        if (shown?.isOwn == true) {
                            TextButton(onClick = { onEdit(shown) }) { Text(stringResource(R.string.catalog_edit)) }
                        }
                    }
                },
                navigationIcon = { BackButton(onBack) },
            )
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (state) {
                ExerciseDetailState.Loading -> Unit
                ExerciseDetailState.Missing ->
                    Text(stringResource(R.string.catalog_missing), Modifier.padding(16.dp))
                is ExerciseDetailState.Shown -> Detail(state.exercise, onSettings)
            }
        }
    }
}

@Composable
private fun Detail(
    exercise: Exercise,
    onSettings: (Exercise) -> Unit,
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for (index in 0 until exercise.imageCount) {
            ExerciseImage(exercise, index)
        }
        if (exercise.displayInstructions.isNotEmpty()) {
            Text(stringResource(R.string.catalog_steps), style = MaterialTheme.typography.titleMedium)
            exercise.displayInstructions.forEachIndexed { index, step ->
                Text("${index + 1}. $step", style = MaterialTheme.typography.bodyLarge)
            }
        }
        exercise.notes?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        OutlinedButton(
            onClick = { onSettings(exercise) },
            modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
        ) { Text(stringResource(R.string.catalog_settings)) }
    }
}

@Composable
private fun ExerciseImage(
    exercise: Exercise,
    index: Int,
) {
    Box(
        Modifier
            .fillMaxWidth()
            .aspectRatio(IMAGE_ASPECT)
            .background(MaterialTheme.colorScheme.surfaceVariant),
    ) {
        AsyncImage(
            model = exercise.imageUrl(index),
            contentDescription = stringResource(R.string.catalog_image, index + 1, exercise.imageCount),
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
        )
    }
}
