package com.platinumtracker.app.ui.preview

internal enum class Membership { Active, Paused, Archived, Untracked }

// All counts and milestones are synthetic. No external records or guide claims.
internal enum class DemoGame(
    val appId: Int,
    val title: String,
    val earned: Int,
    val total: Int,
    val historical: Boolean = false,
) {
    Hades(1145360, "Hades", 18, 24),
    Portal(620, "Portal 2", 7, 20),
    Valley(413150, "Stardew Valley", 15, 30),
    Terraria(105600, "Terraria", 20, 25, true),
    Other(-1, "Orbit Station", 0, 0);

    // The Portal sample is the same individually revealed item as its detail spotlight.
    val spoilerObjective get() = this == Portal
    val objective get() = when (this) {
        Hades -> "A different path"
        Portal -> "Beyond the veil"
        Valley -> "Room to grow"
        Terraria -> "Into the wild"
        Other -> error("Unsupported games have no objectives")
    }
    val summary get() = when (this) {
        Hades -> "Try a new route on your next escape attempt."
        Portal -> "Look for a second way through the chamber."
        Valley -> "Explore a new corner of the valley."
        Terraria -> "Scout a path beyond your usual camp."
        Other -> error("Unsupported games have no objectives")
    }
}

internal const val ActiveLimit = 5

internal data class DemoJourney(
    val tracked: Map<DemoGame, Membership> = mapOf(
        DemoGame.Portal to Membership.Active,
        DemoGame.Hades to Membership.Active,
        DemoGame.Valley to Membership.Paused,
        DemoGame.Terraria to Membership.Archived,
    ),
    val pin: DemoGame? = null,
    val last: DemoGame? = null,
    val disclosed: Set<Goal> = emptySet(),
    val manual: Set<Goal> = emptySet(),
    val checks: Set<GuideCheck> = emptySet(),
) {
    val active get() = tracked.filterValues { it == Membership.Active }.keys
    val featured get() = pin?.takeIf { it in active } ?: last?.takeIf { it in active } ?: active.lastOrNull()
    val otherActive get() = active.filterNot { it == featured }

    fun change(game: DemoGame, next: Membership, offline: Boolean = false): DemoJourney {
        val current = tracked[game] ?: Membership.Untracked
        if (game == DemoGame.Other || offline || current == next) return this
        when (next) {
            Membership.Active -> if (active.size >= ActiveLimit) return this
            Membership.Paused -> if (current != Membership.Active) return this
            Membership.Archived -> if (!game.historical || current !in listOf(Membership.Active, Membership.Paused)) return this
            Membership.Untracked -> return copy(tracked = tracked - game, pin = pin?.takeUnless { it == game })
        }
        return copy(tracked = tracked + (game to next))
    }

    // Home uses the first recommendation from each game's sample set.
    val revealed get() = disclosed.filter { it.index == 0 }.map { it.game }.toSet()
    val steps get() = checks.filter { it.index == 0 && it.goal.index == 0 }.map { it.goal.game }.toSet()
    fun toggleSpoiler(game: DemoGame) = reveal(Goal(game, 0))
    fun toggleStep(game: DemoGame) = check(GuideCheck(Goal(game, 0), 0))
    fun reveal(goal: Goal) = copy(disclosed = disclosed.toggle(goal))
    fun mark(goal: Goal) = copy(manual = manual.toggle(goal))
    fun check(step: GuideCheck) = copy(checks = checks.toggle(step))
}

private fun <T> Set<T>.toggle(value: T) = if (value in this) this - value else this + value

// Four pilots cannot occupy five slots. This independent control exercises capacity only.
internal data class SlotExample(val occupied: Set<Int> = (1..ActiveLimit).toSet()) {
    fun pause(slot: Int) = copy(occupied = occupied - slot)
    fun activate(slot: Int) = if (occupied.size >= ActiveLimit) this else copy(occupied = occupied + slot)
}
