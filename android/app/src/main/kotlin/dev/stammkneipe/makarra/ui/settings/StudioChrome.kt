package dev.stammkneipe.makarra.ui.settings

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.dashColors
import dev.stammkneipe.makarra.ui.exercises.BackButton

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
    onSave: (() -> Unit)? = null,
    content: @Composable (Modifier) -> Unit,
) {
    Scaffold(
        topBar = { TopAppBar(title = { Text(title) }, navigationIcon = { BackButton(onBack) }) },
        bottomBar = { SaveBar(onSave) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        content(Modifier.padding(padding))
    }
}

@Composable
private fun SaveBar(onSave: (() -> Unit)?) {
    if (onSave == null) return
    ProminentButton(
        onClick = onSave,
        modifier = Modifier.fillMaxWidth().heightIn(min = 48.dp).padding(12.dp),
    ) {
        Text(stringResource(R.string.settings_save))
    }
}
