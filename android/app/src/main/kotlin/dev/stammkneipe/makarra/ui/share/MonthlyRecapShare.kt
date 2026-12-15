package dev.stammkneipe.makarra.ui.share

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.TrainingDay
import dev.stammkneipe.makarra.ui.LightColors
import dev.stammkneipe.makarra.ui.ProminentButton
import dev.stammkneipe.makarra.ui.stats.HeatWeek
import dev.stammkneipe.makarra.ui.stats.MonthlyRecap
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

internal const val RECAP_WIDTH = 1080
internal const val RECAP_HEIGHT = 1920
private const val RECAP_FILE = "monthly-recap.png"
private const val RECAP_TITLE_SIZE = 44f
private const val RECAP_MONTH_SIZE = 64f
private const val RECAP_SESSIONS_SIZE = 200f
private const val RECAP_LABEL_SIZE = 44f
private const val RECAP_FIGURES_SIZE = 36f
private const val RECAP_LOCKUP_SIZE = 48f
private const val GRID_GAP = 6f
private const val GRID_CORNER = 6f
private const val GRID_DAYS_IN_WEEK = 7
private const val PAD_FRACTION = 0.03f
private const val GAP_FRACTION = 0.03f
private const val TITLE_FRACTION = 0.12f
private const val SESSIONS_FRACTION = 0.24f
private const val STATS_FRACTION = 0.12f
private const val LOCKUP_WIDTH = 400f
private const val LOCKUP_HEIGHT_FACTOR = 1.5f
private const val MONTH_LINE = 1.4f
private const val COUNT_BASELINE = 0.85f
private const val LABEL_LINE = 1.3f
private const val LOCKUP_BASELINE = 0.2f
private const val RGB_MASK = 0x00FFFFFF
private const val ALPHA_SHIFT = 24
private const val LEVEL_1 = 1
private const val LEVEL_2 = 2
private const val LEVEL_3 = 3
private const val ALPHA_1 = 64
private const val ALPHA_2 = 128
private const val ALPHA_3 = 191
private const val ALPHA_FULL = 255

/**
 * Where every element sits on the recap canvas, in pixels. Every rect lies inside [safeRect]
 * (ShareSafeZone, the same fractions as iOS), so text and the lockup stay out of the story chrome.
 */
internal class MonthlyRecapLayout(
    val canvasWidth: Int = RECAP_WIDTH,
    val canvasHeight: Int = RECAP_HEIGHT,
) {
    val safeRect: RectF = ShareSafeZone.rect(canvasWidth, canvasHeight)
    val titleRect: RectF
    val sessionsRect: RectF
    val statsRect: RectF
    val gridRect: RectF
    val lockupRect: RectF

    init {
        val pad = safeRect.width() * PAD_FRACTION
        val inner = RectF(safeRect).apply { inset(pad, pad) }
        val gap = inner.height() * GAP_FRACTION
        val title = inner.height() * TITLE_FRACTION
        val sessions = inner.height() * SESSIONS_FRACTION
        val stats = inner.height() * STATS_FRACTION
        val lockup = RECAP_LOCKUP_SIZE * LOCKUP_HEIGHT_FACTOR
        titleRect = RectF(inner.left, inner.top, inner.right, inner.top + title)
        sessionsRect = RectF(inner.left, titleRect.bottom + gap, inner.right, titleRect.bottom + gap + sessions)
        statsRect = RectF(inner.left, sessionsRect.bottom + gap, inner.right, sessionsRect.bottom + gap + stats)
        val gridTop = statsRect.bottom + gap
        val gridBottom = inner.bottom - lockup - gap
        gridRect = RectF(inner.left, gridTop, inner.right, maxOf(gridTop, gridBottom))
        lockupRect = RectF(inner.right - LOCKUP_WIDTH, inner.bottom - lockup, inner.right, inner.bottom)
    }
}

/**
 * The monthly recap as a shareable image: paper, the month, the session count, the month's figures,
 * its calendar, and the Makarra lockup. Same safe-zone contract as the workout share (#304).
 */
internal fun monthlyRecapBitmap(
    context: Context,
    recap: MonthlyRecap,
    days: List<TrainingDay>,
): androidx.compose.ui.graphics.ImageBitmap {
    val locale = context.resources.configuration.locales[0]
    val layout = MonthlyRecapLayout()
    val bitmap = Bitmap.createBitmap(RECAP_WIDTH, RECAP_HEIGHT, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bitmap)
    canvas.drawColor(LightColors.background.toArgb())

    val ink = LightColors.onBackground.toArgb()
    val secondary = LightColors.onSurfaceVariant.toArgb()
    val kraft = LightColors.primary.toArgb()

    val title = textPaint(kraft, RECAP_TITLE_SIZE, bold = true)
    canvas.drawText(
        context.getString(R.string.recap_title),
        layout.titleRect.left,
        layout.titleRect.top + RECAP_TITLE_SIZE,
        title,
    )
    val month = textPaint(ink, RECAP_MONTH_SIZE, bold = true)
    canvas.drawText(
        recap.title(locale),
        layout.titleRect.left,
        layout.titleRect.top + RECAP_TITLE_SIZE + RECAP_MONTH_SIZE * MONTH_LINE,
        month,
    )

    val count = textPaint(kraft, RECAP_SESSIONS_SIZE, bold = true)
    canvas.drawText(
        recap.sessions.toString(),
        layout.sessionsRect.left,
        layout.sessionsRect.top + RECAP_SESSIONS_SIZE * COUNT_BASELINE,
        count,
    )
    val label = textPaint(secondary, RECAP_LABEL_SIZE, bold = false)
    canvas.drawText(
        context.getString(R.string.recap_sessions),
        layout.sessionsRect.left,
        layout.sessionsRect.top + RECAP_SESSIONS_SIZE * COUNT_BASELINE + RECAP_LABEL_SIZE * LABEL_LINE,
        label,
    )

    val figures = textPaint(ink, RECAP_FIGURES_SIZE, bold = false)
    canvas.drawText(
        figuresText(context, recap),
        layout.statsRect.left,
        layout.statsRect.top + RECAP_FIGURES_SIZE,
        figures,
    )

    drawMonthGrid(canvas, layout, recap, days, kraft)

    val lockup = textPaint(ink, RECAP_LOCKUP_SIZE, bold = true)
    val lockupText = "Makarra"
    canvas.drawText(
        lockupText,
        layout.lockupRect.right - lockup.measureText(lockupText),
        layout.lockupRect.bottom - RECAP_LOCKUP_SIZE * LOCKUP_BASELINE,
        lockup,
    )
    return bitmap.asImageBitmap()
}

