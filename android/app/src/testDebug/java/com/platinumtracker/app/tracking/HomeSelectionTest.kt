package com.platinumtracker.app.tracking

import java.time.Instant
import org.junit.Assert.*
import org.junit.Test

class HomeSelectionTest {
    private val a = TrackedGame(620, true, JourneyState.Active, Instant.EPOCH)
    private val b = a.copy(appId = 105600, addedAt = Instant.EPOCH.plusSeconds(1))
    private val c = a.copy(appId = 413150, addedAt = Instant.EPOCH.plusSeconds(2))
    private fun list(vararg entries: TrackedGame) = TrackingSnapshot("test", entries.toList(), "synthetic")

    @Test fun priorityIgnoresOrderAndRestoresPinAfterPauseOrArchive() {
        val prefs = HomeSelection(a.membershipKey, b.membershipKey)
        assertEquals(a, prefs.featured(list(c, a, b)))
        for (state in listOf(JourneyState.Paused, JourneyState.Archived)) {
            val inactive = list(a.copy(state = state), c, b)
            assertEquals(b, prefs.featured(inactive))
            assertEquals(a, prefs.reconcile(inactive).featured(list(a, b, c)))
        }
        assertEquals(c, HomeSelection().featured(list(c, b, a)))
        assertNull(prefs.featured(list(a.copy(state = JourneyState.Paused))))
        assertNull(prefs.featured(list()))
    }

    @Test fun removalAndUnobservedReadditionDoNotResurrectOldSelection() {
        val prefs = HomeSelection(a.membershipKey, b.membershipKey)
        assertNull(prefs.reconcile(list(c, b)).pin)
        assertEquals(HomeSelection(), prefs.reconcile(list(c)))
        val readded = list(a.copy(addedAt = c.addedAt.plusSeconds(1)), b, c)
        assertEquals(b, prefs.featured(readded))
        assertNull(prefs.reconcile(readded).pin)
    }
}
