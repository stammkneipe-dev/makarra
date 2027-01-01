package dev.stammkneipe.makarra.ui.share

import android.graphics.Bitmap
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
import androidx.core.graphics.createBitmap
import androidx.core.graphics.withClip
import dev.stammkneipe.makarra.ui.Dark
import dev.stammkneipe.makarra.ui.Light
import java.time.format.TextStyle
import kotlin.math.max

private const val SCRIM_DARK = 0xA6000000.toInt()
private const val SCRIM_LIGHT = 0x99FFFFFF.toInt()
private const val FADE = 420f
private const val CAPTION = 40f
private const val DOT = 46f
private const val DOT_STROKE = 5f
private const val DOT_GAP = 20f
private const val FUTURE_ALPHA = 140
private const val FULL_ALPHA = 255
private const val PLATE_GAP = 0.3f
private const val PLATE_ALPHA = 22
private const val PLATE_OFFSET = 0.8f
private const val PLATE_ROWS = 3f
private const val RULE_WIDTH = 112f
private const val RULE_HEIGHT = 12f
private const val RULE_SPACE = 40f
private const val MIN_LABEL_SIZE = 38f
private const val RGB_MASK = 0x00FFFFFF

/** The preview and PNG are the same bitmap, including the Story safe zone. */
internal fun renderShare(
    background: ShareBackground,
    stats: WorkoutShareStats,
    options: ShareOptions,
    texts: ShareTexts,
): Bitmap {
    val format = options.format
    val bitmap = createBitmap(format.width, format.height)
    val canvas = Canvas(bitmap)
    val layout = ShareLayout(format.width, format.height, options.edge, options.corner)
    drawBackground(canvas, background, format)
    val overlay = Overlay(layout, options, texts)
    if (background.suggestedTint == options.tint) {
        overlay.drawPlate(canvas)
    } else if (options.corner.edge != options.edge) {
        overlay.shade(canvas, options.corner.edge, layout.lockupFrame)
    }
    overlay.draw(canvas, stats, shade = background.suggestedTint != options.tint)
    canvas.drawShareMark(layout, texts, options.tint.argb)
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
            val source = Rect(left, top, left + width.toInt().coerceAtLeast(1), top + height.toInt().coerceAtLeast(1))
            canvas.drawBitmap(photo, source, Rect(0, 0, format.width, format.height), Paint(Paint.FILTER_BITMAP_FLAG))
        }
        ShareBackground.Paper -> canvas.drawColor(Light.paper.toArgb())
        ShareBackground.Dark -> canvas.drawColor(Dark.paper.toArgb())
    }
}

