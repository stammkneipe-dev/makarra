package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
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
            when {
                loading ->
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator()
                    }
                exercise != null ->
                    ExerciseDetailScreen(
                        state = ExerciseDetailState.Shown(exercise),
                        onBack = onDismiss,
                    )
                else ->
                    ExerciseDetailScreen(
                        state = ExerciseDetailState.Missing,
                        onBack = onDismiss,
                    )
            }
        }
    }
}
