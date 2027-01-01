package dev.stammkneipe.makarra.ui.share

import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import dev.stammkneipe.makarra.R
import kotlin.math.ceil
import kotlin.math.roundToInt

private const val EXPORT_WIDTH = 1080
private const val STORY_HEIGHT = 1920
private const val FEED_HEIGHT = 1350
private const val WHITE = 0xFFFFFFFF.toInt()
private const val BLACK = 0xFF000000.toInt()

/** A soft shadow in the opposite colour keeps text legible on busy photos (iOS `OverlayTint.shadow`). */
private const val WHITE_SHADOW = 0x73000000
private const val BLACK_SHADOW = 0x66FFFFFF

/** The stats overlays in swipe order, as iOS `ShareStyle` without Gold (PLAN.md section 2). */
enum class ShareStyle(
    val title: Int,
) {
    Minimal(R.string.share_style_minimal),
    Exercises(R.string.share_style_exercises),
    Record(R.string.share_style_record),
    Week(R.string.share_style_week),
    ;

    companion object {
        /** Minimal always works; a style without data is left out instead of showing "no record". */
        fun available(stats: WorkoutShareStats): List<ShareStyle> =
            entries.filter { style ->
                when (style) {
                    Minimal -> true
                    Exercises -> stats.top.isNotEmpty()
                    Record -> stats.records.isNotEmpty()
                    Week -> stats.week != null
                }
            }
    }
}

/** The exported size in pixels: Instagram story and feed, as iOS `ShareFormat`. */
enum class ShareFormat(
    val width: Int,
    val height: Int,
    val title: Int,
) {
    Story(EXPORT_WIDTH, STORY_HEIGHT, R.string.share_format_story),
    Feed(EXPORT_WIDTH, FEED_HEIGHT, R.string.share_format_feed),
}

/** What sits behind the overlay: the user's photo, or a plain background so sharing works without one. */
sealed interface ShareBackground {
    data class Photo(
        val bitmap: Bitmap,
    ) : ShareBackground

    data object Paper : ShareBackground

    data object Dark : ShareBackground

    /** The text colour that reads on a plain background; a photo keeps the user's choice. */
    val suggestedTint: OverlayTint?
        get() =
            when (this) {
                is Photo -> null
                Paper -> OverlayTint.Black
                Dark -> OverlayTint.White
            }
}

/** The colour of the overlay text. */
enum class OverlayTint(
    val argb: Int,
    val shadow: Int,
    val title: Int,
) {
    White(WHITE, WHITE_SHADOW, R.string.share_tint_white),
    Black(BLACK, BLACK_SHADOW, R.string.share_tint_black),
}

enum class OverlayEdge(
    val title: Int,
) {
    Top(R.string.share_edge_top),
    Bottom(R.string.share_edge_bottom),
}

enum class LockupCorner(
    val title: Int,
    val edge: OverlayEdge,
    val isLeading: Boolean,
) {
    TopLeading(R.string.share_corner_top_left, OverlayEdge.Top, true),
    TopTrailing(R.string.share_corner_top_right, OverlayEdge.Top, false),
    BottomLeading(R.string.share_corner_bottom_left, OverlayEdge.Bottom, true),
    BottomTrailing(R.string.share_corner_bottom_right, OverlayEdge.Bottom, false),
    ;

    companion object {
        /** The corner away from the stats: top left under bottom stats, bottom right under top stats. */
        fun default(stats: OverlayEdge): LockupCorner =
            when (stats) {
                OverlayEdge.Bottom -> TopLeading
                OverlayEdge.Top -> BottomTrailing
            }
    }
}

/**
 * Everything the user picks besides the photo. The corner follows the stats edge and Minimal's
 * exercise is the one with the most volume until the user picks one.
 */
data class ShareOptions(
    val style: ShareStyle = ShareStyle.Minimal,
    val format: ShareFormat = ShareFormat.Story,
    val tint: OverlayTint = OverlayTint.White,
    val edge: OverlayEdge = OverlayEdge.Bottom,
    val chosenCorner: LockupCorner? = null,
    /** [dev.stammkneipe.makarra.model.SessionExercise.id] of the exercise Minimal shows. */
    val chosenExercise: String? = null,
) {
    val corner: LockupCorner get() = chosenCorner ?: LockupCorner.default(edge)
}

/** The bold wordmark of the corner lockup; sized for the exported canvas. */
internal const val WORD_SIZE = 52f
private const val LOCKUP_WIDTH = 360f
private const val LAYOUT_GAP = 32f
private const val PLATE_FACTOR = 1.6f
private const val WEIGHT_BOLD = 700

internal fun wordPaint(): Paint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
        textSize = WORD_SIZE
        typeface = Typeface.create(Typeface.DEFAULT, WEIGHT_BOLD, false)
    }

/**
 * Where the stats block and the corner lockup sit, in pixels, as iOS `ShareLayout`. Both lie inside
 * [ShareSafeZone]; a lockup on the stats edge pushes the stats inward, so the two never overlap.
 */
internal class ShareLayout(
    val width: Int,
    val height: Int,
    val edge: OverlayEdge,
    val corner: LockupCorner,
) {
    val safeRect: RectF = ShareSafeZone.rect(width, height)

    /** The plate is 1.6 times the wordmark's cap height; smaller, its rings blur away. */
    val plateSize: Float
    val lockupHeight: Float

    init {
        val paint = wordPaint()
        val bounds = Rect()
        paint.getTextBounds("H", 0, 1, bounds)
        plateSize = (bounds.height() * PLATE_FACTOR).roundToInt().toFloat()
        val metrics = paint.fontMetrics
        lockupHeight = maxOf(plateSize, ceil(metrics.descent - metrics.ascent))
    }

    val lockupFrame: RectF
        get() {
            val left = if (corner.isLeading) safeRect.left else safeRect.right - LOCKUP_WIDTH
            val top = if (corner.edge == OverlayEdge.Top) safeRect.top else safeRect.bottom - lockupHeight
            return RectF(left, top, left + LOCKUP_WIDTH, top + lockupHeight)
        }

    /** The stats grow from their edge, at most half the canvas tall, inside the safe rect. */
    val statsFrame: RectF
        get() {
            val shift = if (corner.edge == edge) lockupHeight + LAYOUT_GAP else 0f
            val tall = minOf(safeRect.height() - shift, (height / 2f).roundToInt().toFloat()).coerceAtLeast(0f)
            val top = if (edge == OverlayEdge.Top) safeRect.top + shift else safeRect.bottom - shift - tall
            return RectF(safeRect.left, top, safeRect.right, top + tall)
        }
}
