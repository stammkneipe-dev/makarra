package dev.stammkneipe.makarra.ui.share

import android.content.ActivityNotFoundException
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.StrengthSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val SHARE_FILE = "workout-share.png"

@Stable
private class EditorModel(
    session: StrengthSession,
) {
    var stats by mutableStateOf(WorkoutShareStats.of(session))
    var options by mutableStateOf(ShareOptions())
    var background by mutableStateOf<ShareBackground>(ShareBackground.Dark)
    var loadingPhoto by mutableStateOf(false)

    fun showBackground(next: ShareBackground) {
        background = next
        next.suggestedTint?.let { options = options.copy(tint = it) }
    }
}

@Composable
fun ShareEditor(
    session: StrengthSession,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val source = LocalShareSource.current
    val model = remember(session) { EditorModel(session) }
    LaunchedEffect(session, source) { source?.let { model.stats = it.load(session) } }
    val camera = remember(context) { cameraTarget(context) }
    DisposableEffect(camera) { onDispose { camera.first.delete() } }
    val output = rememberShareOutput(SHARE_FILE)
    val sources = backgroundSources(model, camera.second) { output.notice = ShareNotice.PhotoFailed }
    val close = {
        output.clear()
        onDismiss()
    }
    ShareDialog(close) {
        WorkoutEditor(model, sources, output, close)
    }
}

@Composable
private fun WorkoutEditor(
    model: EditorModel,
    sources: BackgroundActions,
    output: ShareOutput,
    close: () -> Unit,
) {
    val resources = LocalResources.current
    val locale = LocalConfiguration.current.locales[0]
    val texts = remember(resources, locale) { ShareTexts(resources, locale) }
    val stats = model.stats
    val background = model.background
    val options = model.options
    val styles = ShareStyle.available(stats)
    val rendered = renderPreview(background, stats, options, texts).takeUnless { model.loadingPhoto }
    EditorScaffold(
        state = EditorState(stats, options, styles, rendered.takeUnless { output.busy }, background),
        preview = { style ->
            val choice = options.copy(style = style)
            val bitmap = if (style == options.style) rendered else renderPreview(background, stats, choice, texts)
            val label = stringResource(R.string.share_preview, stringResource(style.title))
            val hint = if (styles.size > 1) stringResource(R.string.share_preview_hint) else null
            SharePreview(bitmap, options.format, "$label. ${texts.description(stats, choice)}", hint)
        },
        actions =
            EditorActions(
                change = { model.options = it },
                close = close,
                background = sources,
                save = { rendered?.let(output::save) },
                share = { rendered?.let(output::share) },
            ),
    )
}

/** A new request starts empty. Never enable export with the preceding photo or options. */
@Composable
private fun renderPreview(
    background: ShareBackground,
    stats: WorkoutShareStats,
    options: ShareOptions,
    texts: ShareTexts,
): Bitmap? =
    key(background, stats, options, texts) {
        produceState<Bitmap?>(null) {
            value = withContext(Dispatchers.Default) { renderShare(background, stats, options, texts) }
        }.value
    }

@Composable
private fun backgroundSources(
    model: EditorModel,
    cameraUri: Uri,
    failed: () -> Unit,
): BackgroundActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var decoding by remember { mutableStateOf<Job?>(null) }
    val load = { uri: Uri ->
        decoding?.cancel()
        model.loadingPhoto = true
        decoding =
            scope.launch {
                val photo = withContext(Dispatchers.IO) { decodePhoto(context, uri) }
                model.loadingPhoto = false
                if (photo != null) model.showBackground(ShareBackground.Photo(photo)) else failed()
            }
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(load) }
    val camera =
        rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken -> if (taken) load(cameraUri) }
    return BackgroundActions(
        camera = if (hasCamera(context)) ({ launchPhoto(failed) { camera.launch(cameraUri) } }) else null,
        pick = {
            val request = PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
            launchPhoto(failed) { picker.launch(request) }
        },
        plain = {
            decoding?.cancel()
            model.loadingPhoto = false
            model.showBackground(it)
        },
    )
}

private fun launchPhoto(
    failed: () -> Unit,
    launch: () -> Unit,
) {
    try {
        launch()
    } catch (ignored: ActivityNotFoundException) {
        failed()
    } catch (ignored: SecurityException) {
        failed()
    }
}

private fun hasCamera(context: Context): Boolean {
    val packages = context.packageManager
    return packages.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
}

/** What the editor shows; [rendered] is the export of the current options, null while it renders. */
internal class EditorState(
    val stats: WorkoutShareStats,
    val options: ShareOptions,
    val styles: List<ShareStyle>,
    val rendered: Bitmap?,
    /** The plain background in use marks its menu entry; a photo marks none. */
    val background: ShareBackground = ShareBackground.Dark,
)

/** Where the photo comes from. [camera] is null where the device has none, as iOS hides "Kamera". */
internal class BackgroundActions(
    val camera: (() -> Unit)?,
    val pick: () -> Unit,
    val plain: (ShareBackground) -> Unit,
)

/** Every control of the editor. */
internal class EditorActions(
    val change: (ShareOptions) -> Unit,
    val close: () -> Unit,
    val background: BackgroundActions,
    val save: () -> Unit,
    val share: () -> Unit,
)
