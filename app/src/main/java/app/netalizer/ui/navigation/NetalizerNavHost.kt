package app.netalizer.ui.navigation

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.navigation.NavHostController
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.navigation
import androidx.navigation.toRoute
import app.netalizer.R
import app.netalizer.ui.screens.history.HistoryRoute
import app.netalizer.ui.screens.speedtest.SpeedTestRoute
import app.netalizer.ui.screens.settings.SettingsRoute
import app.netalizer.ui.screens.info.InfoRoute
import app.netalizer.ui.screens.portscan.PortScanRoute
import app.netalizer.ui.screens.dns.DnsRoute
import app.netalizer.ui.screens.whois.WhoisRoute
import app.netalizer.ui.screens.devices.DevicesRoute
import app.netalizer.ui.screens.devices.DeviceDetailRoute
import app.netalizer.ui.screens.wifi.WifiRoute
import app.netalizer.ui.screens.ping.PingRoute
import app.netalizer.ui.screens.traceroute.TracerouteRoute
import app.netalizer.ui.screens.tools.ToolsScreen

@Composable
fun NetalizerNavHost(navController: NavHostController, modifier: Modifier = Modifier) {
    val openSettings = { navController.navigate(SettingsRoute) { launchSingleTop = true } }
    val back: () -> Unit = { navController.navigateUp() }

    NavHost(navController = navController, startDestination = WifiGraph, modifier = modifier) {
        navigation<WifiGraph>(startDestination = WifiRoute) {
            composable<WifiRoute> {
                WifiRoute(onOpenSettings = openSettings)
            }
        }
        navigation<DevicesGraph>(startDestination = DevicesRoute) {
            composable<DevicesRoute> {
                DevicesRoute(onOpenSettings = openSettings, onOpenDevice = { ip -> navController.navigate(DeviceDetailRoute(ip)) })
            }
            composable<DeviceDetailRoute> { DeviceDetailRoute(onBack = back) }
        }
        navigation<ToolsGraph>(startDestination = ToolsRoute) {
            composable<ToolsRoute> {
                ToolsScreen(
                    onOpenTool = { tool -> navController.navigate(tool.route()) },
                    onOpenSettings = openSettings,
                    onOpenHistory = { navController.navigate(HistoryRoute) { launchSingleTop = true } },
                )
            }
            composable<HistoryRoute> {
                HistoryRoute(onBack = back, onOpenTool = { tool, host -> navController.navigate(tool.route(host)) })
            }
            composable<PingRoute> { PingRoute(onBack = back) }
            composable<TracerouteRoute> { TracerouteRoute(onBack = back) }
            composable<PortScanRoute> { PortScanRoute(onBack = back) }
            composable<DnsLookupRoute> { DnsRoute(onBack = back) }
            composable<WhoisRoute> { WhoisRoute(onBack = back) }
            composable<SpeedTestRoute> { SpeedTestRoute(onBack = back) }
        }
        navigation<InfoGraph>(startDestination = InfoRoute) {
            composable<InfoRoute> {
                InfoRoute(onOpenSettings = openSettings)
            }
        }
        composable<SettingsRoute> { SettingsRoute(onBack = back) }
    }
}
