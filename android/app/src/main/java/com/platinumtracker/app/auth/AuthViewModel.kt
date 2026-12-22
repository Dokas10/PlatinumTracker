package com.platinumtracker.app.auth

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.platinumtracker.app.core.preferences.PreferencesModule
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
    private var operation: Job? = null

    fun lock() {
        operation?.cancel()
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
            var last = start
            while (true) {
                val now = clock()
                val remaining = minOf(lifetime - (elapsed() - since), Duration.between(now, result.expiry).toMillis())
                if (now < last || remaining <= 0) break
                last = now
                current.value = result
                delay(minOf(remaining, 1000L))
            }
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
}
