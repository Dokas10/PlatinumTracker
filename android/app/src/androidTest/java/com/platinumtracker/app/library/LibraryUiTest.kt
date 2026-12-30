package com.platinumtracker.app.library

import android.content.Intent
import android.graphics.Rect
import android.os.Bundle
import android.os.SystemClock
import android.view.accessibility.AccessibilityNodeInfo as Node
import androidx.activity.compose.setContent
import androidx.compose.runtime.mutableStateOf
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.platinumtracker.app.MainActivity
import com.platinumtracker.app.auth.Access
import com.platinumtracker.app.core.preferences.*
import com.platinumtracker.app.ui.auth.AuthGate
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.flow.MutableStateFlow
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryUiTest {
    private val runner = InstrumentationRegistry.getInstrumentation()
    private val automation = runner.uiAutomation

    private fun Node.tree(): Sequence<Node> = sequence {
        yield(this@tree)
        for (i in 0 until childCount) getChild(i)?.let { yieldAll(it.tree()) }
    }

    private fun nodes() = automation.rootInActiveWindow?.tree()?.filter { it.isVisibleToUser }?.toList().orEmpty()

    private fun await(label: String, match: (Node) -> Boolean): Node {
        repeat(80) {
            nodes().firstOrNull(match)?.let { return it }
            SystemClock.sleep(100)
        }
        error("Missing $label")
    }

    private fun text(label: String) = await(label) { it.text?.toString() == label }

    private fun control(label: String): Node {
        val child = await(label) { node ->
            node.text?.toString() == label && generateSequence(node) { it.parent }.any { it.isClickable }
        }
        return generateSequence(child) { it.parent }.first { it.isClickable }
    }

    private fun click(label: String) {
        val button = control(label)
        val bounds = Rect().also { button.getBoundsInScreen(it) }
        val touch = 48 * runner.targetContext.resources.displayMetrics.density - 1
        assertTrue("$label $bounds", bounds.width() >= touch && bounds.height() >= touch)
        assertTrue(button.performAction(Node.ACTION_CLICK))
    }

    private fun snapshot(games: List<LibraryGame>) =
        LibraryState(if (games.isEmpty()) LibraryStatus.Empty else LibraryStatus.Available,
            LibrarySnapshot(UUID.randomUUID(), Instant.EPOCH, false,
                LibraryRefresh("success", "available", Instant.EPOCH), games, "synthetic"))

    @Test fun browseSyntheticLibraries() {
        val context = runner.targetContext
        val activity = runner.startActivitySync(
            Intent(context, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        try {
            fun other(id: Int) = LibraryGame(id, "Synthetic Game $id", false, "Not yet supported", 0, null, null)
            fun pilot(id: Int, name: String) = LibraryGame(id, name, true, null, 0, null, null)
            val portal = pilot(620, "Portal 2")
            val small = listOf(portal, pilot(1145360, "Hades"), other(9000000), other(9000001))
            val large = listOf(portal, pilot(413150, "Stardew Valley"), pilot(105600, "Terraria"),
                other(9000000), other(9000002)) + (9000100..9000611).map(::other)
            val state = MutableStateFlow(snapshot(small))
            val mode = mutableStateOf(ThemeMode.DARK)
            val access = mutableStateOf(Access.Granted(PreferenceAccount(PreferenceEnvironment.MOCK, UUID.randomUUID()),
                "fixture-user-001", Instant.MAX, false))
            runner.runOnMainSync {
                activity.setContent { AuthGate(access.value, state, mode.value, {}, {}, { _, _ -> }) }
            }
            click("Library")
            text("4 games")
            text("Synthetic library")
            assertFalse(control("Tracked").isEnabled)
            text("Not yet supported")
            click("Hades")
            text("Journey")
            click("Achievements")
            text("No achievement data is available.")
            click("Back to Library")
            text("4 games")
            click("Supported")
            text("2 of 4 games")
            click("All")
            text("4 games")
            click("Synthetic Game 9000000")
            text("Back to Library")
            assertFalse(nodes().any { it.text == "Journey" })
            click("Back to Library")
            mode.value = ThemeMode.LIGHT
            state.value = LibraryState(LibraryStatus.Loading)
            text("Loading library…")
            state.value = LibraryState(LibraryStatus.Absent)
            text("No snapshot yet")
            state.value = LibraryState(LibraryStatus.Failed, lastRefresh =
                LibraryRefresh("failed", "private", Instant.EPOCH))
            text("Private library")
            assertFalse(nodes().any { it.text == "No games" })
            state.value = LibraryState(LibraryStatus.Unavailable)
            text("Library unavailable")
            state.value = LibraryState(LibraryStatus.Inconsistent)
            text("Library error")
            state.value = LibraryState(LibraryStatus.Offline)
            text("No library saved for offline use.")
            val stale = snapshot(small).snapshot!!.copy(stale = true,
                refresh = LibraryRefresh("failed", "private", Instant.EPOCH.plusSeconds(60)))
            state.value = LibraryState(LibraryStatus.Available, stale)
            text("Private library")
            text("Hades")
            state.value = LibraryState(LibraryStatus.Offline, stale)
            text("Offline")
            text("Portal 2")
            state.value = LibraryState(LibraryStatus.Changed, stale)
            text("Library changed")
            text("Hades")
            state.value = LibraryState(LibraryStatus.Offline, snapshot(emptyList()).snapshot)
            text("No saved games")
            state.value = snapshot(emptyList())
            text("No games")
            runner.runOnMainSync {
                access.value = access.value.copy(account = access.value.account.copy(uuid = UUID.randomUUID()),
                    subject = "fixture-user-002")
                state.value = snapshot(large)
            }
            text("View profile")
            click("Library")
            text("517 games")
            assertTrue(nodes().count { it.text?.startsWith("Synthetic Game") == true } < 30)
            val list = await("scrollable library") { it.isScrollable && !it.isEditable }
            assertTrue(list.performAction(Node.ACTION_SCROLL_FORWARD))
            await("later cards") { it.text?.startsWith("Synthetic Game 90001") == true }
            SystemClock.sleep(600)
            assertTrue(list.performAction(Node.ACTION_SCROLL_BACKWARD))
            mode.value = ThemeMode.SYSTEM
            val field = await("search field") { it.isEditable }
            assertTrue(field.performAction(Node.ACTION_SET_TEXT, Bundle().apply {
                putCharSequence(Node.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, "9000611")
            }))
            text("1 of 517 games")
            text("Synthetic Game 9000611")
            click("Clear")
            text("517 games")
            InstrumentationRegistry.getArguments().getString("inspect")?.let {
                mode.value = ThemeMode.valueOf(it)
                SystemClock.sleep(120000)
            }
        } finally {
            runner.runOnMainSync { activity.finish() }
        }
    }
}
