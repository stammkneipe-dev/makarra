package dev.stammkneipe.makarra.ui.share

import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.text.TextPaint
import androidx.compose.material3.ColorScheme
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.core.graphics.ColorUtils
import androidx.core.graphics.createBitmap
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.TrainingDay
import dev.stammkneipe.makarra.ui.DarkColors
import dev.stammkneipe.makarra.ui.LightColors
import dev.stammkneipe.makarra.ui.stats.HeatWeek
import dev.stammkneipe.makarra.ui.stats.MonthlyRecap

internal const val RECAP_WIDTH = 1080
internal const val RECAP_HEIGHT = 1920
private const val RECAP_TITLE_SIZE = 48f
private const val RECAP_MONTH_SIZE = 94f
private const val RECAP_SESSIONS_SIZE = 204f
private const val RECAP_LABEL_SIZE = 58f
private const val RECAP_FIGURES_SIZE = 46f
private const val GRID_GAP = 10f
private const val GRID_CORNER = 12f
private const val GRID_DAYS_IN_WEEK = 7
private const val GRID_DAY_SIZE = 40f
private const val GAP = 36f
private const val TITLE_HEIGHT = 180f
private const val SESSIONS_HEIGHT = 240f
private const val FIGURES_HEIGHT = 192f
private const val INK_WEIGHT = 800
private const val LABEL_WEIGHT = 600
private const val LEVEL_MAX = 4
private const val LEVEL_DARK = 3
private const val LEVEL_DARK_TINT = 0.85f

internal class MonthlyRecapLayout(
    canvasWidth: Int = RECAP_WIDTH,
    canvasHeight: Int = RECAP_HEIGHT,
    rtl: Boolean = false,
) {
    val brand =
        ShareLayout(
            canvasWidth,
            canvasHeight,
            OverlayEdge.Top,
            if (rtl) LockupCorner.BottomLeading else LockupCorner.BottomTrailing,
        )
    val safeRect = brand.safeRect
    val lockupRect = brand.lockupFrame
    val titleRect = row(safeRect.top, TITLE_HEIGHT)
    val sessionsRect = row(titleRect.bottom + GAP, SESSIONS_HEIGHT)
    val statsRect = row(sessionsRect.bottom + GAP, FIGURES_HEIGHT)
    val gridRect = RectF(safeRect.left, statsRect.bottom + GAP, safeRect.right, lockupRect.top - GAP)

    private fun row(
        top: Float,
        height: Float,
    ) = RectF(safeRect.left, top, safeRect.right, top + height)
}

internal fun monthlyRecapBitmap(
    context: Context,
    recap: MonthlyRecap,
    days: List<TrainingDay>,
    dark: Boolean = false,
): ImageBitmap {
    val texts = ShareTexts(context.resources, context.resources.configuration.locales[0])
    val bitmap = createBitmap(RECAP_WIDTH, RECAP_HEIGHT)
    val colors = if (dark) DarkColors else LightColors
    val writer = RecapWriter(Canvas(bitmap), texts, colors)
    writer.draw(recap, days, recapFigures(context, recap))
    return bitmap.asImageBitmap()
}

internal fun recapFigures(
    context: Context,
    recap: MonthlyRecap,
): List<String> =
    listOfNotNull(
        context.getString(R.string.recap_training_days, recap.activeDays),
        if (recap.minutes > 0) context.getString(R.string.recap_minutes, recap.minutes) else null,
        if (recap.longestStreak > 1) context.getString(R.string.recap_streak, recap.longestStreak) else null,
    )

