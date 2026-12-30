package com.platinumtracker.app.library

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.platinumtracker.app.auth.*
import com.platinumtracker.app.core.preferences.PreferencesModule
import com.platinumtracker.app.tracking.*
import com.platinumtracker.app.core.database.TrackerDatabase
import com.platinumtracker.app.core.preferences.PreferenceEnvironment
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.first
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Opt in only on the isolated emulator with the disposable loopback TLS fixture. */
@RunWith(AndroidJUnit4::class)
class LibraryHttpsTest {
    @Test fun mockAccountsThroughFastApi() {
        assumeTrue(InstrumentationRegistry.getArguments().getString("libraryHttps") == "true")
        runBlocking(Dispatchers.IO) {
            val context = InstrumentationRegistry.getInstrumentation().targetContext
            val base = "https://127.0.0.1:18453"
            val retrofit = MockServer.retrofit().newBuilder().baseUrl("$base/").build()
            val server = MockServer(retrofit.create(MockApi::class.java))
            val http = retrofit.callFactory() as OkHttpClient
            val api = retrofit.create(LibraryApi::class.java)
            val phase = InstrumentationRegistry.getArguments().getString("trackingDeath")
            val name = if (phase == null) "test.library.${UUID.randomUUID()}" else "test.tracking.death"
            val file = context.noBackupFilesDir.resolve("$name.preferences_pb")
            val session = AndroidKey(name)
            val attempt = AndroidKey("$name.attempt")
            val marker = AndroidKey("$name.logout")
            var job = SupervisorJob()
            fun openStore() = SessionStore(mockAuthData(file, CoroutineScope(job + Dispatchers.IO)),
                PreferenceEnvironment.MOCK, session::obtain, attempt::obtain, session::revoke,
                attempt::revoke, marker::obtain)
            var store = openStore()
            fun openDb() = Room.databaseBuilder(context, TrackerDatabase::class.java, name).build()
            var db = openDb()
            val cache = RoomLibraryCache(dao = { db.libraryDao() })
            val erased = mutableListOf<UUID>()
            val trackingCache = RoomLibraryCache(dao = { db.libraryDao() }, tracking = true)
            val preferences = PreferencesModule(context)
            fun login(remote: AuthServer = server) = MockLogin(remote, store, {
                erased.add(it.uuid)
                preferences.erase(it)
            }, { account ->
                if (phase == "interrupt") {
                    checkNotNull(store.read(Slot.LOGOUT))
                    checkNotNull(trackingCache.read(account))
                    context.filesDir.resolve("pt2b5.logout").writeText(android.os.Process.myPid().toString())
                    delay(90000)
                    error("Logout interruption was not triggered")
                }
                try { cache.clear(account) } finally { trackingCache.clear(account) }
            })
            var auth = login()
            val random = SecureRandom()
            val encoder = Base64.getUrlEncoder().withoutPadding()
            fun nonce() = encoder.encodeToString(ByteArray(32).also(random::nextBytes))

            suspend fun signIn(subject: String): Access.Granted {
                // Use the test origin only. Exercise the normal encrypted callback, exchange and /me.
                val verifier = nonce()
                val challenge = encoder.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
                val pending = server.login(nonce(), challenge)
                check(pending.url == "$base/api/v1/auth/mock/authorize?attempt_id=${pending.id}")
                store.write(Slot.ATTEMPT, "${pending.id}|${pending.expiry}|$verifier")
                val select = Request.Builder().url(pending.url).header("Origin", base)
                    .post(FormBody.Builder().add("subject", subject).build()).build()
                val callback = http.newCall(select).execute().use {
                    check(it.code == 302)
                    checkNotNull(it.header("Location"))
                }
                check(callback == "$Callback?attempt_id=${pending.id}")
                return (auth.resolve(callback) as Access.Granted).also { check(it.subject == subject) }
            }
            try {
                // Opt-in process boundary: the host kills this process only after
                // the encrypted writes complete, then removes the loopback route.
                val trackingApi = retrofit.create(TrackingApi::class.java)
                val tracking = TrackingRepository(trackingApi, auth, trackingCache, preferences::forgetMembership)
                if (phase == "recover") {
                    val account = com.platinumtracker.app.core.preferences.PreferenceAccount(
                        PreferenceEnvironment.MOCK, UUID.fromString(checkNotNull(store.read(Slot.LOGOUT))))
                    assertNull(store.read(Slot.SESSION))
                    assertNotNull(trackingCache.read(account))
                    assertEquals(Access.Locked.LocalLogout, auth.resolve(null))
                    assertNull(store.read(Slot.LOGOUT))
                    assertNull(cache.read(account))
                    assertNull(trackingCache.read(account))
                    assertEquals(Access.Locked.SignedOut, login().resolve(null))
                    preferences.erase(account)
                    context.filesDir.resolve("pt2b5.ready").delete()
                    context.filesDir.resolve("pt2b5.logout").delete()
                    return@runBlocking
                }
                if (phase == "offline" || phase == "interrupt") {
                    val restored = auth.resolve(null) as Access.Granted
                    assertTrue(restored.offline)
                    preferences.bind(restored.account)
                    val saved = tracking.load(restored)
                    assertEquals(TrackingStatus.Offline, saved.status)
                    assertFalse(saved.writable)
                    val item = saved.snapshot!!.items.single { it.appId == 620L }
                    assertEquals(620L, item.appId)
                    if (InstrumentationRegistry.getArguments().getString("removePin") == "true") {
                        // Read the persisted keys, not the initial empty StateFlow value.
                        withTimeout(5000) { preferences.themeMode.first { it == com.platinumtracker.app.core.preferences.ThemeMode.DARK } }
                        assertEquals(HomeSelection(), preferences.home.value)
                    } else {
                        withTimeout(5000) { preferences.home.first { it.pin == item.membershipKey } }
                    }
                    assertEquals(516, LibraryRepository(api, auth, cache).load(restored).snapshot!!.games.size)
                    preferences.bind(null)
                    assertEquals(Access.Locked.LocalLogout, auth.end(restored, false))
                    assertNull(cache.read(restored.account))
                    assertNull(trackingCache.read(restored.account))
                    assertNull(store.read(Slot.SESSION))
                    assertNull(store.read(Slot.LOGOUT))
                    assertEquals(Access.Locked.SignedOut, login().resolve(null))
                    preferences.erase(restored.account)
                    return@runBlocking
                }
                val a = signIn("fixture-user-001")
                if (phase == "seed") {
                    LibraryRepository(api, auth, cache).load(a)
                    val start = tracking.load(a).snapshot!!
                    val result = tracking.change(a, TrackingChange.Put(start.version, 620)).snapshot!!
                    preferences.bind(a.account)
                    preferences.prepareHome(a.account, result, result.items.single(), HomeAction.Pin)()
                    checkNotNull(preferences.home.value.pin)
                    if (InstrumentationRegistry.getArguments().getString("removePin") == "true") {
                        val both = tracking.change(a, TrackingChange.Put(result.version, 1145360)).snapshot!!
                        val removed = both.items.single { it.appId == 1145360L }
                        preferences.prepareHome(a.account, both, removed, HomeAction.Pin)()
                        preferences.prepareHome(a.account, both, removed, HomeAction.View)()
                        var blockGet = false
                        val cut = http.newBuilder().addInterceptor { chain ->
                            if (blockGet && chain.request().method == "GET") throw IOException("Interrupted reconciliation")
                            chain.proceed(chain.request())
                        }.build()
                        val interrupted = TrackingRepository(retrofit.newBuilder().client(cut).build()
                            .create(TrackingApi::class.java), auth, trackingCache, preferences::forgetMembership)
                        assertTrue(interrupted.load(a).writable)
                        blockGet = true
                        val stale = interrupted.change(a, TrackingChange.Remove(both.version, removed.appId))
                        assertEquals(TrackingStatus.Unavailable, stale.status)
                        assertEquals(both, stale.snapshot)
                        assertFalse(stale.writable)
                        assertEquals(HomeSelection(), preferences.home.value)
                        preferences.prepareWrite(com.platinumtracker.app.core.preferences.ThemeMode.DARK)()
                    }
                    context.filesDir.resolve("pt2b5.ready").writeText(android.os.Process.myPid().toString())
                    delay(90000)
                    error("Process death was not triggered")
                }
                val snapshot = LibraryRepository(api, auth, cache).load(a).snapshot!!
                assertEquals(516, snapshot.games.size)
                assertEquals("synthetic", snapshot.dataSource)
                if (InstrumentationRegistry.getArguments().getString("trackingUi") == "true") {
                    // The same cache and session owner are used for logout and deletion.
                    val provider = object : AuthBackend {
                        override val tracking = TrackingRepository(
                            retrofit.create(TrackingApi::class.java), auth, trackingCache, preferences::forgetMembership)
                        override val loadLibrary: suspend (Access.Granted) -> LibraryState =
                            { LibraryState(LibraryStatus.Available, snapshot) }
                        override suspend fun resolve(callback: String?): Access = a
                        override suspend fun expire(grant: Access.Granted) = error("unexpected")
                        override suspend fun begin(open: suspend (String) -> Unit) = error("unexpected")
                    }
                    preferences.bind(a.account)
                    try {
                        LibraryUiTest().exerciseTracking(AuthViewModel(provider, preferences), a)
                        val verified = provider.tracking.load(a)
                        assertTrue(verified.writable)
                        assertEquals(1145360L, verified.snapshot!!.items.single().appId)
                    } finally {
                        preferences.bind(null)
                        trackingCache.clear(a.account)
                    }
                }
                var pages = 0
                val cut = http.newBuilder().addInterceptor { chain ->
                    val result = chain.proceed(chain.request())
                    if (++pages == 2) {
                        result.close()
                        throw IOException("Synthetic interruption")
                    }
                    result
                }.build()
                val interrupted = retrofit.newBuilder().client(cut).build().create(LibraryApi::class.java)
                val failed = LibraryRepository(interrupted, auth, cache).load(a)
                assertEquals(2, pages)
                assertEquals(LibraryStatus.Unavailable, failed.status)
                assertEquals(snapshot, failed.snapshot)

                job.cancelAndJoin()
                db.close()
                job = SupervisorJob()
                store = openStore()
                db = openDb()
                val disconnected = object : AuthServer by server {
                    override suspend fun me(token: String, expectedSubject: String): UUID =
                        throw java.net.ConnectException()
                }
                val restarted = login(disconnected)
                val offline = restarted.resolve(null) as Access.Granted
                assertTrue(offline.offline)
                val restored = LibraryRepository(api, restarted, cache).load(offline)
                assertEquals(LibraryStatus.Offline, restored.status)
                assertEquals(snapshot, restored.snapshot)
                auth = login()
                val resumed = auth.resolve(null) as Access.Granted
                assertEquals(Access.Locked.LoggedOut, auth.end(resumed, false))
                assertNull(cache.read(a.account))
                assertTrue(erased.isEmpty())
                assertEquals(Access.Locked.SignedOut, login().resolve(null))

                val b = signIn("fixture-user-002")
                assertNotEquals(a.account, b.account)
                val repo = LibraryRepository(api, auth, cache)
                assertTrue(runCatching { repo.load(resumed) }.isFailure)
                val other = repo.load(b).snapshot!!
                assertEquals(517, other.games.size)
                assertFalse(other.games.any { it.appId == 1145360 })
                assertTrue(other.games.any { it.appId == 105600 })
                val bTracking = TrackingRepository(trackingApi, auth, trackingCache, preferences::forgetMembership)
                val bStart = bTracking.load(b).snapshot!!
                assertTrue(bStart.items.isEmpty())
                val bAdded = bTracking.change(b, TrackingChange.Put(bStart.version, 105600)).snapshot!!
                preferences.bind(b.account)
                preferences.prepareHome(b.account, bAdded, bAdded.items.single(), HomeAction.Pin)()
                assertEquals(Access.Locked.Deleted, auth.end(b, true))
                assertNull(trackingCache.read(b.account))
                preferences.bind(b.account)
                assertNull(preferences.home.value.pin)
                preferences.bind(null)
                assertNull(cache.read(b.account))
                assertEquals(listOf(b.account.uuid), erased)
                assertEquals(Access.Locked.SignedOut, login().resolve(null))
                val original = signIn("fixture-user-001")
                assertEquals(a.account, original.account)
                assertEquals(snapshot, repo.load(original).snapshot)
                val firstToken = auth.withLibrarySession(original) { it.token }
                val device = signIn("fixture-user-001")
                val secondToken = auth.withLibrarySession(device) { it.token }
                check(firstToken != secondToken)
                val secondClient = retrofit.newBuilder().client(OkHttpClient.Builder()
                    .retryOnConnectionFailure(false).followRedirects(false).build()).build()
                    .create(TrackingApi::class.java)
                val before = bTracking.load(device).snapshot!!
                val gate = CompletableDeferred<Unit>()
                val requests = listOf(trackingApi to firstToken, secondClient to secondToken).map { (client, token) ->
                    async {
                        gate.await()
                        val response = client.put("Bearer $token", before.version, 620, com.google.gson.JsonObject())
                        response.body()?.close()
                        response.errorBody()?.close()
                        response.code()
                    }
                }
                gate.complete(Unit)
                assertEquals(listOf(200, 412), requests.awaitAll().sorted())
                assertEquals(1, bTracking.load(device).snapshot!!.items.count { it.appId == 620L })
                assertEquals(Access.Locked.Deleted, auth.end(device, true))
                assertNull(trackingCache.read(device.account))
                assertNull(cache.read(original.account))
            } finally {
                preferences.bind(null)
                job.cancelAndJoin()
                db.close()
                session.revoke()
                attempt.revoke()
                marker.revoke()
                context.deleteDatabase(name)
                file.delete()
            }
        }
    }
}
