package dev.jdtech.jellyfin.player.local.di

import dev.jdtech.jellyfin.application.playback.port.PlaybackMedia
import dev.jdtech.jellyfin.domain.playback.model.QualityNetwork
import dev.jdtech.jellyfin.settings.presentation.enums.AppVariant
import dev.jdtech.jellyfin.testing.FakeNetworkConnectivity
import dev.jdtech.jellyfin.testing.FakePlayerSettings
import dev.jdtech.jellyfin.testing.fakeRole
import kotlin.test.assertEquals
import org.junit.jupiter.api.Test

/** CE (#837), #970: the phone app follows the network for its cap; the TV app has one cap. */
class ResolvePlaybackModuleTest {
    private val media =
        fakeRole<PlaybackMedia> { _, method, _ -> error("Unexpected ${method.name}") }
    private val settings =
        FakePlayerSettings(
            maxBitrates =
                mutableMapOf(QualityNetwork.WIFI to 8_000_000, QualityNetwork.MOBILE to 720_000),
        )
    private val metered = FakeNetworkConnectivity(QualityNetwork.MOBILE)

    @Test
    fun `the phone app takes the mobile cap on a metered network`() {
        val resolve =
            ResolvePlaybackModule.provideResolvePlayback(media, settings, metered, AppVariant.PHONE)

        assertEquals(QualityNetwork.MOBILE, resolve.qualityNetwork())
        assertEquals(720_000, resolve.maxBitrateSetting())
    }

    @Test
    fun `the TV app keeps its one cap on a metered network`() {
        val resolve =
            ResolvePlaybackModule.provideResolvePlayback(media, settings, metered, AppVariant.TV)

        assertEquals(QualityNetwork.WIFI, resolve.qualityNetwork())
        assertEquals(8_000_000, resolve.maxBitrateSetting())
    }
}
