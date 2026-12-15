package dev.stammkneipe.makarra.widget

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.datastore.preferences.core.Preferences
import androidx.glance.GlanceId
import androidx.glance.LocalState
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.provideContent
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.model.CalendarDate
import dev.stammkneipe.makarra.model.DefaultCalendarRules
import dev.stammkneipe.makarra.model.WeekDisplay
import dev.stammkneipe.makarra.ui.AppDestination
import java.time.Instant

/**
 * #171: the strength sessions of the current week against the target. It reads only the snapshot file,
 * never the API or the token. The file is read inside the content, keyed on the Glance-state snapshot
 * version (see [snapshotVersionKey]), so a running session re-reads it on every redraw.
 */
class WeekWidget : GlanceAppWidget() {
    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        provideContent {
            val version = (LocalState.current as? Preferences)?.get(snapshotVersionKey) ?: 0L
            val snapshot by produceState<WidgetSnapshot?>(null, version) {
                value = WidgetSnapshotStore(context).read()
            }
            val stored = snapshot?.takeIf { it.target > 0 }
            val sessions =
                stored?.let { week ->
                    WeekDisplay.displayedSessions(
                        week.strengthSessions,
                        week.weekStart?.let(::CalendarDate),
                        DefaultCalendarRules.berlinToday(Instant.now()),
                    )
                }
            val title = context.getString(if (stored == null) R.string.app_name else R.string.widget_week_title)
            val value =
                if (stored == null || sessions == null) {
                    null
                } else {
                    sessions.toString() + "/" + stored.target.toString()
                }
            val detail =
                if (stored == null || sessions == null) {
                    null
                } else {
                    val line =
                        if (sessions >= stored.target) R.string.widget_week_met else R.string.widget_week_current
                    context.getString(line)
                }
            WidgetFrame(
                title = title,
                value = value,
                detail = detail,
                accent = WidgetColors.kraft,
                onClick = openApp(context, AppDestination.Kraft),
            )
        }
    }
}

class WeekWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WeekWidget()
}
