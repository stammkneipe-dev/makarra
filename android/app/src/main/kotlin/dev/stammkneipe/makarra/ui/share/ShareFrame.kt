package dev.stammkneipe.makarra.ui.share

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.ProminentButton

private const val SAVE_WEIGHT = 1.3f
private const val LARGE_TEXT = 1.2f

@Composable
internal fun ShareDialog(
    close: () -> Unit,
    content: @Composable () -> Unit,
) {
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                content()
            }
        }
    }
}

/** Short windows can scroll the whole editor; the preview always keeps a useful size. */
@Composable
internal fun ShareFrame(
    header: @Composable (stacked: Boolean) -> Unit,
    preview: @Composable () -> Unit,
    footer: @Composable (stacked: Boolean) -> Unit,
) {
    BoxWithConstraints(Modifier.widthIn(max = 600.dp).fillMaxSize()) {
        val large = LocalDensity.current.fontScale >= LARGE_TEXT
        val stacked = maxWidth < 372.dp || large
        val short = maxHeight < if (stacked) 800.dp else 600.dp
        val scroll = if (short) Modifier.verticalScroll(rememberScrollState()) else Modifier
        Column(Modifier.fillMaxSize().then(scroll)) {
            header(stacked)
            val space = if (short) Modifier.height(340.dp) else Modifier.weight(1f)
            Box(
                space.fillMaxWidth().padding(horizontal = Dash.pad, vertical = Dash.row),
                contentAlignment = Alignment.Center,
            ) {
                preview()
            }
            footer(stacked)
        }
    }
}

@Composable
internal fun ShareHeader(
    title: String,
    close: () -> Unit,
    actions: @Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = Dash.row).heightIn(min = Dash.largeTarget),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        IconButton(onClick = close) {
            Icon(painterResource(R.drawable.ic_close), stringResource(R.string.share_close))
        }
        Text(
            title,
            Modifier.weight(1f).padding(horizontal = Dash.row).semantics { heading() },
            style = MaterialTheme.typography.headlineSmall.copy(fontWeight = FontWeight.ExtraBold),
        )
        actions()
    }
}

@Composable
internal fun SharePreview(
    bitmap: Bitmap?,
    format: ShareFormat,
    description: String,
    hint: String? = null,
) {
    Box(
        Modifier
            .aspectRatio(format.width.toFloat() / format.height)
            .clip(Dash.cardRadius)
            .border(1.dp, MaterialTheme.colorScheme.outlineVariant, Dash.cardRadius),
        contentAlignment = Alignment.Center,
    ) {
        if (bitmap == null) {
            val label = stringResource(R.string.skeleton_loading)
            CircularProgressIndicator(Modifier.semantics { contentDescription = label })
        } else {
            val image = Modifier.fillMaxSize().semantics { if (hint != null) stateDescription = hint }
            Image(bitmap.asImageBitmap(), description, image)
        }
    }
}

@Composable
internal fun ExportButtons(
    stacked: Boolean,
    enabled: Boolean,
    save: () -> Unit,
    share: () -> Unit,
) {
    Box(Modifier.fillMaxWidth().padding(horizontal = Dash.pad, vertical = Dash.gap)) {
        if (stacked) {
            Column(verticalArrangement = Arrangement.spacedBy(Dash.row)) {
                SaveButton(enabled, save, Modifier.fillMaxWidth())
                SendButton(enabled, share, Modifier.fillMaxWidth())
            }
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(Dash.row)) {
                SaveButton(enabled, save, Modifier.weight(SAVE_WEIGHT))
                SendButton(enabled, share, Modifier.weight(1f))
            }
        }
    }
}

@Composable
private fun SaveButton(
    enabled: Boolean,
    save: () -> Unit,
    modifier: Modifier,
) {
    OutlinedButton(
        onClick = save,
        enabled = enabled,
        modifier = modifier.heightIn(min = Dash.largeTarget),
        shape = MaterialTheme.shapes.medium,
    ) {
        Icon(painterResource(R.drawable.ic_save), contentDescription = null)
        Text(stringResource(R.string.share_save), Modifier.padding(start = Dash.row))
    }
}

@Composable
private fun SendButton(
    enabled: Boolean,
    share: () -> Unit,
    modifier: Modifier,
) {
    ProminentButton(share, modifier.heightIn(min = Dash.largeTarget), enabled) {
        Icon(painterResource(R.drawable.ic_share), contentDescription = null)
        Text(stringResource(R.string.share_share), Modifier.padding(start = Dash.row))
    }
}
