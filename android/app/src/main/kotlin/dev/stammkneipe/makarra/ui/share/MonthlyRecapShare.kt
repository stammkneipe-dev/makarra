package dev.stammkneipe.makarra.ui.share

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.TrainingDay
import dev.stammkneipe.makarra.ui.Dash
import dev.stammkneipe.makarra.ui.kraftSegmentColors
import dev.stammkneipe.makarra.ui.planning.currentLocale
import dev.stammkneipe.makarra.ui.stats.HeatWeek
import dev.stammkneipe.makarra.ui.stats.MonthlyRecap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth

private const val RECAP_FILE = "monthly-recap.png"

/** The month keeps its original Story size and starts on paper regardless of the app theme. */
@Composable
internal fun MonthlyRecapDialog(
    recap: MonthlyRecap,
    days: List<TrainingDay>,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val locale = currentLocale()
    val output = rememberShareOutput(RECAP_FILE)
    var dark by rememberSaveable { mutableStateOf(false) }
    val bitmap =
        key(recap, days, dark, locale) {
            produceState<Bitmap?>(null) {
                value =
                    withContext(Dispatchers.Default) {
                        monthlyRecapBitmap(context, recap, days, dark).asAndroidBitmap()
                    }
            }.value
        }
    val total = pluralStringResource(R.plurals.recap_sessions, recap.sessions, recap.sessions)
    val summary = listOf(recap.title(locale), total) + recapFigures(context, recap)
    ShareDialog(onDismiss) {
        ShareFrame(
            header = { ShareHeader(stringResource(R.string.recap_title), onDismiss) },
            preview = { SharePreview(bitmap, ShareFormat.Story, summary.joinToString(". ")) },
            footer = { stacked ->
                RecapBackground(dark) { dark = it }
                ExportButtons(
                    stacked = stacked,
                    enabled = bitmap != null && !output.busy,
                    save = { bitmap?.let(output::save) },
                    share = { bitmap?.let(output::share) },
                )
            },
        )
    }
}

@Composable
private fun RecapBackground(
    dark: Boolean,
    chooseDark: (Boolean) -> Unit,
) {
    SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth().padding(horizontal = Dash.pad, vertical = Dash.row)) {
        listOf(R.string.share_paper, R.string.share_dark).forEachIndexed { index, label ->
            SegmentedButton(
                selected = dark == (index == 1),
                onClick = { chooseDark(index == 1) },
                shape = SegmentedButtonDefaults.itemShape(index, 2),
                colors = kraftSegmentColors(),
                modifier = Modifier.heightIn(min = Dash.touchTarget),
            ) {
                Text(stringResource(label))
            }
        }
    }
}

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
