package com.platinumtracker.app.library

import java.time.Instant
import java.util.UUID

internal data class LibraryGame(
    val appId: Int,
    val name: String,
    val supported: Boolean,
    val supportLabel: String?,
    val playtimeMinutes: Int,
    val lastPlayedAt: Instant?,
    val artworkUrl: String?,
)

internal data class LibraryRefresh(val outcome: String, val dataStatus: String, val checkedAt: Instant)

internal data class LibrarySnapshot(
    val id: UUID,
    val syncedAt: Instant,
    val stale: Boolean,
    val refresh: LibraryRefresh,
    val games: List<LibraryGame>,
    val dataSource: String,
)

internal enum class LibraryStatus {
    Locked, Loading, Available, Empty, Absent, Failed, Offline, Changed, Inconsistent, Unavailable, Invalid,
}

internal data class LibraryState(
    val status: LibraryStatus,
    val snapshot: LibrarySnapshot? = null,
    val lastRefresh: LibraryRefresh? = snapshot?.refresh,
    val cacheUnreadable: Boolean = false,
)
