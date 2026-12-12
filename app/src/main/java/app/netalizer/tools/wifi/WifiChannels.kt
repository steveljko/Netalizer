package app.netalizer.tools.wifi

enum class WifiBand(val label: String) {
    GHZ_2_4("2.4 GHz"), GHZ_5("5 GHz"), GHZ_6("6 GHz"), GHZ_60("60 GHz"), UNKNOWN("?");
}

/** Frequency ↔ channel math for 802.11 (IEEE 802.11-2020 Annex E). */
object WifiChannels {
    fun bandOf(frequencyMhz: Int): WifiBand = when (frequencyMhz) {
        in 2400..2500 -> WifiBand.GHZ_2_4
        in 4900..5899 -> WifiBand.GHZ_5
        in 5925..7125 -> WifiBand.GHZ_6
        in 57000..71000 -> WifiBand.GHZ_60
        else -> WifiBand.UNKNOWN
    }

    fun channelOf(frequencyMhz: Int): Int? = when {
        frequencyMhz == 2484 -> 14
        frequencyMhz in 2412..2472 -> (frequencyMhz - 2407) / 5
        frequencyMhz in 5160..5885 -> (frequencyMhz - 5000) / 5
        frequencyMhz in 4910..4980 -> (frequencyMhz - 4000) / 5
        frequencyMhz == 5935 -> 2
        frequencyMhz in 5955..7115 -> (frequencyMhz - 5950) / 5
        frequencyMhz in 58320..70200 -> (frequencyMhz - 56160) / 2160
        else -> null
    }

    fun frequencyOf(channel: Int, band: WifiBand): Int? = when (band) {
        WifiBand.GHZ_2_4 -> when (channel) { 14 -> 2484; in 1..13 -> 2407 + channel * 5; else -> null }
        WifiBand.GHZ_5 -> if (channel in 32..177) 5000 + channel * 5 else null
        WifiBand.GHZ_6 -> when (channel) { 2 -> 5935; in 1..233 -> 5950 + channel * 5; else -> null }
        else -> null
    }
}
