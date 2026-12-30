package com.platinumtracker.app.auth

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import com.platinumtracker.app.core.preferences.PreferenceAccount
import com.platinumtracker.app.core.preferences.PreferenceEnvironment
import com.platinumtracker.app.core.preferences.PreferencesModule
import com.platinumtracker.app.library.LibraryState
import com.platinumtracker.app.library.LibraryStatus
import com.platinumtracker.app.tracking.*
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.*
import org.junit.Assert.*
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class AuthViewModelTest {
    private val store = object : DataStore<Preferences> {
        override val data = MutableStateFlow(emptyPreferences())
        override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
            error("The gate must never write an account preference")
    }

    private val start = Instant.parse("2026-01-01T00:00:00Z")
    private val account = PreferenceAccount(PreferenceEnvironment.MOCK, UUID.randomUUID())
    private val session = Access.Granted(account, "sample", start.plusSeconds(5), false)
    private var persisted: Access = Access.Locked.SignedOut
    private val ack = CompletableDeferred<Unit>()
    private var exchanges = 0
    private var deletions = 0

    private val server = object : AuthBackend {
        override suspend fun end(grant: Access.Granted, delete: Boolean): Access.Locked {
            assertSame(session, grant)
            assertTrue(delete)
            deletions++
            ack.await()
            persisted = Access.Locked.SignedOut
            return Access.Locked.Incomplete
        }
        override suspend fun resolve(callback: String?): Access {
            if (callback != null) {
                exchanges++
                ack.await()
                persisted = session
            }
            return persisted
        }

        override suspend fun expire(grant: Access.Granted) {
            if (persisted === grant) persisted = Access.Locked.SignedOut
        }

        override suspend fun begin(open: suspend (String) -> Unit) = error("unexpected")
    }

    @Test
    fun trackingIsHiddenOnLockAndUnauthorizedEndsAccess() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            persisted = session
            val prefs = PreferencesModule(backgroundScope) { store }
            val backend = object : AuthBackend by server {
                override val loadLibrary: suspend (Access.Granted) -> LibraryState = { LibraryState(LibraryStatus.Empty) }
                override val tracking = object : TrackingData {
                    override suspend fun load(grant: Access.Granted) = TrackingState(
                        TrackingStatus.Available, TrackingSnapshot("\"tag\"", emptyList(), "synthetic"), writable = true)
                    override suspend fun change(grant: Access.Granted, change: TrackingChange) =
                        TrackingState(TrackingStatus.Invalid)
                }
            }
            val vm = AuthViewModel(backend, prefs, dispatcher, { start }, { currentTime })
            vm.resume()
            runCurrent()
            assertEquals(TrackingStatus.Available, vm.tracking.value.status)
            vm.lock()
            assertNull(vm.tracking.value.snapshot)
            vm.resume()
            runCurrent()
            vm.requestTracking(session, TrackingChange.Put("\"tag\"", 620))
            runCurrent()
            assertEquals(Access.Locked.Invalid, vm.access.value)
            assertEquals(TrackingStatus.Locked, vm.tracking.value.status)
            assertEquals(LibraryStatus.Locked, vm.library.value.status)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun libraryIsHiddenOnLockAndUnauthorizedEndsAccess() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            persisted = session
            val prefs = PreferencesModule(backgroundScope) { store }
            var status = LibraryStatus.Empty
            val backend = object : AuthBackend by server {
                override val loadLibrary: suspend (Access.Granted) -> LibraryState = { LibraryState(status) }
            }
            val vm = AuthViewModel(backend, prefs, dispatcher, { start }, { currentTime })
            vm.resume()
            runCurrent()
            assertEquals(LibraryStatus.Empty, vm.library.value.status)
            vm.lock()
            assertEquals(LibraryStatus.Locked, vm.library.value.status)
            status = LibraryStatus.Invalid
            vm.resume()
            runCurrent()
            assertEquals(Access.Locked.Invalid, vm.access.value)
            assertEquals(LibraryStatus.Locked, vm.library.value.status)
            assertEquals(0, store.data.subscriptionCount.value)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun doubleConfirmationAndResumePreserveSingleDeletionResult() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            persisted = session
            val prefs = PreferencesModule(backgroundScope) { store }
            val vm = AuthViewModel(server, prefs, dispatcher, { start }, { currentTime })
            vm.resume()
            runCurrent()
            vm.end(session, true)
            vm.end(session, true)
            vm.lock()
            vm.resume(Callback)
            runCurrent()
            assertEquals(Access.Locked.Checking, vm.access.value)
            assertEquals(0, store.data.subscriptionCount.value)
            ack.complete(Unit)
            runCurrent()
            assertEquals(Access.Locked.Incomplete, vm.access.value)
            assertEquals(1, deletions)
            assertEquals(0, exchanges)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun pendingExchangeSurvivesRecreationWithoutPrematureAccess() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            val prefs = PreferencesModule(backgroundScope) { store }
            val vm = AuthViewModel(server, prefs, dispatcher, { start }, { currentTime })
            vm.resume(Callback)
            runCurrent()
            assertEquals(Access.Locked.Checking, vm.access.value)
            vm.lock()
            vm.resume()
            runCurrent()
            assertEquals(Access.Locked.Checking, vm.access.value)
            assertEquals(0, store.data.subscriptionCount.value)
            ack.complete(Unit)
            runCurrent()
            assertEquals(1, exchanges)
            assertEquals(session, vm.access.value)
            advanceTimeBy(5000)
            runCurrent()
            assertEquals(Access.Locked.Expired, vm.access.value)
            assertEquals(Access.Locked.SignedOut, persisted)
            assertEquals(0, store.data.subscriptionCount.value)
        } finally {
            Dispatchers.resetMain()
        }
    }

    @Test
    fun clockRollbackLocksAndClearsBeforeResume() = runTest {
        val dispatcher = StandardTestDispatcher(testScheduler)
        Dispatchers.setMain(dispatcher)
        try {
            var wall = start
            persisted = session
            val prefs = PreferencesModule(backgroundScope) { store }
            val vm = AuthViewModel(server, prefs, dispatcher, { wall }, { currentTime })
            vm.resume()
            runCurrent()
            assertEquals(session, vm.access.value)
            wall = start.minusSeconds(1)
            advanceTimeBy(1000)
            runCurrent()
            assertEquals(Access.Locked.Expired, vm.access.value)
            wall = start
            vm.resume()
            runCurrent()
            assertEquals(Access.Locked.SignedOut, vm.access.value)
        } finally {
            Dispatchers.resetMain()
        }
    }
}
