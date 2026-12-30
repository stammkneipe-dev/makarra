package dev.stammkneipe.makarra.ui.planning

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.text.style.TextOverflow
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.DashCard

private const val LARGE_PLAN_FONT = 1.4f

@Composable
internal fun PlanHeading(
    title: String,
    modifier: Modifier = Modifier,
) {
    Text(
        title,
        modifier.semantics { heading() },
        style =
            MaterialTheme.typography.headlineMedium.copy(
                fontWeight = FontWeight.ExtraBold,
                textDirection = TextDirection.Content,
            ),
    )
}

@Composable
internal fun PlanMasthead(content: @Composable ColumnScope.() -> Unit) {
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(Dash.row),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dash.unit), content = content)
        if (LocalDensity.current.fontScale < LARGE_PLAN_FONT) {
            Image(
                painterResource(R.drawable.share_plate_mark),
                contentDescription = null,
                modifier = Modifier.size(Dash.largeTarget),
            )
        }
    }
}

@Composable
internal fun PlanCaption(
    text: String,
    maxLines: Int = Int.MAX_VALUE,
) {
    Text(
        text,
        style = MaterialTheme.typography.bodyMedium.copy(fontFeatureSettings = "tnum"),
        maxLines = maxLines,
        overflow = TextOverflow.Ellipsis,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
internal fun PlanLink(
    title: String,
    detail: String,
    onClick: () -> Unit,
    supporting: @Composable () -> Unit = {},
) {
    DashCard(onClick = onClick) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Dash.row),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
                Text(title, style = MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Content))
                if (detail.isNotEmpty()) PlanCaption(detail, maxLines = 2)
                supporting()
            }
            Icon(
                painterResource(R.drawable.ic_chevron_right),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}
