# Netalizer

A network diagnostics toolkit for Android, built with Material 3 and dynamic color:

- **Wi-Fi analyzer**: nearby networks with OUI vendor, security, band and channel, plus the connected network. Includes a live signal chart and a channel-overlap graph.
- **LAN device scanner**: sweeps the subnet. Identifies devices by reverse DNS, mDNS and NetBIOS names, OUI vendor and open service ports. Badges mark this device and the gateway. A detail screen offers quick actions.
- **Ping**: uses the system `ping` and falls back to TCP. Supports IPv4 and IPv6, with live stats and a latency chart.
- **Traceroute**: built on TTL-limited pings, with reverse DNS for each hop.
- **Port scanner**: TCP connect scan with Common, Top 100, Top 1000 and Custom presets. Reports open, closed and filtered ports, with names from the IANA service registry.
- **DNS lookup**:
  - Record types: A, AAAA, CNAME, MX, NS, TXT, SOA, SRV, PTR, CAA, HTTPS and SVCB.
  - Resolvers: system, Cloudflare, Google, Quad9 or a custom server.
  - Output is in `dig` style.
- **Whois**: RDAP, located through the IANA bootstrap registry, with a fallback to classic whois on port 43. Shows a summary card and the raw response.
- **Network info**: interface, IPs, gateway, DNS, Private DNS, MTU, Wi-Fi link details and cellular details. The external IP is looked up only when you ask.
- **Speed test**: latency, jitter, download and upload against Cloudflare's speed servers. Shows an animated gauge and keeps a result history.
- **History**: every finished run, with its full text report, stored only on the device.

Every result can be copied or shared. Long-press any IP address or host name to send it to another tool.

The app has no ads, analytics or tracking. Nothing leaves the device unless you start a tool that needs the network.

## Building

Requirements:

- JDK 17 or newer (the build is verified with JDK 17).
- Android SDK with **Platform 37.2** (`platforms;android-37.2`). Current AndroidX needs compileSdk 37.1 or newer.
- Android Studio is optional; the Gradle wrapper is included.

```sh
# point local.properties at your SDK (or set ANDROID_HOME)
echo "sdk.dir=$HOME/Library/Android/sdk" > local.properties

./gradlew assembleDebug                 # app/build/outputs/apk/debug/app-debug.apk
./gradlew assembleRelease               # R8-minified, unsigned (~3 MB)
./gradlew testDebugUnitTest             # JVM unit tests (parsers, validation, math)
./gradlew connectedDebugAndroidTest     # Compose UI tests (needs a device or emulator)
./gradlew lintDebug
```

The release build is unsigned. Sign it with your own key (`apksigner`), or add a `signingConfig`.

## Tech stack

- **Language and UI:** Kotlin, Jetpack Compose, Material 3. Dynamic color on Android 12+, with a teal fallback scheme.
- **Adaptive layout:** material3-adaptive window size classes switch between a navigation bar and a navigation rail. Tool screens use two panes on wide screens.
- **Navigation:** Navigation Compose with type-safe routes.
- **Architecture:** MVVM with ViewModel and StateFlow, coroutines and Hilt.
- **Storage:** DataStore for settings and Room for history.
- **Networking:** kotlinx.serialization, OkHttp and dnsjava.
- **Versions:** minSdk 26, targetSdk 37, compileSdk 37.2. All versions live in `gradle/libs.versions.toml`.

Implementation notes:

- **Kotlin version:** pinned to 2.4.x, because Hilt 2.61 can't read Kotlin 2.5 class metadata yet. Upgrade it together with Dagger.
- **Charts:** the signal, latency and channel charts and the speed gauge are drawn with Compose `Canvas`. There is no chart library.
- **OkHttp coroutines:** a small `Call.await()` extension is used instead of the separate `okhttp-coroutines` artifact.
- **Icons:** Material Symbols vector drawables (Apache 2.0).
- **Bundled data** in `app/src/main/assets`:
  - `oui.tsv`: IEEE MA-L vendor prefixes.
  - `ports.tsv`: IANA TCP service names.

  Both are regenerated from the public registries. The IANA RDAP bootstrap files are downloaded on first use and cached for a week.

