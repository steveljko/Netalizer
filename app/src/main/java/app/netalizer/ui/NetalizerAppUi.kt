package app.netalizer.ui

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.consumeWindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.Spacer
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationRail
import androidx.compose.material3.NavigationRailItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfoV2
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavDestination
import androidx.navigation.NavDestination.Companion.hasRoute
import androidx.navigation.NavDestination.Companion.hierarchy
import androidx.navigation.NavGraph.Companion.findStartDestination
import androidx.navigation.NavHostController
import androidx.navigation.compose.currentBackStackEntryAsState
import androidx.navigation.compose.rememberNavController
import androidx.window.core.layout.WindowSizeClass
import app.netalizer.ui.navigation.LocalToolNavigator
import app.netalizer.ui.navigation.NetalizerNavHost
import app.netalizer.ui.navigation.ToolNavigator
import app.netalizer.ui.navigation.TopLevelDestination

/**
 * App shell: a bottom NavigationBar on compact widths, a NavigationRail from the medium
 * width class up (tablets, unfolded foldables, landscape phones).
 */
@Composable
fun NetalizerAppUi(navController: NavHostController = rememberNavController()) {
    val windowSizeClass = currentWindowAdaptiveInfoV2().windowSizeClass
    val useRail = windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)

    val backStackEntry by navController.currentBackStackEntryAsState()
    val currentDestination = backStackEntry?.destination
    val onSelect: (TopLevelDestination) -> Unit = { navController.navigateToTopLevel(it) }

    val toolNavigator = remember(navController) {
        ToolNavigator { tool, host -> navController.navigate(tool.route(host)) }
    }

    CompositionLocalProvider(LocalToolNavigator provides toolNavigator) {
        // NavHost must keep the same position in the composition whether the rail or the bar
        // is shown; otherwise a fold/unfold would recreate it and drop the back stack.
        Row(Modifier.fillMaxSize()) {
            if (useRail) {
                NavigationRail(Modifier.testTag("nav_rail")) {
                    Spacer(Modifier.weight(1f))
                    TopLevelDestination.entries.forEach { dest ->
                        val selected = currentDestination.isIn(dest)
                        NavigationRailItem(
                            selected = selected,
                            onClick = { onSelect(dest) },
                            icon = { DestinationIcon(dest, selected) },
                            label = { Text(stringResource(dest.label)) },
                            modifier = Modifier.testTag("nav_${dest.name}"),
                        )
                    }
                    Spacer(Modifier.weight(1f))
                }
            }
            Scaffold(
                modifier = Modifier
                    .weight(1f)
                    // When the rail is shown it already pads for the start-side insets.
                    .then(
                        if (useRail) Modifier.consumeWindowInsets(WindowInsets.safeDrawing.only(WindowInsetsSides.Start))
                        else Modifier,
                    ),
                contentWindowInsets = WindowInsets(0),
                bottomBar = {
                    if (!useRail) {
                        NavigationBar(Modifier.testTag("nav_bar")) {
                            TopLevelDestination.entries.forEach { dest ->
                                val selected = currentDestination.isIn(dest)
                                NavigationBarItem(
                                    selected = selected,
                                    onClick = { onSelect(dest) },
                                    icon = { DestinationIcon(dest, selected) },
                                    label = { Text(stringResource(dest.label)) },
                                    modifier = Modifier.testTag("nav_${dest.name}"),
                                )
                            }
                        }
                    }
                },
            ) { padding ->
                // Each screen has its own Scaffold; consuming the bar's padding stops them
                // from adding the navigation-bar inset a second time.
                NetalizerNavHost(
                    navController,
                    Modifier.padding(padding).consumeWindowInsets(padding),
                )
            }
        }
    }
}

@Composable
private fun DestinationIcon(dest: TopLevelDestination, selected: Boolean) {
    // Label is shown next to the icon, so the icon itself is decorative for TalkBack.
    Icon(painterResource(if (selected) dest.selectedIcon else dest.unselectedIcon), contentDescription = null)
}

private fun NavDestination?.isIn(dest: TopLevelDestination): Boolean =
    this?.hierarchy?.any { it.hasRoute(dest.graphClass) } == true

private fun NavHostController.navigateToTopLevel(dest: TopLevelDestination) {
    navigate(dest.graph) {
        // One back stack per tab: save the old tab's stack, restore the new tab's.
        popUpTo(graph.findStartDestination().id) { saveState = true }
        launchSingleTop = true
        restoreState = true
    }
}
