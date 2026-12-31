package dev.stammkneipe.makarra.ui.exercises

import androidx.annotation.StringRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextDirection
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalBar
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.dashColors

@Composable
internal fun ExerciseSearchPanel(
    query: String,
    onQuery: (String) -> Unit,
) {
    Column(Modifier.padding(horizontal = Dash.pad, vertical = Dash.row)) {
        JournalPanel {
            ExerciseGymSelector()
            ExerciseSearchField(query, onQuery)
        }
    }
}

@Composable
internal fun ExerciseSearchField(
    query: String,
    onQuery: (String) -> Unit,
    @StringRes label: Int = R.string.catalog_search,
) {
    val focus = LocalFocusManager.current
    OutlinedTextField(
        value = query,
        onValueChange = onQuery,
        label = { Text(stringResource(label)) },
        leadingIcon = { Icon(painterResource(R.drawable.ic_search), contentDescription = null) },
        trailingIcon =
            if (query.isNotEmpty()) {
                {
                    IconButton(onClick = { onQuery("") }) {
                        Icon(painterResource(R.drawable.ic_close), stringResource(R.string.catalog_clear_search))
                    }
                }
            } else {
                null
            },
        singleLine = true,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
        keyboardActions = KeyboardActions(onSearch = { focus.clearFocus() }),
        shape = Dash.controlRadius,
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
internal fun CatalogMessage(
    message: String,
    error: Boolean,
) {
    Text(
        message,
        Modifier.semantics { liveRegion = LiveRegionMode.Polite },
        color = if (error) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurface,
        style = MaterialTheme.typography.bodyLarge,
    )
}

@Composable
internal fun CatalogLoading() {
    Row(
        Modifier.fillMaxWidth().padding(Dash.edge).semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dash.gap),
    ) {
        CircularProgressIndicator(Modifier.size(Dash.section))
        Text(stringResource(R.string.skeleton_loading), style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
internal fun CatalogHeading(
    title: String,
    caption: @Composable () -> Unit,
) {
    Row(
        Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Dash.gap),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
            Text(
                title,
                Modifier.semantics { heading() },
                style =
                    MaterialTheme.typography.headlineSmall.copy(
                        fontWeight = FontWeight.ExtraBold,
                        textDirection = TextDirection.Content,
                    ),
            )
            caption()
        }
        if (LocalDensity.current.fontScale < LARGE_CATALOG_TEXT) {
            Image(
                painterResource(R.drawable.share_plate_mark),
                contentDescription = null,
                modifier = Modifier.size(Dash.touchTarget),
            )
        }
    }
}

internal const val LARGE_CATALOG_TEXT = 1.3f

@Composable
internal fun CatalogForm(
    title: String,
    onBack: () -> Unit,
    canSave: Boolean,
    onSave: () -> Unit,
    content: @Composable () -> Unit,
) {
    Scaffold(
        topBar = {
            JournalBar(title, onBack) {
                if (LocalDensity.current.fontScale >= LARGE_CATALOG_TEXT) {
                    FilledIconButton(
                        onClick = onSave,
                        enabled = canSave,
                        modifier = Modifier.size(Dash.touchTarget),
                        colors = IconButtonDefaults.filledIconButtonColors(dashColors().kraftFill, Color.White),
                    ) {
                        Icon(
                            painterResource(R.drawable.ic_check),
                            contentDescription = stringResource(R.string.catalog_save),
                        )
                    }
                } else {
                    ProminentButton(
                        onClick = onSave,
                        enabled = canSave,
                        modifier = Modifier.heightIn(min = Dash.touchTarget),
                    ) { Text(stringResource(R.string.catalog_save)) }
                }
            }
        },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = Dash.edge, vertical = Dash.gap),
            verticalArrangement = Arrangement.spacedBy(Dash.pad),
        ) { content() }
    }
}
