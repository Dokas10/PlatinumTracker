package com.platinumtracker.app.auth

import com.platinumtracker.app.core.preferences.PreferenceAccount
import com.platinumtracker.app.library.LibraryState
import java.time.Instant

internal sealed interface Access {
    enum class Locked : Access {
        Checking, SignedOut, Waiting, Expired, Invalid, Offline, Unavailable, Disabled,
        LoggedOut, LocalLogout, Deleted, Incomplete, NotStarted, InitialUnknown, FinalUnknown,
        Reconcile, Interrupted, CleanupFailed, LogoutIncomplete, LogoutUnknown,
    }
    data class Granted(
        val account: PreferenceAccount,
        val subject: String,
        val expiry: Instant,
        val offline: Boolean,
    ) : Access
}

internal interface AuthBackend {
    val tracking: com.platinumtracker.app.tracking.TrackingData? get() = null
    val loadLibrary: (suspend (Access.Granted) -> LibraryState)? get() = null
    suspend fun end(grant: Access.Granted, delete: Boolean): Access.Locked = error("No account provider")
    suspend fun resolve(callback: String?): Access
    suspend fun expire(grant: Access.Granted)
    suspend fun begin(open: suspend (String) -> Unit)
}
