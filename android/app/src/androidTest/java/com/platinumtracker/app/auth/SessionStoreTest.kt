package com.platinumtracker.app.auth

import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.platinumtracker.app.core.preferences.PreferenceEnvironment
import java.security.KeyStore
import java.time.Instant
import java.util.UUID
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class SessionStoreTest {
    @Test
    fun corruptStoreBlocksRestartCallbacksAndLoginUntilMarkerCleanup() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val alias = "test." + UUID.randomUUID()
        val file = app.noBackupFilesDir.resolve("$alias.preferences_pb")
        val owner = UUID.randomUUID()
        val marker = AndroidKey("$alias.logout")
        val corrupt = byteArrayOf(0x0a, 0x7f, 0x01)
        val server = object : AuthServer {
            override suspend fun login(state: String, challenge: String): Attempt = error("unexpected")
            override suspend fun exchange(id: UUID, verifier: String): Grant = error("unexpected")
            override suspend fun end(token: String, delete: Boolean): Access.Locked = error("unexpected")
            override suspend fun me(token: String, expectedSubject: String): UUID = error("unexpected")
        }
        suspend fun reopen(test: suspend (SessionStore) -> Unit) {
            val job = SupervisorJob()
            try {
                val data = mockAuthData(file, CoroutineScope(job + Dispatchers.IO))
                test(SessionStore(data, PreferenceEnvironment.MOCK, { error("unexpected") },
                    { error("unexpected") }, {}, {}, marker::obtain))
            } finally {
                job.cancelAndJoin()
            }
        }
        val cleaned = mutableListOf<UUID>()
        try {
            reopen { it.markLogout(owner) }
            val intact = file.readBytes()
            file.writeBytes(corrupt)
            repeat(2) {
                reopen { store ->
                    val auth = MockLogin(server, store, {}, { cleaned.add(it.uuid) })
                    suspend fun blocked(action: suspend () -> Unit) {
                        assertTrue(runCatching { action() }.exceptionOrNull() is androidx.datastore.core.CorruptionException)
                    }
                    blocked { auth.resolve(null) }
                    blocked { auth.resolve(Callback) }
                    blocked { auth.begin { fail("browser opened") } }
                    assertTrue(cleaned.isEmpty())
                }
                assertArrayEquals(corrupt, file.readBytes())
            }
            // Simulate reconciliation with the original authenticated marker, never an empty file.
            file.writeBytes(intact)
            reopen { store ->
                val auth = MockLogin(server, store, {}, { throw java.io.IOException() })
                assertEquals(Access.Locked.LogoutIncomplete, auth.resolve(Callback))
                assertEquals(owner.toString(), store.read(Slot.LOGOUT))
            }
            reopen { store ->
                val auth = MockLogin(server, store, {}, { cleaned.add(it.uuid) })
                assertEquals(Access.Locked.LocalLogout, auth.resolve(null))
                assertEquals(listOf(owner), cleaned)
                assertNull(store.read(Slot.LOGOUT))
                assertEquals(Access.Locked.SignedOut, auth.resolve(null))
            }
        } finally {
            marker.revoke()
            file.delete()
        }
        Unit
    }

    @Test
    fun encryptedLogoutMarkerSurvivesRestartAndCredentialKeyRevocation() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val alias = "test." + UUID.randomUUID()
        val file = app.noBackupFilesDir.resolve("$alias.preferences_pb")
        val owner = UUID.randomUUID()
        val session = AndroidKey(alias)
        val attempt = AndroidKey("$alias.attempt")
        val marker = AndroidKey("$alias.logout")
        try {
            repeat(2) { pass ->
                val job = SupervisorJob()
                try {
                    val data = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) { file }
                    val store = SessionStore(data, PreferenceEnvironment.MOCK, session::obtain, attempt::obtain,
                        session::revoke, attempt::revoke, marker::obtain)
                    if (pass == 0) {
                        store.write(Slot.SESSION, "token")
                        store.write(Slot.ATTEMPT, "reference")
                        store.markLogout(owner)
                        assertEquals(1, data.data.first().asMap().size)
                        assertFalse(file.readBytes().toString(Charsets.ISO_8859_1).contains(owner.toString()))
                        session.revoke()
                        attempt.revoke()
                    } else {
                        assertNull(store.read(Slot.SESSION))
                        assertNull(store.read(Slot.ATTEMPT))
                        assertEquals(owner.toString(), store.read(Slot.LOGOUT))
                        marker.revoke()
                        assertTrue(runCatching { store.read(Slot.LOGOUT) }.isFailure)
                        assertEquals(1, data.data.first().asMap().size)
                    }
                } finally {
                    job.cancelAndJoin()
                }
            }
        } finally {
            session.revoke()
            attempt.revoke()
            marker.revoke()
            file.delete()
        }
        Unit
    }

    @Test
    fun logoutRevokesBothKeysWhenAtomicEraseFails() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val alias = "test." + UUID.randomUUID()
        val file = app.noBackupFilesDir.resolve("$alias.preferences_pb")
        val job = SupervisorJob()
        val session = AndroidKey(alias)
        val attempt = AndroidKey("$alias.attempt")
        try {
            val data = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) { file }
            val store = SessionStore(data, PreferenceEnvironment.MOCK,
                session::obtain, attempt::obtain, session::revoke, attempt::revoke)
            store.write(Slot.SESSION, "token")
            store.write(Slot.ATTEMPT, "reference")
            val broken = object : DataStore<Preferences> by data {
                override suspend fun updateData(transform: suspend (Preferences) -> Preferences): Preferences =
                    throw java.io.IOException()
            }
            val failing = SessionStore(broken, PreferenceEnvironment.MOCK,
                session::obtain, attempt::obtain, session::revoke, attempt::revoke)
            failing.clearLogin()
            val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
            assertFalse(keys.containsAlias(alias))
            assertFalse(keys.containsAlias("$alias.attempt"))
            assertEquals(2, data.data.first().asMap().size)
            assertNull(store.read(Slot.SESSION))
            assertNull(store.read(Slot.ATTEMPT))
            store.write(Slot.SESSION, "new")
            store.write(Slot.ATTEMPT, "pending")
            store.clearLogin()
            assertTrue(data.data.first().asMap().isEmpty())
        } finally {
            job.cancelAndJoin()
            session.revoke()
            attempt.revoke()
            file.delete()
        }
    }

    @Test
    fun revokedSessionCannotReopenButAttemptSurvives() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val alias = "test." + UUID.randomUUID()
        val file = app.noBackupFilesDir.resolve("$alias.preferences_pb")
        try {
            repeat(2) { pass ->
                val job = SupervisorJob()
                try {
                    val data = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) { file }
                    val session = AndroidKey(alias)
                    val attempt = AndroidKey("$alias.attempt")
                    val store = SessionStore(data, PreferenceEnvironment.MOCK,
                        session::obtain, attempt::obtain, session::revoke)
                    if (pass == 0) {
                        store.write(Slot.SESSION, "rejected")
                        store.write(Slot.ATTEMPT, "pending")
                        store.revokeSessionKey()
                        assertEquals(2, data.data.first().asMap().size)
                    } else {
                        assertNull(store.read(Slot.SESSION))
                        assertEquals("pending", store.read(Slot.ATTEMPT))
                    }
                } finally {
                    job.cancelAndJoin()
                }
            }
        } finally {
            AndroidKey(alias).revoke()
            AndroidKey("$alias.attempt").revoke()
            file.delete()
        }
    }

    @Test
    fun reopenTamperSwapAndLostKey() = runBlocking {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val alias = "test." + UUID.randomUUID()
        val file = app.noBackupFilesDir.resolve("$alias.preferences_pb")
        val owner = UUID.randomUUID()
        val now = Instant.now()
        val token = UUID.randomUUID().toString()
        val secret = UUID.randomUUID().toString()
        val keys = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        try {
            repeat(2) { pass ->
                val job = SupervisorJob()
                try {
                    val data = PreferenceDataStoreFactory.create(scope = CoroutineScope(job + Dispatchers.IO)) { file }
                    val key = AndroidKey(alias)
                    val store = SessionStore(data, PreferenceEnvironment.MOCK, key::obtain)
                    val session = stringPreferencesKey("auth.v1.MOCK.SESSION")
                    val attempt = stringPreferencesKey("auth.v1.MOCK.ATTEMPT")
                    if (pass == 0) {
                        val record = Session(owner, token, now, now.plusSeconds(60), "fixture-user-002").encode()
                        store.write(Slot.SESSION, record)
                        val first = data.data.first()[session]
                        store.write(Slot.SESSION, record)
                        assertNotEquals(first, data.data.first()[session])
                        store.write(Slot.ATTEMPT, secret)
                        val raw = file.readBytes().toString(Charsets.ISO_8859_1)
                        for (value in listOf(token, secret, owner.toString(), "fixture-user-002")) assertFalse(raw.contains(value))
                        assertNull(keys.getKey(alias, null).encoded)
                    } else {
                        assertEquals(token, Session.restore(store, now, owner)?.token)
                        assertEquals("fixture-user-002", Session.restore(store, now, owner)?.subject)
                        assertEquals(secret, store.read(Slot.ATTEMPT))
                        val unavailable = SessionStore(data, PreferenceEnvironment.MOCK) {
                            throw java.security.KeyStoreException("temporary")
                        }
                        assertTrue(runCatching { unavailable.read(Slot.SESSION) }.exceptionOrNull()
                            is java.security.KeyStoreException)
                        assertEquals(token, Session.restore(store, now, owner)?.token)
                        assertEquals("fixture-user-002", Session.restore(store, now, owner)?.subject)
                        val other = SessionStore(data, PreferenceEnvironment.STEAM, key::obtain)
                        assertNull(other.read(Slot.SESSION))
                        data.edit { it[stringPreferencesKey("auth.v1.STEAM.SESSION")] = it[session]!! }
                        assertNull(other.read(Slot.SESSION))
                        data.edit { it[attempt] = it[session]!! }
                        assertNull(store.read(Slot.ATTEMPT))
                        assertEquals(token, Session.restore(store, now, owner)?.token)
                        assertEquals("fixture-user-002", Session.restore(store, now, owner)?.subject)
                        keys.deleteEntry(alias)
                        assertNull(store.read(Slot.SESSION))
                        assertNull(data.data.first()[session])
                        store.write(Slot.ATTEMPT, secret)
                        assertEquals(secret, store.read(Slot.ATTEMPT))
                    }
                } finally {
                    job.cancelAndJoin()
                }
            }
        } finally {
            keys.deleteEntry(alias)
            file.delete()
        }
    }
}
