package dev.stammkneipe.makarra.ui.share

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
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
import java.time.format.FormatStyle
import java.util.Locale
import kotlin.math.ceil

private const val CANVAS_WIDTH = 1080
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
 * Instagram story chrome (#294): the share of the canvas the story header, caption field and
 * reply bar cover — the same fractions as iOS `ShareSafeZone`. Text and the week ring stay
 * inside this rect; the paper background stays full-bleed.
 */
internal object ShareSafeZone {
    const val TOP_FRACTION = 0.11f
    const val BOTTOM_FRACTION = 0.13f
    const val SIDE_FRACTION = 0.05f

    fun rect(
        width: Int,
        height: Int,
    ): RectF {
        val side = width * SIDE_FRACTION
        val top = height * TOP_FRACTION
        return RectF(side, top, width - side, height * (1f - BOTTOM_FRACTION))
    }
}

/** One exercise line in canvas pixels: the drawn (ellipsized) text, its bounds and its baseline. */
internal data class ShareExerciseLine(
    val text: String,
    val rect: RectF,
    val baseline: Float,
)

/** The drawn elements and their bounds, in canvas pixels. */
internal data class ShareFrames(
    val heading: StaticLayout,
    val headingRect: RectF,
    val date: StaticLayout?,
    val dateRect: RectF?,
    val ringRect: RectF?,
    val exercises: List<ShareExerciseLine>,
)

/**
 * Where every element sits on the share canvas, in pixels. Every rect lies inside [safeRect];
 * a list that hits [MAX_HEIGHT] is truncated here instead of spilling into the bottom zone.
 */
internal class ShareImageLayout(
    val canvasWidth: Int,
    val canvasHeight: Int,
    val safeRect: RectF,
    val frames: ShareFrames,
) {
    val heading: StaticLayout get() = frames.heading
    val headingRect: RectF get() = frames.headingRect
    val date: StaticLayout? get() = frames.date
    val dateRect: RectF? get() = frames.dateRect
    val ringRect: RectF? get() = frames.ringRect
    val exercises: List<ShareExerciseLine> get() = frames.exercises
}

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
    val sessions = week?.strengthSessions
    val layout = shareLayout(session, week, title, locale)
    val inkColor = LightColors.onBackground.toArgb()
    val bitmap = Bitmap.createBitmap(layout.canvasWidth, layout.canvasHeight, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(LightColors.background.toArgb())

    drawLayout(canvas, layout.heading, layout.safeRect.left, layout.safeRect.top)
    layout.date?.let { drawLayout(canvas, it, layout.safeRect.left, layout.headingRect.bottom + LINE_GAP) }
    val ring = layout.ringRect
    if (ring != null && sessions != null) drawWeek(canvas, sessions, ring)

    val body = textPaint(inkColor, EXERCISE_SIZE, bold = false)
    layout.exercises.forEach { line -> canvas.drawText(line.text, layout.safeRect.left, line.baseline, body) }
    return bitmap.asImageBitmap()
}

internal fun shareLayout(
    session: StrengthSession,
    week: WeekStat?,
    title: String?,
    locale: Locale,
): ShareImageLayout {
    val names = session.exercises.map { it.exerciseDisplayName }
    val inkColor = LightColors.onBackground.toArgb()
    val headline = title?.takeIf { it.isNotBlank() }
    val sideInset = CANVAS_WIDTH * ShareSafeZone.SIDE_FRACTION
    val maxWidth = CANVAS_WIDTH - 2 * sideInset
    val ringOuter = RING_RADIUS + RING_STROKE / 2
    val headerWidth = maxWidth - if (week == null) 0f else 2 * ringOuter + LINE_GAP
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
    // Content height measured from the heading top; the canvas then pads it to the fractions.
    val dateTopRel = heading.height + LINE_GAP
    val headerBottomRel = if (date == null) heading.height.toFloat() else dateTopRel + date.height
    val ringBottomRel = if (week == null) 0f else 2 * ringOuter
    val listTopRel = maxOf(headerBottomRel, ringBottomRel) + 2 * LINE_GAP
    val relative = listTopRel + names.size * (EXERCISE_SIZE + LINE_GAP)
    val contentFraction = 1f - ShareSafeZone.TOP_FRACTION - ShareSafeZone.BOTTOM_FRACTION
    val height =
        (ceil(relative / contentFraction).toInt() + 2)
            .coerceAtMost(MAX_HEIGHT)
    val safeRect = ShareSafeZone.rect(CANVAS_WIDTH, height)
    val top = safeRect.top

    val headingRect = RectF(sideInset, top, sideInset + heading.width, top + heading.height)
    val dateRect = date?.let { RectF(sideInset, top + dateTopRel, sideInset + it.width, top + dateTopRel + it.height) }
    val ringRect =
        week?.let {
            val centerX = CANVAS_WIDTH - sideInset - ringOuter
            val centerY = top + ringOuter
            RectF(centerX - ringOuter, centerY - ringOuter, centerX + ringOuter, centerY + ringOuter)
        }

    val body = textPaint(inkColor, EXERCISE_SIZE, bold = false)
    val lines = exerciseLines(names, body, top + listTopRel, safeRect, maxWidth)

    val frames = ShareFrames(heading, headingRect, date, dateRect, ringRect, lines)
    return ShareImageLayout(CANVAS_WIDTH, height, safeRect, frames)
}

/** Past the height cap the rest truncates here; it never enters the bottom zone. */
private fun exerciseLines(
    names: List<String>,
    body: Paint,
    listTop: Float,
    safeRect: RectF,
    maxWidth: Float,
): List<ShareExerciseLine> {
    val sideInset = safeRect.left
    val metrics = body.fontMetrics
    val lines = mutableListOf<ShareExerciseLine>()
    names.forEachIndexed { index, name ->
        val baseline = listTop + index * (EXERCISE_SIZE + LINE_GAP) + EXERCISE_SIZE
        val text = ellipsize(name, body, maxWidth)
        val rect =
            RectF(
                sideInset,
                baseline + metrics.ascent,
                sideInset + body.measureText(text),
                baseline + metrics.descent,
            )
        if (rect.bottom > safeRect.bottom) return@forEachIndexed
        lines += ShareExerciseLine(text, rect, baseline)
    }
    return lines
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
    ringRect: RectF,
) {
    val kraft = LightColors.primary.toArgb()
    val centerX = ringRect.centerX()
    val centerY = ringRect.centerY()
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

internal fun textPaint(
    color: Int,
    size: Float,
    bold: Boolean,
): Paint =
    Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color
        textSize = size
        typeface = if (bold) Typeface.DEFAULT_BOLD else Typeface.DEFAULT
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
        LocalDate.parse(date.iso).format(DateTimeFormatter.ofLocalizedDate(FormatStyle.FULL).withLocale(locale))
    } catch (ignored: DateTimeParseException) {
        date.iso
    }
