package com.platinumtracker.app.library

import com.google.gson.JsonNull
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.platinumtracker.app.auth.*
import com.platinumtracker.app.ui.library.notice
import com.platinumtracker.app.core.preferences.PreferenceAccount
import com.platinumtracker.app.core.preferences.PreferenceEnvironment
import java.io.IOException
import java.net.ConnectException
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Response

class LibraryRepositoryTest {
    private val now = Instant.parse("2026-01-01T00:00:00Z")
    private var owner = UUID.randomUUID()
    private var offline = false
    private var brokenClear = false
    private var brokenMarker = false
    private var marker: String? = null
    private var session: String? = record()
    private fun record() = Session(owner, "token", now, now.plusSeconds(900), LegacySubject).encode()
    private val store = object : SecretStore {
        override suspend fun markLogout(owner: UUID) {
            write(Slot.LOGOUT, owner.toString())
            session = null
        }
        override suspend fun eraseCredentials() = write(Slot.SESSION, null)
        override suspend fun read(slot: Slot) = when (slot) {
            Slot.SESSION -> session
            Slot.LOGOUT -> marker
            Slot.ATTEMPT -> null
        }
        override suspend fun write(slot: Slot, value: String?) {
            if (brokenMarker && slot == Slot.LOGOUT && value != null) throw IOException()
            if (brokenClear && value == null) throw IOException()
            if (slot == Slot.LOGOUT) marker = value
            if (slot == Slot.SESSION) session = value
        }
    }
    private var remoteEnds = 0
    private val server = object : AuthServer {
        override suspend fun login(state: String, challenge: String): Attempt = error("unexpected")
        override suspend fun exchange(id: UUID, verifier: String): Grant = error("unexpected")
        override suspend fun end(token: String, delete: Boolean): Access.Locked {
            remoteEnds++
            return if (delete) Access.Locked.Deleted else Access.Locked.LoggedOut
        }
        override suspend fun me(token: String, expectedSubject: String): UUID {
            if (offline) throw ConnectException()
            return owner
        }
    }
    private val disk = mutableMapOf<PreferenceAccount, String>()
    private var commits = 0
    private var failErase = false
    private var failWrite = false
    private val cache = object : LibraryCache {
        override suspend fun read(account: PreferenceAccount) = disk[account]
        override suspend fun replace(account: PreferenceAccount, pages: String) {
            if (failWrite) throw IOException()
            commits++
            disk[account] = pages
        }
        override suspend fun clear(account: PreferenceAccount) {
            if (failErase) throw IOException()
            disk.remove(account)
        }
    }
    private fun login() = MockLogin(server, store, {}, cache::clear) { now }
    private val auth = login()
    private val calls = mutableListOf<Pair<String?, String?>>()
    private val sid = UUID.randomUUID().toString()
    private var serve: suspend () -> Response<JsonObject> = { page(sid, 1..1) }
    private val api = object : LibraryApi {
        override suspend fun page(authorization: String, snapshot: String?, cursor: String?, limit: Int): Response<JsonObject> {
            assertEquals("Bearer token", authorization)
            assertEquals(100, limit)
            calls.add(snapshot to cursor)
            return serve()
        }
    }
    private val repo = LibraryRepository(api, auth, cache)

    private fun page(id: String, games: IntRange, next: String? = null): Response<JsonObject> {
        val entries = games.joinToString(",") {
            """{"app_id":$it,"name":"Fixture $it","support_status":"unsupported",
                "support_label":"Not yet supported","playtime_minutes":0,"last_played_at":null,"artwork_url":null}"""
        }
        val body = JsonParser.parseString("""{"snapshot_id":"$id","data_source":"synthetic",
            "synced_at":"$now","snapshot_is_stale":false,"data_status":"available",
            "last_refresh":{"outcome":"success","data_status":"available","checked_at":"$now"},
            "items":[$entries]}""").asJsonObject
        body.addProperty("next_cursor", next)
        return Response.success(body)
    }