private fun figuresText(
    context: Context,
    recap: MonthlyRecap,
): String =
    listOfNotNull(
        context.getString(R.string.recap_training_days, recap.activeDays),
        if (recap.minutes > 0) context.getString(R.string.recap_minutes, recap.minutes) else null,
        if (recap.longestStreak > 1) context.getString(R.string.recap_streak, recap.longestStreak) else null,
    ).joinToString(" · ")

/** The month's calendar, Monday first, centred in its rect and never wider than it. */
private fun drawMonthGrid(
    canvas: Canvas,
    layout: MonthlyRecapLayout,
    recap: MonthlyRecap,
    days: List<TrainingDay>,
    kraft: Int,
) {
    val weeks: List<HeatWeek> = recap.heatWeeks(days)
    if (weeks.isEmpty()) return
    val cell =
        minOf(
            (layout.gridRect.width() - (weeks.size - 1) * GRID_GAP) / weeks.size,
            (layout.gridRect.height() - (GRID_DAYS_IN_WEEK - 1) * GRID_GAP) / GRID_DAYS_IN_WEEK,
        )
    val gridWidth = weeks.size * cell + (weeks.size - 1) * GRID_GAP
    val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    var x = layout.gridRect.left + (layout.gridRect.width() - gridWidth) / 2
    weeks.forEach { week ->
        var y = layout.gridRect.top
        week.days.forEach { day ->
            if (day != null) {
                paint.color = levelColor(day.level, kraft)
                canvas.drawRoundRect(RectF(x, y, x + cell, y + cell), GRID_CORNER, GRID_CORNER, paint)
            }
            y += cell + GRID_GAP
        }
        x += cell + GRID_GAP
    }
}

private fun levelColor(
    level: Int,
    kraft: Int,
): Int {
    if (level <= 0) return LightColors.outlineVariant.toArgb()
    val alpha =
        when (level) {
            LEVEL_1 -> ALPHA_1
            LEVEL_2 -> ALPHA_2
            LEVEL_3 -> ALPHA_3
            else -> ALPHA_FULL
        }
    return (kraft and RGB_MASK) or (alpha shl ALPHA_SHIFT)
}

/** The recap dialog: the rendered card, then "Teilen" through the system sheet. */
@Composable
internal fun MonthlyRecapDialog(
    recap: MonthlyRecap,
    days: List<TrainingDay>,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    var file by remember { mutableStateOf<File?>(null) }
    val ownedFile = file
    DisposableEffect(ownedFile) {
        onDispose { ownedFile?.delete() }
    }
    val bitmap = remember(recap, days) { monthlyRecapBitmap(context, recap, days) }
    val close = {
        file?.delete()
        file = null
        onDismiss()
    }
    AlertDialog(
        onDismissRequest = close,
        title = { Text(stringResource(R.string.recap_title)) },
        text = {
            Image(
                bitmap = bitmap,
                contentDescription = stringResource(R.string.recap_title),
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxWidth().heightIn(max = 360.dp),
            )
        },
        confirmButton = {
            ProminentButton(
                onClick = { file = sharePng(context, bitmap.asAndroidBitmap(), RECAP_FILE) },
                modifier = Modifier.heightIn(min = 48.dp),
            ) { Text(stringResource(R.string.share_share)) }
        },
        dismissButton = {
            TextButton(onClick = close, modifier = Modifier.heightIn(min = 48.dp)) {
                Text(stringResource(R.string.tracking_cancel))
            }
        },
    )
}

/** The month of today, or null before the clock is readable. */
internal fun currentMonth(): YearMonth = YearMonth.from(LocalDate.now())

/** "Trainingskalender: 12 Trainingstage, 20 Trainings" for VoiceOver. */
internal fun heatmapSummary(
    context: Context,
    weeks: List<HeatWeek>,
): String {
    val trained = weeks.sumOf { week -> week.days.count { it != null && it.sessions > 0 } }
    val sessions = weeks.sumOf { week -> week.days.sumOf { it?.sessions ?: 0 } }
    return context.getString(R.string.stats_heatmap_summary, trained, sessions)
}
