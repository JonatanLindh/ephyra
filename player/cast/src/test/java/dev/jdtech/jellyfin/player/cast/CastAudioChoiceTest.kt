package dev.jdtech.jellyfin.player.cast

import dev.jdtech.jellyfin.domain.catalog.model.ItemSource
import dev.jdtech.jellyfin.domain.catalog.model.ItemSourceType
import dev.jdtech.jellyfin.domain.catalog.model.MediaStream
import dev.jdtech.jellyfin.domain.catalog.model.MediaStreamType
import dev.jdtech.jellyfin.domain.common.model.toItemId
import dev.jdtech.jellyfin.domain.common.model.toMediaSourceId
import dev.jdtech.jellyfin.player.core.domain.models.PlayerItem
import dev.jdtech.jellyfin.player.core.domain.models.ServerAudioTrack
import dev.jdtech.jellyfin.testing.FakePlayerSettings
import java.util.UUID
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertSame
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Test

/**
 * CE (#1225): the audio track the receiver's source is asked for. The receiver's source here has
 * English (the server's default) and Japanese audio.
 */
class CastAudioChoiceTest {
    private val settings = FakePlayerSettings()
    private val choice = CastAudioChoice(settings)

    /** The audio stream index of every request, null for one without. */
    private val requests = mutableListOf<Int?>()
    private var answer: (Int?) -> ItemSource? = { source(audio = it) }

    private suspend fun source(item: PlayerItem, handPick: Int? = null) =
        choice.source(item, handPick) { index ->
            requests += index
            answer(index)
        }

    @Test
    fun `the original language is asked for when it is not the default track`() = runTest {
        val chosen = source(item(original = "jpn"))

        assertEquals(listOf(null, JAPANESE), requests)
        assertEquals(JAPANESE, chosen?.audioStreamIndex)
        assertEquals(JAPANESE, chosen?.source?.defaultAudioStreamIndex)
    }

    @Test
    fun `without a track in the language the first answer plays`() = runTest {
        val chosen = source(item(original = "fra"))

        assertEquals(listOf<Int?>(null), requests)
        assertEquals(ENGLISH, chosen?.audioStreamIndex)
    }

    @Test
    fun `a language on the default track already is not asked for`() = runTest {
        val chosen = source(item(original = "en"))

        assertEquals(listOf<Int?>(null), requests)
        assertEquals(ENGLISH, chosen?.audioStreamIndex)
    }

    @Test
    fun `a direct play is compared with the file's default track, not the server's`() = runTest {
        // The server's default index follows the user's language on the server (Japanese), but a
        // receiver playing the file directly plays the file's own default track (English).
        val first =
            source(
                    audio = null,
                    streams = listOf(audio(ENGLISH, "eng", default = true), audio(JAPANESE, "jpn")),
                )
                .copy(defaultAudioStreamIndex = JAPANESE)
        answer = { if (it == null) first else source(audio = it) }

        val chosen = source(item(original = "jpn"))

        assertEquals(listOf(null, JAPANESE), requests)
        assertEquals(JAPANESE, chosen?.audioStreamIndex)

        // Without a language the track that plays is the file's default.
        requests.clear()
        assertEquals(ENGLISH, source(item(original = null))?.audioStreamIndex)
        assertEquals(listOf<Int?>(null), requests)
    }

    @Test
    fun `without the original language the preferred language is asked for`() = runTest {
        settings.preferredAudioLanguage = "jpn"

        assertEquals(JAPANESE, source(item(original = null))?.audioStreamIndex)
        assertEquals(listOf(null, JAPANESE), requests)
    }

    @Test
    fun `without any language one request is made`() = runTest {
        val chosen = source(item(original = null))

        assertEquals(listOf<Int?>(null), requests)
        assertEquals(ENGLISH, chosen?.audioStreamIndex)
    }

