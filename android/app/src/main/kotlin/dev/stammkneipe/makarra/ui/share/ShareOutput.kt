package dev.stammkneipe.makarra.ui.share

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

internal enum class ShareNotice(
    val title: Int,
    val message: Int,
) {
    Saved(R.string.share_saved_title, R.string.share_saved_text),
    SaveFailed(R.string.share_not_saved_title, R.string.share_not_saved_text),
    ShareFailed(R.string.share_share, R.string.share_failed),
    PhotoFailed(R.string.share_background, R.string.share_photo_failed),
}

/** The recipient can still be reading the cache file while the chooser covers the editor. */
@Stable
internal class ShareOutput(
    private val context: Context,
    private val fileName: String,
    private val scope: CoroutineScope,
) {
    var notice by mutableStateOf<ShareNotice?>(null)
    var busy by mutableStateOf(false)
        private set
    private var shared: File? = null

    fun clear() {
        shared?.delete()
        shared = null
    }

    fun save(bitmap: Bitmap) =
        export {
            val name = "makarra-${System.currentTimeMillis()}.png"
            val ok = withContext(Dispatchers.IO) { saveToGallery(context, bitmap, name) }
            notice = if (ok) ShareNotice.Saved else ShareNotice.SaveFailed
        }

    fun share(bitmap: Bitmap) =
        export {
            clear()
            shared = sharePng(context, bitmap, fileName)
            if (shared == null) notice = ShareNotice.ShareFailed
        }

    private fun export(action: suspend () -> Unit) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                action()
            } finally {
                busy = false
            }
        }
    }
}

@Composable
internal fun rememberShareOutput(fileName: String): ShareOutput {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val output = remember(context, fileName) { ShareOutput(context, fileName, scope) }
    DisposableEffect(output) { onDispose { output.clear() } }
    output.notice?.let { notice ->
        val dismiss = { output.notice = null }
        AlertDialog(
            onDismissRequest = dismiss,
            title = { Text(stringResource(notice.title)) },
            text = { Text(stringResource(notice.message)) },
            confirmButton = { TextButton(onClick = dismiss) { Text(stringResource(R.string.planning_ok)) } },
        )
    }
    return output
}
