package com.platinumtracker.app.ui.auth

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.platinumtracker.app.auth.Access
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.platinumtracker.app.library.LibraryState
import com.platinumtracker.app.ui.library.LibraryScreen
import com.platinumtracker.app.ui.library.GameDetail
import com.platinumtracker.app.ui.library.notice
import com.platinumtracker.app.tracking.*
import com.platinumtracker.app.ui.tracking.*
import kotlinx.coroutines.flow.StateFlow
import com.platinumtracker.app.core.preferences.ThemeMode
import com.platinumtracker.app.ui.components.*
import com.platinumtracker.app.ui.theme.*

@Composable
internal fun AuthGate(access: Access, library: StateFlow<LibraryState>, mode: ThemeMode, retry: () -> Unit, signIn: () -> Unit,
    end: (Access.Granted, Boolean) -> Unit,
    tracking: StateFlow<TrackingState>? = null,
    requestTracking: (Access.Granted, TrackingChange?) -> Unit = { _, _ -> },
    home: StateFlow<HomeSelection>? = null,
    homeAction: (Access.Granted, TrackedGame, HomeAction) -> Unit = { _, _, _ -> },
) {
    val theme = if (access is Access.Granted) mode else ThemeMode.SYSTEM
    PlatinumTrackerTheme(theme) {
        SystemBars(theme)
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Column(Modifier.safeDrawingPadding()) {
                when (access) {
                    is Access.Granted -> key(access.account) { Authenticated(access, library, retry, end, tracking, requestTracking, home, homeAction) }
                    Access.Locked.Checking -> PtLoadingContent("Checking session…", Modifier.padding(PlatinumDimensions.inset))
                    is Access.Locked -> SignedOut(access, signIn, retry)
                }
            }
        }
    }
}

@Composable
private fun SignedOut(state: Access.Locked, signIn: () -> Unit, retry: () -> Unit) {
    val message = when (state) {
        Access.Locked.LoggedOut -> "Signed out. The current session was revoked."
        Access.Locked.LocalLogout -> "Signed out on this device. Remote revocation was not confirmed."
        Access.Locked.Deleted -> "Account deleted."
        Access.Locked.Incomplete -> "Account disabled. Deletion is incomplete. The server will continue cleanup."
        Access.Locked.NotStarted -> "Deletion did not start. Verify your session before trying again."
        Access.Locked.InitialUnknown -> "It is unknown whether deletion started."
        Access.Locked.FinalUnknown -> "Final deletion could not be confirmed."
        Access.Locked.Interrupted -> "The deletion request was interrupted. Its outcome is unknown."
        Access.Locked.Reconcile -> "Server error. Account status could not be verified."
        Access.Locked.CleanupFailed -> "Local cleanup could not be confirmed. Check local storage."
        Access.Locked.LogoutIncomplete -> "Local access blocked. Device cleanup is incomplete."
        Access.Locked.LogoutUnknown -> "Sign-out could not be confirmed. Retry before closing the app."
        Access.Locked.Waiting -> "Waiting for the browser. You can start a new sign-in."
        Access.Locked.Expired -> "Your session or sign-in attempt expired. Sign in again."
        Access.Locked.Invalid -> "Your session is no longer valid. Sign in again."
        Access.Locked.Offline -> "Offline. First sign-in requires a connection."
        Access.Locked.Unavailable -> "Could not verify access. Check your connection and retry."
        Access.Locked.Disabled -> "Sign-in is unavailable in this build."
        else -> null
    }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(PlatinumDimensions.inset),
        verticalArrangement = Arrangement.spacedBy(PlatinumSpacing.md)) {
        Brand(Modifier.fillMaxWidth(), if (state == Access.Locked.Disabled) "Android" else "Mock sign-in")
        if (message != null) Text(message, Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        when (state) {
            Access.Locked.InitialUnknown, Access.Locked.FinalUnknown, Access.Locked.Reconcile,
            Access.Locked.Interrupted -> {
                Text("Contact support for account reconciliation. No further deletion request will be sent.")
                return@Column
            }
            Access.Locked.LogoutIncomplete, Access.Locked.LogoutUnknown -> {
                PtOutlinedButton(retry) { Text("Retry sign-out") }
                return@Column
            }
            Access.Locked.NotStarted, Access.Locked.CleanupFailed -> {
                PtOutlinedButton(retry) { Text("Check session") }
                return@Column
            }
            else -> Unit
        }
        SignedOutIntroduction()
        if (state != Access.Locked.Disabled) {
            Text("First sign-in requires a connection. This build uses a mock provider and never contacts Steam.",
                style = MaterialTheme.typography.bodyMedium)
            if (state == Access.Locked.Unavailable || state == Access.Locked.Offline) {
                PtOutlinedButton(retry, Modifier.fillMaxWidth()) { Text("Retry verification") }
            }
            PtButton(signIn, Modifier.fillMaxWidth()) { Text("Sign in with Steam") }
        }
    }
}

