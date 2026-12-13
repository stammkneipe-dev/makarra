package dev.stammkneipe.makarra.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceModifier
import androidx.glance.action.Action
import androidx.glance.action.clickable
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.background
import androidx.glance.color.ColorProvider
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import dev.stammkneipe.makarra.MakarraActivity
import dev.stammkneipe.makarra.ui.AppDestination
import dev.stammkneipe.makarra.ui.Dark
import dev.stammkneipe.makarra.ui.Light

/** The Makarra tokens as day/night providers; widgets have no MaterialTheme. */
internal object WidgetColors {
    val surface = ColorProvider(Light.surface, Dark.surface)
    val inkSecondary = ColorProvider(Light.inkSecondary, Dark.inkSecondary)
    val kraft = ColorProvider(Light.kraft, Dark.kraft)
    val rad = ColorProvider(Light.rad, Dark.rad)
}

/** A tap on a widget opens the app on [tab]. The activity consumes the extra once. */
internal fun openApp(
    context: Context,
    tab: AppDestination,
): Action =
    actionStartActivity(
        Intent(context, MakarraActivity::class.java)
            .putExtra(MakarraActivity.EXTRA_WIDGET_TAB, tab.name),
    )

/**
 * The shared frame of both widgets: a title, an optional big value, and an optional line under it.
 * A widget with no value shows only its title, which is the "Makarra" placeholder. The padding and
 * the one detail line keep the whole frame inside the default 2x1 cell height.
 */
@Composable
internal fun WidgetFrame(
    title: String,
    value: String?,
    detail: String?,
    accent: androidx.glance.unit.ColorProvider,
    onClick: Action,
) {
    Column(
        modifier =
            GlanceModifier
                .fillMaxSize()
                .background(WidgetColors.surface)
                .padding(12.dp)
                .clickable(onClick),
        verticalAlignment = Alignment.Top,
    ) {
        Text(
            title,
            style = TextStyle(color = WidgetColors.inkSecondary, fontSize = 12.sp, fontWeight = FontWeight.Medium),
            maxLines = 1,
        )
        if (value != null) {
            Spacer(GlanceModifier.height(4.dp))
            Text(
                value,
                style = TextStyle(color = accent, fontSize = 28.sp, fontWeight = FontWeight.Bold),
                maxLines = 1,
            )
        }
        if (detail != null) {
            Spacer(GlanceModifier.height(2.dp))
            Text(
                detail,
                style = TextStyle(color = WidgetColors.inkSecondary, fontSize = 12.sp),
                maxLines = 1,
            )
        }
    }
}
