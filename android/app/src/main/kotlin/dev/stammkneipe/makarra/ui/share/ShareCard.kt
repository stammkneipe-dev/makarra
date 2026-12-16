package dev.stammkneipe.makarra.ui.share

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.planning.currentLocale
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

private val RING_SIZE = 72.dp
private const val SHARE_FOLDER = "shared"
private const val SHARE_FILE = "workout-share.png"

/**
 * The card as the share image shows it (#172): paper background, ink headline and date, one line per
 * exercise, and — only when [week] is non-null — the week's strength count in kraft inside a ring.
 * A null week draws no ring and no count, never a 0/0.
 */
@Composable
fun ShareCardPreview(
    session: StrengthSession,
    week: WeekStat?,
    title: String? = null,
    modifier: Modifier = Modifier,
) {
    val headline = title?.takeIf { it.isNotBlank() }
    Row(
        modifier.fillMaxWidth().padding(24.dp),
        verticalAlignment = Alignment.Top,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                headline ?: shareDate(session.performedOn, currentLocale()),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onBackground,
            )
            if (headline != null) {
                Text(
                    shareDate(session.performedOn, currentLocale()),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            session.exercises.forEach { exercise ->
                Text(
                    exercise.exerciseDisplayName,
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onBackground,
                )
            }
        }
        week?.let { WeekRing(it.strengthSessions) }
    }
}

@Composable
private fun WeekRing(count: Int) {
    val label = stringResource(R.string.share_week, count)
    Box(
        Modifier
            .size(RING_SIZE)
            .border(3.dp, MaterialTheme.colorScheme.primary, CircleShape)
            .semantics { contentDescription = label },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            count.toString(),
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
        )
    }
}

/**
 * The share dialog (#172): preview, then "Teilen" sends the rendered PNG through the system sheet
 * (`ACTION_SEND`, `image/png`). The file lives in the cache and is deleted when the dialog closes.
 */
@Composable
fun ShareCard(
    session: StrengthSession,
    week: WeekStat?,
    title: String? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val locale = currentLocale()
    var file by remember { mutableStateOf<File?>(null) }
    val ownedFile = file
    DisposableEffect(ownedFile) {
        onDispose { ownedFile?.delete() }
    }
    val close = {
        file?.delete()
        file = null
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.share_share)) },
        text = { ShareCardPreview(session, week, title) },
        confirmButton = {
            ProminentButton(
                onClick = { file = sendShare(context, session, week, title, locale) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.share_share)) }
        },
        dismissButton = {
            TextButton(onClick = close, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.tracking_cancel))
            }
        },
    )
}

/** Renders [session], writes the PNG to the cache, and opens the share sheet. Null when nothing was sent. */
private fun sendShare(
    context: Context,
    session: StrengthSession,
    week: WeekStat?,
    title: String?,
    locale: java.util.Locale,
): File? = sharePng(context, shareBitmap(session, week, title, locale).asAndroidBitmap(), SHARE_FILE)

/**
 * Writes [bitmap] as a PNG to the cache under [fileName] and opens the system share sheet for it.
 * The returned file belongs to the caller, who deletes it when the sheet or dialog closes.
 */
internal fun sharePng(
    context: Context,
    bitmap: Bitmap,
    fileName: String,
): File? {
    val target = shareFile(context, bitmap, fileName)
    return target?.let { png ->
        try {
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", png)
            val send =
                Intent(Intent.ACTION_SEND)
                    .setType("image/png")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.share_share))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(send, context.getString(R.string.share_share)))
            png
        } catch (ignored: ActivityNotFoundException) {
            png.delete()
            null
        } catch (ignored: IllegalArgumentException) {
            png.delete()
            null
        }
    }
}

/** The PNG in `cache/shared/`; the caller deletes it when the sheet or dialog closes. */
private fun shareFile(
    context: Context,
    bitmap: Bitmap,
    fileName: String,
): File? {
    val folder = File(context.cacheDir, SHARE_FOLDER).apply { mkdirs() }
    val target = File(folder, fileName)
    return try {
        FileOutputStream(target).use { out -> bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, out) }
        target
    } catch (ignored: IOException) {
        target.delete()
        null
    }
}

private const val PNG_QUALITY = 100
