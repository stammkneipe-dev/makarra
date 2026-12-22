package dev.stammkneipe.makarra.ui.share

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.toArgb
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.ui.LightColors
import dev.stammkneipe.makarra.ui.training.kg
import java.time.format.TextStyle
import java.util.Locale
import kotlin.math.max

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

private const val DARK_BACKGROUND = 0xFF121212.toInt()
private const val SCRIM_DARK = 0x8C000000.toInt()
private const val SCRIM_LIGHT = 0x8CFFFFFF.toInt()
private const val CAPTION = 30f
private const val VALUE = 64f
private const val LINE = 44f
private const val HEADLINE = 52f
private const val TIGHT = 4f
private const val ROW_GAP = 20f
private const val DOT = 36f
private const val DOT_STROKE = 4f
private const val DOT_GAP = 14f
private const val SHADOW_RADIUS = 6f
private const val SHADOW_Y = 2f
private const val FUTURE_ALPHA = 102
private const val CAPTION_ALPHA = 230
private const val PLATE_GAP = 0.3f
private const val WEIGHT_HEAVY = 800
private const val WEIGHT_SEMIBOLD = 600
private const val WEIGHT_BOLD = 700
private const val TONNE = 1000.0
private const val RGB_MASK = 0x00FFFFFF

/** Localized texts and the plate mark the canvas draws; read once per render from [Resources]. */
internal class ShareTexts(
    val res: Resources,
    val locale: Locale,
) {
    val plate: Bitmap? by lazy { BitmapFactory.decodeResource(res, R.drawable.share_plate_mark) }
    val appName: String get() = res.getString(R.string.app_name)
}

/**
 * The exported image at its pixel size, as iOS `ShareCanvas`: background, a scrim behind the stats on
 * photos, the stats block of [ShareOptions.style], and the corner lockup. The editor shows it scaled down.
 */
