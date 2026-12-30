package com.platinumtracker.app.tracking

import com.google.gson.JsonObject
import com.platinumtracker.app.auth.*
import com.platinumtracker.app.core.preferences.PreferenceAccount
import com.platinumtracker.app.library.LibraryCache
import java.io.IOException
import java.net.ConnectException
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import okhttp3.Headers.Companion.headersOf
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Response

class TrackingRepositoryTest {
    private val now = Instant.parse("2026-01-01T00:00:00Z")
    private var owner = UUID.randomUUID()
    private fun session() = Session(owner, "token", now, now.plusSeconds(900), LegacySubject).encode()
    private val secrets = mutableMapOf<Slot, String?>(Slot.SESSION to session())
    private val store = object : SecretStore {
        override suspend fun markLogout(owner: UUID) {
            secrets[Slot.LOGOUT] = owner.toString()
            secrets[Slot.SESSION] = null
        }
        override suspend fun eraseCredentials() = write(Slot.SESSION, null)
        override suspend fun read(slot: Slot) = secrets[slot]
        override suspend fun write(slot: Slot, value: String?) { secrets[slot] = value }
    }
    private var offline = false
    private val server = object : AuthServer {
        override suspend fun end(token: String, delete: Boolean) =
            if (delete) Access.Locked.Deleted else Access.Locked.LoggedOut
        override suspend fun login(state: String, challenge: String): Attempt = error("unexpected")
        override suspend fun exchange(id: UUID, verifier: String): Grant = error("unexpected")
        override suspend fun me(token: String, expectedSubject: String): UUID {
            if (offline) throw ConnectException()
            return owner
        }
    }
    private val disk = mutableMapOf<PreferenceAccount, String>()
    private var failClear = false
    private var failWrite = false
    private val cache = object : LibraryCache {
        override suspend fun read(account: PreferenceAccount) = disk[account]
        override suspend fun replace(account: PreferenceAccount, pages: String) {
            if (failWrite) throw IOException()
            disk[account] = pages
        }
        override suspend fun clear(account: PreferenceAccount) {
            if (failClear) throw IOException()
            disk.remove(account)
        }
    }
    private fun login() = MockLogin(server, store, {}, cache::clear) { now }
    private val auth = login()
    private val tag = "\"v1\""
    private val next = "\"v2\""
    private val game = """{"app_id":620,"state":"active","position":0,"support_status":"supported","added_at":"$now"}"""
    private val one = """{"data_source":"synthetic","items":[$game]}"""
    private val empty = """{"data_source":"synthetic","items":[]}"""
    private fun ok(body: String, version: String = tag) =
        Response.success(body.toResponseBody(), headersOf("ETag", version))
    private fun failed(code: Int, reason: String) =
        Response.error<ResponseBody>(code, """{"error":{"code":"$reason","message":"test"}}""".toResponseBody())
    private var fetch: suspend () -> Response<ResponseBody> = { ok(empty) }
    private var send: suspend () -> Response<ResponseBody> = {
        ok("""{"data_source":"synthetic","item":$game}""", next)
    }
    private var reads = 0
    private val writes = mutableListOf<String>()
    private val api = object : TrackingApi {
        override suspend fun list(auth: String): Response<ResponseBody> {
            assertEquals("Bearer token", auth)
            reads++
            return fetch()
        }
        override suspend fun put(auth: String, version: String, id: Long, body: JsonObject): Response<ResponseBody> {
            assertEquals("Bearer token", auth)
            writes.add("$version $id $body")
            return send()
        }
        override suspend fun remove(auth: String, version: String, id: Long): Response<ResponseBody> {
            writes.add("$version remove $id")
            return send()
        }
        override suspend fun order(auth: String, version: String, body: JsonObject): Response<ResponseBody> {
            writes.add("$version $body")
            return send()
        }
    }
    private val repo = TrackingRepository(api, auth, cache)
    private val add = TrackingChange.Put(tag, 620)

