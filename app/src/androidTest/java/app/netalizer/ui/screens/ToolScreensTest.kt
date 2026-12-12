package app.netalizer.ui.screens

import androidx.annotation.StringRes
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.hasContentDescription
import androidx.test.platform.app.InstrumentationRegistry
import app.netalizer.R
import app.netalizer.core.validation.HostError
import app.netalizer.core.validation.PortError
import app.netalizer.data.db.HistoryEntity
import app.netalizer.data.db.SpeedTestEntity
import app.netalizer.tools.dns.DnsRecordType
import app.netalizer.tools.portscan.PortPreset
import app.netalizer.tools.portscan.PortResult
import app.netalizer.tools.portscan.PortState
import app.netalizer.ui.navigation.Tool
import app.netalizer.ui.screens.dns.DnsScreen
import app.netalizer.ui.screens.dns.DnsUiState
import app.netalizer.ui.screens.history.HistoryScreen
import app.netalizer.ui.screens.history.HistoryUiState
import app.netalizer.ui.screens.ping.PingScreen
import app.netalizer.ui.screens.ping.PingUiState
import app.netalizer.ui.screens.portscan.PortScanScreen
import app.netalizer.ui.screens.portscan.PortScanUiState
import app.netalizer.ui.screens.speedtest.SpeedTestScreen
import app.netalizer.ui.screens.speedtest.SpeedTestUiState
import app.netalizer.ui.screens.traceroute.TracerouteScreen
import app.netalizer.ui.screens.traceroute.TracerouteUiState
import app.netalizer.ui.screens.whois.WhoisScreen
import app.netalizer.ui.screens.whois.WhoisUiState
import app.netalizer.ui.theme.NetalizerTheme
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test

class ToolScreensTest {
    @get:Rule val compose = createComposeRule()
    private fun str(@StringRes id: Int, vararg args: Any) = InstrumentationRegistry.getInstrumentation().targetContext.getString(id, *args)

    @Test fun ping_typingAndStarting_callsViewModel() {
        val typed = StringBuilder(); var started = 0
        compose.setContent {
            NetalizerTheme(dynamicColor = false) {
                PingScreen(PingUiState(), emptyList(), {}, { typed.append(it) }, {}, {}, {}, {}, {}, { started++ }, {}, {})
            }
        }
        compose.onNodeWithTag("host_input").performTextInput("example.com")
        compose.onNodeWithTag("start_button").performClick()
        assertEquals("example.com", typed.toString()); assertEquals(1, started)
    }

    @Test fun ping_hostError_isShown() {
        compose.setContent {
            NetalizerTheme(dynamicColor = false) {
                PingScreen(PingUiState(host = "bad host", hostError = HostError.INVALID_CHARACTERS), emptyList(), {}, {}, {}, {}, {}, {}, {}, {}, {}, {})
            }
        }
        compose.onNodeWithTag("host_input").assertIsDisplayed()
        compose.onNodeWithText(str(R.string.host_error_chars), substring = true).assertIsDisplayed()
    }

    @Test fun traceroute_runningShowsStop() {
        var stopped = 0
        compose.setContent {
            NetalizerTheme(dynamicColor = false) {
                TracerouteScreen(TracerouteUiState(host = "example.com", running = true, target = "example.com"), emptyList(), {}, {}, {}, {}, {}, {}, { stopped++ }, {})
            }
        }
        compose.onNodeWithTag("stop_button").performClick()
        assertEquals(1, stopped)
    }

    @Test fun portScan_customPreset_showsFieldAndError() {
        compose.setContent {
            NetalizerTheme(dynamicColor = false) {
                PortScanScreen(
                    PortScanUiState(preset = PortPreset.CUSTOM, customPorts = "80-20", customError = PortError.BAD_RANGE, customErrorToken = "80-20"),
                    emptyList(), {}, {}, {}, {}, {}, {}, {}, {}, {}, {},
                )
            }
        }
        compose.onNodeWithTag("custom_ports").assertIsDisplayed()
        compose.onNodeWithText(str(R.string.ports_error_bad_range, "80-20")).assertIsDisplayed()
    }

