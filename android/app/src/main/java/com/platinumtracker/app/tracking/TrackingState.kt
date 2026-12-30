package com.platinumtracker.app.tracking

import com.platinumtracker.app.auth.Access
import java.time.Instant

internal enum class JourneyState { Active, Paused, Archived }

internal data class TrackedGame(
    val appId: Long,
    val supported: Boolean,
    val state: JourneyState,
    val addedAt: Instant,
)

// The list index is the canonical global position, including retained memberships.
internal data class TrackingSnapshot(
    val version: String,
    val items: List<TrackedGame>,
    val dataSource: String,
)

internal enum class TrackingStatus {
    Locked, Loading, Available, Offline, Conflict, Uncertain, Unavailable, Invalid,
}

internal data class TrackingState(
    val status: TrackingStatus,
    val snapshot: TrackingSnapshot? = null,
    val reason: String? = null,
    val writable: Boolean = false,
)

// The version must come from the snapshot on which the player acted.
internal sealed interface TrackingChange {
    val version: String
    data class Put(
        override val version: String,
        val appId: Long,
        val state: JourneyState? = null,
        val pauseAppId: Long? = null,
    ) : TrackingChange
    data class Remove(override val version: String, val appId: Long) : TrackingChange
    data class Order(override val version: String, val ids: List<Long>) : TrackingChange
}

internal interface TrackingData {
    suspend fun load(grant: Access.Granted): TrackingState
    suspend fun change(grant: Access.Granted, change: TrackingChange): TrackingState
}
