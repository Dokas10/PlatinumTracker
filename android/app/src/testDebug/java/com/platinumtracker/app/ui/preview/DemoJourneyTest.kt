package com.platinumtracker.app.ui.preview

import org.junit.Assert.*
import org.junit.Test

class DemoJourneyTest {
    private val sample = DemoJourney()

    @Test
    fun carouselExcludesHeroPausedAndArchivedAcrossPinChanges() {
        assertEquals(listOf(DemoGame.Portal), sample.otherActive)
        val pinned = sample.copy(pin = DemoGame.Portal, last = DemoGame.Hades)
        assertEquals(listOf(DemoGame.Hades), pinned.otherActive)
        val expanded = pinned.change(DemoGame.Valley, Membership.Active)
        assertEquals(listOf(DemoGame.Hades, DemoGame.Valley), expanded.otherActive)
        val paused = expanded.change(DemoGame.Portal, Membership.Paused)
        assertEquals(DemoGame.Hades, paused.featured)
        assertEquals(listOf(DemoGame.Valley), paused.otherActive)
        assertEquals(expanded.otherActive, paused.change(DemoGame.Portal, Membership.Active).otherActive)
        assertTrue(sample.change(DemoGame.Portal, Membership.Untracked).otherActive.isEmpty())
    }

    @Test
    fun pinnedAndLastActiveSelection() {
        val pinned = sample.copy(last = DemoGame.Portal, pin = DemoGame.Hades)
        assertEquals(DemoGame.Hades, sample.featured)
        assertEquals(DemoGame.Hades, pinned.featured)
        val paused = pinned.change(DemoGame.Hades, Membership.Paused)
        assertEquals(DemoGame.Portal, paused.featured)
        assertEquals(DemoGame.Hades, paused.change(DemoGame.Hades, Membership.Active).featured)
        assertNull(paused.change(DemoGame.Portal, Membership.Paused).featured)
        assertNull(paused.change(DemoGame.Hades, Membership.Untracked).pin)
    }

    @Test
    fun archiveRequiresHistoryAndProgressSurvivesRemoval() {
        val game = DemoGame.Terraria
        val resumed = sample.change(game, Membership.Active).toggleStep(game)
        assertTrue(game.earned < game.total)
        assertEquals(Membership.Archived, resumed.change(game, Membership.Archived).tracked[game])
        assertEquals(sample, sample.change(DemoGame.Hades, Membership.Archived))
        assertEquals(sample, sample.change(DemoGame.Valley, Membership.Archived))
        val restored = resumed.change(game, Membership.Untracked).change(game, Membership.Active)
        assertTrue(game in restored.steps)
        assertEquals(Membership.Archived, restored.change(game, Membership.Paused).change(game, Membership.Archived).tracked[game])
    }

    @Test
    fun accessAndRevealIsolation() {
        assertEquals(sample, sample.change(DemoGame.Other, Membership.Active))
        assertEquals(sample, sample.change(DemoGame.Valley, Membership.Active, offline = true))
        val revealed = sample.toggleSpoiler(DemoGame.Hades)
        assertEquals(setOf(DemoGame.Hades), revealed.revealed)
        assertEquals(sample, revealed.toggleSpoiler(DemoGame.Hades))
    }

    @Test
    fun capacityRequiresManualPause() {
        val full = SlotExample()
        assertEquals(full, full.activate(6))
        val swapped = full.pause(3).activate(6)
        assertEquals(setOf(1, 2, 4, 5, 6), swapped.occupied)
        assertEquals(swapped, swapped.activate(3))
    }
}
