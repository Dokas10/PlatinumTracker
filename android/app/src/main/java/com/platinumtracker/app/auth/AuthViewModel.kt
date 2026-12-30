package com.platinumtracker.app.auth

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.platinumtracker.app.core.preferences.PreferencesModule
import com.platinumtracker.app.library.LibraryState
import com.platinumtracker.app.library.LibraryStatus
import com.platinumtracker.app.tracking.HomeAction
import com.platinumtracker.app.tracking.JourneyState
import com.platinumtracker.app.tracking.TrackedGame
import com.platinumtracker.app.tracking.TrackingChange
import com.platinumtracker.app.tracking.TrackingState
import com.platinumtracker.app.tracking.TrackingStatus
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.time.Duration
import java.time.Instant
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal class AuthViewModel(
    private val backend: AuthBackend,
    private val preferences: PreferencesModule,
    private val io: CoroutineDispatcher = Dispatchers.IO,
    private val clock: () -> Instant = { Instant.now() },
    private val elapsed: () -> Long = { SystemClock.elapsedRealtime() },
) : ViewModel() {
    private val current = MutableStateFlow<Access>(Access.Locked.Checking)
    val access = current.asStateFlow()
    private val libraryState = MutableStateFlow(LibraryState(LibraryStatus.Locked))
    val library = libraryState.asStateFlow()
    private val trackingState = MutableStateFlow(TrackingState(TrackingStatus.Locked))
    val tracking = trackingState.asStateFlow()
    val home = preferences.home

    fun homeAction(grant: Access.Granted, game: TrackedGame, action: HomeAction) {
        if (current.value !== grant) return
        val snapshot = trackingState.value.snapshot ?: return
        if (game !in snapshot.items || (action != HomeAction.Unpin && game.state != JourneyState.Active)) return
        val save = preferences.prepareHome(grant.account, snapshot, game, action)
        viewModelScope.launch {
            if (current.value === grant && game in trackingState.value.snapshot?.items.orEmpty()) save()
        }
    }
    private var trackingJob: Job? = null
    private var operation: Job? = null

    private fun lockTracking() {
        trackingJob?.cancel()
        trackingJob = null
        trackingState.value = TrackingState(TrackingStatus.Locked)
    }

    fun lock() {
        lockTracking()
        operation?.cancel()
        libraryState.value = LibraryState(LibraryStatus.Locked)
        current.value = Access.Locked.Checking
    }

    private var callbackJob: Job? = null
    private var ending: Deferred<Access.Locked>? = null

    fun end(grant: Access.Granted, delete: Boolean) {
        if (current.value !== grant || (delete && grant.offline)) return
        lock()
        val completion = viewModelScope.async {
            withContext(NonCancellable) {
                try {
                    preferences.bind(null)
                    withContext(io) { backend.end(grant, delete) }
                } catch (_: Exception) {
                    Access.Locked.CleanupFailed
                }
            }
        }
        callbackJob = completion
        ending = completion
        submit { completion.await() }
    }

    fun resume(callback: String? = null) {
        ending?.let { completion ->
            submit { completion.await() }
            return
        }
        // An exchange may already have consumed its single-use handoff. Keep it
        // inside the retained ViewModel even while the Activity is recreated.
        val previous = callbackJob
        if (callback == null) {
            submit {
                previous?.join()
                backend.resolve(null)
            }
        } else {
            val completion = viewModelScope.async(io) {
                previous?.join()
                runCatching { backend.resolve(callback) }
            }
            callbackJob = completion
            submit { completion.await().getOrThrow() }
        }
    }

    fun begin(open: (String) -> Unit) {
        if (current.value is Access.Granted || current.value == Access.Locked.Checking) return
        submit {
            backend.begin { url -> withContext(Dispatchers.Main.immediate) { open(url) } }
            Access.Locked.Waiting
        }
    }

    private fun submit(request: suspend () -> Access) {
        lock()
        operation = viewModelScope.launch {
            preferences.bind(null)
            val result = try {
                withContext(io) { request() }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                when (e) {
                    is ConnectException, is UnknownHostException, is NoRouteToHostException -> Access.Locked.Offline
                    else -> Access.Locked.Unavailable
                }
            }
            if (result !is Access.Granted) {
                ending = null
                current.value = result
                return@launch
            }
            val start = clock()
            val lifetime = Duration.between(start, result.expiry).toMillis()
            val since = elapsed()
            preferences.bind(result.account)
            var loading: Job? = null
            var last = start
            while (true) {
                val now = clock()
                val remaining = minOf(lifetime - (elapsed() - since), Duration.between(now, result.expiry).toMillis())
                if (now < last || remaining <= 0) break
                last = now
                current.value = result
                if (loading == null && backend.loadLibrary != null) {
                    loading = launch { loadLibrary(result) }
                    requestTracking(result)
                }
                delay(minOf(remaining, 1000L))
            }
            loading?.cancel()
            lockTracking()
            libraryState.value = LibraryState(LibraryStatus.Locked)
            current.value = Access.Locked.Expired
            withContext(NonCancellable + io) {
                try {
                    backend.expire(result)
                } catch (_: Exception) {
                    // The gate remains closed even if secure storage is unavailable.
                }
            }
            preferences.bind(null)
        }
    }

    fun requestTracking(grant: Access.Granted, change: TrackingChange? = null) {
        val data = backend.tracking ?: return
        if (current.value !== grant || trackingJob?.isActive == true) return
        if (change != null && (grant.offline || !trackingState.value.writable)) return
        val previous = trackingState.value.snapshot
        trackingState.value = TrackingState(TrackingStatus.Loading, previous)
        trackingJob = viewModelScope.launch {
            val result = try {
                withContext(io) {
                    if (change == null) data.load(grant) else data.change(grant, change)
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                TrackingState(TrackingStatus.Unavailable, previous)
            }
            if (current.value !== grant) return@launch
            if (result.status == TrackingStatus.Invalid) {
                lock()
                current.value = Access.Locked.Invalid
                withContext(NonCancellable) { preferences.bind(null) }
            } else {
                trackingState.value = result
                if (result.writable && result.snapshot != null) {
                    preferences.prepareHome(grant.account, result.snapshot)()
                }
            }
        }
    }

    private suspend fun loadLibrary(grant: Access.Granted) {
        val read = backend.loadLibrary ?: return
        libraryState.value = LibraryState(LibraryStatus.Loading)
        val state = try {
            withContext(io) { read(grant) }
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            LibraryState(LibraryStatus.Unavailable)
        }
        if (current.value !== grant) return
        if (state.status == LibraryStatus.Invalid) {
            lock()
            current.value = Access.Locked.Invalid
            withContext(NonCancellable) { preferences.bind(null) }
        } else {
            libraryState.value = state
        }
    }
}
