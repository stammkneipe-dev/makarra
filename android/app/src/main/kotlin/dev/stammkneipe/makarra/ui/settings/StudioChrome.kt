package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.ApiFailure
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.exercises.BackButton
import dev.stammkneipe.makarra.ui.exercises.text
import dev.stammkneipe.makarra.ui.exercises.toCatalogFailure
import dev.stammkneipe.makarra.ui.planning.Call
import kotlinx.coroutines.launch

/** Checked box is kraftFill with a white mark, never Material green. */
@Composable
fun kraftCheckColors() =
    CheckboxDefaults.colors(
        checkedColor = dashColors().kraftFill,
        checkmarkColor = Color.White,
        uncheckedColor = MaterialTheme.colorScheme.onSurfaceVariant,
    )

@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
fun StudioScaffold(
    title: String,
    onBack: () -> Unit,
    onSave: (suspend () -> Call<*>)? = null,
    saveEnabled: Boolean = true,
    content: @Composable (Modifier) -> Unit,
) {
    Scaffold(
        modifier = Modifier.imePadding(),
        topBar = { TopAppBar(title = { Text(title) }, navigationIcon = { BackButton(onBack) }) },
        bottomBar = { if (onSave != null) SaveBar(saveEnabled, onSave, onBack) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        content(Modifier.padding(padding))
    }
}

@Composable
private fun SaveBar(
    enabled: Boolean,
    onSave: suspend () -> Call<*>,
    onBack: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    var saving by remember { mutableStateOf(false) }
    var failure by remember { mutableStateOf<ApiFailure?>(null) }
    Column(
        Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = Dash.edge, vertical = Dash.row),
        verticalArrangement = Arrangement.spacedBy(Dash.row),
    ) {
        failure?.let { StudioError(it) }
        ProminentButton(
            onClick = {
                saving = true
                failure = null
                scope.launch {
                    when (val result = onSave()) {
                        is Call.Ok -> onBack()
                        is Call.Err -> failure = result.failure
                    }
                    saving = false
                }
            },
            modifier = Modifier.fillMaxWidth().heightIn(min = Dash.touchTarget),
            enabled = enabled && !saving,
        ) {
            Text(stringResource(if (saving) R.string.gym_saving else R.string.settings_save))
        }
    }
}

@Composable
internal fun StudioError(failure: ApiFailure) {
    Text(
        failure.toCatalogFailure().text(),
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = MaterialTheme.colorScheme.error,
        style = MaterialTheme.typography.bodyMedium,
    )
}