    @Test fun sixPagesCommitOnceAndRestartOffline() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        serve = {
            val i = calls.lastIndex
            assertEquals(if (i == 0) null to null else sid to "p$i", calls.last())
            assertTrue(disk.isEmpty())
            page(sid, (100*i+1)..minOf(100*i+100, 517), if (i == 5) null else "p${i+1}")
        }
        val snapshot = repo.load(grant).snapshot!!
        assertEquals((1..517).toList(), snapshot.games.map { it.appId })
        assertEquals("synthetic", snapshot.dataSource)
        assertEquals(1, commits)
        offline = true
        val restarted = login()
        val cached = LibraryRepository(api, restarted, cache).load(restarted.resolve(null) as Access.Granted)
        assertEquals(LibraryStatus.Offline, cached.status)
        assertEquals(snapshot, cached.snapshot)
        assertEquals(6, calls.size)
    }

    @Test fun inconsistentOrFailedMiddlePagesNeverReplaceCache() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        val saved = repo.load(grant).snapshot
        val another = UUID.randomUUID().toString()
        for (case in listOf("transport", "source", "id", "timestamp", "order", "loop", "empty", "write", "http")) {
            failWrite = case == "write"
            serve = {
                if (calls.last().second == null) page(another, 1..100, "next")
                else when (case) {
                    "transport" -> throw IOException()
                    "source" -> page(another, 101..102).also { it.body()!!.addProperty("data_source", "other") }
                    "id" -> page(sid, 101..102)
                    "timestamp" -> page(another, 101..102).also { it.body()!!.addProperty("synced_at", now.plusSeconds(1).toString()) }
                    "order" -> page(another, 100..102)
                    "loop" -> page(another, 101..102, "next")
                    "empty" -> page(another, IntRange.EMPTY)
                    "http" -> Response.error(503, "{}".toResponseBody())
                    else -> page(another, 101..102)
                }
            }
            val result = repo.load(grant)
            assertTrue(case, result.status in listOf(LibraryStatus.Inconsistent, LibraryStatus.Unavailable))
            assertEquals(saved, result.snapshot)
            assertEquals(1, commits)
        }
    }

    @Test fun conflictRestartsWithoutMixingAndSecondConflictPreservesCache() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        val old = repo.load(grant).snapshot
        val next = UUID.randomUUID().toString()
        fun conflict() = Response.error<JsonObject>(409,
            """{"error":{"code":"snapshot_changed","current_snapshot_id":"$next"}}""".toResponseBody())
        var repeat = true
        serve = {
            when (calls.last()) {
                null to null -> page(sid, 1..100, "cursor")
                sid to "cursor" -> conflict()
                next to null -> if (repeat) conflict() else page(next, 501..505)
                else -> throw AssertionError()
            }
        }
        assertEquals(LibraryState(LibraryStatus.Changed, old), repo.load(grant))
        assertEquals(1, commits)
        repeat = false
        assertEquals((501..505).toList(), repo.load(grant).snapshot!!.games.map { it.appId })
        assertEquals(2, commits)
    }

    @Test fun noSnapshotAndFailedSeedAreDistinctFromEmpty() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        val body = page(sid, IntRange.EMPTY).body()!!
        listOf("snapshot_id","synced_at","snapshot_is_stale","items","data_status","last_refresh")
            .forEach { body.add(it, JsonNull.INSTANCE) }
        serve = { Response.success(body) }
        assertEquals(LibraryStatus.Absent, repo.load(grant).status)
        body.add("last_refresh", JsonParser.parseString(
            """{"outcome":"failed","data_status":"unavailable","checked_at":"$now"}"""))
        assertEquals(LibraryStatus.Failed, repo.load(grant).status)
        assertTrue(disk.isEmpty())
        serve = { page(sid, IntRange.EMPTY) }
        assertEquals(LibraryStatus.Empty, repo.load(grant).status)
        assertEquals(1, commits)
    }

    @Test fun privateAndUnavailableBeforeSuccessNeverCreateAnEmptySnapshot() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        for (status in listOf("private", "unavailable")) {
            val body = page(sid, IntRange.EMPTY).body()!!
            listOf("snapshot_id", "synced_at", "snapshot_is_stale", "items", "data_status")
                .forEach { body.add(it, JsonNull.INSTANCE) }
            body.getAsJsonObject("last_refresh").apply {
                addProperty("data_status", status)
                addProperty("outcome", "failed")
            }
            serve = { Response.success(body) }
            val first = repo.load(grant)
            assertEquals(LibraryStatus.Failed, first.status)
            assertNull(first.snapshot)
            assertEquals(if (status == "private") "Private library" else "Library unavailable", first.notice()?.title)
            assertTrue(disk.isEmpty())
        }
        serve = { page(sid, 1..2) }
        val saved = repo.load(grant).snapshot!!
        serve = { Response.error(503, "{}".toResponseBody()) }
        assertEquals(saved, repo.load(grant).snapshot)
        assertEquals(1, commits)
    }

    @Test fun differentIdCannotRollBackPrivateRefreshButNewerSuccessCanReplaceIt() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        serve = { page(sid, 1..1).also {
            it.body()!!.addProperty("snapshot_is_stale", true)
            it.body()!!.getAsJsonObject("last_refresh").apply {
                addProperty("outcome", "failed")
                addProperty("data_status", "private")
                addProperty("checked_at", now.plusSeconds(300).toString())
            }
        } }
        val saved = repo.load(grant).snapshot!!
        val diskBefore = disk.toMap()
        val next = UUID.randomUUID().toString()
        fun fresh(seconds: Long) = page(next, 2..3).also {
            val instant = now.plusSeconds(seconds).toString()
            it.body()!!.addProperty("synced_at", instant)
            it.body()!!.getAsJsonObject("last_refresh").addProperty("checked_at", instant)
        }
        for (seconds in listOf(120L, 300L)) {
            serve = { fresh(seconds) }
            val rejected = repo.load(grant)
            assertEquals(LibraryStatus.Inconsistent, rejected.status)
            assertEquals(saved, rejected.snapshot)
            assertTrue(rejected.notice()!!.body.contains("Private library"))
            assertEquals(diskBefore, disk)
            assertEquals(1, commits)
        }
        offline = true
        val restarted = login()
        val restored = LibraryRepository(api, restarted, cache).load(restarted.resolve(null) as Access.Granted)
        assertEquals(LibraryStatus.Offline, restored.status)
        assertEquals(saved, restored.snapshot)
        assertTrue(restored.notice()!!.body.contains("Private library"))
        offline = false
        serve = { fresh(301) }
        val accepted = repo.load(grant)
        assertEquals(LibraryStatus.Available, accepted.status)
        assertEquals(next, accepted.snapshot!!.id.toString())
        assertEquals(listOf(2, 3), accepted.snapshot.games.map { it.appId })
        assertNull(accepted.notice())
        assertEquals(2, commits)
    }

    @Test fun staleMetadataAndContentsSurviveRestartAndMalformedUpdates() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        val saved = repo.load(grant).snapshot!!
        fun stale(status: String) = page(sid, 1..1).also {
            it.body()!!.addProperty("snapshot_is_stale", true)
            it.body()!!.getAsJsonObject("last_refresh").apply {
                addProperty("outcome", "failed")
                addProperty("data_status", status)
                addProperty("checked_at", now.plusSeconds(if (status == "private") 60 else 30).toString())
            }
        }
        for (status in listOf("unavailable", "private")) {
            serve = { stale(status) }
            val current = repo.load(grant)
            assertEquals(saved.games, current.snapshot!!.games)
            assertEquals(saved.id, current.snapshot.id)
            assertTrue(current.notice()!!.body.contains("Outdated snapshot"))
            assertEquals(status, current.lastRefresh!!.dataStatus)
        }
        val last = disk.toMap()
        serve = { page(sid, 1..1) }
        val rollback = repo.load(grant)
        assertEquals(LibraryStatus.Inconsistent, rollback.status)
        assertTrue(rollback.notice()!!.body.contains("Private library"))
        serve = { stale("unavailable") }
        assertEquals(LibraryStatus.Inconsistent, repo.load(grant).status)
        serve = { stale("unavailable").also {
            it.body()!!.getAsJsonObject("last_refresh").addProperty("checked_at", now.plusSeconds(60).toString())
        } }
        assertEquals(LibraryStatus.Inconsistent, repo.load(grant).status)
        serve = { Response.error(503, "{}".toResponseBody()) }
        val interrupted = repo.load(grant)
        assertEquals("Library unavailable", interrupted.notice()?.title)
        assertTrue(interrupted.notice()!!.body.contains("Previous refresh · Private library"))
        val absent = page(sid, IntRange.EMPTY).body()!!
        listOf("snapshot_id", "synced_at", "snapshot_is_stale", "items", "data_status", "last_refresh")
            .forEach { absent.add(it, JsonNull.INSTANCE) }
        serve = { Response.success(absent) }
        val missing = repo.load(grant)
        assertEquals(LibraryStatus.Absent, missing.status)
        assertTrue(missing.notice()!!.body.contains("Previous refresh · Private library"))
        assertTrue(missing.notice()!!.body.contains("00:01 UTC"))
        serve = { stale("private").also { it.body()!!.addProperty("snapshot_is_stale", false) } }
        assertEquals(LibraryStatus.Inconsistent, repo.load(grant).status)
        assertEquals(last, disk)
        offline = true
        val restarted = login()
        val state = LibraryRepository(api, restarted, cache).load(restarted.resolve(null) as Access.Granted)
        assertEquals("Offline", state.notice()?.title)
        assertTrue(state.notice()!!.body.contains("Private library"))
        assertEquals(saved.games, state.snapshot!!.games)
        disk[grant.account] = "broken"
        val broken = LibraryRepository(api, restarted, cache).load(restarted.resolve(null) as Access.Granted)
        assertTrue(broken.cacheUnreadable)
        assertNull(broken.snapshot)
        assertTrue(broken.notice()!!.body.contains("could not be read"))
    }

    @Test fun delayedUnauthorizedBlocksOfflineResumeEvenWhenErasureFails() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        repo.load(grant)
        val release = CompletableDeferred<Unit>()
        serve = {
            release.await()
            Response.error(401, "{}".toResponseBody())
        }
        val loading = async { repo.load(grant) }
        yield()
        assertTrue(session!!.startsWith(Session.CHECKING))
        offline = true
        brokenClear = true
        val resume = async { runCatching { auth.resolve(null) }.getOrNull() }
        yield()
        assertFalse(resume.isCompleted)
        release.complete(Unit)
        assertEquals(LibraryStatus.Invalid, loading.await().status)
        assertFalse(resume.await() is Access.Granted)
        assertTrue(disk.isEmpty())
        assertTrue(runCatching { login().resolve(null) }.isFailure)
        assertTrue(session!!.startsWith(Session.CHECKING))
    }

    @Test fun queuedLogoutPreventsLateCommitAndInterruptedCleanupResumes() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        repo.load(grant)
        val release = CompletableDeferred<Unit>()
        serve = { release.await(); page(UUID.randomUUID().toString(), 10..12) }
        val request = async { runCatching { repo.load(grant) } }
        yield()
        failErase = true
        val logout = async { runCatching { auth.end(grant, false) } }
        yield()
        release.complete(Unit)
        assertEquals(Access.Locked.LogoutIncomplete, logout.await().getOrThrow())
        assertTrue(request.await().isFailure)
        assertEquals(1, commits)
        assertEquals(1, remoteEnds)
        assertNull(session)
        assertEquals(owner.toString(), marker)
        offline = true
        assertEquals(Access.Locked.LogoutIncomplete, login().resolve(Callback))
        failErase = false
        assertEquals(Access.Locked.LocalLogout, login().resolve(null))
        assertNull(marker)
        assertEquals(Access.Locked.SignedOut, login().resolve(null))
        assertTrue(disk.isEmpty())
    }

    @Test fun confirmedInvalidationSurvivesConsecutiveStorageAndCacheFailures() = runTest {
        for (markerUnavailable in listOf(false, true)) {
            val grant = auth.resolve(null) as Access.Granted
            repo.load(grant)
            failErase = true
            brokenMarker = markerUnavailable
            assertEquals(Access.Locked.LogoutIncomplete, auth.end(grant, false))
            assertNull(session)
            assertEquals(if (markerUnavailable) null else owner.toString(), marker)
            brokenMarker = true
            brokenClear = true
            offline = true
            assertEquals(Access.Locked.LogoutIncomplete, auth.resolve(Callback))
            failErase = false
            assertEquals(Access.Locked.LogoutIncomplete, auth.resolve(null))
            assertTrue(disk.isEmpty())
            assertTrue(runCatching { repo.load(grant) }.isFailure)
            brokenClear = false
            brokenMarker = false
            assertEquals(Access.Locked.LocalLogout, auth.resolve(null))
            assertNull(marker)
            assertEquals(Access.Locked.SignedOut, login().resolve(null))
            offline = false
            owner = UUID.randomUUID()
            session = record()
        }
    }

    @Test fun failedLogoutMarkerAndEraseStillRevokeAccessAndReportFailure() = runTest {
        val grant = auth.resolve(null) as Access.Granted
        repo.load(grant)
        brokenMarker = true
        failErase = true
        assertEquals(Access.Locked.LogoutIncomplete, auth.end(grant, false))
        assertEquals(1, remoteEnds)
        assertNull(session)
        assertTrue(runCatching { repo.load(grant) }.isFailure)
        offline = true
        assertEquals(Access.Locked.SignedOut, login().resolve(null))
        assertTrue(disk.containsKey(grant.account))
    }

    @Test fun accountSwitchAndDeletionStayScoped() = runTest {
        val first = auth.resolve(null) as Access.Granted
        repo.load(first)
        owner = UUID.randomUUID()
        session = record()
        val second = auth.resolve(null) as Access.Granted
        assertTrue(runCatching { repo.load(first) }.isFailure)
        assertTrue(runCatching { repo.load(second.copy(account =
            PreferenceAccount(PreferenceEnvironment.STEAM, owner))) }.isFailure)
        serve = { page(UUID.randomUUID().toString(), 2..2) }
        assertEquals(2, repo.load(second).snapshot!!.games.single().appId)
        assertEquals(2, disk.size)
        assertEquals(Access.Locked.Deleted, auth.end(second, true))
        assertEquals(setOf(first.account), disk.keys)
        assertTrue(runCatching { repo.load(second) }.isFailure)
    }
}
