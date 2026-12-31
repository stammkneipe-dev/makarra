package dev.stammkneipe.makarra.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun JournalHeader(
    title: String,
    subtitle: String? = null,
    actions: @Composable () -> Unit = { LocalProfileAccess.current?.invoke() },
) {
    Row(
        Modifier
            .fillMaxWidth()
            .windowInsetsPadding(TopAppBarDefaults.windowInsets)
            .heightIn(min = 72.dp)
            .padding(start = Dash.edge, end = Dash.pad, top = Dash.row, bottom = Dash.unit),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            Text(
                title,
                Modifier.fillMaxWidth().semantics { heading() },
                style =
                    MaterialTheme.typography.headlineLarge.copy(
                        fontWeight = FontWeight.ExtraBold,
                        fontSize = 36.sp,
                        lineHeight = 42.sp,
                        letterSpacing = if (LocalLayoutDirection.current == LayoutDirection.Rtl) 0.sp else (-1).sp,
                    ),
            )
            if (subtitle != null) {
                Text(
                    subtitle,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
        actions()
    }
}

/** Graphite stays dark on paper, including the contrast variants for labels and controls. */
@Composable
internal fun JournalPanel(content: @Composable ColumnScope.() -> Unit) {
    MakarraTheme(darkTheme = true) {
        Surface(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(Dash.section),
            color = MaterialTheme.colorScheme.surface,
        ) {
            Column(
                Modifier.padding(Dash.edge),
                verticalArrangement = Arrangement.spacedBy(Dash.pad),
                content = content,
            )
        }
    }
}