## Permissions

| Permission | Used by | Why |
|---|---|---|
| `INTERNET` | All network tools | Pings, TCP probes, DNS queries, RDAP/whois, speed test |
| `ACCESS_NETWORK_STATE` | Info, LAN scanner, all tools | Read the active network, IPs, gateway, DNS servers; detect offline state |
| `ACCESS_WIFI_STATE` | Wi-Fi, Info | Read scan results and the connected link (RSSI, link speed, frequency) |
| `CHANGE_WIFI_STATE` | Wi-Fi | Request a Wi-Fi scan |
| `NEARBY_WIFI_DEVICES` (Android 13+) | Wi-Fi | Required for Wi-Fi scan results. Declared without the `neverForLocation` flag; see below. |
| `ACCESS_FINE_LOCATION` / `ACCESS_COARSE_LOCATION` | Wi-Fi, Info | Android returns scan results, SSID and BSSID only to apps with location permission and with Location turned on, **including on Android 13+**. The app never reads your location. |
| `ACCESS_LOCAL_NETWORK` (Android 17+) | LAN scanner, ping/traceroute/port scan to LAN addresses | Android 17 blocks traffic to local-network addresses unless this runtime permission is granted. The app asks for it on first use. |
| `READ_PHONE_STATE` | Info (optional) | Shows the cellular data network type (LTE, 5G). Requested only when you tap "Show network type". The rest of Info works without it. |

Every permission is requested in context, with an explanation, the first time a feature needs it. A permanently denied permission links to the app's system settings.

## Known limitations

These come from Android itself:

- **Wi-Fi scan throttling.** Android allows **4 scans per 2 minutes** per foreground app. Developer options has a toggle that disables throttling. The app tracks the budget and shows when the next scan is allowed. Between scans it shows the most recent cached results.
- **Location is required for Wi-Fi scans, even on Android 13+.** `NEARBY_WIFI_DEVICES` alone is enough only for apps that declare `neverForLocation`. A Wi-Fi analyzer can't honestly make that claim, because BSSIDs reveal location. The system Location toggle must also be on.
- **No MAC addresses on Android 10+.** Apps can't read the ARP table or `/proc/net/arp`. A LAN device shows a MAC address and vendor only when it reports one itself, over NetBIOS. Wi-Fi BSSIDs are still visible. Randomized (locally administered) BSSIDs are marked, because they have no vendor.
- **ICMP varies by device.** Ping runs `/system/bin/ping` (or `ping6`). Some ROMs and work profiles block it. In that case Netalizer falls back to timing TCP connections to port 443, and the UI shows which method was used. Traceroute needs a working `ping` with TTL support.
- **Emulator networking.** Under the Android emulator, user-mode NAT answers ICMP itself. Traceroute therefore reaches any target in one hop. The LAN scan only sees the virtual 10.0.2.0/24 network. Speed test throughput there is bursty and lower than the host's.
- **Android 17 local-network permission.** Without `ACCESS_LOCAL_NETWORK`, connections to LAN addresses time out silently and UDP sends fail. Netalizer detects this and offers the permission in a snackbar. DNS queries to the network's own resolver are exempt.
- **LAN scan size.** Subnets larger than /22 are limited to the device's /24 so a scan finishes in seconds. mDNS can also report hosts on other subnets. Only hosts inside the scanned subnet are listed.
- **Port scan "filtered".** "Filtered" means no reply arrived before the timeout, usually because a firewall dropped the packets. A slow host can look filtered too; raise the timeout to check. Only TCP is scanned, because UDP scans are unreliable without raw sockets.
- **"Top 1000" ports.** This list is an approximation. It is the frequency-ranked top 100, plus common high service ports, plus all well-known ports, capped at 1000. It is not nmap's exact list.
- **Whois.** Most registries now answer through RDAP. Some country-code TLDs only run port-43 whois, in formats that vary. The summary card is best-effort, and the raw response is always available. Registries can rate-limit repeated queries.
- **Speed test.** Results depend on the nearest Cloudflare location and are only indicative. Each direction is capped at 10 s or 250 MB. On a metered connection the screen shows a data-use warning.

Only scan hosts and networks you own or have permission to test.
