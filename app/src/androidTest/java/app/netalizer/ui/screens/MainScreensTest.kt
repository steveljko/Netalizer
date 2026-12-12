package app.netalizer.ui.screens

import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasTestTag
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.hasContentDescription
import androidx.test.platform.app.InstrumentationRegistry
import app.netalizer.R
import app.netalizer.data.network.NetworkSnapshot
import app.netalizer.data.network.Transport
import app.netalizer.tools.lan.LanDevice
import app.netalizer.tools.wifi.Security
import app.netalizer.tools.wifi.SecurityInfo
import app.netalizer.tools.wifi.WifiBand
import app.netalizer.tools.wifi.WifiNetwork
import app.netalizer.tools.wifi.WifiPrecondition
import app.netalizer.ui.screens.devices.DevicesPrecondition
import app.netalizer.ui.screens.devices.DevicesScreen
import app.netalizer.ui.screens.devices.DevicesUiState
import app.netalizer.ui.screens.devices.ScanProgress
import app.netalizer.ui.screens.info.InfoScreen
import app.netalizer.ui.screens.info.InfoUiState
import app.netalizer.ui.screens.wifi.WifiScreen
import app.netalizer.ui.screens.wifi.WifiUiState
import app.netalizer.ui.theme.NetalizerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

/** One test class per top-level tab, driving the stateless screen with fake state. */
class MainScreensTest {
    @get:Rule val compose = createComposeRule()
    private fun str(@StringRes id: Int) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id)

    private val network = WifiNetwork(
        ssid = "HomeNet", bssid = "aa:bb:cc:dd:ee:ff", rssi = -55, frequencyMhz = 5180, centerFrequencyMhz = 5190,
        channelWidthMhz = 40, band = WifiBand.GHZ_5, channel = 36,
        security = SecurityInfo(listOf(Security.entries.last()), enterprise = false, wps = false),
        standard = null, vendor = "Acme Networks", randomizedBssid = false, seenAtMillis = System.currentTimeMillis(),
    )

    @Test fun wifi_permissionMissing_showsRationale() {
        compose.setContent {
            NetalizerTheme(dynamicColor = false) {
                WifiScreen(WifiUiState(precondition = WifiPrecondition.PERMISSION_MISSING), {}, {}, {}, {}, {}, {})
            }
        }
        compose.onNodeWithTag("wifi_rationale").assertIsDisplayed()
    }

    @Test fun wifi_listsNetworks_andScanButtonWorks() {
        var scans = 0
        compose.setContent {
            NetalizerTheme(dynamicColor = false) {
                WifiScreen(WifiUiState(networks = listOf(network), allNetworks = listOf(network)), {}, { scans++ }, {}, {}, {}, {})
            }
        }
        // Each network card is one TalkBack node: "HomeNet, -55 dBm, …".
        compose.onNodeWithTag("wifi_list").performScrollToNode(hasContentDescription("HomeNet,", substring = true))
        compose.onNodeWithContentDescription("HomeNet,", substring = true).assertIsDisplayed()
        compose.onNodeWithTag("wifi_scan").performClick()
        assertEquals(1, scans)
    }

    @Test fun devices_listShowsBadges_andOpensDetail() {
        val opened = mutableListOf<String>()
        val devices = listOf(
            LanDevice(ip = "192.168.1.1", sortKey = 1, isGateway = true, rttMs = 1.2, hostname = "router.lan"),
            LanDevice(ip = "192.168.1.20", sortKey = 20, isSelf = true),
        )
        compose.setContent {
            NetalizerTheme(dynamicColor = false) {
                DevicesScreen(
                    DevicesUiState(progress = ScanProgress(subnet = "192.168.1.0/24", finishedAt = 1), devices = devices, totalDevices = 2),
                    {}, { opened += it }, {}, {}, {}, {}, {}, {},
                )
            }
        }
        compose.onNodeWithText(str(R.string.devices_gateway)).assertIsDisplayed()
        compose.onNodeWithText("router.lan").performClick()
        assertEquals(listOf("192.168.1.1"), opened)
    }

    @Test fun devices_permissionMissing_hidesScanAction() {
        compose.setContent {
            NetalizerTheme(dynamicColor = false) {
                DevicesScreen(DevicesUiState(precondition = DevicesPrecondition.PERMISSION_MISSING), {}, {}, {}, {}, {}, {}, {}, {})
            }
        }
        compose.onNodeWithTag("devices_scan").assertDoesNotExist()
    }

    @Test fun info_offline_showsEmptyState() {
        compose.setContent { NetalizerTheme(dynamicColor = false) { InfoScreen(InfoUiState(), {}, {}, {}) } }
        compose.onNodeWithText(str(R.string.info_offline_title)).assertIsDisplayed()
    }

    @Test fun info_connected_showsAddresses() {
        val snap = NetworkSnapshot(
            connected = true, transports = listOf(Transport.ETHERNET), ipv4 = listOf("192.168.1.20/24"),
            gatewayV4 = "192.168.1.1", dnsServers = listOf("1.1.1.1"), validated = true,
        )
        compose.setContent { NetalizerTheme(dynamicColor = false) { InfoScreen(InfoUiState(network = snap), {}, {}, {}) } }
        compose.onNodeWithTag("info_list").performScrollToNode(hasText("192.168.1.1", substring = true))
        compose.onNodeWithText("192.168.1.1", substring = true).assertIsDisplayed()
    }
}
