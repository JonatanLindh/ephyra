package dev.jdtech.jellyfin.domain.downloads.rule

import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

/**
 * The truth table of [shouldPauseTransfer], the network rule `MediaDownloadEngine` applies. Moved
 * here from `MediaDownloadEngineHelpersTest` with the rule (ADR 0003 step 8).
 */
class NetworkPauseTest {

    @Test
    fun `offline always pauses regardless of allowances`() {
        assertTrue(
            shouldPauseTransfer(
                isOnline = false,
                isMetered = false,
                isRoaming = false,
                allowMetered = true,
                allowRoaming = true,
            ),
        )
    }

    @Test
    fun `offline with all restrictions still pauses`() {
        assertTrue(
            shouldPauseTransfer(
                isOnline = false,
                isMetered = true,
                isRoaming = true,
                allowMetered = false,
                allowRoaming = false,
            ),
        )
    }

    @Test
    fun `metered network without allowance pauses`() {
        assertTrue(
            shouldPauseTransfer(
                isOnline = true,
                isMetered = true,
                isRoaming = false,
                allowMetered = false,
                allowRoaming = true,
            ),
        )
    }

    @Test
    fun `roaming network without allowance pauses`() {
        assertTrue(
            shouldPauseTransfer(
                isOnline = true,
                isMetered = false,
                isRoaming = true,
                allowMetered = true,
                allowRoaming = false,
            ),
        )
    }

    @Test
    fun `metered and roaming without either allowance pauses`() {
        assertTrue(
            shouldPauseTransfer(
                isOnline = true,
                isMetered = true,
                isRoaming = true,
                allowMetered = false,
                allowRoaming = false,
            ),
        )
    }

    @Test
    fun `online unmetered non-roaming does not pause`() {
        assertFalse(
            shouldPauseTransfer(
                isOnline = true,
                isMetered = false,
                isRoaming = false,
                allowMetered = false,
                allowRoaming = false,
            ),
        )
    }

    @Test
    fun `metered allowed does not pause`() {
        assertFalse(
            shouldPauseTransfer(
                isOnline = true,
                isMetered = true,
                isRoaming = false,
                allowMetered = true,
                allowRoaming = false,
            ),
        )
    }

    @Test
    fun `roaming allowed does not pause`() {
        assertFalse(
            shouldPauseTransfer(
                isOnline = true,
                isMetered = false,
                isRoaming = true,
                allowMetered = false,
                allowRoaming = true,
            ),
        )
    }

    @Test
    fun `metered and roaming both allowed does not pause`() {
        assertFalse(
            shouldPauseTransfer(
                isOnline = true,
                isMetered = true,
                isRoaming = true,
                allowMetered = true,
                allowRoaming = true,
            ),
        )
    }
}
