package dev.jdtech.jellyfin.application.catalog.service

import dev.jdtech.jellyfin.application.playback.service.PlaybackEvents
import dev.jdtech.jellyfin.domain.common.model.toItemId
import java.util.UUID
import kotlin.test.assertFalse
import kotlin.test.assertTrue
import org.junit.jupiter.api.Test

class ReloadPolicyTest {
    private var now = 1_000L
    private val events = DataChangeEvents()
    private val policy = ReloadPolicy(events, maxAgeMs = 60_000, clock = { now })

    private fun loaded() = policy.complete(policy.begin())

    @Test
    fun `loads when nothing has loaded yet`() {
        assertTrue(policy.shouldReload())
    }

    @Test
    fun `a plain back right after a load does not reload`() {
        loaded()
        now += 5_000
        assertFalse(policy.shouldReload())
    }

    @Test
    fun `data older than the limit reloads`() {
        loaded()
        now += 61_000
        assertTrue(policy.shouldReload())
    }

    @Test
    fun `a change somewhere else makes it dirty`() {
        loaded()
        events.onChanged()
        assertTrue(policy.shouldReload())
    }

    @Test
    fun `a change made on the screen itself does not`() {
        loaded()
        policy.changedHere()
        assertFalse(policy.shouldReload())
    }

    @Test
    fun `a change during a load is still dirty afterwards`() {
        val token = policy.begin()
        events.onChanged()
        policy.complete(token)
        assertTrue(policy.shouldReload())
    }

    @Test
    fun `a failed load leaves it due`() {
        policy.begin()
        assertTrue(policy.shouldReload())
    }

    @Test
    fun `invalidate makes it due`() {
        loaded()
        policy.invalidate()
        assertTrue(policy.shouldReload())
    }

    @Test
    fun `an invalidate during a load is still due after the load completes`() {
        val token = policy.begin()
        policy.invalidate()
        policy.complete(token)
        assertTrue(policy.shouldReload())
    }

    @Test
    fun `a load that begins after an invalidate makes the page fresh`() {
        loaded()
        policy.invalidate()
        loaded()
        assertFalse(policy.shouldReload())
    }

    @Test
    fun `refreshedHere clears an invalidate and marks the page fresh`() {
        loaded()
        policy.invalidate()
        now += 5_000
        policy.refreshedHere()
        assertFalse(policy.shouldReload())
    }

    @Test
    fun `refreshedHere takes the current version and time`() {
        loaded()
        events.onChanged()
        now += 50_000
        policy.refreshedHere()
        assertFalse(policy.shouldReload())
        // The age counts from the refresh, not from the load.
        now += 30_000
        assertFalse(policy.shouldReload())
    }

    @Test
    fun `refreshedHere during a load lets that load complete`() {
        val token = policy.begin()
        policy.invalidate()
        policy.refreshedHere()
        policy.complete(token)
        assertFalse(policy.shouldReload())
    }

    @Test
    fun `an invalidated page leaves the load to the stop event that follows`() {
        val playback = PlaybackEvents(events)
        loaded()
        playback.onPlaying(UUID.randomUUID().toString().toItemId())
        // A push during playback changed what the page shows.
        policy.invalidate()
        assertFalse(policy.shouldReload(stopEventFollows = true))
        assertTrue(policy.shouldReload(stopEventFollows = false))
        playback.onStopped(UUID.randomUUID().toString().toItemId())
        assertTrue(policy.shouldReload(stopEventFollows = true))
    }

    @Test
    fun `playback stop reloads once, through the stop event`() {
        val playback = PlaybackEvents(events)
        loaded()
        playback.onPlaying(UUID.randomUUID().toString().toItemId())
        now += 90_000
        // The player has closed but its stop is not reported yet: the stop event reloads.
        assertFalse(policy.shouldReload(stopEventFollows = true))
        // A screen without the stop event reloads on resume.
        assertTrue(policy.shouldReload(stopEventFollows = false))
        playback.onStopped(UUID.randomUUID().toString().toItemId())
        // A screen that missed the event still finds out afterwards.
        assertTrue(policy.shouldReload(stopEventFollows = true))
    }
}
