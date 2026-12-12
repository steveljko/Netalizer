package app.netalizer.ui.navigation

import kotlinx.serialization.Serializable

// Top-level graphs (one per navigation bar item). Each graph owns its own back stack.
@Serializable data object WifiGraph
@Serializable data object DevicesGraph
@Serializable data object ToolsGraph
@Serializable data object InfoGraph

// Start screens of each graph.
@Serializable data object WifiRoute
@Serializable data object DevicesRoute
@Serializable data object ToolsRoute
@Serializable data object InfoRoute

@Serializable data object SettingsRoute
@Serializable data object HistoryRoute
@Serializable data class DeviceDetailRoute(val ip: String)

/** Tool screens. [host] pre-fills the target when another screen sends a host here. */
@Serializable data class PingRoute(val host: String? = null)
@Serializable data class TracerouteRoute(val host: String? = null)
@Serializable data class PortScanRoute(val host: String? = null)
@Serializable data class DnsLookupRoute(val host: String? = null)
@Serializable data class WhoisRoute(val host: String? = null)
@Serializable data object SpeedTestRoute
