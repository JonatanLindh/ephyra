package dev.jdtech.jellyfin.api

import dev.jdtech.jellyfin.domain.common.model.toServerId
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/** CE (#552): the server coming back is told from the app's own requests. */
class ServerReturnDetectorTest {
    private val detector = ServerReturnDetector()
    private val server = "a".toServerId()
    private val other = "b".toServerId()

    @Test
    fun `answers without a failure before them are not a return`() {
        assertFalse(detector.onRequestEnded(server, 200))
        assertFalse(detector.onRequestEnded(server, 404))
    }

    @Test
    fun `the first answer after a failure is a return, once`() {
        detector.onRequestEnded(server, null)
        detector.onRequestEnded(server, null)

        assertTrue(detector.onRequestEnded(server, 200))
        assertFalse(detector.onRequestEnded(server, 200))
    }

    @Test
    fun `a refused token is still the server answering`() {
        detector.onRequestEnded(server, null)

        assertTrue(detector.onRequestEnded(server, 401))
    }

    @Test
    fun `a server error is not a return and counts as a failure`() {
        detector.onRequestEnded(server, null)
        assertFalse(detector.onRequestEnded(server, 502))

        assertTrue(detector.onRequestEnded(server, 200))

        assertFalse(detector.onRequestEnded(server, 503))
        assertTrue(detector.onRequestEnded(server, 200))
    }

    @Test
    fun `an answer of another server is not a return and leaves the failure (#1291)`() {
        detector.onRequestEnded(server, null)

        assertFalse(detector.onRequestEnded(other, 200))

        // Back on the first one, which failed when it was last asked.
        assertTrue(detector.onRequestEnded(server, 200))
        assertFalse(detector.onRequestEnded(server, 200))
    }

    @Test
    fun `a late failure of the old server does not hide the new one's return (#1291)`() {
        // A request to the old server passed the address check just before the switch.
        detector.onRequestEnded(other, null)
        detector.onRequestEnded(server, null)

        assertTrue(detector.onRequestEnded(other, 200))
    }
}
