package dev.stammkneipe.makarra.ui.exercises

import android.net.Uri
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextIndent
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.em
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.Exercise
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalBar
import dev.stammkneipe.makarra.ui.JournalLink
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.JournalTitle
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.kraftChipColors
import java.util.Locale

@Composable
fun ExerciseDetailScreen(
    state: ExerciseDetailState,
    onBack: () -> Unit,
    onEdit: ((Exercise) -> Unit)? = null,
    onSettings: ((Exercise) -> Unit)? = null,
) {
    Scaffold(
        topBar = {
            JournalBar(stringResource(R.string.catalog_title), onBack) {
                if (state is ExerciseDetailState.Shown && state.exercise.isOwn && onEdit != null) {
                    ProminentButton(
                        onClick = { onEdit(state.exercise) },
                        modifier = Modifier.heightIn(min = Dash.touchTarget),
                    ) { Text(stringResource(R.string.catalog_edit)) }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dash.edge, vertical = Dash.gap),
            verticalArrangement = Arrangement.spacedBy(Dash.pad),
        ) {
            when (state) {
                ExerciseDetailState.Loading -> CatalogLoading()
                ExerciseDetailState.Missing -> CatalogMessage(stringResource(R.string.catalog_missing), error = false)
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
    JournalPanel {
        CatalogHeading(exercise.displayName) { ExerciseCaption(exercise) }
        if (exercise.imageCount > 0) ExercisePositions(exercise)
        exercise.watchableVideo()?.let { VideoLink(it) }
    }
    if (onSettings != null) {
        Column {
            JournalLink(stringResource(R.string.catalog_settings)) { onSettings(exercise) }
            HorizontalDivider(color = dashColors().hairline)
        }
    }
    exercise.notes?.takeIf { it.isNotBlank() }?.let {
        Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) {
            JournalTitle(stringResource(R.string.catalog_notes))
            Text(it, style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content))
        }
    }
    Instructions(exercise)
}

@Composable
private fun VideoLink(video: String) {
    val uri = LocalUriHandler.current
    val host = remember(video) { Uri.parse(video).host?.takeIf(String::isNotBlank) }
    var failed by remember(video) { mutableStateOf(false) }
    ProminentButton(
        onClick = {
            try {
                uri.openUri(video)
                failed = false
            } catch (_: IllegalArgumentException) {
                failed = true
            }
        },
        modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
    ) {
        Icon(painterResource(R.drawable.ic_play), contentDescription = null)
        Column(Modifier.padding(start = Dash.row)) {
            Text(stringResource(R.string.catalog_video))
            if (host != null) {
                Text(
                    host,
                    style = MaterialTheme.typography.labelMedium.copy(textDirection = TextDirection.Ltr),
                )
            }
        }
    }
    if (failed) CatalogMessage(stringResource(R.string.catalog_error_unknown), error = true)
}

@Composable
private fun Instructions(exercise: Exercise) {
    val appLanguage = LocalConfiguration.current.locales[0].language
    val localized = exercise.displayInstructions
    val hasTranslated = appLanguage != "en" && localized.isNotEmpty() && localized != exercise.instructions
    var showEnglish by rememberSaveable(exercise.id) { mutableStateOf(false) }
    val steps = if (hasTranslated && !showEnglish) localized else exercise.instructions
    if (steps.isEmpty() && !hasTranslated) return
    JournalTitle(stringResource(R.string.catalog_steps))
    if (hasTranslated) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
            FilterChip(
                selected = !showEnglish,
                colors = kraftChipColors(),
                onClick = { showEnglish = false },
                label = { Text(languageName(appLanguage)) },
            )
            FilterChip(
                selected = showEnglish,
                colors = kraftChipColors(),
                onClick = { showEnglish = true },
                label = { Text("English") },
            )
        }
    }
    steps.forEachIndexed { index, step ->
        val number = (index + 1).toString()
        Text(
            buildAnnotatedString {
                withStyle(SpanStyle(color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)) {
                    append("$number. ")
                }
                append(step)
            },
            style =
                MaterialTheme.typography.bodyLarge.copy(
                    fontFeatureSettings = "tnum",
                    textDirection = TextDirection.Content,
                    textIndent = TextIndent(restLine = 1.25.em),
                ),
        )
    }
}

/** The video link when it is a web address; anything else (a blank or a bare path) offers no button. */
internal fun Exercise.watchableVideo(): String? {
    val url = videoUrl?.trim() ?: return null
    return url.takeIf { it.startsWith("https://") || it.startsWith("http://") }
}

/** A language's own name (Deutsch, Español, Українська, العربية); fallback to the code. */
private fun languageName(tag: String): String {
    val locale = Locale.forLanguageTag(tag)
    val name = locale.getDisplayLanguage(locale).ifBlank { tag }
    return name.replaceFirstChar { it.titlecase(locale) }
}