internal fun renderShare(
    background: ShareBackground,
    stats: WorkoutShareStats,
    options: ShareOptions,
    texts: ShareTexts,
): Bitmap {
    val format = options.format
    val bitmap = Bitmap.createBitmap(format.width, format.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    val layout = ShareLayout(format.width, format.height, options.edge, options.corner)
    drawBackground(canvas, background, format)
    if (background is ShareBackground.Photo) drawScrim(canvas, format, options)
    val frame = layout.statsFrame
    canvas.save()
    canvas.clipRect(frame)
    OverlayWriter(canvas, frame, options, texts).draw(stats)
    canvas.restore()
    drawLockup(canvas, layout, options, texts)
    return bitmap
}

private fun drawBackground(
    canvas: Canvas,
    background: ShareBackground,
    format: ShareFormat,
) {
    when (background) {
        is ShareBackground.Photo -> {
            val photo = background.bitmap
            // Fill: scale to cover, crop the overflow evenly.
            val scale = max(format.width.toFloat() / photo.width, format.height.toFloat() / photo.height)
            val width = format.width / scale
            val height = format.height / scale
            val left = ((photo.width - width) / 2).toInt()
            val top = ((photo.height - height) / 2).toInt()
            val source = Rect(left, top, left + width.toInt(), top + height.toInt())
            canvas.drawBitmap(photo, source, Rect(0, 0, format.width, format.height), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        ShareBackground.Paper -> canvas.drawColor(LightColors.background.toArgb())
        ShareBackground.Dark -> canvas.drawColor(DARK_BACKGROUND)
    }
}

/** A gradient from the stats edge to the middle, dark behind white text and light behind black. */
private fun drawScrim(
    canvas: Canvas,
    format: ShareFormat,
    options: ShareOptions,
) {
    val shade = if (options.tint == OverlayTint.White) SCRIM_DARK else SCRIM_LIGHT
    val clear = shade and RGB_MASK
    val half = format.height / 2f
    val (from, to) = if (options.edge == OverlayEdge.Top) 0f to half else format.height.toFloat() to half
    val paint = Paint().apply { shader = LinearGradient(0f, from, 0f, to, shade, clear, Shader.TileMode.CLAMP) }
    canvas.drawRect(0f, 0f, format.width.toFloat(), format.height.toFloat(), paint)
}

/** The grey plate and "Makarra" in the text colour on one line, at fixed export sizes. */
private fun drawLockup(
    canvas: Canvas,
    layout: ShareLayout,
    options: ShareOptions,
    texts: ShareTexts,
) {
    val frame = layout.lockupFrame
    val paint = wordPaint().apply { color = options.tint.argb }
    paint.setShadowLayer(SHADOW_RADIUS, 0f, SHADOW_Y, options.tint.shadow)
    val word = texts.appName
    val wordWidth = paint.measureText(word)
    val gap = WORD_SIZE * PLATE_GAP
    val total = layout.plateSize + gap + wordWidth
    val left = if (options.corner.isLeading) frame.left else frame.right - total
    val plateTop = frame.centerY() - layout.plateSize / 2
    texts.plate?.let { plate ->
        val target = RectF(left, plateTop, left + layout.plateSize, plateTop + layout.plateSize)
        canvas.drawBitmap(plate, null, target, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }
    val metrics = paint.fontMetrics
    val baseline = frame.centerY() - (metrics.ascent + metrics.descent) / 2
    canvas.drawText(word, left + layout.plateSize + gap, baseline, paint)
}

/**
 * Writes one style's lines into [frame], growing from the stats edge like iOS `StatsOverlay`: each line is
 * measured first, then the block is placed at the top or bottom of the frame.
 */
private class OverlayWriter(
    private val canvas: Canvas,
    private val frame: RectF,
    private val options: ShareOptions,
    private val texts: ShareTexts,
) {
    private val res = texts.res

    private sealed interface Block {
        val height: Float

        data class Text(
            val text: String,
            val paint: TextPaint,
            val gapAfter: Float,
        ) : Block {
            override val height: Float get() = paint.fontMetrics.let { it.descent - it.ascent } + gapAfter
        }

        data class Days(
            val week: WorkoutShareStats.Week,
            val paint: TextPaint,
        ) : Block {
            override val height: Float get() = paint.fontMetrics.let { it.descent - it.ascent } + DOT_GAP + DOT
        }
    }

    fun draw(stats: WorkoutShareStats) {
        val blocks =
            when (options.style) {
                ShareStyle.Minimal -> minimal(stats)
                ShareStyle.Exercises -> exercises(stats)
                ShareStyle.Record -> record(stats)
                ShareStyle.Week -> week(stats)
            }
        val total = blocks.sumOf { it.height.toDouble() }.toFloat()
        var top = if (options.edge == OverlayEdge.Top) frame.top else frame.bottom - total
        blocks.forEach { block ->
            when (block) {
                is Block.Text -> {
                    val shown = TextUtils.ellipsize(block.text, block.paint, frame.width(), TextUtils.TruncateAt.END)
                    canvas.drawText(shown.toString(), frame.left, top - block.paint.fontMetrics.ascent, block.paint)
                }
                is Block.Days -> drawDays(block, top)
            }
            top += block.height
        }
    }

    private fun minimal(stats: WorkoutShareStats): List<Block> {
        val featured = stats.featured(options.chosenExercise)
        val lines = mutableListOf<Block>()
        featured?.let {
            lines += Block.Text(it.name, paint(HEADLINE, WEIGHT_HEAVY), TIGHT)
            lines += Block.Text(set(it.best), paint(VALUE, WEIGHT_HEAVY), ROW_GAP)
        }
        val caption = paint(CAPTION, WEIGHT_SEMIBOLD, CAPTION_ALPHA)
        lines += Block.Text(shareDate(stats.date, texts.locale), caption, TIGHT)
        if (stats.volumeKg > 0) {
            lines += Block.Text(res.getString(R.string.share_moved, tonnes(stats.volumeKg)), caption, 0f)
        }
        return lines
    }

    private fun exercises(stats: WorkoutShareStats): List<Block> =
        stats.top.flatMapIndexed { index, exercise ->
            listOf(
                Block.Text(exercise.name, paint(LINE, WEIGHT_BOLD), 2f),
                Block.Text(
                    set(exercise.best),
                    paint(LINE, WEIGHT_SEMIBOLD, CAPTION_ALPHA),
                    if (index == stats.top.lastIndex) 0f else ROW_GAP,
                ),
            )
        }

    private fun record(stats: WorkoutShareStats): List<Block> {
        val headline =
            if (stats.records.any { it.bounded }) {
                res.getString(R.string.share_record_bounded, SHARE_HISTORY_LIMIT)
            } else {
                res.getString(R.string.share_record)
            }
        val shown = stats.records.take(SHARE_TOP_LIMIT)
        return listOf(Block.Text(headline, paint(HEADLINE, WEIGHT_HEAVY), ROW_GAP)) +
            shown.flatMapIndexed { index, record ->
                listOf(
                    Block.Text(record.name, paint(LINE, WEIGHT_BOLD), 2f),
                    Block.Text(
                        res.getString(R.string.share_record_previous, set(record.set), set(record.previous)),
                        paint(LINE, WEIGHT_SEMIBOLD, CAPTION_ALPHA),
                        if (index == shown.lastIndex) 0f else ROW_GAP,
                    ),
                )
            }
    }

    private fun week(stats: WorkoutShareStats): List<Block> {
        val week = stats.week ?: return emptyList()
        val label =
            if (week.current) {
                res.getString(R.string.share_this_week)
            } else {
                res.getString(R.string.share_in_week, week.isoWeek)
            }
        val headline =
            week.target?.let { res.getString(R.string.share_week_done_target, week.done, it, label) }
                ?: res.getString(R.string.share_week_done, week.done, label)
        return listOf(
            Block.Text(headline, paint(HEADLINE, WEIGHT_HEAVY), ROW_GAP),
            Block.Days(week, paint(CAPTION, WEIGHT_SEMIBOLD)),
        )
    }

    private fun drawDays(
        block: Block.Days,
        top: Float,
    ) {
        val slot = frame.width() / block.week.days.size
        val metrics = block.paint.fontMetrics
        val dot =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = options.tint.argb
                strokeWidth = DOT_STROKE
            }
        block.week.days.forEachIndexed { index, day ->
            val center = frame.left + slot * index + slot / 2
            val alpha = if (day.future) FUTURE_ALPHA else FULL_ALPHA
            val label = day.date.dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, texts.locale)
            val text = TextPaint(block.paint).apply { this.alpha = alpha }
            canvas.drawText(label, center - text.measureText(label) / 2, top - metrics.ascent, text)
            val cy = top + (metrics.descent - metrics.ascent) + DOT_GAP + DOT / 2
            dot.alpha = alpha
            dot.style = if (day.strength) Paint.Style.FILL else Paint.Style.STROKE
            canvas.drawCircle(center, cy, (DOT - DOT_STROKE) / 2, dot)
        }
    }

    private fun paint(
        size: Float,
        weight: Int,
        alpha: Int = FULL_ALPHA,
    ): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            typeface = Typeface.create(Typeface.DEFAULT, weight, false)
            color = options.tint.argb
            this.alpha = alpha
            setShadowLayer(SHADOW_RADIUS, 0f, SHADOW_Y, options.tint.shadow)
        }

    /** "30 kg × 10": the load first, as lifters say it. */
    private fun set(set: SetEntry): String = res.getString(R.string.stats_set, kg(set.weightKg, texts.locale), set.reps)

    /** "2.2 t": the weight moved in tonnes, one decimal. */
    private fun tonnes(kg: Double): String = String.format(texts.locale, "%.1f t", kg / TONNE)
}

private const val FULL_ALPHA = 255
