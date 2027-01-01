package dev.stammkneipe.makarra.ui.share

import android.content.res.Resources
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.view.View
import androidx.core.text.layoutDirection
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.SetEntry
import dev.stammkneipe.makarra.ui.training.kg
import java.time.format.TextStyle
import java.util.Locale

private const val FIGURE_SIZE = 116f
private const val HEADLINE_SIZE = 72f
private const val EXERCISE_SIZE = 58f
private const val RESULT_SIZE = 66f
private const val CAPTION_SIZE = 44f
private const val HEAVY = 800
private const val BOLD = 700
private const val MEDIUM = 500

internal enum class ShareType(
    val size: Float,
    val weight: Int,
) {
    Figure(FIGURE_SIZE, HEAVY),
    Headline(HEADLINE_SIZE, HEAVY),
    Exercise(EXERCISE_SIZE, BOLD),
    Result(RESULT_SIZE, HEAVY),
    Caption(CAPTION_SIZE, MEDIUM),
}

internal data class ShareLine(
    val text: String,
    val type: ShareType,
    val gapAfter: Float = 0f,
)

private const val ROW_GAP = 28f
private const val LABEL_GAP = 8f
private const val TONNE = 1000.0

/** Use the same localized figures for the PNG and the accessible preview. */
internal class ShareTexts(
    val res: Resources,
    val locale: Locale,
) {
    val plate: Bitmap? by lazy { BitmapFactory.decodeResource(res, R.drawable.share_plate_mark) }
    val appName: String get() = res.getString(R.string.app_name)
    val rtl: Boolean = locale.layoutDirection == View.LAYOUT_DIRECTION_RTL

    fun description(
        stats: WorkoutShareStats,
        options: ShareOptions,
    ): String {
        val summary = lines(stats, options).joinToString(". ") { it.text }
        val week = stats.week?.takeIf { options.style == ShareStyle.Week } ?: return summary
        val days = week.days.filter { it.strength }.map { it.date.dayOfWeek.getDisplayName(TextStyle.FULL, locale) }
        return (listOf(summary) + days).joinToString(", ")
    }

    fun lines(
        stats: WorkoutShareStats,
        options: ShareOptions,
    ): List<ShareLine> =
        when (options.style) {
            ShareStyle.Minimal -> minimal(stats, options.chosenExercise)
            ShareStyle.Exercises ->
                stats.top.flatMapIndexed { index, exercise ->
                    listOf(
                        ShareLine(exercise.name, ShareType.Exercise),
                        ShareLine(
                            set(exercise.best),
                            ShareType.Result,
                            if (index == stats.top.lastIndex) 0f else ROW_GAP,
                        ),
                    )
                }
            ShareStyle.Record -> record(stats)
            ShareStyle.Week -> listOfNotNull(stats.week?.let { week(it) })
        }

    private fun minimal(
        stats: WorkoutShareStats,
        chosen: String?,
    ): List<ShareLine> =
        buildList {
            val featured = stats.featured(chosen)
            if (featured != null) {
                add(ShareLine(featured.name, ShareType.Headline, LABEL_GAP))
                add(ShareLine(set(featured.best), ShareType.Figure, ROW_GAP))
            }
            val dateType = if (featured == null) ShareType.Headline else ShareType.Caption
            add(ShareLine(shareDate(stats.date, locale), dateType))
            if (stats.volumeKg > 0) {
                val moved = String.format(locale, "%.1f t", stats.volumeKg / TONNE)
                add(ShareLine(res.getString(R.string.share_moved, moved), ShareType.Caption))
            }
        }

    private fun record(stats: WorkoutShareStats): List<ShareLine> {
        val headline =
            if (stats.records.any { it.bounded }) {
                res.getString(R.string.share_record_bounded, SHARE_HISTORY_LIMIT)
            } else {
                res.getString(R.string.share_record)
            }
        val shown = stats.records.take(SHARE_TOP_LIMIT)
        return listOf(ShareLine(headline, ShareType.Headline, ROW_GAP)) +
            shown.flatMapIndexed { index, record ->
                listOf(
                    ShareLine(record.name, ShareType.Exercise),
                    ShareLine(
                        res.getString(R.string.share_record_previous, set(record.set), set(record.previous)),
                        ShareType.Caption,
                        if (index == shown.lastIndex) 0f else ROW_GAP,
                    ),
                )
            }
    }

    private fun week(week: WorkoutShareStats.Week): ShareLine {
        val label =
            if (week.current) {
                res.getString(R.string.share_this_week)
            } else {
                res.getString(R.string.share_in_week, week.isoWeek)
            }
        val headline =
            week.target?.let { res.getString(R.string.share_week_done_target, week.done, it, label) }
                ?: res.getString(R.string.share_week_done, week.done, label)
        return ShareLine(headline, ShareType.Headline, ROW_GAP)
    }

    private fun set(set: SetEntry): String = res.getString(R.string.stats_set, kg(set.weightKg, locale), set.reps)
}