    @Test fun portScan_invalidOptions_disableStart_andResultsListed() {
        val results = listOf(PortResult(22, PortState.OPEN, 3.0), PortResult(23, PortState.CLOSED, 1.0))
        compose.setContent {
            NetalizerTheme(dynamicColor = false) {
                PortScanScreen(
                    PortScanUiState(concurrency = "0", target = "10.0.0.1", total = 2, done = 2, results = results, openCount = 1, closedCount = 1),
                    emptyList(), {}, {}, {}, {}, {}, {}, {}, {}, {}, {},
                )
            }
        }
        compose.onNodeWithTag("start_button").assertIsNotEnabled()
        // Rows expose one merged description ("Port 22, Open, …") for TalkBack.
        compose.onNodeWithTag("results_list").performScrollToNode(hasContentDescription("Port 22,", substring = true))
        compose.onNodeWithContentDescription("Port 22,", substring = true).assertIsDisplayed()
        compose.onNodeWithContentDescription("Port 23,", substring = true).assertDoesNotExist() // only open ports shown by default
    }

    @Test fun dns_recordTypeChipsCallBack() {
        val picked = mutableListOf<DnsRecordType>()
        compose.setContent {
            NetalizerTheme(dynamicColor = false) {
                DnsScreen(DnsUiState(), emptyList(), {}, {}, { picked += it }, {}, {}, {}, {})
            }
        }
        // Types sit in one horizontally scrolling row; later chips need scrolling into view.
        compose.onNodeWithText("MX").performScrollTo().performClick()
        compose.onNodeWithText("CAA").performScrollTo().performClick()
        assertEquals(listOf(DnsRecordType.MX, DnsRecordType.CAA), picked)
        compose.onNodeWithTag("start_button").assertIsEnabled()
    }

    @Test fun whois_invalidInput_showsError() {
        compose.setContent {
            NetalizerTheme(dynamicColor = false) { WhoisScreen(WhoisUiState(query = "nope", invalid = true), emptyList(), {}, {}, {}, {}, {}) }
        }
        compose.onNodeWithText(str(R.string.whois_invalid)).assertIsDisplayed()
    }

    @Test fun speedTest_showsResults_andDeletesPastEntry() {
        val deleted = mutableListOf<Long>()
        val past = listOf(SpeedTestEntity(id = 7, timestamp = 0, pingMs = 12.0, jitterMs = 1.0, downloadMbps = 250.0, uploadMbps = 40.0, server = "FRA", networkType = "WIFI"))
        compose.setContent {
            NetalizerTheme(dynamicColor = false) {
                SpeedTestScreen(
                    SpeedTestUiState(finished = true, downloadMbps = 250.0, uploadMbps = 40.0, pingMs = 12.0, jitterMs = 1.0, server = "FRA"),
                    past, {}, {}, {}, { deleted += it }, {}, {},
                )
            }
        }
        compose.onNodeWithText(str(R.string.speed_server, "FRA")).assertIsDisplayed()
        compose.onNodeWithTag("start_button").assertIsEnabled()
        compose.onNodeWithContentDescription(str(R.string.speed_delete_desc, "").trim(), substring = true).performClick()
        assertEquals(listOf(7L), deleted)
    }

    @Test fun history_empty_andClearConfirmation() {
        compose.setContent {
            NetalizerTheme(dynamicColor = false) {
                HistoryScreen(HistoryUiState(loading = false), {}, { _, _ -> }, {}, {}, {}, {})
            }
        }
        compose.onNodeWithText(str(R.string.history_empty_title)).assertIsDisplayed()
    }

    @Test fun history_clearAll_requiresConfirmation() {
        var cleared = 0
        val entry = HistoryEntity(id = 1, tool = Tool.PING.name, target = "example.com", summary = "10/10 received", details = "...", timestamp = 0)
        compose.setContent {
            NetalizerTheme(dynamicColor = false) {
                HistoryScreen(
                    HistoryUiState(loading = false, entries = listOf(entry), toolsPresent = listOf(Tool.PING)),
                    {}, { _, _ -> }, {}, {}, {}, { cleared++ },
                )
            }
        }
        compose.onNodeWithText("example.com").assertIsDisplayed()
        compose.onNodeWithTag("history_clear").performClick()
        assertEquals(0, cleared)
        compose.onNodeWithText(str(R.string.history_clear_confirm_title)).assertIsDisplayed()
        compose.onNodeWithText(str(R.string.history_clear)).performClick()
        assertEquals(1, cleared)
    }
}
