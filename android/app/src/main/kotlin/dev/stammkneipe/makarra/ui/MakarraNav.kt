package dev.stammkneipe.makarra.ui

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.NavigationRailItemDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import dev.stammkneipe.makarra.R
import dev.stammkneipe.makarra.ui.exercises.CatalogDeps
import dev.stammkneipe.makarra.ui.exercises.CatalogEntry
import dev.stammkneipe.makarra.ui.exercises.CatalogRoute
import dev.stammkneipe.makarra.ui.exercises.catalogRoutes

/** The four top-level screens (PLAN.md section 11), in bar order. The name is the route. */
enum class AppDestination(
    @param:StringRes val title: Int,
) {
    Kraft(R.string.destination_kraft),
    Tracking(R.string.destination_tracking),
    History(R.string.destination_history),
    Settings(R.string.destination_settings),
}

/** From this width the shell uses a navigation rail instead of a bottom bar (PLAN.md section 11). */
const val RAIL_MIN_WIDTH_DP = 840

/** Bar or rail, chosen from the window width in dp. */
enum class NavLayout {
    Bar,
    Rail,
    ;

    companion object {
        fun forWidth(widthDp: Int): NavLayout = if (widthDp >= RAIL_MIN_WIDTH_DP) Rail else Bar
    }
}

/**
 * The signed-in shell: four destinations; one without a screen yet is empty with its title. The labels are
 * text, so TalkBack reads them; the dot stands in for an icon until the screens get their own.
 * [screens] supplies the destinations that have content, so tests can show the shell alone.
 */
@Composable
fun MakarraNav(
    navController: NavHostController = rememberNavController(),
    catalog: CatalogDeps? = null,
    screens: Map<AppDestination, @Composable () -> Unit> = emptyMap(),
) {
    val entry by navController.currentBackStackEntryAsState()
    // A route below a destination (the catalog under Einstellungen) keeps the last destination selected.
    var last by rememberSaveable { mutableStateOf(AppDestination.Kraft) }
    val current = AppDestination.entries.firstOrNull { it.name == entry?.destination?.route } ?: last
    last = current
    val select = { destination: AppDestination ->
        navController.navigate(destination.name) {
            popUpTo(navController.graph.findStartDestination().id) { saveState = true }
            launchSingleTop = true
            restoreState = true
        }
    }
    val host = @Composable { modifier: Modifier -> ShellHost(navController, catalog, screens, modifier) }

    val widthDp =
        with(LocalDensity.current) {
            LocalWindowInfo.current.containerSize.width
                .toDp()
                .value
                .toInt()
        }
    when (NavLayout.forWidth(widthDp)) {
        NavLayout.Bar ->
            Scaffold(
                bottomBar = {
                    NavigationBar {
                        AppDestination.entries.forEach { destination ->
                            NavigationBarItem(
                                selected = destination == current,
                                onClick = { select(destination) },
                                icon = { Marker() },
                                label = { Label(destination) },
                                colors = barColors(),
                            )
                        }
                    }
                },
            ) { padding -> host(Modifier.padding(padding)) }
        NavLayout.Rail ->
            Row(Modifier.fillMaxSize()) {
                NavigationRail {
                    AppDestination.entries.forEach { destination ->
                        NavigationRailItem(
                            selected = destination == current,
                            onClick = { select(destination) },
                            icon = { Marker() },
                            label = { Label(destination) },
                            colors = railColors(),
                        )
                    }
                }
                host(Modifier.weight(1f))
            }
    }
}

@Composable
private fun ShellHost(
    navController: NavHostController,
    catalog: CatalogDeps?,
    screens: Map<AppDestination, @Composable () -> Unit>,
    modifier: Modifier,
) {
    NavHost(navController, startDestination = AppDestination.Kraft.name, modifier = modifier) {
        AppDestination.entries.forEach { destination ->
            composable(destination.name) {
                // #154: the catalog opens from Einstellungen; the bar keeps four destinations.
                val entry = catalog?.let { @Composable { CatalogEntry { navController.navigate(CatalogRoute.LIST) } } }
                screens[destination]?.invoke() ?: EmptyScreen(destination, entry.takeIf { destination == AppDestination.Settings })
            }
        }
        catalog?.let { catalogRoutes(navController, it) }
    }
}

// `kraft` is the tab tint (docs/ios/design-tokens.md), not Material's default secondary.
@Composable
private fun barColors() =
    NavigationBarItemDefaults.colors(
        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        selectedTextColor = MaterialTheme.colorScheme.primary,
        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
    )

@Composable
private fun railColors() =
    NavigationRailItemDefaults.colors(
        selectedIconColor = MaterialTheme.colorScheme.onPrimaryContainer,
        selectedTextColor = MaterialTheme.colorScheme.primary,
        indicatorColor = MaterialTheme.colorScheme.primaryContainer,
    )

@Composable
private fun Label(destination: AppDestination) {
    // One line, ellipsized: at font scale 2.0 a long label shortens instead of clipping the bar.
    Text(stringResource(destination.title), maxLines = 1, overflow = TextOverflow.Ellipsis)
}

/** Decorative; the label next to it is what TalkBack reads. */
@Composable
private fun Marker() {
    Icon(painter = painterResource(R.drawable.nav_dot), contentDescription = null)
}

@OptIn(ExperimentalMaterial3Api::class) // TopAppBar is still experimental in Material 3.
@Composable
private fun EmptyScreen(
    destination: AppDestination,
    content: (@Composable () -> Unit)? = null,
) {
    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(destination.title)) }) },
        containerColor = MaterialTheme.colorScheme.background,
    ) { padding -> Box(Modifier.padding(padding).fillMaxSize()) { content?.invoke() } }
}
