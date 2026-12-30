package com.platinumtracker.app.ui.library

import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import com.platinumtracker.app.library.LibraryState
import com.platinumtracker.app.library.LibraryStatus
import com.platinumtracker.app.ui.components.*
import com.platinumtracker.app.ui.theme.PlatinumSpacing
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private val utc = DateTimeFormatter.ofPattern("dd MMM yyyy, HH:mm 'UTC'", Locale.ENGLISH)
    .withZone(ZoneOffset.UTC)

internal data class LibraryNotice(val title: String, val body: String, val tone: PtStatus)

internal fun LibraryState.notice(): LibraryNotice? {
    val saved = snapshot
    val refresh = lastRefresh ?: saved?.refresh
    val failure = when (refresh?.dataStatus) {
        "private" -> "Private library" to "Privacy settings prevented access to the game list."
        "unavailable" -> "Library unavailable" to "The game list could not be retrieved."
        else -> "Refresh failed" to when (refresh?.outcome) {
            "timed_out" -> "The last attempt timed out."
            "not_processed" -> "The last request was not processed."
            else -> "The latest library data could not be verified."
        }
    }
    val (title, reason) = when (status) {
        LibraryStatus.Locked, LibraryStatus.Invalid, LibraryStatus.Loading -> return null
        LibraryStatus.Offline -> "Offline" to when {
            saved == null -> if (cacheUnreadable) "The saved library could not be read." else "No library saved for offline use."
            saved.stale -> failure.first + ". " + failure.second
            else -> "Showing the last saved copy."
        }
        LibraryStatus.Absent -> "No snapshot yet" to "No successful library snapshot was returned."
        LibraryStatus.Changed -> "Library changed" to "The library changed while loading. Incomplete pages were discarded."
        LibraryStatus.Inconsistent -> "Library error" to "The response could not be verified. Incomplete pages were discarded."
        LibraryStatus.Unavailable -> "Library unavailable" to "Could not load the complete library."
        LibraryStatus.Failed -> failure
        LibraryStatus.Available, LibraryStatus.Empty -> if (saved?.stale == true) failure else return null
    }
    val body = buildList {
        add(reason)
        if (saved?.stale == true && status in setOf(LibraryStatus.Unavailable, LibraryStatus.Changed,
                LibraryStatus.Inconsistent, LibraryStatus.Absent)) {
            add("Previous refresh · ${failure.first}")
        }
        if (saved != null) {
            val label = if (saved.stale) "Outdated snapshot" else "Saved snapshot"
            add("$label · ${utc.format(saved.syncedAt)}")
        } else if (cacheUnreadable && status != LibraryStatus.Offline) {
            add("The saved library could not be read.")
        }
        if (refresh != null && (status == LibraryStatus.Failed || saved?.stale == true)) {
            add("Last attempt · ${utc.format(refresh.checkedAt)}")
        }
    }.joinToString("\n")
    val tone = when {
        status == LibraryStatus.Absent -> PtStatus.INFO
        status == LibraryStatus.Inconsistent || cacheUnreadable -> PtStatus.ERROR
        else -> PtStatus.WARNING
    }
    return LibraryNotice(title, body, tone)
}

@Composable
internal fun LibraryNoticePanel(notice: LibraryNotice) {
    PtCard(Modifier.fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite }) {
        PtStatusChip(notice.title, notice.tone)
        Spacer(Modifier.height(PlatinumSpacing.sm))
        Text(notice.body, style = MaterialTheme.typography.bodyMedium)
    }
}
