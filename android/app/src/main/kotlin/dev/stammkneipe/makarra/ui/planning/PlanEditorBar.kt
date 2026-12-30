package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.ProminentButton

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun PlanEditorBar(
    title: String,
    navigation: @Composable () -> Unit,
    action: @Composable () -> Unit = {},
) {
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(TopAppBarDefaults.windowInsets)
            .padding(start = Dash.unit, end = Dash.pad, top = Dash.row, bottom = Dash.row),
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        navigation()
        Text(
            title,
            Modifier.weight(1f).semantics { heading() },
            style = MaterialTheme.typography.titleLarge.copy(fontWeight = FontWeight.Bold),
        )
        action()
    }
}

@Composable
internal fun PlanSave(
    enabled: Boolean,
    onSave: () -> Unit,
    label: String = stringResource(R.string.planning_save),
) {
    ProminentButton(
        onClick = onSave,
        enabled = enabled,
        modifier = Modifier.heightIn(min = Dash.touchTarget),
    ) { Text(label) }
}

@Composable
internal fun PlanTitleField(
    value: String,
    onChange: (String) -> Unit,
    label: String = stringResource(R.string.planning_template_title),
) {
    JournalPanel {
        PlanMasthead {
            OutlinedTextField(
                value = value,
                onValueChange = onChange,
                label = { Text(label) },
                singleLine = true,
                textStyle =
                    MaterialTheme.typography.titleLarge.copy(
                        fontWeight = FontWeight.Bold,
                        textDirection = TextDirection.Content,
                    ),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}
