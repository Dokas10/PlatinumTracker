package com.platinumtracker.app.ui.preview

import org.junit.Assert.*
import org.junit.Test

class DemoCatalogTest {
    private val journey = DemoJourney()

    @Test
    fun completeLibraryIsUniqueOrderedAndRestrictsActionsToPilots() {
        val games = journey.games("", LibraryFilter.All)
        assertEquals(librarySize, games.size)
        assertTrue(games.size > 30)
        val titles = games.map { it.title }
        assertEquals(titles.distinct().sorted(), titles)
        val pilots = setOf(DemoGame.Hades, DemoGame.Portal, DemoGame.Valley, DemoGame.Terraria)
        assertEquals(pilots, games.mapNotNull { it.pilot }.toSet())
        assertEquals(4, journey.games("", LibraryFilter.Supported).size)
        assertNull(journey.games("  ORBit ", LibraryFilter.All).single().pilot)
        assertTrue(journey.games("orbit", LibraryFilter.Supported).isEmpty())
    }

    @Test
    fun trackedFilterIncludesEveryMembershipAndReflectsRemovalAndReaddition() {
        assertEquals(journey.tracked.keys, journey.games("", LibraryFilter.Tracked).map { it.pilot }.toSet())
        val removed = journey.change(DemoGame.Terraria, Membership.Untracked)
        assertTrue(removed.games("terr", LibraryFilter.Tracked).isEmpty())
        assertEquals(DemoGame.Terraria, removed.games("terr", LibraryFilter.Supported).single().pilot)
        val restored = removed.change(DemoGame.Terraria, Membership.Active)
        assertEquals(DemoGame.Terraria, restored.games("terr", LibraryFilter.Tracked).single().pilot)
    }

    @Test
    fun archivedCannotPauseDirectlyAndOfflineCannotChangeMembership() {
        assertEquals(journey, journey.change(DemoGame.Terraria, Membership.Paused))
        for (game in DemoGame.entries) for (target in Membership.entries) {
            assertEquals(journey, journey.change(game, target, offline = true))
        }
    }
}
