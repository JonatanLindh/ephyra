package dev.jdtech.jellyfin.testing

import dev.jdtech.jellyfin.application.device.port.NetworkConnectivity
import dev.jdtech.jellyfin.application.settings.port.PlayerSettings
import dev.jdtech.jellyfin.domain.playback.model.AutoPlayNextSetting
import dev.jdtech.jellyfin.domain.playback.model.QualityNetwork

/**
 * The player settings of the tests, with the defaults of the app's preferences (#970). The caps are
 * kept per network in [maxBitrates]; a network without one plays the original (0).
 */
class FakePlayerSettings(
    override var backend: String = "exoplayer",
    override var backgroundAudio: Boolean = false,
    override var autoPlayNext: AutoPlayNextSetting = AutoPlayNextSetting.SERVER,
    override var upNextCard: Boolean = true,
    override var trickplay: Boolean = true,
    override var matchRefreshRate: Boolean = false,
    override var directPlayDolbyVision: Boolean = true,
    override var preferredAudioLanguage: String? = null,
    override var preferOriginalAudioLanguage: Boolean = false,
    val maxBitrates: MutableMap<QualityNetwork, Int> = mutableMapOf(),
) : PlayerSettings {
    override fun maxBitrate(network: QualityNetwork): Int = maxBitrates[network] ?: 0

    override fun setMaxBitrate(network: QualityNetwork, bitrate: Int) {
        maxBitrates[network] = bitrate
    }
}

/** Connectivity that is online on [network], metered on mobile data, never roaming (#970). */
class FakeNetworkConnectivity(var network: QualityNetwork = QualityNetwork.WIFI) :
    NetworkConnectivity {
    override fun isOnline() = true

    override fun isMetered() = network == QualityNetwork.MOBILE

    override fun isRoaming() = false
}
