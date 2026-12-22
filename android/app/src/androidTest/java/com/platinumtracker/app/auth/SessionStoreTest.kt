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
            assertTrue(runCatching { failing.clearLogin() }.exceptionOrNull() is java.io.IOException)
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