/** Keep explicit left/right logo choices physical, even in RTL locales. */
internal fun Canvas.drawShareMark(
    layout: ShareLayout,
    texts: ShareTexts,
    color: Int,
) {
    val frame = layout.lockupFrame
    val paint = wordPaint().apply { this.color = color }
    val word = texts.appName
    val gap = WORD_SIZE * PLATE_GAP
    val total = layout.plateSize + gap + paint.measureText(word)
    val left = if (layout.corner.isLeading) frame.left else frame.right - total
    val plateTop = frame.centerY() - layout.plateSize / 2
    texts.plate?.let { plate ->
        val target = RectF(left, plateTop, left + layout.plateSize, plateTop + layout.plateSize)
        drawBitmap(plate, null, target, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    }
    val metrics = paint.fontMetrics
    val baseline = frame.centerY() - (metrics.ascent + metrics.descent) / 2
    drawText(word, left + layout.plateSize + gap, baseline, paint)
}

/** Fit translated labels before ellipsizing unusually long custom names. */
internal fun TextPaint.fit(
    label: String,
    width: Float,
): String {
    val measured = measureText(label)
    if (measured > width) textSize = max(minOf(MIN_LABEL_SIZE, textSize), textSize * width / measured)
    return TextUtils.ellipsize(label, this, width, TextUtils.TruncateAt.END).toString()
}

private class Overlay(
    private val layout: ShareLayout,
    private val options: ShareOptions,
    private val texts: ShareTexts,
) {
    private val frame = layout.statsFrame
    private val light = options.tint == OverlayTint.White
    private val accent = if (light) Dark.kraft.toArgb() else Light.kraftInk.toArgb()

    fun drawPlate(canvas: Canvas) {
        val plate = texts.plate ?: return
        val radius = layout.width / 2f
        val x = if (texts.rtl) layout.width * (1 - PLATE_OFFSET) else layout.width * PLATE_OFFSET
        val y = if (options.edge == OverlayEdge.Bottom) layout.height / PLATE_ROWS else layout.height * 2f / PLATE_ROWS
        val target = RectF(x - radius, y - radius, x + radius, y + radius)
        canvas.drawBitmap(plate, null, target, Paint(Paint.FILTER_BITMAP_FLAG).apply { alpha = PLATE_ALPHA })
    }

    /** Maintain contrast through the last line even on a white photo or inverted plain tint. */
    fun shade(
        canvas: Canvas,
        edge: OverlayEdge,
        bounds: RectF,
    ) {
        val color = if (light) SCRIM_DARK else SCRIM_LIGHT
        val from = if (edge == OverlayEdge.Top) bounds.bottom else bounds.top
        val to = if (edge == OverlayEdge.Top) from + FADE else from - FADE
        val paint =
            Paint().apply {
                shader = LinearGradient(0f, from, 0f, to, color, color and RGB_MASK, Shader.TileMode.CLAMP)
            }
        canvas.drawRect(0f, 0f, layout.width.toFloat(), layout.height.toFloat(), paint)
    }

    fun draw(
        canvas: Canvas,
        stats: WorkoutShareStats,
        shade: Boolean,
    ) {
        val lines =
            texts.lines(stats, options).map { line ->
                val paint = paint(line.type.size, line.type.weight)
                val label = paint.fit(line.text, frame.width())
                Label(label, paint, line.gapAfter)
            }
        val week = stats.week?.takeIf { options.style == ShareStyle.Week }
        val dayPaint = paint(CAPTION, ShareType.Exercise.weight)
        val daysHeight = if (week != null) dayPaint.fontSpacing + DOT_GAP + DOT else 0f
        val height = RULE_SPACE + lines.sumOf { it.height.toDouble() }.toFloat() + daysHeight
        val start = if (options.edge == OverlayEdge.Top) frame.top else frame.bottom - height
        val area = RectF(frame.left, start, frame.right, start + height)
        if (shade) shade(canvas, options.edge, area)
        canvas.withClip(frame) {
            val left = if (texts.rtl) frame.right - RULE_WIDTH else frame.left
            drawRect(left, start, left + RULE_WIDTH, start + RULE_HEIGHT, Paint().apply { color = accent })
            var y = start + RULE_SPACE
            lines.forEach { line ->
                val x = if (texts.rtl) frame.right - line.paint.measureText(line.text) else frame.left
                drawText(line.text, x, y - line.paint.ascent(), line.paint)
                y += line.height
            }
            week?.let { drawDays(this, it, y, dayPaint) }
        }
    }

    private fun drawDays(
        canvas: Canvas,
        week: WorkoutShareStats.Week,
        top: Float,
        labelPaint: TextPaint,
    ) {
        val slot = frame.width() / week.days.size
        val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = DOT_STROKE }
        val days = if (texts.rtl) week.days.asReversed() else week.days
        days.forEachIndexed { index, day ->
            val center = frame.left + slot * index + slot / 2
            val alpha = if (day.future) FUTURE_ALPHA else FULL_ALPHA
            val text = TextPaint(labelPaint).apply { this.alpha = alpha }
            val label = text.fit(day.date.dayOfWeek.getDisplayName(TextStyle.SHORT_STANDALONE, texts.locale), slot)
            canvas.drawText(label, center - text.measureText(label) / 2, top - text.ascent(), text)
            val cy = top + labelPaint.fontSpacing + DOT_GAP + DOT / 2
            dot.color = if (day.strength) accent else options.tint.argb
            dot.alpha = alpha
            dot.style = if (day.strength) Paint.Style.FILL else Paint.Style.STROKE
            canvas.drawCircle(center, cy, (DOT - DOT_STROKE) / 2, dot)
        }
    }

    private fun paint(
        size: Float,
        weight: Int,
    ): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            typeface = Typeface.create(Typeface.DEFAULT, weight, false)
            color = options.tint.argb
            textLocale = texts.locale
            fontFeatureSettings = "tnum"
        }

    private class Label(
        val text: String,
        val paint: TextPaint,
        val gapAfter: Float,
    ) {
        val height: Float = paint.descent() - paint.ascent() + gapAfter
    }
}