@Composable
private fun ColumnScope.Authenticated(access: Access.Granted, library: StateFlow<LibraryState>, retry: () -> Unit,
    end: (Access.Granted, Boolean) -> Unit,
    tracking: StateFlow<TrackingState>? = null,
    requestTracking: (Access.Granted, TrackingChange?) -> Unit = { _, _ -> },
    home: StateFlow<HomeSelection>? = null,
    homeAction: (Access.Granted, TrackedGame, HomeAction) -> Unit = { _, _, _ -> },
) {
    var page by remember { mutableStateOf(Destination.Home) }
    BackHandler(page != Destination.Home) { page = Destination.Home }
    var detailId by remember(page) { mutableStateOf<Long?>(null) }
    if (page == Destination.Library || page == Destination.Tracking || (page == Destination.Home && tracking != null)) {
        val selection = home?.collectAsStateWithLifecycle()?.value ?: HomeSelection()
        val act: (TrackedGame, HomeAction) -> Unit = { game, action -> homeAction(access, game, action) }
        val data = library.collectAsStateWithLifecycle().value
        val state = tracking?.collectAsStateWithLifecycle()?.value
        val controls = state?.let {
            remember(it, data, access, retry, requestTracking) {
                TrackingControls(it, data, access.offline,
                    { if (access.offline) retry() else requestTracking(access, null) },
                    { change -> requestTracking(access, change) })
            }
        }
        val content = Modifier.weight(1f).fillMaxWidth()
        when {
            page == Destination.Library -> LibraryScreen(data, content, controls, selection, act)
            detailId != null -> {
                val game = data.snapshot?.games?.find { it.appId.toLong() == detailId }
                BackHandler { detailId = null }
                if (game == null) PtOutlinedButton({ detailId = null }) { Text("Back to ${page.name}") }
                else GameDetail(game, if (access.offline) "Synthetic library · Offline" else "Synthetic library",
                    data.notice(), content, controls, selection, act, page.name) { detailId = null }
            }
            page == Destination.Home && controls != null -> TrackingHome(controls, selection, act,
                { detailId = it }, { page = Destination.Library }, { page = Destination.Profile }, content)
            controls != null -> TrackingScreen(controls, content) { detailId = it }
            else -> Text("Tracking unavailable", content)
        }
    } else Column(Modifier.weight(1f).fillMaxWidth().verticalScroll(rememberScrollState()).padding(PlatinumDimensions.inset),
        verticalArrangement = Arrangement.spacedBy(PlatinumSpacing.md)) {
        Brand(Modifier.fillMaxWidth(), "Mock account")
        if (access.offline) {
            PtStatusChip("Offline · last verified session", PtStatus.WARNING)
            PtOutlinedButton(retry) { Text("Check connection") }
        }
        PtSectionHeader(page.name)
        PtCard(Modifier.fillMaxWidth()) {
            when (page) {
                Destination.Home -> {
                    Text(if (access.offline) "Offline access" else "Signed in", style = MaterialTheme.typography.titleLarge)
                    Text("No live Steam integration is configured.")
                    Spacer(Modifier.height(PlatinumSpacing.md))
                    PtButton({ page = Destination.Profile }) { Text("View profile") }
                }
                Destination.Library -> Unit
                Destination.Tracking -> Unit
                Destination.Profile -> {
                    Text(access.subject, style = MaterialTheme.typography.titleLarge)
                    Text(if (access.offline) "Previously verified mock identity" else "Verified mock identity")
                    Text("Internal account ID", style = MaterialTheme.typography.labelLarge)
                    Text(access.account.uuid.toString(), style = MaterialTheme.typography.bodyMedium)
                    AccountActions(access, end)
                }
            }
        }
    }
    AppNavigation(page) { detailId = null; page = it }
}

@Composable
private fun AccountActions(grant: Access.Granted, end: (Access.Granted, Boolean) -> Unit) {
    var pending by remember(grant) { mutableStateOf<Boolean?>(null) }
    Spacer(Modifier.height(PlatinumSpacing.md))
    PtOutlinedButton({ pending = false }) { Text("Log out") }
    if (grant.offline) Text("Account deletion requires a connection.")
    else PtOutlinedButton({ pending = true }) { Text("Delete account", color = MaterialTheme.colorScheme.error) }
    val delete = pending ?: return
    val label = if (delete) "Delete account" else "Log out"
    AlertDialog(
        onDismissRequest = { pending = null },
        title = { Text("$label?") },
        text = {
            Text(if (delete) "This permanently removes your account, progress and pending changes on this device. All sessions will be revoked."
                else "Preferences and pending changes stay on this device for this account. Offline logout cannot confirm remote revocation.")
        },
        dismissButton = { TextButton({ pending = null }) { Text("Cancel") } },
        confirmButton = {
            TextButton({ pending = null; end(grant, delete) }) {
                Text(label, color = if (delete) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary)
            }
        },
    )
}
