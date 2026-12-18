package dev.jdtech.jellyfin.server.jellyfin

import android.app.Application
import android.media.MediaCodecInfo.CodecCapabilities
import android.media.MediaCodecInfo.CodecProfileLevel
import android.media.MediaFormat
import dev.jdtech.jellyfin.player.DeviceCodecProbe
import kotlin.test.assertEquals
import org.jellyfin.sdk.model.api.ProfileConditionValue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.extension.ExtendWith
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.junit.jupiter.RobolectricExtension
import org.robolectric.shadows.MediaCodecInfoBuilder
import org.robolectric.shadows.ShadowMediaCodecList

/**
 * #1029, end to end: an AV1 decoder as `MediaCodecList` reports it, through the real probe, to the
 * conditions the device profile sends. The probe found no AV1 profiles, so the export said `"av1":
 * []` and the profile held AV1 to nothing but its range.
 */
@ExtendWith(RobolectricExtension::class)
@Config(sdk = [34], application = Application::class)
class Av1DecoderProbeTest {

    private fun addAv1Decoder(vararg profiles: Int) {
        val profileLevels =
            profiles
                .map { p ->
                    CodecProfileLevel().apply {
                        profile = p
                        level = CodecProfileLevel.AV1Level51
                    }
                }
                .toTypedArray()
        ShadowMediaCodecList.addCodec(
            MediaCodecInfoBuilder.newBuilder()
                .setName("c2.test.av1.decoder")
                .setIsEncoder(false)
                .setCapabilities(
                    MediaCodecInfoBuilder.CodecCapabilitiesBuilder.newBuilder()
                        .setMediaFormat(
                            MediaFormat.createVideoFormat(
                                MediaFormat.MIMETYPE_VIDEO_AV1,
                                3840,
                                2160,
                            ),
                        )
                        .setColorFormats(intArrayOf(CodecCapabilities.COLOR_FormatYUV420Flexible))
                        .setIsEncoder(false)
                        .setProfileLevels(profileLevels)
                        .build(),
                )
                .build(),
        )
    }

    private fun av1Conditions(): Map<ProfileConditionValue, String?> {
        val probed = DeviceCodecProbe(RuntimeEnvironment.getApplication()).probedCodecsSnapshot()
        return JellyfinDeviceProfiles.buildDeviceProfile(probed)
            .codecProfiles
            .single { it.codec == "av1" && it.container == "mkv" }
            .conditions
            .associate { it.property to it.value }
    }

    @Test
    fun `an 8-bit AV1 decoder holds AV1 to 8 bits`() {
        addAv1Decoder(CodecProfileLevel.AV1ProfileMain8)

        val conditions = av1Conditions()

        assertEquals("Main", conditions[ProfileConditionValue.VIDEO_PROFILE])
        assertEquals("8", conditions[ProfileConditionValue.VIDEO_BIT_DEPTH])
    }

    @Test
    fun `a Main 10 HDR10 AV1 decoder takes 10 bits`() {
        // The OPPO CPH2359 of #1029: c2.mtk.av1.decoder reports Main 8 and Main 10 HDR10.
        addAv1Decoder(CodecProfileLevel.AV1ProfileMain8, CodecProfileLevel.AV1ProfileMain10HDR10)

        val conditions = av1Conditions()

        assertEquals("Main", conditions[ProfileConditionValue.VIDEO_PROFILE])
        assertEquals("10", conditions[ProfileConditionValue.VIDEO_BIT_DEPTH])
    }

    @Test
    fun `the probe lists the decoder's AV1 profiles`() {
        addAv1Decoder(CodecProfileLevel.AV1ProfileMain8, CodecProfileLevel.AV1ProfileMain10)

        val probed = DeviceCodecProbe(RuntimeEnvironment.getApplication()).probedCodecsSnapshot()

        assertEquals(setOf("Main 8", "Main 10"), probed.videoCodecProfiles["av1"])
    }
}