    @Test fun concurrentIntentsRequireFreshVersionAndNeverReplay() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        assertTrue(repo.load(grant).snapshot!!.items.isEmpty())
        fetch = { ok(one, next) }
        val first = async { repo.change(grant, add) }
        val second = async { repo.change(grant, add) }
        assertEquals(620L, first.await().snapshot!!.items.single().appId)
        assertEquals(TrackingStatus.Conflict, second.await().status)
        assertEquals(listOf("$tag 620 {}"), writes)
        assertEquals(next, TrackingCodec.decode(disk.getValue(grant.account)).version)
    }

    @Test fun staleRemoteAndUncertainCommitOnlyRefetch() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        repo.load(grant)
        send = { failed(412, "tracking_version_conflict") }
        fetch = { ok(one, next) }
        val conflict = repo.change(grant, add)
        assertEquals(TrackingStatus.Conflict, conflict.status)
        assertEquals(next, conflict.snapshot!!.version)
        send = { throw IOException() }
        fetch = { ok(empty, "\"v3\"") }
        val unknown = repo.change(grant, TrackingChange.Remove(next, 620))
        assertEquals(TrackingStatus.Uncertain, unknown.status)
        assertTrue(unknown.snapshot!!.items.isEmpty())
        assertEquals(listOf("$tag 620 {}", "$next remove 620"), writes)
        assertEquals(3, reads)
    }

    @Test fun malformedResponsesAndFailedCacheNeverReplaceValidPair() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        val initial = repo.load(grant).snapshot
        val original = disk.toMap()
        for (invalid in listOf(ok(one), ok(one, "bad"), ok(one.replace("synthetic", "other"), next),
                ok(one.replace(game, "$game,$game"), next), ok(one.replace("620", "true"), next),
                ok(one.replace("\"position\":0", "\"position\":1"), next), ok("{}", next))) {
            fetch = { invalid }
            assertEquals(initial, repo.load(grant).snapshot)
        }
        assertEquals(original, disk)
        fetch = { ok(empty) }
        assertTrue(repo.change(grant, add).writable)
        assertTrue(writes.isEmpty())
        fetch = { ok(one, next) }
        failWrite = true
        assertEquals(initial, repo.change(grant, add).snapshot)
        assertEquals(original, disk)
        assertEquals(1, writes.size)
    }

    @Test fun offlineRestartAccountSwitchAndDeletion() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        fetch = { ok(one) }
        val initial = repo.load(grant).snapshot
        offline = true
        val reboot = login()
        val data = TrackingRepository(api, reboot, cache)
        val restored = reboot.resolve(null) as Access.Granted
        assertEquals(initial, data.load(restored).snapshot)
        assertEquals(TrackingStatus.Offline, data.change(restored, add).status)
        assertEquals(1, reads)
        assertTrue(writes.isEmpty())
        owner = UUID.randomUUID()
        secrets[Slot.SESSION] = session()
        val other = reboot.resolve(null) as Access.Granted
        assertNull(data.load(other).snapshot)
        assertTrue(runCatching { data.change(restored, add) }.isFailure)
        offline = false
        val online = reboot.resolve(null) as Access.Granted
        data.load(online)
        assertEquals(Access.Locked.Deleted, reboot.end(online, true))
        assertEquals(setOf(grant.account), disk.keys)
    }

    @Test fun pendingLogoutRetriesBeforeRecovery() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        repo.load(grant)
        failClear = true
        assertEquals(Access.Locked.LogoutIncomplete, auth.end(grant, false))
        assertNotNull(secrets[Slot.LOGOUT])
        assertTrue(runCatching { repo.load(grant) }.isFailure)
        failClear = false
        assertEquals(Access.Locked.LocalLogout, login().resolve(null))
        assertTrue(disk.isEmpty())
        assertNull(secrets[Slot.LOGOUT])
    }

    @Test fun lateReadCannotRestoreAfterLogout() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        val gate = CompletableDeferred<Unit>()
        fetch = { gate.await(); ok(one) }
        val reading = async { runCatching { repo.load(grant) } }
        yield()
        val ending = async { auth.end(grant, false) }
        yield()
        gate.complete(Unit)
        assertEquals(Access.Locked.LoggedOut, ending.await())
        assertTrue(reading.await().isFailure)
        assertTrue(disk.isEmpty())
    }

    @Test fun failedReconciliationRequiresValidGetAndFreshIntent() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        val saved = repo.load(grant).snapshot
        for (timeout in listOf(true, false)) {
            writes.clear()
            send = { if (timeout) throw IOException() else failed(412, "tracking_version_conflict") }
            fetch = { throw IOException() }
            val unresolved = repo.change(grant, add)
            assertFalse(unresolved.writable)
            assertEquals(saved, unresolved.snapshot)
            assertFalse(repo.change(grant, add).writable)
            assertEquals(1, writes.size)
            fetch = { ok(empty) }
            assertTrue(repo.change(grant, add).writable)
            assertEquals(1, writes.size)
        }
        val reopened = TrackingRepository(api, auth, cache)
        fetch = { throw IOException() }
        assertFalse(reopened.load(grant).writable)
        assertFalse(reopened.change(grant, add).writable)
        assertEquals(1, writes.size)
    }

    @Test fun retrofitUsesConditionalRequestsAndRefetchesCanonicalOrder() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        val paths = mutableListOf<String>()
        val client = okhttp3.OkHttpClient.Builder().addInterceptor { chain ->
            val request = chain.request()
            val path = request.url.encodedPath.removePrefix("/api/v1/me/tracked-games")
            paths.add(request.method + path)
            assertEquals("Bearer token", request.header("Authorization"))
            val body = okio.Buffer().apply { request.body?.writeTo(this) }.readUtf8()
            val result = when (request.method + path) {
                "GET" -> {
                    assertNull(request.header("If-Match"))
                    if (paths.size in 2..5) one else empty
                }
                "PUT/620" -> {
                    assertEquals(tag, request.header("If-Match"))
                    assertEquals("{}", body)
                    """{"data_source":"synthetic","item":$game}"""
                }
                "PUT/order" -> {
                    assertEquals(next, request.header("If-Match"))
                    assertEquals("""{"app_ids":[620]}""", body)
                    one
                }
                "DELETE/620" -> {
                    assertEquals(next, request.header("If-Match"))
                    ""
                }
                else -> error("Unexpected route")
            }
            okhttp3.Response.Builder().request(request).protocol(okhttp3.Protocol.HTTP_1_1)
                .code(if (request.method == "DELETE") 204 else 200).message("OK")
                .header("ETag", when (paths.size) { 1 -> tag; in 2..5 -> next; else -> "\"v3\"" })
                .body(result.toResponseBody()).build()
        }.build()
        val remote = MockServer.retrofit().newBuilder().client(client).build().create(TrackingApi::class.java)
        val data = TrackingRepository(remote, auth, cache)
        assertTrue(data.load(grant).writable)
        assertEquals(next, data.change(grant, add).snapshot!!.version)
        val order = data.change(grant, TrackingChange.Order(next, listOf(620L)))
        assertEquals(TrackingStatus.Available, order.status)
        assertTrue(data.change(grant, TrackingChange.Remove(next, 620)).snapshot!!.items.isEmpty())
        assertEquals(listOf("GET", "PUT/620", "GET", "PUT/order", "GET", "DELETE/620", "GET"), paths)
    }

    @Test fun confirmedRemovalClearsSelectionEvenWhenReconciliationFails() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        var home = HomeSelection()
        val data = TrackingRepository(api, auth, cache) { account, game ->
            assertEquals(grant.account, account)
            assertEquals(home.pin, game.membershipKey)
            home = HomeSelection()
        }
        fetch = { ok(one) }
        val snapshot = data.load(grant).snapshot!!
        val key = snapshot.items.single().membershipKey
        home = HomeSelection(key, key)
        send = { Response.success<ResponseBody>(204, null) }
        fetch = { throw IOException() }
        val result = data.change(grant, TrackingChange.Remove(tag, 620))
        assertFalse(result.writable)
        assertEquals(HomeSelection(), home)
        offline = true
        val restart = login()
        val restored = TrackingRepository(api, restart, cache).load(restart.resolve(null) as Access.Granted)
        assertEquals(snapshot, restored.snapshot)
        assertFalse(restored.writable)
        assertEquals(HomeSelection(), home)
    }

    @Test fun domainConflictAndUnauthorized() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        repo.load(grant)
        send = { failed(409, "active_limit_reached") }
        assertEquals("active_limit_reached", repo.change(grant, add).reason)
        send = { failed(401, "invalid_session") }
        val swap = TrackingChange.Put(tag, 620, JourneyState.Active, 1)
        assertEquals(TrackingStatus.Invalid, repo.change(grant, swap).status)
        assertEquals("""$tag 620 {"state":"active","pause_app_id":1}""", writes.last())
        assertTrue(disk.isEmpty())
        assertNull(secrets[Slot.SESSION])
    }
}
