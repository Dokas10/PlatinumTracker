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
import com.platinumtracker.app.auth.*
import com.platinumtracker.app.tracking.*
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
        // Popup and dialog surfaces scale in. Inspect their final touch targets.
        val button = awaitButton(label) { control(label) }
        press(label, button)
    }

    private fun awaitButton(label: String, find: () -> Node): Node {
        repeat(20) {
            val node = find()
            val bounds = Rect().also { node.getBoundsInScreen(it) }
            val touch = 48 * runner.targetContext.resources.displayMetrics.density - 1
            if (node.isEnabled && bounds.width() >= touch && bounds.height() >= touch) return node
            SystemClock.sleep(50)
        }
        error("No enabled 48 dp target for $label")
    }

    private fun press(label: String, button: Node) {
        val bounds = Rect().also { button.getBoundsInScreen(it) }
        val touch = 48 * runner.targetContext.resources.displayMetrics.density - 1
        assertTrue("$label $bounds", bounds.width() >= touch && bounds.height() >= touch)
        assertTrue(button.performAction(Node.ACTION_CLICK))
    }

    private fun snapshot(games: List<LibraryGame>) =
        LibraryState(if (games.isEmpty()) LibraryStatus.Empty else LibraryStatus.Available,
            LibrarySnapshot(UUID.randomUUID(), Instant.EPOCH, false,
                LibraryRefresh("success", "available", Instant.EPOCH), games, "synthetic"))

    private fun action(description: String) {
        val button = awaitButton(description) {
            val child = await(description) { node ->
                node.contentDescription?.toString() == description &&
                    generateSequence(node) { it.parent }.any { it.isClickable && it.isEnabled }
            }
            generateSequence(child) { it.parent }.first { it.isClickable && it.isEnabled }
        }
        press(description, button)
    }

    internal fun exerciseTracking(vm: AuthViewModel, grant: Access.Granted) {
        val activity = runner.startActivitySync(
            Intent(runner.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        val mode = mutableStateOf(ThemeMode.DARK)
        try {
            runner.runOnMainSync {
                activity.setContent {
                    AuthGate(grant, vm.library, mode.value, {}, {}, { _, _ -> }, vm.tracking, vm::requestTracking, vm.home, vm::homeAction)
                }
                vm.resume()
            }
            click("Library")
            click("Supported")
            action("Track Hades")
            text("Tracked · Active")
            action("Track Portal 2")
            await("both tracked") { nodes().count { it.text?.toString() == "Tracked · Active" } == 2 }
            click("Tracked")
            text("2 of 516 games")
            click("Tracking")
            text("2 / 5 active")
            action("Open Hades")
            click("Pin to Home")
            text("Unpin")
            click("Back to Tracking")
            action("Open Portal 2")
            text("Pin to Home")
            click("Home")
            text("Pinned")
            click("Continue")
            text("Hades")
            click("Back to Home")
            click("Unpin")
            text("Pin to Home")
            click("Tracking")
            action("Open Portal 2")
            click("Pin to Home")
            text("Unpin")
            click("Back to Tracking")
            action("Manage Hades")
            click("Move down")
            await("canonical order") {
                vm.tracking.value.snapshot?.items?.firstOrNull()?.appId == 620L &&
                    vm.tracking.value.writable
            }
            action("Pause Portal 2")
            text("1 / 5 active")
            click("Home")
            text("Hades")
            assertFalse(nodes().any { it.text == "Pinned" })
            click("Tracking")
            mode.value = ThemeMode.LIGHT
            action("Open Hades")
            await("last visit before resume") {
                vm.home.value.last == vm.tracking.value.snapshot?.items?.single { it.appId == 1145360L }?.membershipKey
            }
            click("Back to Tracking")
            click("Paused")
            action("Open Portal 2")
            action("Resume Portal 2")
            await("resumed last view") {
                vm.home.value.last == vm.tracking.value.snapshot?.items?.firstOrNull { it.appId == 620L }?.membershipKey &&
                    vm.tracking.value.snapshot?.items?.all { it.state == JourneyState.Active } == true
            }
            click("Back to Tracking")
            click("Paused")
            text("No paused journeys")
            click("Home")
            text("Pinned")
            text("Portal 2")
            click("Tracking")
            click("Archived")
            text("No archived journeys")
            click("Active")
            action("Manage Portal 2")
            click("Remove from Tracking")
            text("Remove Portal 2?")
            click("Remove")
            text("1 / 5 active")
            click("Library")
            click("Tracked")
            text("1 of 516 games")
            assertNull(vm.home.value.pin)
            text("Hades")
        } finally {
            runner.runOnMainSync { vm.lock(); activity.finish() }
        }
    }

    @Test fun fullCapacityNeedsExplicitChoiceAndOfflineIsReadOnly() {
        val activity = runner.startActivitySync(
            Intent(runner.targetContext, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        ) as MainActivity
        val access = Access.Granted(PreferenceAccount(PreferenceEnvironment.MOCK, UUID.randomUUID()),
            "fixture-user-001", Instant.MAX, false)
        val games = (1..6).map { LibraryGame(it, "Test $it", true, null, 0, null, null) }
        val library = MutableStateFlow(snapshot(games))
        val list = TrackingSnapshot("v1", (1L..6L).map {
            TrackedGame(it, true, if (it == 6L) JourneyState.Paused else JourneyState.Active, Instant.EPOCH)
        }, "synthetic")
        val state = MutableStateFlow(TrackingState(TrackingStatus.Available, list, writable = true))
        val sent = java.util.concurrent.ConcurrentLinkedQueue<TrackingChange>()
        try {
            runner.runOnMainSync {
                activity.setContent {
                    AuthGate(access, library, ThemeMode.SYSTEM, {}, {}, { _, _ -> }, state,
                        { _, change -> if (change != null) sent.add(change) })
                }
            }
            click("Tracking")
            text("5 / 5 active")
            click("Paused")
            action("Resume Test 6")
            text("Choose a journey to pause")
            assertTrue(sent.isEmpty())
            click("Pause Test 1")
            await("manual selection") { sent.isNotEmpty() }
            assertEquals(TrackingChange.Put("v1", 6, JourneyState.Active, 1), sent.single())
            state.value = TrackingState(TrackingStatus.Offline, list)
            text("Offline · Saved journeys are read-only.")
            assertFalse(control("Manage").isEnabled)
            state.value = TrackingState(TrackingStatus.Conflict, list, "tracking_version_conflict")
            text("Tracking changed. Review the list before trying again.")
            state.value = TrackingState(TrackingStatus.Unavailable)
            text("Tracking unavailable.")
            assertEquals(1, sent.size)
        } finally {
            runner.runOnMainSync { activity.finish() }
        }
    }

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
