package com.platinumtracker.app.core.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import com.platinumtracker.app.tracking.*
import kotlinx.coroutines.flow.first
import androidx.datastore.preferences.preferencesDataStore
import java.io.IOException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.retryWhen
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

private val Context.preferences by preferencesDataStore(name = "tracker_preferences")

// One application-owned coordinator serializes writes, invalidation and erasure.
class PreferencesModule internal constructor(
    private val scope: CoroutineScope,
    private val store: () -> DataStore<Preferences>,
) {
    constructor(context: Context) : this(
        CoroutineScope(SupervisorJob() + Dispatchers.IO),
        { context.applicationContext.preferences },
    )

    private val lock = Mutex()
    private val selection = MutableStateFlow(HomeSelection())
    internal val home = selection.asStateFlow()
    // Only the first successful read initializes this binding. Subsequent local
    // writes publish under lock; delayed DataStore emissions cannot undo them.
    private var homeLoaded = false
    private val PreferenceAccount.pin get() = stringPreferencesKey("${environment.name}.$uuid.pin")
    private val PreferenceAccount.last get() = stringPreferencesKey("${environment.name}.$uuid.last")

    private fun Preferences.selectionFor(account: PreferenceAccount) =
        HomeSelection(asMap()[account.pin] as? String, asMap()[account.last] as? String)

    // Capture the active binding before dispatch. A callback from a previous login
    // must not write even when the new session belongs to the same UUID.
    internal fun prepareHome(
        account: PreferenceAccount, snapshot: TrackingSnapshot,
        game: TrackedGame? = null, action: HomeAction? = null,
    ): suspend () -> Unit {
        val binding = active
        return {
            lock.withLock {
                if (binding != null && active === binding && binding.account == account) {
                    try {
                        val before = store().data.first().selectionFor(account)
                        val after = when (action) {
                            null -> before.reconcile(snapshot)
                            HomeAction.View -> before.copy(last = requireNotNull(game).membershipKey)
                            HomeAction.Pin -> before.copy(pin = requireNotNull(game).membershipKey)
                            HomeAction.Unpin -> before.copy(pin = null)
                        }
                        if (before != after) store().edit { values ->
                            if (after.pin == null) values.remove(account.pin) else values[account.pin] = after.pin
                            if (after.last == null) values.remove(account.last) else values[account.last] = after.last
                        }
                        homeLoaded = true
                        selection.value = after
                    } catch (_: IOException) {
                        failed.value = true
                    }
                }
            }
        }
    }
    private val current = MutableStateFlow(ThemeMode.SYSTEM)
    val themeMode = current.asStateFlow()
    private val failed = MutableStateFlow(false)
    val saveFailed = failed.asStateFlow()
    private var observer: Job? = null
    @Volatile private var active: DataStoreThemePreferenceRepository? = null

    suspend fun bind(account: PreferenceAccount?) = lock.withLock {
        detach()
        if (account == null) return@withLock
        val binding = DataStoreThemePreferenceRepository(store(), account)
        active = binding
        val data = store().data
        observer = scope.launch {
            data.retryWhen { error, attempt ->
                if (error !is IOException) return@retryWhen false
                lock.withLock {
                    if (active === binding) current.value = ThemeMode.SYSTEM
                }
                delay(1_000L shl attempt.coerceAtMost(5).toInt())
                true
            }.collect { values ->
                lock.withLock {
                    if (active === binding) {
                        current.value = ThemeMode.parse(values.asMap()[account.themeKey] as? String)
                        if (!homeLoaded) {
                            selection.value = values.selectionFor(account)
                            homeLoaded = true
                        }
                    }
                }
            }
        }
    }

    private fun detach() {
        active = null
        homeLoaded = false
        selection.value = HomeSelection()
        observer?.cancel()
        observer = null
        current.value = ThemeMode.SYSTEM
        failed.value = false
    }

    // Capture synchronously at the UI boundary, before any coroutine dispatch.
    fun prepareWrite(mode: ThemeMode): suspend () -> Unit {
        val binding = active
        return {
            lock.withLock {
                if (binding != null && active === binding) {
                    failed.value = try {
                        binding.setThemeMode(mode)
                        false
                    } catch (_: IOException) {
                        true
                    }
                }
            }
        }
    }

    // Called within the authenticated DELETE fence, before the best-effort GET.
    // Only forget this incarnation, never a later re-addition of the same game.
    internal suspend fun forgetMembership(account: PreferenceAccount, game: TrackedGame) = lock.withLock {
        val updated = store().edit {
            if (it[account.pin] == game.membershipKey) it.remove(account.pin)
            if (it[account.last] == game.membershipKey) it.remove(account.last)
        }
        if (active?.account == account) {
            homeLoaded = true
            selection.value = updated.selectionFor(account)
        }
    }

    suspend fun erase(account: PreferenceAccount) {
        lock.withLock {
            if (active?.account == account) detach()
            store().edit {
                it.remove(account.themeKey)
                it.remove(account.pin)
                it.remove(account.last)
            }
        }
    }
}
