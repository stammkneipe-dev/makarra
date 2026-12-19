package dev.stammkneipe.makarra.ui.exercises

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise
import java.util.Locale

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
    onEdit: ((Exercise) -> Unit)? = null,
    onSettings: ((Exercise) -> Unit)? = null,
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
                        if (shown?.isOwn == true && onEdit != null) {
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
    onSettings: ((Exercise) -> Unit)?,
) {
    val appLanguage = LocalConfiguration.current.locales[0].language
    val localized = exercise.displayInstructions
    // Only the selected app language and English: show the toggle only when this exercise has
    // translated steps in the selected language; every other language stays hidden.
    val hasTranslated = appLanguage != "en" && localized.isNotEmpty() && localized != exercise.instructions
    var showEnglish by rememberSaveable(exercise.id) { mutableStateOf(false) }
    val steps = if (hasTranslated && !showEnglish) localized else exercise.instructions
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        for (index in 0 until exercise.imageCount) {
            ExerciseImage(exercise, index)
        }
        // iOS ExerciseDetailView order: video under the title block, then machine settings, the note, the steps.
        exercise.watchableVideo()?.let { video ->
            val uri = LocalUriHandler.current
            OutlinedButton(
                onClick = { uri.openUri(video) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.catalog_video)) }
        }
        if (onSettings != null) {
            OutlinedButton(
                onClick = { onSettings(exercise) },
                modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.catalog_settings)) }
        }
        exercise.notes?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
        if (hasTranslated) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = !showEnglish,
                    onClick = { showEnglish = false },
                    label = { Text(languageName(appLanguage)) },
                )
                FilterChip(
                    selected = showEnglish,
                    onClick = { showEnglish = true },
                    label = { Text("English") },
                )
            }
        }
        if (steps.isNotEmpty()) {
            Text(stringResource(R.string.catalog_steps), style = MaterialTheme.typography.titleMedium)
            steps.forEachIndexed { index, step ->
                Text("${index + 1}. $step", style = MaterialTheme.typography.bodyLarge)
            }
        }
    }
}

/** The video link when it is a web address; anything else (a blank or a bare path) offers no button. */
internal fun Exercise.watchableVideo(): String? {
    val url = videoUrl?.trim() ?: return null
    return url.takeIf { it.startsWith("https://") || it.startsWith("http://") }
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

/** A language's own name (Deutsch, Español, Українська, العربية); fallback to the code. */
private fun languageName(tag: String): String {
    val locale = Locale.forLanguageTag(tag)
    val name = locale.getDisplayLanguage(locale).ifBlank { tag }
    return name.replaceFirstChar { it.titlecase(locale) }
}
