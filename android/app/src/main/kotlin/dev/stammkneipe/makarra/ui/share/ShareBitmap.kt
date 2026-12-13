package dev.stammkneipe.makarra.ui.share

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.StrengthSession
import dev.stammkneipe.makarra.model.WeekStat
import dev.stammkneipe.makarra.ui.LightColors
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.format.DateTimeParseException
import java.util.Locale

private const val CANVAS_WIDTH = 1080
private const val PADDING = 96f
private const val TITLE_SIZE = 72f
private const val DATE_SIZE = 44f
private const val EXERCISE_SIZE = 52f
private const val WEEK_SIZE = 64f
private const val RING_RADIUS = 86f
private const val RING_STROKE = 10f
private const val LINE_GAP = 36f
private const val MAX_HEIGHT = 8192
private const val HEADER_MAX_LINES = 3

/**
 * The static share image of a finished strength session (#172, PLAN.md phase 10): paper background,
 * ink text, the week's strength count in kraft inside a ring. [week] null draws no ring and no count
 * at all — never a 0/0. A session without exercises shows the headline and the date only.
 */
fun shareBitmap(
    session: StrengthSession,
    week: WeekStat?,
): androidx.compose.ui.graphics.ImageBitmap = shareBitmap(session, week, title = null, locale = Locale.getDefault())

internal fun shareBitmap(
    session: StrengthSession,
    week: WeekStat?,
    title: String?,
    locale: Locale,
): androidx.compose.ui.graphics.ImageBitmap {
    val exercises = session.exercises.map { it.exerciseDisplayName }
    val inkColor = LightColors.onBackground.toArgb()
    val headline = title?.takeIf { it.isNotBlank() }
    val maxWidth = CANVAS_WIDTH - 2 * PADDING
    val headerWidth = maxWidth - if (week == null) 0f else 2 * RING_RADIUS + LINE_GAP
    val heading =
        textLayout(
            headline ?: shareDate(session.performedOn, locale),
            textPaint(inkColor, TITLE_SIZE, bold = true),
            headerWidth,
        )
    val date =
        headline?.let {
            textLayout(
                shareDate(session.performedOn, locale),
                textPaint(inkColor, DATE_SIZE, bold = false),
                headerWidth,
            )
        }
    val dateTop = PADDING + heading.height + LINE_GAP
    val headerBottom = if (date == null) PADDING + heading.height else dateTop + date.height
    val ringBottom = if (week == null) PADDING else PADDING + 2 * RING_RADIUS
    val listTop = maxOf(headerBottom, ringBottom) + 2 * LINE_GAP
    val height =
        (listTop + exercises.size * (EXERCISE_SIZE + LINE_GAP) + PADDING)
            .toInt()
            .coerceAtMost(MAX_HEIGHT)
    val bitmap = Bitmap.createBitmap(CANVAS_WIDTH, height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(LightColors.background.toArgb())

    drawLayout(canvas, heading, PADDING, PADDING)
    if (date != null) drawLayout(canvas, date, PADDING, dateTop)
    week?.let { drawWeek(canvas, it.strengthSessions) }

    val body = textPaint(inkColor, EXERCISE_SIZE, bold = false)
    exercises.forEachIndexed { index, name ->
        val y = listTop + index * (EXERCISE_SIZE + LINE_GAP) + EXERCISE_SIZE
        if (y < height) drawLine(canvas, body, ellipsize(name, body, maxWidth), PADDING, y)
    }
    return bitmap.asImageBitmap()
}

private fun textLayout(
    text: String,
    paint: Paint,
    width: Float,
): StaticLayout =
    StaticLayout.Builder
        .obtain(text, 0, text.length, TextPaint(paint), width.toInt())
        .setIncludePad(false)
        .setMaxLines(HEADER_MAX_LINES)
        .setEllipsize(TextUtils.TruncateAt.END)
        .build()

private fun drawLayout(
    canvas: Canvas,
    layout: StaticLayout,
    x: Float,
    y: Float,
) {
    canvas.save()
    canvas.translate(x, y)
    layout.draw(canvas)
    canvas.restore()
}

/** The week's count: kraft number, kraft ring around it. Only called for a non-null week. */
private fun drawWeek(
    canvas: Canvas,
    count: Int,
) {
    val kraft = LightColors.primary.toArgb()
    val centerX = CANVAS_WIDTH - PADDING - RING_RADIUS
    val centerY = PADDING + RING_RADIUS
    val ring =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = kraft
            style = Paint.Style.STROKE
            strokeWidth = RING_STROKE
        }
    canvas.drawCircle(centerX, centerY, RING_RADIUS, ring)
    val text =
        Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = kraft
            textSize = WEEK_SIZE
            typeface = Typeface.DEFAULT_BOLD
            textAlign = Paint.Align.CENTER
        }
    val label = count.toString()
    val baseline = centerY - (text.descent() + text.ascent()) / 2
    canvas.drawText(label, centerX, baseline, text)
}

private fun textPaint(
    color: Int,
    size: Float,
    bold: Boolean,
): Paint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = size
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
    }

private fun drawLine(
    canvas: Canvas,
    paint: Paint,
    text: String,
    x: Float,
    baseline: Float,
) {
    canvas.drawText(text, x, baseline, paint)
}

private fun ellipsize(
    text: String,
    paint: Paint,
    maxWidth: Float,
): String {
    if (paint.measureText(text) <= maxWidth) return text
    val ellipsis = "…"
    var end = text.length
    while (end > 0 && paint.measureText(text.substring(0, end) + ellipsis) > maxWidth) end--
    return if (end == 0) ellipsis else text.substring(0, end) + ellipsis
}

/** `Mittwoch, 9. Dezember 2026`, absolute because the image outlives the day it was made. */
internal fun shareDate(
    date: CalendarDate,
    locale: Locale,
): String =
    try {
        LocalDate.parse(date.iso).format(DateTimeFormatter.ofPattern("EEEE, d. MMMM yyyy", locale))
    } catch (ignored: DateTimeParseException) {
        date.iso
    }
