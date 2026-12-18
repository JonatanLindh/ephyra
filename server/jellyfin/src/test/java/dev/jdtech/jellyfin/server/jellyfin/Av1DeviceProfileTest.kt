package dev.jdtech.jellyfin.server.jellyfin

import dev.jdtech.jellyfin.domain.playback.model.ProbedCodecs
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.jellyfin.sdk.model.api.DeviceProfile
import org.jellyfin.sdk.model.api.ProfileCondition
import org.jellyfin.sdk.model.api.ProfileConditionType
import org.jellyfin.sdk.model.api.ProfileConditionValue
import org.junit.jupiter.api.Test

/**
 * #1029: what the device profile lets the server direct-play of AV1. The server reports 8-bit and
 * 10-bit AV1 both as profile `Main`; only the bit depth tells them apart.
 */
class Av1DeviceProfileTest {

    /** An AV1 stream as the server describes it (the test server's two clips). */
    private data class Stream(val profile: String, val bitDepth: Int, val rangeType: String = "SDR")

    private val eightBit = Stream("Main", 8)
    private val tenBit = Stream("Main", 10)

    private fun probed(vararg av1Profiles: String) =
        ProbedCodecs(
            videoCodecProfiles = mapOf("h264" to setOf("high"), "av1" to setOf(*av1Profiles)),
            audioCodecs = setOf("aac"),
        )

    /**
     * Whether the server's codec conditions let [stream] direct-play in [container], the way
     * Jellyfin's `ConditionProcessor` reads them: every codec profile of AV1 whose apply conditions
     * hold must have all its conditions hold.
     */
    private fun directPlays(profile: DeviceProfile, stream: Stream, container: String = "mkv") =
        profile.directPlayProfiles.any {
            it.container == container && "av1" in it.videoCodec.orEmpty().split(",")
        } &&
            profile.codecProfiles
                .filter { it.codec == "av1" && it.container == container }
                .filter { codecProfile -> codecProfile.applyConditions.all { holds(it, stream) } }
                .all { codecProfile -> codecProfile.conditions.all { holds(it, stream) } }

    private fun holds(condition: ProfileCondition, stream: Stream): Boolean {
        val actual =
            when (condition.property) {
                ProfileConditionValue.VIDEO_PROFILE -> stream.profile
                ProfileConditionValue.VIDEO_BIT_DEPTH -> stream.bitDepth.toString()
                ProfileConditionValue.VIDEO_RANGE_TYPE -> stream.rangeType
                else -> error("no value for ${condition.property} in this test")
            }
        val expected = condition.value.orEmpty()
        return when (condition.condition) {
            ProfileConditionType.EQUALS_ANY ->
                expected.split("|").any { it.equals(actual, ignoreCase = true) }
            ProfileConditionType.LESS_THAN_EQUAL -> actual.toInt() <= expected.toInt()
            else -> error("no ${condition.condition} in this test")
        }
    }

    @Test
    fun `a device that decodes only 8-bit AV1 direct-plays 8-bit and not 10-bit`() {
        val profile = JellyfinDeviceProfiles.buildDeviceProfile(probed("Main 8"))

        for (container in listOf("mkv", "mp4", "webm")) {
            assertTrue(directPlays(profile, eightBit, container), "8-bit in $container")
            assertFalse(directPlays(profile, tenBit, container), "10-bit in $container")
        }
    }

    @Test
    fun `a device that decodes 8-bit and 10-bit AV1 direct-plays both`() {
        for (tenBitProfile in listOf("Main 10", "Main 10 HDR10", "Main 10 HDR10+")) {
            val profile = JellyfinDeviceProfiles.buildDeviceProfile(probed("Main 8", tenBitProfile))

            assertTrue(directPlays(profile, eightBit), "8-bit with $tenBitProfile")
            assertTrue(directPlays(profile, tenBit), "10-bit with $tenBitProfile")
        }
    }

    @Test
    fun `the av1 conditions name the server's profile and the bit depth`() {
        val conditions =
            JellyfinDeviceProfiles.buildDeviceProfile(probed("Main 8", "Main 10"))
                .codecProfiles
                .single { it.codec == "av1" && it.container == "mkv" }
                .conditions
                .associateBy { it.property }

        assertEquals("Main", conditions.getValue(ProfileConditionValue.VIDEO_PROFILE).value)
        val bitDepth = conditions.getValue(ProfileConditionValue.VIDEO_BIT_DEPTH)
        assertEquals(ProfileConditionType.LESS_THAN_EQUAL, bitDepth.condition)
        assertEquals("10", bitDepth.value)
    }

    @Test
    fun `AV1 High and Professional are not direct-played`() {
        val profile = JellyfinDeviceProfiles.buildDeviceProfile(probed("Main 8", "Main 10"))

        assertFalse(directPlays(profile, Stream("High", 8)))
        assertFalse(directPlays(profile, Stream("Professional", 10)))
    }

    @Test
    fun `av1 without any decoder is not direct-played`() {
        val profile =
            JellyfinDeviceProfiles.buildDeviceProfile(
                ProbedCodecs(mapOf("h264" to setOf("high")), setOf("aac")),
            )

        assertFalse(directPlays(profile, eightBit))
    }
}
