package app.netalizer.data.settings

enum class ThemeMode { SYSTEM, LIGHT, DARK }

/** User-adjustable preferences. Defaults here are the single source of truth. */
data class UserSettings(
    val themeMode: ThemeMode = ThemeMode.SYSTEM,
    val dynamicColor: Boolean = true,
    val pingCount: Int = DEFAULT_PING_COUNT,
    val pingTimeoutSeconds: Int = DEFAULT_PING_TIMEOUT_S,
    val portScanConcurrency: Int = DEFAULT_PORT_CONCURRENCY,
) {
    companion object {
        const val DEFAULT_PING_COUNT = 10
        const val DEFAULT_PING_TIMEOUT_S = 2
        const val DEFAULT_PORT_CONCURRENCY = 128

        val PING_COUNT_RANGE = 1..100
        val PING_TIMEOUT_RANGE = 1..10
        val PORT_CONCURRENCY_RANGE = 8..512
    }
}
