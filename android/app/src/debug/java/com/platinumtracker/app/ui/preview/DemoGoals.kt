package com.platinumtracker.app.ui.preview

// Fictional design scenarios. No unlock conditions or real guide instructions.
internal enum class GoalFilter { All, Missing, Verified, Manual }
internal enum class Spoiler { None, Minor, Major }
internal data class GuideCheck(val goal: Goal, val index: Int)
internal data class Route(val stages: List<String>, val parallel: String, val caution: String)

internal val DemoGame.route: Route get() = when (this) {
    DemoGame.Hades -> Route(listOf("Prepare a run", "Try a route", "Review the run"),
        "Compare two practice builds", "Before ending the sample run")
    DemoGame.Portal -> Route(listOf("Study the chamber", "Sketch a solution", "Test the sequence"),
        "Try a second puzzle layout", "Before leaving the sample chamber")
    DemoGame.Valley -> Route(listOf("Plan the season", "Choose a plot", "Review the harvest", "Plan next season"),
        "Start a separate garden plan", "Before advancing the sample season")
    DemoGame.Terraria -> Route(listOf("Map a region", "Choose a path", "Explore a branch", "Return to camp"),
        "Sketch an alternate expedition", "Before closing the sample expedition")
    DemoGame.Other -> error("Unsupported title")
}

internal val DemoGame.practice: String get() = when (this) {
    DemoGame.Hades -> "Repeatable loop · review the run before planning another."
    DemoGame.Portal -> "Puzzle chain · sketch a solution before testing it."
    DemoGame.Valley -> "Season cycle · review the harvest before planning the next season."
    DemoGame.Terraria -> "Branching route · choose a path after mapping, then explore either branch."
    DemoGame.Other -> error("Unsupported title")
}

internal data class Goal(val game: DemoGame, val index: Int) {
    init { require(index in 0 until game.total) }

    val verified get() = index >= game.total - game.earned
    val spoiler get() = when (index) {
        0 -> if (game.spoilerObjective) Spoiler.Major else Spoiler.None
        2 -> Spoiler.Minor
        3 -> Spoiler.Major
        else -> Spoiler.None
    }
    val tasks get() = if (index == 0) game.route.stages else listOf(
        "Choose a starting point", "Try the practice objective", "Review your result",
    )
    fun done(state: DemoJourney) = tasks.indices.count { GuideCheck(this, it) in state.checks }

    fun view(state: DemoJourney): GoalView {
        if (spoiler != Spoiler.None && this !in state.disclosed)
            return GoalView(this, "Hidden achievement", "Details hidden", hidden = true)
        val route = game.route
        val stage = route.stages[index % route.stages.size]
        return when (index) {
            0 -> GoalView(this, game.objective, game.summary)
            1 -> GoalView(this, route.parallel, "Optional practice alongside the main route.")
            2 -> GoalView(this, "Silver compass", "Compare two endings to the practice route.")
            3 -> GoalView(this, "Silent horizon", "Explore the final branch of this example.")
            else -> GoalView(this, "$stage · ${index + 1}", "Practice variation ${index + 1} of the sample route.")
        }
    }
}

internal data class GoalView(val goal: Goal, val title: String, val description: String, val hidden: Boolean = false)

internal fun DemoJourney.results(game: DemoGame, filter: GoalFilter, query: String): List<GoalView> {
    val term = query.trim()
    return (0 until game.total).map { Goal(game, it).view(this) }.filter { row ->
        val matches = when (filter) {
            GoalFilter.All -> true
            GoalFilter.Missing -> !row.goal.verified
            GoalFilter.Verified -> row.goal.verified
            GoalFilter.Manual -> row.goal in manual
        }
        matches && (term.isEmpty() || !row.hidden &&
            (row.title.contains(term, true) || row.description.contains(term, true)))
    }
}
