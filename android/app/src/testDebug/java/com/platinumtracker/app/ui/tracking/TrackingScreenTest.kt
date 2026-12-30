package com.platinumtracker.app.ui.tracking

import com.platinumtracker.app.library.*
import com.platinumtracker.app.tracking.*
import java.time.Instant
import java.util.UUID
import org.junit.Assert.*
import org.junit.Test

class TrackingScreenTest {
    private val saved = TrackingSnapshot("version", listOf(
        TrackedGame(1, true, JourneyState.Active, Instant.EPOCH),
        TrackedGame(2, false, JourneyState.Paused, Instant.EPOCH),
        TrackedGame(3, true, JourneyState.Active, Instant.EPOCH),
    ), "synthetic")

    @Test fun reorderPermutesOnlyTabPositions() {
        val expected = TrackingChange.Order("version", listOf(3L, 2L, 1L))
        assertEquals(expected, saved.moveInTab(1, 1))
        assertEquals(expected, saved.moveInTab(3, -1))
        assertEquals(listOf(1L, 2L, 3L), saved.items.map { it.appId })
    }

    @Test fun missingOrStaleEvidencePreventsOnlyActivation() {
        val entry = LibraryGame(1, "Game", true, null, 0, null, null)
        val library = LibrarySnapshot(UUID.randomUUID(), Instant.EPOCH, false,
            LibraryRefresh("success", "available", Instant.EPOCH), listOf(entry), "synthetic")
        val state = TrackingState(TrackingStatus.Available, saved, writable = true)
        fun controls(status: LibraryStatus, offline: Boolean = false) =
            TrackingControls(state, LibraryState(status, library), offline, {}, {})
        assertTrue(controls(LibraryStatus.Available).eligible(1))
        val failed = controls(LibraryStatus.Failed)
        assertFalse(failed.eligible(1))
        assertTrue(failed.writable)
        assertEquals(2, failed.active.size)
        assertEquals("App ID 3", failed.name(3))
        assertFalse(controls(LibraryStatus.Offline, true).writable)
    }
}
