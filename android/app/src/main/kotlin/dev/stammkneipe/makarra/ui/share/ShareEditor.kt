package dev.stammkneipe.makarra.ui.share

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
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalResources
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.ui.MakarraTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private const val SHARE_FILE = "workout-share.png"

/** What "In Galerie sichern" answered; the dialog reads it once. */
internal enum class SaveResult { Saved, Failed }

/** The editor's state: the loaded stats, the user's options, the background and the files to delete. */
@Stable
private class EditorModel(
    session: StrengthSession,
) {
    var stats by mutableStateOf(WorkoutShareStats.of(session))
    var options by mutableStateOf(ShareOptions())
    var background by mutableStateOf<ShareBackground>(ShareBackground.Dark)

    /** Bumped on every background change, so a re-picked photo renders again. */
    var revision by mutableIntStateOf(0)
    var shared by mutableStateOf<File?>(null)
    var saved by mutableStateOf<SaveResult?>(null)

    fun showBackground(next: ShareBackground) {
        background = next
        revision++
        next.suggestedTint?.let { options = options.copy(tint = it) }
    }

    fun dropShared() {
        shared?.delete()
        shared = null
    }
}

/**
 * The full-screen photo editor (ADR-007), the Android twin of iOS `WorkoutShareEditor`: a photo from the
 * camera or the system Photo Picker, or a plain background; swipe through the styles; exercise, format,
 * text colour and logo corner on top; stats edge, "In Galerie sichern" and "Teilen" below. Nothing is
 * uploaded; the camera file and the shared PNG live in the cache until the editor closes. No Gold.
 */
@Composable
fun ShareEditor(
    session: StrengthSession,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val source = LocalShareSource.current
    val model = remember(session) { EditorModel(session) }
    LaunchedEffect(session, source) { source?.let { model.stats = it.load(session) } }
    val camera = remember { cameraTarget(context) }
    DisposableEffect(Unit) {
        onDispose {
            model.dropShared()
            camera.first.delete()
        }
    }
    val scope = rememberCoroutineScope()
    val texts = ShareTexts(LocalResources.current, LocalConfiguration.current.locales[0])
    val styles = ShareStyle.available(model.stats)
    if (model.options.style !in styles) model.options = model.options.copy(style = ShareStyle.Minimal)
    val rendered by produceState<Bitmap?>(null, model.options, model.stats, model.revision) {
        value = withContext(Dispatchers.Default) { renderShare(model.background, model.stats, model.options, texts) }
    }
    val sources = backgroundSources(model, camera.second)
    val close = {
        model.dropShared()
        onDismiss()
    }
    Dialog(onDismissRequest = close, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        // Controls float over the photo on black, whatever the app's appearance, as on iOS.
        MakarraTheme(darkTheme = true) {
            EditorScaffold(
                state = EditorState(model.stats, model.options, styles, rendered, model.background),
                preview = { style ->
                    val options = model.options.copy(style = style)
                    StylePreview(model.background, model.stats, options, texts, model.revision)
                },
                actions =
                    EditorActions(
                        change = { model.options = it },
                        close = close,
                        background = sources,
                        save = {
                            rendered?.let { bitmap ->
                                scope.launch {
                                    val name = galleryName()
                                    val ok = withContext(Dispatchers.IO) { saveToGallery(context, bitmap, name) }
                                    model.saved = if (ok) SaveResult.Saved else SaveResult.Failed
                                }
                            }
                        },
                        share = {
                            rendered?.let { bitmap ->
                                model.dropShared()
                                model.shared = sharePng(context, bitmap, SHARE_FILE)
                            }
                        },
                    ),
            )
            model.saved?.let { result -> SavedDialog(result) { model.saved = null } }
        }
    }
}

/** Camera (where the device has one), the system Photo Picker, and the two plain backgrounds. */
@Composable
private fun backgroundSources(
    model: EditorModel,
    cameraUri: Uri,
): BackgroundActions {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val load = { uri: Uri ->
        scope.launch {
            val photo = withContext(Dispatchers.IO) { decodePhoto(context, uri) }
            photo?.let { model.showBackground(ShareBackground.Photo(it)) }
        }
        Unit
    }
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { it?.let(load) }
    val takePicture =
        rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { taken -> if (taken) load(cameraUri) }
    return BackgroundActions(
        camera = if (hasCamera(context)) ({ takePicture.launch(cameraUri) }) else null,
        pick = { picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
        plain = model::showBackground,
    )
}

private fun hasCamera(context: Context): Boolean {
    val packages = context.packageManager
    return packages.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
}

private fun galleryName(): String = "makarra-" + System.currentTimeMillis() + ".png"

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
