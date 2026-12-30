package com.platinumtracker.app.ui.library

import com.platinumtracker.app.library.LibraryGame
import org.junit.Assert.*
import org.junit.Test

class LibraryScreenTest {
    private fun game(id: Int, name: String, supported: Boolean = true) =
        LibraryGame(id, name, supported, if (supported) null else "Not yet supported", 0, null, null)

    @Test fun caseInsensitiveOrderStableIdsAndCombinedFilters() {
        val games = listOf(game(620, "Portal 2"), game(9000000, "Synthetic Game 9000000", false),
            game(1145360, "Hades"))
        val sorted = games.alphabetical()
        assertEquals(listOf(1145360, 620, 9000000), sorted.map { it.appId })
        assertEquals(listOf(games.first()), sorted.matching(" porTAL ", true))
        assertTrue(sorted.matching("Synthetic", true).isEmpty())
        assertEquals(2, sorted.matching(" ", true).size)
        assertSame(sorted, sorted.matching("", false))
        assertTrue(emptyList<LibraryGame>().alphabetical().matching("", false).isEmpty())
        assertEquals(620, games.first().appId)
    }

    @Test fun fullListSearchFindsLastPageWithoutLosingDuplicateNames() {
        val games = (9000100..9000611).map { game(it, "Synthetic Game $it", false) }
        val ordered = (games.reversed() + listOf(game(2, "Same"), game(1, "same"))).alphabetical()
        assertEquals(listOf(1, 2), ordered.matching("same", true).map { it.appId })
        assertEquals(games.last(), ordered.matching("9000611", false).single())
    }
}
