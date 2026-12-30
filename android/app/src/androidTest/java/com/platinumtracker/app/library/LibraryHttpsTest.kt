package com.platinumtracker.app.library

import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.platinumtracker.app.auth.*
import com.platinumtracker.app.core.database.TrackerDatabase
import com.platinumtracker.app.core.preferences.PreferenceEnvironment
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.*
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
            val name = "test.library.${UUID.randomUUID()}"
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
            fun login(remote: AuthServer = server) = MockLogin(remote, store, { erased.add(it.uuid) }, cache::clear)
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
                val a = signIn("fixture-user-001")
                val snapshot = LibraryRepository(api, auth, cache).load(a).snapshot!!
                assertEquals(516, snapshot.games.size)
                assertEquals("synthetic", snapshot.dataSource)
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
                assertEquals(Access.Locked.Deleted, auth.end(b, true))
                assertNull(cache.read(b.account))
                assertEquals(listOf(b.account.uuid), erased)
                assertEquals(Access.Locked.SignedOut, login().resolve(null))
                val original = signIn("fixture-user-001")
                assertEquals(a.account, original.account)
                assertEquals(snapshot, repo.load(original).snapshot)
                assertEquals(Access.Locked.Deleted, auth.end(original, true))
                assertNull(cache.read(original.account))
            } finally {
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
