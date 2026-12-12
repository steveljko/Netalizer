package app.netalizer.ui.navigation

import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import app.netalizer.R
import kotlin.reflect.KClass

enum class TopLevelDestination(
    val graph: Any,
    val graphClass: KClass<*>,
    @param:StringRes val label: Int,
    @param:DrawableRes val selectedIcon: Int,
    @param:DrawableRes val unselectedIcon: Int,
) {
    WIFI(WifiGraph, WifiGraph::class, R.string.nav_wifi, R.drawable.ic_wifi_filled, R.drawable.ic_wifi_outlined),
    DEVICES(DevicesGraph, DevicesGraph::class, R.string.nav_devices, R.drawable.ic_devices_filled, R.drawable.ic_devices_outlined),
    TOOLS(ToolsGraph, ToolsGraph::class, R.string.nav_tools, R.drawable.ic_handyman_filled, R.drawable.ic_handyman_outlined),
    INFO(InfoGraph, InfoGraph::class, R.string.nav_info, R.drawable.ic_info_filled, R.drawable.ic_info_outlined),
}
