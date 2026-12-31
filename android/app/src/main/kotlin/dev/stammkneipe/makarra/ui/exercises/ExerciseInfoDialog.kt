package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.stammkneipe.makarra.model.Exercise

/**
 * The read-only how-to page opened from an exercise name during training, picking or a program:
 * the same instructions, images and notes as the catalog detail, without the settings and edit
 * actions. A missing row shows the catalog's "not found" text; [loading] shows a spinner.
 */
@Composable
fun ExerciseInfoDialog(
    exercise: Exercise?,
    loading: Boolean,
    onDismiss: () -> Unit,
) {
    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            val state =
                when {
                    loading -> ExerciseDetailState.Loading
                    exercise != null -> ExerciseDetailState.Shown(exercise)
                    else -> ExerciseDetailState.Missing
                }
            ExerciseDetailScreen(state, onBack = onDismiss)
        }
    }
}
