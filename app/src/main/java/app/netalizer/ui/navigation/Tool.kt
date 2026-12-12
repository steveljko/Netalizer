package app.netalizer.ui.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import app.netalizer.R

/** The tools on the Tools screen, and the targets of "send host to tool". */
enum class Tool(
    @param:StringRes val title: Int,
    @param:StringRes val description: Int,
    @param:DrawableRes val icon: Int,
    /** Whether the tool takes a host/IP target, i.e. appears in "send to tool" menus. */
    val acceptsHost: Boolean,
) {
    PING(R.string.tool_ping, R.string.tool_ping_desc, R.drawable.ic_network_ping, true),
    TRACEROUTE(R.string.tool_traceroute, R.string.tool_traceroute_desc, R.drawable.ic_route, true),
    PORT_SCAN(R.string.tool_port_scan, R.string.tool_port_scan_desc, R.drawable.ic_door_open, true),
    DNS(R.string.tool_dns, R.string.tool_dns_desc, R.drawable.ic_dns, true),
    WHOIS(R.string.tool_whois, R.string.tool_whois_desc, R.drawable.ic_travel_explore, true),
    SPEED_TEST(R.string.tool_speed_test, R.string.tool_speed_test_desc, R.drawable.ic_speed, false);

    fun route(host: String? = null): Any = when (this) {
        PING -> PingRoute(host)
        TRACEROUTE -> TracerouteRoute(host)
        PORT_SCAN -> PortScanRoute(host)
        DNS -> DnsLookupRoute(host)
        WHOIS -> WhoisRoute(host)
        SPEED_TEST -> SpeedTestRoute
    }
}
