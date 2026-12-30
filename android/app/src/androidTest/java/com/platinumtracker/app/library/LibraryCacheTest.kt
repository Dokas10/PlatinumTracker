package com.platinumtracker.app.library

import android.database.sqlite.SQLiteDatabase
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.platinumtracker.app.auth.*
import java.net.ConnectException
import java.time.Instant
import retrofit2.Response
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.platinumtracker.app.core.database.TrackerDatabase
import com.platinumtracker.app.core.preferences.PreferenceAccount
import com.platinumtracker.app.core.preferences.PreferenceEnvironment
import java.util.UUID
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LibraryCacheTest {
    @Test fun pagedSnapshotReopensOfflineOnlyForOriginalAccount() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "library-${UUID.randomUUID()}.db"
        fun open() = Room.databaseBuilder(context, TrackerDatabase::class.java, name).build()
        var db = open()
        val cache = RoomLibraryCache(dao = { db.libraryDao() })
        val now = Instant.parse("2026-01-01T00:00:00Z")
        val sid = UUID.randomUUID()
        val owner = UUID.randomUUID()
        var offline = false
        var calls = 0
        val api = object : LibraryApi {
            override suspend fun page(authorization: String, snapshot: String?, cursor: String?, limit: Int): Response<JsonObject> {
                check(!offline)
                val first = calls++ == 0
                assertEquals(if (first) null else sid.toString(), snapshot)
                assertEquals(if (first) null else "next", cursor)
                val games = (if (first) 1..100 else 101..102).joinToString(",") {
                    """{"app_id":$it,"name":"Fixture $it","support_status":"unsupported","support_label":"Not yet supported",
                        "playtime_minutes":0,"last_played_at":null,"artwork_url":null}"""
                }
                val body = JsonParser.parseString("""{"snapshot_id":"$sid","data_source":"synthetic","synced_at":"$now",
                    "snapshot_is_stale":false,"data_status":"available","items":[$games],
                    "last_refresh":{"outcome":"success","data_status":"available","checked_at":"$now"}}""").asJsonObject
                body.addProperty("next_cursor", if (first) "next" else null)
                return Response.success(body)
            }
        }
        val server = object : AuthServer {
            override suspend fun login(state: String, challenge: String): Attempt = error("unexpected")
            override suspend fun exchange(id: UUID, verifier: String): Grant = error("unexpected")
            override suspend fun end(token: String, delete: Boolean): Access.Locked = error("unexpected")
            override suspend fun me(token: String, expectedSubject: String): UUID {
                if (offline) throw ConnectException()
                return owner
            }
        }
        suspend fun load(id: UUID): LibraryState {
            val store = object : SecretStore {
                override suspend fun markLogout(owner: UUID) = error("unexpected")
                override suspend fun eraseCredentials() = error("unexpected")
                var record: String? = Session(id, "fixture", now, now.plusSeconds(900), LegacySubject).encode()
                override suspend fun read(slot: Slot) = if (slot == Slot.SESSION) record else null
                override suspend fun write(slot: Slot, value: String?) {
                    if (slot == Slot.SESSION) record = value
                }
            }
            val auth = MockLogin(server, store, {}, cache::clear) { now }
            return LibraryRepository(api, auth, cache).load(auth.resolve(null) as Access.Granted)
        }
        try {
            val current = load(owner).snapshot!!
            assertEquals(102, current.games.size)
            db.close()
            db = open()
            offline = true
            assertNull(load(UUID.randomUUID()).snapshot)
            val recovered = load(owner)
            assertEquals(LibraryStatus.Offline, recovered.status)
            assertEquals(current, recovered.snapshot)
            assertEquals(2, calls)
        } finally {
            cache.clear(PreferenceAccount(PreferenceEnvironment.MOCK, owner))
            db.close()
            context.deleteDatabase(name)
        }
        Unit
    }

    @Test fun migrateRestartRollbackAndOwnerIsolation() = runBlocking {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "library-${UUID.randomUUID()}.db"
        val a = PreferenceAccount(PreferenceEnvironment.MOCK, UUID.randomUUID())
        val b = a.copy(uuid = UUID.randomUUID())
        val other = a.copy(environment = PreferenceEnvironment.STEAM)
        val text = "synthetic-only".repeat(15000)
        fun open() = Room.databaseBuilder(context, TrackerDatabase::class.java, name).build()
        context.openOrCreateDatabase(name, SQLiteDatabase.CREATE_IF_NECESSARY, null).use {
            it.execSQL("CREATE TABLE backend_health (id INTEGER NOT NULL PRIMARY KEY, status TEXT NOT NULL, checkedAtEpochMillis INTEGER NOT NULL)")
            it.execSQL("INSERT INTO backend_health VALUES(1,'ok',123)")
            it.version = 1
        }
        var db = open()
        val cache = RoomLibraryCache(dao = { db.libraryDao() })
        try {
            assertEquals("ok", db.backendHealthDao().getById(1)?.status)
            val tracking = RoomLibraryCache(dao = { db.libraryDao() }, tracking = true)
            val pair = "\"etag\"\n" + text
            tracking.replace(a, pair)
            assertNull(tracking.read(b))
            assertNull(tracking.read(other))
            cache.replace(a, text)
            assertNull(cache.read(b))
            assertNull(cache.read(other))
            cache.replace(b, "second")
            db.close()
            db = open()
            assertEquals(text, cache.read(a))
            assertEquals(pair, tracking.read(a))
            val sql = db.openHelper.writableDatabase
            sql.query("SELECT ciphertext FROM library_cache").use {
                assertTrue(it.count > 2)
                while (it.moveToNext()) assertFalse(it.getBlob(0).decodeToString().contains("synthetic-only"))
            }
            sql.execSQL("""CREATE TRIGGER reject_block BEFORE INSERT ON library_cache
                WHEN NEW.position=1 BEGIN SELECT RAISE(ABORT,'rollback'); END""")
            assertTrue(runCatching { cache.replace(a, text.reversed()) }.isFailure)
            assertTrue(runCatching { tracking.replace(a, pair.reversed()) }.isFailure)
            assertEquals(text, cache.read(a))
            assertEquals(pair, tracking.read(a))
            sql.execSQL("DROP TRIGGER reject_block")
            tracking.clear(a)
            assertNull(tracking.read(a))
            assertEquals(text, cache.read(a))
            sql.execSQL("DELETE FROM library_cache WHERE position=1")
            assertTrue(runCatching { cache.read(a) }.isFailure)
            cache.clear(a)
            assertNull(cache.read(a))
            assertEquals("second", cache.read(b))
        } finally {
            cache.clear(a)
            cache.clear(b)
            RoomLibraryCache(dao = { db.libraryDao() }, tracking = true).clear(a)
            db.close()
            context.deleteDatabase(name)
        }
        Unit
    }
}
