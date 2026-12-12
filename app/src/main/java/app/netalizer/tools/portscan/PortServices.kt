package app.netalizer.tools.portscan

import android.content.Context

/**
 * Port → service name, from the IANA registry (bundled as assets/ports.tsv), with a small
 * built-in table so common names work before the asset is loaded and in unit tests.
 */
object PortServices {
    private val builtIn = mapOf(
        20 to "ftp-data", 21 to "ftp", 22 to "ssh", 23 to "telnet", 25 to "smtp", 53 to "domain", 67 to "dhcp", 69 to "tftp",
        80 to "http", 88 to "kerberos", 110 to "pop3", 111 to "rpcbind", 119 to "nntp", 123 to "ntp", 135 to "msrpc",
        137 to "netbios-ns", 139 to "netbios-ssn", 143 to "imap", 161 to "snmp", 179 to "bgp", 389 to "ldap", 443 to "https",
        445 to "microsoft-ds", 465 to "submissions", 514 to "syslog", 515 to "printer", 548 to "afp", 554 to "rtsp",
        587 to "submission", 631 to "ipp", 636 to "ldaps", 853 to "domain-s", 873 to "rsync", 993 to "imaps", 995 to "pop3s",
        1433 to "ms-sql-s", 1723 to "pptp", 1883 to "mqtt", 1900 to "ssdp", 2049 to "nfs", 3306 to "mysql", 3389 to "ms-wbt-server",
        5353 to "mdns", 5432 to "postgresql", 5900 to "vnc", 6379 to "redis", 8008 to "http-alt", 8009 to "ajp13",
        8080 to "http-alt", 8443 to "https-alt", 8883 to "secure-mqtt", 9100 to "jetdirect", 27017 to "mongodb", 62078 to "iphone-sync",
    )

    @Volatile private var table: Map<Int, String> = builtIn

    fun nameOf(port: Int): String? = table[port] ?: builtIn[port]

    fun label(port: Int): String = nameOf(port)?.let { "$port ($it)" } ?: port.toString()

    /** Loads the full IANA table. Cheap (~6k lines); call from a background thread. */
    fun load(context: Context) {
        if (table.size > builtIn.size) return
        val map = HashMap<Int, String>(8_000)
        runCatching {
            context.assets.open("ports.tsv").bufferedReader().useLines { lines ->
                lines.forEach { line ->
                    val tab = line.indexOf('\t')
                    if (tab > 0) line.substring(0, tab).toIntOrNull()?.let { map[it] = line.substring(tab + 1) }
                }
            }
        }
        table = builtIn + map
    }
}
