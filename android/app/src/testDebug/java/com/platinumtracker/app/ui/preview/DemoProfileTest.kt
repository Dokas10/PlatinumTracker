package com.platinumtracker.app.ui.preview

import org.junit.Assert.*
import org.junit.Test

class DemoProfileTest {
    @Test
    fun manualMarksAndChecksAreIndependentOfSteamTotals() {
        val goal = Goal(DemoGame.Hades, 0)
        val state = DemoJourney()
        val baseline = DemoStats(60, 0, 0, listOf(DemoGame.Terraria))
        assertEquals(baseline, state.stats())
        val marked = state.mark(goal)
        assertEquals(baseline.copy(manual = 1), marked.stats())
        val checked = marked.check(GuideCheck(goal, 0))
        assertEquals(baseline.copy(manual = 1, steps = 1), checked.stats())
        assertEquals(baseline.copy(steps = 1), checked.mark(goal).stats())
    }

    @Test
    fun historySurvivesRemovalAndNewIncompleteSet() {
        val game = DemoGame.Terraria
        val removed = DemoJourney().change(game, Membership.Untracked)
        assertTrue(game.earned < game.total)
        assertEquals(listOf(game), removed.stats().history)
        assertEquals(removed.stats(), removed.change(game, Membership.Active).stats())
    }

    @Test
    fun disclosureMatchesTheFourSupportedTitles() {
        assertEquals(setOf(620, 413150, 1145360, 105600), pilots.map { it.appId }.toSet())
        assertEquals(4, pilots.size)
    }
}
