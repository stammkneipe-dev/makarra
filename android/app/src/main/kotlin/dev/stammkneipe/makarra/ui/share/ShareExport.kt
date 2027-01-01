package dev.stammkneipe.makarra.ui.share

import android.content.ContentResolver
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.ImageDecoder
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import androidx.core.content.FileProvider
import java.io.File
import java.io.IOException
import kotlin.math.max
import kotlin.math.roundToInt

private const val CAMERA_FILE = "camera.jpg"
private const val SHARED_FOLDER = "shared"
private const val GALLERY_FOLDER = "Makarra"
private const val PNG_FULL = 100

/** Camera photos are large; twice the story height is plenty and keeps rendering quick (iOS `prepared`). */
internal val PHOTO_LONGEST = 2 * ShareFormat.Story.height

/**
 * Reads the picked or captured photo, scaled down to [PHOTO_LONGEST] on its longest side, in software
 * memory so the share canvas can draw it. Null when the file is gone or not an image.
 */
internal fun decodePhoto(
    context: Context,
    uri: Uri,
): Bitmap? =
    try {
        ImageDecoder.decodeBitmap(ImageDecoder.createSource(context.contentResolver, uri)) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val longest = max(info.size.width, info.size.height)
            if (longest > PHOTO_LONGEST) {
                val factor = PHOTO_LONGEST.toFloat() / longest
                decoder.setTargetSize((info.size.width * factor).roundToInt(), (info.size.height * factor).roundToInt())
            }
        }
    } catch (ignored: IOException) {
        null
    } catch (ignored: SecurityException) {
        null
    } catch (ignored: IllegalArgumentException) {
        null
    }

/**
 * Where the camera app writes its photo: `cache/shared/camera.jpg` behind the app's FileProvider, so the
 * app needs no camera or storage permission. The file is deleted when the editor closes.
 */
internal fun cameraTarget(context: Context): Pair<File, Uri> {
    val folder = File(context.cacheDir, SHARED_FOLDER).apply { mkdirs() }
    val file = File(folder, CAMERA_FILE)
    return file to FileProvider.getUriForFile(context, context.packageName + ".files", file)
}

/**
 * "In Galerie sichern": adds the PNG to `Pictures/Makarra` through MediaStore. An app may add its own
 * images there without any storage permission (API 29+), and it reads nothing back.
 */
internal fun saveToGallery(
    context: Context,
    bitmap: Bitmap,
    name: String,
): Boolean {
    val resolver = context.contentResolver
    val values =
        ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            put(MediaStore.Images.Media.RELATIVE_PATH, Environment.DIRECTORY_PICTURES + "/" + GALLERY_FOLDER)
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
    return try {
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
        resolver.publish(uri, bitmap)
    } catch (ignored: IOException) {
        false
    } catch (ignored: SecurityException) {
        false
    } catch (ignored: IllegalArgumentException) {
        false
    }
}

private fun ContentResolver.publish(
    uri: Uri,
    bitmap: Bitmap,
): Boolean {
    var published = false
    try {
        val written = openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, PNG_FULL, it) }
        if (written == true) {
            val ready = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
            published = update(uri, ready, null, null) > 0
        }
        return published
    } finally {
        if (!published) delete(uri, null, null)
    }
}
