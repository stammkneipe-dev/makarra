package dev.stammkneipe.makarra.ui.share

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.sizeIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.JournalPanel
import dev.stammkneipe.makarra.ui.planning.currentLocale
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.io.IOException

private const val SHARE_FOLDER = "shared"
private const val PNG_QUALITY = 100

@Composable
fun ShareCardPreview(
    session: StrengthSession,
    week: WeekStat?,
    title: String? = null,
    modifier: Modifier = Modifier,
) {
    val date = shareDate(session.performedOn, currentLocale())
    val headline = title?.takeIf { it.isNotBlank() }
    Box(modifier) {
        JournalPanel {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Dash.row),
            ) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Dash.unit)) {
                    Text(
                        headline ?: date,
                        Modifier.semantics { heading() },
                        style = MaterialTheme.typography.headlineMedium.copy(fontWeight = FontWeight.ExtraBold),
                    )
                    if (headline != null) Text(date, style = MaterialTheme.typography.bodyLarge)
                }
                Image(painterResource(R.drawable.share_plate_mark), null, Modifier.size(56.dp))
            }
            week?.let { WeekRing(it.strengthSessions) }
            if (session.exercises.isNotEmpty()) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
            session.exercises.forEach { exercise ->
                Text(
                    exercise.exerciseDisplayName,
                    style = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Content),
                )
            }
        }
    }
}

@Composable
private fun WeekRing(count: Int) {
    val label = stringResource(R.string.share_week, count)
    Row(
        Modifier.semantics(mergeDescendants = true) { contentDescription = label },
        horizontalArrangement = Arrangement.spacedBy(Dash.gap),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .sizeIn(minWidth = Dash.touchTarget, minHeight = Dash.touchTarget)
                .border(2.dp, MaterialTheme.colorScheme.primary, CircleShape)
                .padding(Dash.row),
            contentAlignment = Alignment.Center,
        ) {
            Text(count.toString(), style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        }
        Text(stringResource(R.string.share_this_week), style = MaterialTheme.typography.titleMedium)
    }
}

/**
 * "Teilen" after a workout and in its detail (#172) opens the photo editor, as iOS "Foto teilen" opens
 * `WorkoutShareEditor`. [week] and [title] are only for the static [ShareCardPreview]; the editor loads
 * the week itself.
 */
@Composable
fun ShareCard(
    session: StrengthSession,
    @Suppress("UnusedParameter") week: WeekStat?, // Kept so the live workout and history callers stay unchanged.
    @Suppress("UnusedParameter") title: String? = null, // Optional heading kept for existing callers.
    onDismiss: () -> Unit,
) {
    ShareEditor(session, onDismiss)
}

/** Encode off the main thread. A cancelled editor must not launch its chooser or keep a partial file. */
internal suspend fun sharePng(
    context: Context,
    bitmap: Bitmap,
    fileName: String,
): File? {
    val folder = File(context.cacheDir, SHARE_FOLDER).apply { mkdirs() }
    val target = File(folder, fileName)
    var sent = false
    return try {
        val written =
            withContext(Dispatchers.IO) {
                FileOutputStream(target).use { bitmap.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, it) }
            }
        if (written) {
            val uri = FileProvider.getUriForFile(context, context.packageName + ".files", target)
            val send =
                Intent(Intent.ACTION_SEND)
                    .setType("image/png")
                    .putExtra(Intent.EXTRA_STREAM, uri)
                    .putExtra(Intent.EXTRA_SUBJECT, context.getString(R.string.share_share))
                    .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            context.startActivity(Intent.createChooser(send, context.getString(R.string.share_share)))
            sent = true
        }
        target.takeIf { sent }
    } catch (ignored: ActivityNotFoundException) {
        null
    } catch (ignored: IllegalArgumentException) {
        null
    } catch (ignored: SecurityException) {
        null
    } catch (ignored: IOException) {
        null
    } finally {
        if (!sent) target.delete()
    }
}