    @Test
    fun `a hand pick wins over the language and is kept for the item until forgotten`() = runTest {
        val item = item(original = "jpn")

        assertEquals(ENGLISH, source(item, handPick = ENGLISH)?.audioStreamIndex)
        assertEquals(listOf<Int?>(ENGLISH), requests)

        // A later build of the item, a queue neighbour's for example, keeps the pick.
        choice.picked(item.itemId, ENGLISH)
        requests.clear()
        assertEquals(ENGLISH, source(item)?.audioStreamIndex)
        assertEquals(listOf<Int?>(ENGLISH), requests)

        // Another item has no pick.
        requests.clear()
        assertEquals(JAPANESE, source(item(original = "jpn"))?.audioStreamIndex)

        // A new queue forgets the pick.
        choice.forget()
        requests.clear()
        assertEquals(JAPANESE, source(item)?.audioStreamIndex)
        assertEquals(listOf(null, JAPANESE), requests)
    }

    @Test
    fun `a source with one audio track is asked for once`() = runTest {
        answer = { source(audio = it, streams = listOf(audio(5, "eng"))) }

        val chosen = source(item(original = "jpn"))
        assertEquals(listOf<Int?>(null), requests)
        assertEquals(5, chosen?.audioStreamIndex)

        // Not even when that one track is in another language than the server's default says.
        requests.clear()
        answer = { source(audio = it ?: 9, streams = listOf(audio(5, "eng"))) }
        source(item(original = "eng"))
        assertEquals(listOf<Int?>(null), requests)
    }

    @Test
    fun `the index comes from the receiver's source, not from the item's own tracks`() = runTest {
        // The item is a local transcode with tracks of other indices; the receiver's source has
        // its own, and an external Japanese track that a transcode cannot carry.
        val item =
            item(original = "jpn")
                .copy(
                    audioTracks = listOf(ServerAudioTrack(7, null, "jpn", null, null)),
                    audioStreamIndex = 7,
                )
        answer = {
            source(
                audio = it ?: 11,
                streams =
                    listOf(
                        audio(11, "eng"),
                        audio(12, "jpn", external = true),
                        audio(13, "jpn"),
                    ),
            )
        }

        val chosen = source(item)

        assertEquals(listOf(null, 13), requests)
        assertEquals(13, chosen?.audioStreamIndex)
    }

    @Test
    fun `when the second request fails the first answer plays`() = runTest {
        val first = source(audio = null)
        answer = { if (it == null) first else error("server error") }

        val chosen = source(item(original = "jpn"))
        assertSame(first, chosen?.source)
        assertEquals(ENGLISH, chosen?.audioStreamIndex)

        answer = { if (it == null) first else null }
        val empty = source(item(original = "jpn"))
        assertSame(first, empty?.source)
        assertEquals(ENGLISH, empty?.audioStreamIndex)
    }

    @Test
    fun `no first answer is no source`() = runTest {
        answer = { null }

        assertNull(source(item(original = "jpn")))
        assertEquals(listOf<Int?>(null), requests)
    }

    private fun item(original: String?) =
        PlayerItem(
            name = "Movie",
            itemId = UUID.randomUUID().toString().toItemId(),
            mediaSourceId = "source".toMediaSourceId(),
            playbackPosition = 0L,
            originalAudioLanguage = original,
        )

    private fun source(
        audio: Int?,
        streams: List<MediaStream> =
            listOf(
                stream(0, "", MediaStreamType.VIDEO),
                audio(ENGLISH, "eng"),
                audio(JAPANESE, "jpn"),
                stream(3, "jpn", MediaStreamType.SUBTITLE),
            ),
    ) =
        ItemSource(
            id = "source".toMediaSourceId(),
            name = "",
            type = ItemSourceType.REMOTE,
            path = "",
            size = 0,
            mediaStreams = streams,
            transcoded = audio != null,
            defaultAudioStreamIndex = audio ?: ENGLISH,
        )

    private fun audio(
        index: Int,
        language: String,
        external: Boolean = false,
        default: Boolean = false,
    ) = stream(index, language, MediaStreamType.AUDIO, external).copy(isDefault = default)

    private fun stream(
        index: Int,
        language: String,
        type: MediaStreamType,
        external: Boolean = false,
    ) =
        MediaStream(
            title = "",
            displayTitle = null,
            language = language,
            type = type,
            codec = "aac",
            profile = null,
            isExternal = external,
            path = null,
            channelLayout = null,
            videoRangeType = null,
            height = null,
            width = null,
            videoDoViTitle = null,
            index = index,
        )

    private companion object {
        const val ENGLISH = 1
        const val JAPANESE = 2
    }
}
