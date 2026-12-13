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
import dev.stammkneipe.makarra.ui.AppDestination

/**
 * #171: the latest weigh-in and its change. It reads only the snapshot file, never the API or the token.
 * The file is read inside the content, keyed on the Glance-state snapshot version (see
 * [snapshotVersionKey]), so a running session re-reads it on every redraw.
 */
class WeightWidget : GlanceAppWidget() {
    override suspend fun provideGlance(
        context: Context,
        id: GlanceId,
    ) {
        provideContent {
            val version = (LocalState.current as? Preferences)?.get(snapshotVersionKey) ?: 0L
            val snapshot by produceState<WidgetSnapshot?>(null, version) {
                value = WidgetSnapshotStore(context).read()
            }
            val weight = snapshot?.weightKg
            val title = context.getString(if (weight == null) R.string.app_name else R.string.widget_weight_title)
            val value = weight?.let { context.getString(R.string.widget_weight_kg, it) }
            val detail =
                snapshot
                    ?.takeIf { it.weightKg != null }
                    ?.deltaKg
                    ?.let { context.getString(R.string.widget_weight_delta, it) }
            WidgetFrame(
                title = title,
                value = value,
                detail = detail,
                accent = WidgetColors.rad,
                onClick = openApp(context, AppDestination.Tracking),
            )
        }
    }
}

class WeightWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = WeightWidget()
}
