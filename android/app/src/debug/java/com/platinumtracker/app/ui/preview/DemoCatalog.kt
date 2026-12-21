package com.platinumtracker.app.ui.preview

internal enum class LibraryFilter { All, Supported, Tracked }

internal data class LibraryEntry(val title: String, val pilot: DemoGame? = null)

private val library = (
    DemoGame.entries.map { LibraryEntry(it.title, it.takeUnless { game -> game == DemoGame.Other }) } +
        listOf(
            "Amber Drift", "Blue Meridian", "Cinder Skies", "Echo Harbor", "Glass Frontier",
            "Indigo Run", "Jade Signal", "Kepler Falls", "Lunar Tide", "Midnight Vale",
            "Neon Passage", "Northwind", "Opal Gate", "Paper Mountains", "Quartz Reach",
            "Redshift Bay", "Silver Current", "Solar Watch", "Starfall Ridge", "Stillwater",
            "Sunken Atlas", "Tidal Echo", "Twin Peaks Drift", "Umbra Trail", "Velvet Horizon",
            "Violet Divide", "Wave Runner", "Wild Ember", "Winter Moon", "Zephyr Road",
            "Zenith Fields",
        ).map { LibraryEntry(it) }
    ).sortedBy { it.title }

internal val librarySize = library.size

internal fun DemoJourney.games(query: String, filter: LibraryFilter): List<LibraryEntry> {
    val term = query.trim()
    return library.filter { entry ->
        entry.title.contains(term, ignoreCase = true) && when (filter) {
            LibraryFilter.All -> true
            LibraryFilter.Supported -> entry.pilot != null
            LibraryFilter.Tracked -> entry.pilot != null && entry.pilot in tracked
        }
    }
}
