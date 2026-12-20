package dev.jdtech.jellyfin.settings.domain

/**
 * The bitrate ladder offered by quality selectors (player streaming quality and download quality),
 * taken from jellyfin-web's quality options. 0 = no cap: the server uses the original file whenever
 * the profile allows it.
 */
object VideoQualities {
    val bitrates: List<Int> =
        listOf(
            0,
            120_000_000,
            80_000_000,
            40_000_000,
            20_000_000,
            10_000_000,
            8_000_000,
            6_000_000,
            4_000_000,
            3_000_000,
            1_500_000,
            720_000,
        )

    /**
     * Display label for a ladder rung, or null for the 0 ("original") rung — callers localize that
     * one themselves.
     */
    fun label(bitrate: Int): String? =
        when (bitrate) {
            120_000_000 -> "120 Mbps"
            80_000_000 -> "80 Mbps"
            40_000_000 -> "40 Mbps"
            20_000_000 -> "20 Mbps"
            10_000_000 -> "10 Mbps"
            8_000_000 -> "8 Mbps"
            6_000_000 -> "6 Mbps"
            4_000_000 -> "4 Mbps"
            3_000_000 -> "3 Mbps"
            1_500_000 -> "1.5 Mbps"
            720_000 -> "720 kbps"
            else -> null
        }

    /**
     * #769: the rungs a download can be asked for: the whole ladder when the server can transcode a
     * download down to one ([capped]), else the original only.
     */
    fun downloadChoices(capped: Boolean): List<Int> = if (capped) bitrates else listOf(0)

    /** #1241: the download quality setting's value for "ask each time", its default. */
    const val ASK_FOR_DOWNLOAD = -1

    /**
     * #1241: the rung a download starts at without the dialog, from the download quality [setting];
     * null when the dialog asks. A cap the server cannot apply ([capped] false) gives the original,
     * the only choice the dialog would offer then.
     */
    fun presetDownload(setting: Int, capped: Boolean): Int? =
        when {
            setting !in bitrates -> null
            !capped -> 0
            else -> setting
        }
}