private class RecapWriter(
    private val canvas: Canvas,
    private val texts: ShareTexts,
    private val colors: ColorScheme,
) {
    private val layout = MonthlyRecapLayout(rtl = texts.rtl)
    private val ink = colors.onBackground.toArgb()
    private val kraft = colors.primary.toArgb()

    fun draw(
        recap: MonthlyRecap,
        days: List<TrainingDay>,
        figures: List<String>,
    ) {
        canvas.drawColor(colors.background.toArgb())
        val title = paint(RECAP_TITLE_SIZE, kraft)
        val month = paint(RECAP_MONTH_SIZE, ink, INK_WEIGHT)
        val frame = layout.titleRect
        line(texts.res.getString(R.string.recap_title), title, frame.top - title.ascent())
        line(recap.title(texts.locale), month, frame.bottom - month.descent())
        drawCount(recap.sessions)
        val detail = paint(RECAP_FIGURES_SIZE, colors.onSurfaceVariant.toArgb())
        figures.forEachIndexed { index, text ->
            line(text, detail, layout.statsRect.top + index * detail.fontSpacing - detail.ascent())
        }
        drawMonthGrid(recap.heatWeeks(days))
        canvas.drawShareMark(layout.brand, texts, ink)
    }

    private fun drawCount(sessions: Int) {
        val frame = layout.sessionsRect
        val count = paint(RECAP_SESSIONS_SIZE, kraft, INK_WEIGHT)
        val total = texts.res.getQuantityString(R.plurals.recap_sessions, sessions, sessions)
        val number = number(sessions)
        val value = count.fit(number, frame.width() / 2)
        val label = paint(RECAP_LABEL_SIZE, ink, INK_WEIGHT)
        val offset = count.measureText(value) + GAP
        val baseline = frame.centerY() - (count.ascent() + count.descent()) / 2
        line(value, count, baseline)
        line(total.removePrefix(number).trimStart(), label, baseline, offset)
    }

    private fun line(
        value: String,
        paint: TextPaint,
        baseline: Float,
        offset: Float = 0f,
    ) {
        val rect = layout.safeRect
        val text = paint.fit(value, rect.width() - offset)
        val x = if (texts.rtl) rect.right - offset - paint.measureText(text) else rect.left + offset
        canvas.drawText(text, x, baseline, paint)
    }

    /** Monday first, as in Progress. Day numbers stay readable at every heat level. */
    private fun drawMonthGrid(weeks: List<HeatWeek>) {
        val frame = layout.gridRect
        val width = (frame.width() + GRID_GAP) / GRID_DAYS_IN_WEEK
        val height = (frame.height() + GRID_GAP) / weeks.size
        val cell = Paint(Paint.ANTI_ALIAS_FLAG)
        val dayText = paint(GRID_DAY_SIZE, ink).apply { textAlign = Paint.Align.CENTER }
        weeks.forEachIndexed { row, week ->
            val days = if (texts.rtl) week.days.asReversed() else week.days
            days.forEachIndexed dayCell@{ column, day ->
                if (day == null) return@dayCell
                val left = frame.left + width * column
                val top = frame.top + height * row
                val bounds = RectF(left, top, left + width - GRID_GAP, top + height - GRID_GAP)
                cell.color = levelColor(day.level)
                canvas.drawRoundRect(bounds, GRID_CORNER, GRID_CORNER, cell)
                dayText.color = if (day.level >= LEVEL_DARK) colors.onPrimary.toArgb() else ink
                val baseline = bounds.centerY() - (dayText.ascent() + dayText.descent()) / 2
                canvas.drawText(number(day.date.dayOfMonth), bounds.centerX(), baseline, dayText)
            }
        }
    }

    private fun levelColor(level: Int): Int {
        if (level <= 0) return colors.outlineVariant.toArgb()
        // The intermediate shade needs enough contrast for onPrimary day numbers on either paper.
        val intensity =
            if (level == LEVEL_DARK) LEVEL_DARK_TINT else level.coerceAtMost(LEVEL_MAX).toFloat() / LEVEL_MAX
        return ColorUtils.blendARGB(colors.background.toArgb(), kraft, intensity)
    }

    private fun number(value: Int): String = String.format(texts.locale, "%d", value)

    private fun paint(
        size: Float,
        ink: Int,
        weight: Int = LABEL_WEIGHT,
    ): TextPaint =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            textSize = size
            color = ink
            typeface = Typeface.create(Typeface.DEFAULT, weight, false)
            textLocale = texts.locale
            fontFeatureSettings = "tnum"
        }
}
