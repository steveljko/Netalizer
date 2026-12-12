package app.netalizer.data.network

enum class Transport { WIFI, CELLULAR, ETHERNET, VPN, BLUETOOTH, OTHER }

enum class PrivateDnsMode { OFF, AUTOMATIC, STRICT, UNKNOWN }

/** Wi-Fi generation as Android reports it (API 30+). */
enum class WifiStandard(val label: String) {
    LEGACY("802.11a/b/g"),
    WIFI_4("Wi-Fi 4 (802.11n)"),
    WIFI_5("Wi-Fi 5 (802.11ac)"),
    WIFI_6("Wi-Fi 6 (802.11ax)"),
    WIFI_6E("Wi-Fi 6E (802.11ax, 6 GHz)"),
    WIFI_7("Wi-Fi 7 (802.11be)"),
    WIGIG("WiGig (802.11ad)");

    companion object {
        /** Maps ScanResult/WifiInfo WIFI_STANDARD_* constants. */
        fun from(code: Int, frequencyMhz: Int): WifiStandard? = when (code) {
            1 -> LEGACY
            4 -> WIFI_4
            5 -> WIFI_5
            6 -> if (frequencyMhz >= 5925) WIFI_6E else WIFI_6
            7 -> WIGIG
            8 -> WIFI_7
            else -> null
        }
    }
}

data class WifiLink(
    val ssid: String?,
    val bssid: String?,
    val rssi: Int?,
    val linkSpeedMbps: Int?,
    val txLinkSpeedMbps: Int?,
    val rxLinkSpeedMbps: Int?,
    val frequencyMhz: Int?,
    val standard: WifiStandard?,
)

data class NetworkSnapshot(
    val connected: Boolean,
    val transports: List<Transport> = emptyList(),
    val interfaceName: String? = null,
    /** Addresses with prefix, e.g. "192.168.1.23/24". */
    val ipv4: List<String> = emptyList(),
    val ipv6: List<String> = emptyList(),
    val gatewayV4: String? = null,
    val gatewayV6: String? = null,
    val dnsServers: List<String> = emptyList(),
    val searchDomains: String? = null,
    val proxy: String? = null,
    val mtu: Int? = null,
    val privateDns: PrivateDnsMode = PrivateDnsMode.UNKNOWN,
    val privateDnsServer: String? = null,
    val validated: Boolean = false,
    val metered: Boolean = false,
    val downstreamKbps: Int? = null,
    val upstreamKbps: Int? = null,
    val signalStrength: Int? = null,
    val wifi: WifiLink? = null,
) {
    val primaryTransport: Transport? get() =
        transports.firstOrNull { it == Transport.VPN } ?: transports.firstOrNull()

    companion object {
        val Disconnected = NetworkSnapshot(connected = false)
    }
}
