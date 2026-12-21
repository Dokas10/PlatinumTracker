package com.platinumtracker.app.ui.preview

import org.junit.Assert.*
import org.junit.Test

class DemoGoalsTest {
    private val sample = DemoJourney()
    private val pilots = DemoGame.entries.filterNot { it == DemoGame.Other }

    @Test
    fun eachPilotHasItsOwnRouteAndConsistentCounts() {
        assertEquals(4, pilots.map { it.route }.distinct().size)
        for (game in pilots) {
            assertEquals(game.total, sample.results(game, GoalFilter.All, "").size)
            assertEquals(game.earned, sample.results(game, GoalFilter.Verified, "").size)
            assertEquals(game.total - game.earned, sample.results(game, GoalFilter.Missing, "").size)
            assertFalse(Goal(game, 0).verified)
        }
    }

    @Test
    fun privateTitlesAndDescriptionsAreNeitherRenderedNorSearchable() {
        val game = DemoGame.Portal
        val minor = Goal(game, 2)
        val major = Goal(game, 3)
        assertTrue(minor.view(sample).hidden)
        assertTrue(major.view(sample).hidden)
        assertEquals("Hidden achievement", minor.view(sample).title)
        for (term in listOf("silver", "endings", "horizon", "veil")) {
            assertTrue(sample.results(game, GoalFilter.All, term).isEmpty())
        }
        val visible = sample.reveal(minor)
        assertEquals(minor, visible.results(game, GoalFilter.All, " SiLVer ").single().goal)
        assertTrue(major.view(visible).hidden)
        assertTrue(Goal(DemoGame.Hades, 2).view(visible).hidden)
        assertEquals(sample, visible.reveal(minor))
        assertEquals(game.objective, Goal(game, 0).view(sample.toggleSpoiler(game)).title)
    }

    @Test
    fun manualAndGuideChangesNeverVerifyOrAffectAnotherGame() {
        val game = DemoGame.Hades
        val goal = Goal(game, 0)
        val step = GuideCheck(goal, 1)
        val marked = sample.mark(goal)
        assertEquals(0, goal.done(marked))
        val checked = marked.check(step)
        assertEquals(1, goal.done(checked))
        assertEquals(0, Goal(game, 1).done(checked))
        assertEquals(0, Goal(DemoGame.Portal, 0).done(checked))
        assertEquals(goal, checked.results(game, GoalFilter.Manual, "").single().goal)
        assertEquals(sample.results(game, GoalFilter.Verified, ""), checked.results(game, GoalFilter.Verified, ""))
        assertEquals(1, goal.done(checked.mark(goal).change(game, Membership.Untracked)))
        assertEquals(sample, checked.mark(goal).check(step))
    }
}
