package com.platinumtracker.app.auth

import java.security.MessageDigest
import java.time.Instant
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.yield
import org.junit.Assert.*
import org.junit.Test

class MockLoginTest {
    private val id = UUID.randomUUID()
    private val account = UUID.randomUUID()
    private val url = "${MockOrigin}api/v1/auth/mock/authorize?attempt_id=$id"
    private val callback = "$Callback?attempt_id=$id"
    private var now = Instant.parse("2026-01-01T00:00:00Z")
    private val records = mutableMapOf<Slot, String>()
    private val storage = object : SecretStore {
        override suspend fun markLogout(owner: UUID) {
            records[Slot.LOGOUT] = owner.toString()
            eraseCredentials()
        }
        override suspend fun eraseCredentials() {
            records.remove(Slot.SESSION)
            records.remove(Slot.ATTEMPT)
        }
        override suspend fun read(slot: Slot) = records[slot]
        override suspend fun write(slot: Slot, value: String?) {
            if (value == null) records.remove(slot) else records[slot] = value
        }
    }

    private var challenge = ""
    private var exchanges = 0
    private var target = url
    private var exchangeFailure: Failure? = null
    private var transport: java.io.IOException? = null
    private var subject = LegacySubject
    private var meSubject = LegacySubject
    private var meOwner = account
    private var meFailure: Failure? = null
    private var outcome = Access.Locked.Deleted
    private val calls = mutableListOf<Boolean>()
    private var delayMe: suspend () -> Unit = {}
    private val api = object : AuthServer {
        override suspend fun end(token: String, delete: Boolean): Access.Locked {
            assertEquals("synthetic", token)
            calls.add(delete)
            transport?.let { throw it }
            return outcome
        }
        override suspend fun login(state: String, challenge: String): Attempt {
            assertEquals(43, state.length)
            assertNotEquals(state, challenge)
            this@MockLoginTest.challenge = challenge
            return Attempt(id, target, now.plusSeconds(600))
        }

        override suspend fun exchange(id: UUID, verifier: String): Grant {
            assertEquals(this@MockLoginTest.id, id)
            assertNotNull(records[Slot.ATTEMPT])
            assertEquals(challenge, Base64.getUrlEncoder().withoutPadding().encodeToString(
                MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray())))
            exchanges++
            yield()
            exchangeFailure?.let { throw AuthFailure(it) }
            return Grant("synthetic", now.plusSeconds(2592000), subject)
        }

        override suspend fun me(token: String, expectedSubject: String): UUID {
            delayMe()
            assertEquals("synthetic", token)
            meFailure?.let { throw AuthFailure(it) }
            transport?.let { throw it }
            if (expectedSubject != meSubject) throw AuthFailure(Failure.INVALID_RESPONSE)
            return meOwner
        }
    }

    @Test
    fun offlineLogoutSurvivesProcessDeathBetweenMarkerAndCacheClear() = runTest {
        signIn(flow())
        transport = java.net.ConnectException()
        val entered = CompletableDeferred<Unit>()
        val resume = CompletableDeferred<Unit>()
        val old = MockLogin(api, storage, {}, {
            entered.complete(Unit)
            resume.await()
            throw java.io.IOException()
        }) { now }
        val grant = old.resolve(null) as Access.Granted
        val logout = async { old.end(grant, false) }
        entered.await()
        assertEquals(mapOf(Slot.LOGOUT to account.toString()), records)
        resume.complete(Unit)
        assertEquals(Access.Locked.LogoutIncomplete, logout.await())
        val cleaned = mutableListOf<UUID>()
        val restarted = MockLogin(api, storage, {}, { cleaned.add(it.uuid) }) { now }
        assertEquals(Access.Locked.LocalLogout, restarted.resolve(callback))
        assertEquals(listOf(account), cleaned)
        assertEquals(Access.Locked.SignedOut, restarted.resolve(null))
        assertTrue(records.isEmpty())
        assertTrue(calls.isEmpty())
    }

    @Test
    fun combinedFailuresFenceCallbacksAndRetryBothKeysIndependently() = runTest {
        for (failed in listOf(setOf(Slot.SESSION), setOf(Slot.ATTEMPT),
                setOf(Slot.ATTEMPT, Slot.SESSION), emptySet())) {
            var broken = false
            val attempted = mutableListOf<Slot>()
            val faults = object : SecretStore {
                override suspend fun read(slot: Slot) = storage.read(slot)
                override suspend fun write(slot: Slot, value: String?) {
                    if (broken) throw java.io.IOException()
                    storage.write(slot, value)
                }
                override suspend fun markLogout(owner: UUID) {
                    if (broken) throw java.io.IOException()
                    storage.markLogout(owner)
                }
                override suspend fun eraseCredentials() = throw java.io.IOException()
                private fun revoke(slot: Slot) {
                    attempted.add(slot)
                    if (slot in failed) throw java.security.KeyStoreException()
                    records.remove(slot)
                }
                override fun revokeSessionKey() = revoke(Slot.SESSION)
                override fun revokeAttemptKey() = revoke(Slot.ATTEMPT)
            }
            val auth = MockLogin(api, faults, {}, { if (broken) throw java.io.IOException() }) { now }
            val grant = signIn(auth)
            auth.begin {}
            val before = exchanges
            broken = true
            val expected = if (failed.isEmpty()) Access.Locked.LogoutIncomplete else Access.Locked.LogoutUnknown
            assertEquals(expected, auth.end(grant, false))
            assertEquals(listOf(Slot.SESSION, Slot.ATTEMPT), attempted)
            assertEquals(failed, records.keys)
            assertEquals(expected, auth.resolve(callback))
            assertNull(auth.complete(callback))
            assertTrue(runCatching { auth.begin {} }.isFailure)
            assertEquals(before, exchanges)
            broken = false
            assertEquals(Access.Locked.LocalLogout, auth.resolve(callback))
            assertTrue(records.isEmpty())
            assertEquals(Access.Locked.SignedOut, flow().resolve(null))
        }
    }

    @Test
    fun offlineIdentitySurvivesRestartAndRecreationUsesNewUuid() = runTest {
        val first = signIn(flow())
        records[Slot.SESSION] = records.getValue(Slot.SESSION).substringBeforeLast('|')
        transport = java.net.ConnectException()
        assertEquals(LegacySubject, (flow().resolve(null) as Access.Granted).subject)
        transport = null
        subject = "fixture-user-002"
        meSubject = subject
        meOwner = UUID.randomUUID()
        val second = signIn(flow())
        assertNotEquals(first.account, second.account)
        transport = java.net.ConnectException()
        val offline = flow().resolve(null) as Access.Granted
        assertTrue(offline.offline)
        assertEquals(second.account, offline.account)
        assertEquals(subject, offline.subject)
        transport = null
        meOwner = UUID.randomUUID()
        assertEquals(Access.Locked.Invalid, flow().resolve(null))
        val recreated = signIn(flow())
        assertNotEquals(second.account, recreated.account)
        assertEquals(meOwner, recreated.account.uuid)
        assertNull(Session.restore(storage, now, second.account.uuid))
    }

    @Test
    fun inconsistentSubjectCannotEstablishOrRestoreSession() = runTest {
        meSubject = "fixture-user-002"
        assertTrue(runCatching { signIn(flow()) }.exceptionOrNull() is AuthFailure)
        assertNull(records[Slot.SESSION])
        subject = meSubject
        signIn(flow())
        meSubject = LegacySubject
        assertEquals(Access.Locked.Invalid, flow().resolve(null))
        assertNull(records[Slot.SESSION])
    }

    private fun flow() = MockLogin(api, storage) { now }

    private suspend fun signIn(auth: MockLogin): Access.Granted {
        auth.begin {}
        return auth.resolve(callback) as Access.Granted
    }

    @Test
    fun pauseDuringValidationKeepsVerifiedOfflineAccess() = runTest {
        val auth = flow()
        signIn(auth)
        val entered = CompletableDeferred<Unit>()
        val release = CompletableDeferred<Unit>()
        delayMe = { entered.complete(Unit); release.await() }
        val job = async { auth.resolve(null) }
        entered.await()
        job.cancel()
        release.complete(Unit)
        job.join()
        transport = java.net.ConnectException()
        assertTrue((flow().resolve(null) as Access.Granted).offline)
    }

    @Test
    fun failedReadOrAttemptCleanupCannotRestoreLoggedOutToken() = runTest {
        for (failRead in listOf(true, false)) {
            var broken = false
            val failing = object : SecretStore by storage {
                override suspend fun read(slot: Slot): String? {
                    if (broken && failRead) throw java.io.IOException()
                    return storage.read(slot)
                }
                override suspend fun write(slot: Slot, value: String?) {
                    if (!failRead && slot == Slot.LOGOUT && value == null) throw java.io.IOException()
                    storage.write(slot, value)
                }
            }
            val auth = MockLogin(api, failing) { now }
            val grant = signIn(auth)
            auth.begin {}
            broken = true
            val result = runCatching { auth.end(grant, false) }
            if (failRead) assertEquals(Access.Locked.LocalLogout, result.getOrThrow())
            else assertEquals(Access.Locked.LogoutIncomplete, result.getOrThrow())
            transport = java.net.ConnectException()
            if (!failRead) assertEquals(Access.Locked.LocalLogout, flow().resolve(callback))
            assertEquals(Access.Locked.SignedOut, flow().resolve(callback))
            transport = null
        }
    }

    @Test
    fun logoutOnlineOfflineAndReauthentication() = runTest {
        val auth = flow()
        val first = signIn(auth)
        auth.begin {}
        outcome = Access.Locked.LoggedOut
        assertEquals(outcome, auth.end(first, false))
        assertTrue(records.isEmpty())
        assertEquals(Access.Locked.SignedOut, flow().resolve(callback))
        signIn(auth)
        assertTrue(runCatching { auth.end(first, true) }.isFailure)
        transport = java.net.ConnectException()
        val offline = auth.resolve(null) as Access.Granted
        assertTrue(runCatching { auth.end(offline, true) }.isFailure)
        assertEquals(Access.Locked.LocalLogout, auth.end(offline, false))
        assertTrue(records.isEmpty())
        assertEquals(listOf(false), calls)
        transport = null
        assertEquals(account, signIn(auth).account.uuid)
    }

    @Test
    fun unknownResultsSurviveRestartAndBlockCallbackAndRetry() = runTest {
        for (result in listOf(Access.Locked.InitialUnknown, Access.Locked.FinalUnknown,
            Access.Locked.Reconcile, Access.Locked.Interrupted)) {
            records.clear()
            val auth = flow()
            val grant = signIn(auth)
            outcome = result
            if (result == Access.Locked.Interrupted) transport = java.net.SocketTimeoutException()
            assertEquals(result, auth.end(grant, true))
            transport = null
            val fresh = flow()
            assertEquals(result, fresh.resolve(callback))
            assertTrue(runCatching { fresh.begin {} }.isFailure)
            assertTrue(runCatching { auth.end(grant, true) }.isFailure)
            assertTrue(records.containsKey(Slot.SESSION))
        }
        assertEquals(List(4) { true }, calls)
    }

    @Test
    fun cleanupResumesForExactOwnerWithoutSecondDelete() = runTest {
        val auth = MockLogin(api, storage, { throw java.io.IOException() }) { now }
        val grant = signIn(auth)
        assertTrue(runCatching { auth.end(grant, true) }.isFailure)
        assertFalse(records.getValue(Slot.SESSION).contains("synthetic"))
        var erased: UUID? = null
        val fresh = MockLogin(api, storage, { erased = it.uuid }) { now }
        assertEquals(Access.Locked.Deleted, fresh.resolve(null))
        assertEquals(account, erased)
        assertTrue(records.isEmpty())
        assertEquals(listOf(true), calls)
    }

    @Test
    fun onlyRollbackAllowsFreshAttemptAndNeither401NorIncompleteErasesPreferences() = runTest {
        val auth = flow()
        outcome = Access.Locked.NotStarted
        assertEquals(outcome, auth.end(signIn(auth), true))
        val grant = auth.resolve(null) as Access.Granted
        outcome = Access.Locked.Invalid
        assertEquals(outcome, auth.end(grant, true))
        assertTrue(records.isEmpty())
        outcome = Access.Locked.Incomplete
        assertEquals(outcome, auth.end(signIn(auth), true))
        assertTrue(records.isEmpty())
    }

    @Test
    fun restoresBeforeCallbackAndConsumesOnlyOnce() = runTest {
        flow().begin {
            assertEquals(url, it)
            assertNotNull(records[Slot.ATTEMPT])
        }
        val restored = flow()
        val results = listOf(callback, Callback).map { async { restored.complete(it) } }.awaitAll()
        assertEquals(listOf(account), results.filterNotNull())
        assertEquals(1, exchanges)
        assertEquals(account, flow().restoredOwner())
        assertNull(flow().complete(callback))
        assertEquals(account, Session.restore(storage, now)?.owner)
        assertNull(Session.restore(storage, now, UUID.randomUUID()))
        assertNull(Session.restore(storage, now.minusSeconds(1)))
        assertNull(Session.restore(storage, now.plusSeconds(2592000)))
    }

    @Test
    fun rejectsInjectedReferencesAndAcceptsBareCallbackOnlyWithPendingLogin() = runTest {
        assertNull(flow().complete(Callback))
        flow().begin {}
        for (uri in listOf("$Callback?attempt_id=${UUID.randomUUID()}", "$callback&attempt_id=$id",
            "$callback#fragment", "$Callback/", "$Callback?token=x", "platinumtracker://other/callback")) {
            assertNull(flow().complete(uri))
        }
        assertEquals(0, exchanges)
        assertEquals(account, flow().complete(Callback))
    }

    @Test
    fun serverGoneLeavesPriorSessionIntactDespiteClockSkew() = runTest {
        records[Slot.SESSION] = "prior"
        flow().begin {}
        now = now.plusSeconds(600)
        exchangeFailure = Failure.RESTART
        assertEquals(Failure.RESTART, (runCatching { flow().complete(callback) }.exceptionOrNull() as AuthFailure).reason)
        assertEquals(1, exchanges)
        assertEquals("prior", records[Slot.SESSION])
        assertNull(records[Slot.ATTEMPT])
    }

    @Test
    fun transientFailureKeepsVerifierAndServerCanAcceptDespiteLocalClock() = runTest {
        flow().begin {}
        now = now.plusSeconds(900)
        exchangeFailure = Failure.UNAVAILABLE
        assertTrue(runCatching { flow().complete(callback) }.isFailure)
        exchangeFailure = null
        assertEquals(account, flow().complete(callback))
        assertNull(records[Slot.ATTEMPT])
    }

    @Test
    fun cannotCommitUnvalidatedIdentityOrOpenUntrustedOrigin() = runTest {
        target = url.replace("10.0.2.2", "10.0.2.2.invalid")
        var opened = false
        assertTrue(runCatching { flow().begin { opened = true } }.isFailure)
        assertFalse(opened)
        assertTrue(records.isEmpty())
        target = url
        for (failure in Failure.entries) {
            flow().begin {}
            meFailure = failure
            assertTrue(runCatching { flow().complete(callback) }.isFailure)
            assertTrue(records.isEmpty())
        }
    }

    @Test
    fun onlyAValidatedSessionAllowsOfflineAndOnlyUntilExpiry() = runTest {
        val auth = flow()
        assertEquals(Access.Locked.SignedOut, auth.resolve(null))
        auth.begin {}
        assertEquals(Access.Locked.Waiting, auth.resolve(null))
        assertFalse((auth.resolve(callback) as Access.Granted).offline)
        transport = java.net.ConnectException()
        val offline = flow().resolve(null) as Access.Granted
        assertTrue(offline.offline)
        assertEquals(account, offline.account.uuid)
        now = offline.expiry
        assertEquals(Access.Locked.Expired, flow().resolve(null))
        now = now.minusSeconds(1)
        assertEquals(Access.Locked.SignedOut, flow().resolve(null))
    }

    @Test
    fun tlsAndServiceErrorsNeverGrantOfflineOrEraseBut401Revokes() = runTest {
        val auth = flow()
        auth.begin {}
        auth.resolve(callback)
        transport = javax.net.ssl.SSLHandshakeException("test")
        assertTrue(runCatching { auth.resolve(null) }.isFailure)
        transport = null
        meFailure = Failure.UNAVAILABLE
        assertTrue(runCatching { auth.resolve(null) }.isFailure)
        meFailure = null
        assertTrue(auth.resolve(null) is Access.Granted)
        meFailure = Failure.INVALID_SESSION
        assertEquals(Access.Locked.Invalid, auth.resolve(null))
        assertNull(records[Slot.SESSION])
    }

    @Test
    fun staleExpiryCannotEraseReplacementAndIdentityMismatchLocks() = runTest {
        val auth = flow()
        auth.begin {}
        val first = auth.resolve(callback) as Access.Granted
        auth.begin {}
        val second = auth.resolve(callback) as Access.Granted
        auth.expire(first)
        assertEquals(account, auth.restoredOwner())
        auth.expire(second)
        assertNull(flow().restoredOwner())
        auth.begin {}
        auth.resolve(callback)
        meOwner = UUID.randomUUID()
        assertEquals(Access.Locked.Invalid, auth.resolve(null))
        assertNull(auth.restoredOwner())
    }

    @Test
    fun pauseDuring401RemovalCannotRestoreOffline() = runTest {
        val entered = CompletableDeferred<Unit>()
        val proceed = CompletableDeferred<Unit>()
        val slow = object : SecretStore by storage {
            override suspend fun write(slot: Slot, value: String?) {
                if (slot == Slot.SESSION && value == null) {
                    entered.complete(Unit)
                    proceed.await()
                }
                storage.write(slot, value)
            }
        }
        val auth = MockLogin(api, slow) { now }
        auth.begin {}
        auth.resolve(callback)
        meFailure = Failure.INVALID_SESSION
        val check = async { auth.resolve(null) }
        entered.await()
        check.cancel()
        proceed.complete(Unit)
        check.join()
        meFailure = null
        transport = java.net.ConnectException()
        assertEquals(Access.Locked.SignedOut, flow().resolve(null))
    }

    @Test
    fun simultaneousEraseAndRevocationFailureCannotRestoreOfflineAfterRestart() = runTest {
        var revoked = false
        val broken = object : SecretStore by storage {
            override fun revokeSessionKey() {
                revoked = true
                throw java.security.KeyStoreException()
            }
            override suspend fun write(slot: Slot, value: String?) {
                if (slot == Slot.SESSION && value == null) throw java.io.IOException()
                storage.write(slot, value)
            }
        }
        val auth = MockLogin(api, broken) { now }
        auth.begin {}
        assertTrue(auth.resolve(callback) is Access.Granted)
        meFailure = Failure.INVALID_SESSION
        assertTrue(runCatching { auth.resolve(null) }.isFailure)
        assertTrue(revoked)
        meFailure = null
        transport = java.net.ConnectException()
        val restarted = flow()
        assertNull(restarted.restoredOwner())
        assertTrue(runCatching { restarted.resolve(null) }.exceptionOrNull() is java.net.ConnectException)
        transport = null
        meFailure = Failure.INVALID_SESSION
        assertEquals(Access.Locked.Invalid, restarted.resolve(null))
        assertNull(records[Slot.SESSION])
    }

    @Test
    fun failedEraseBlocksOfflineUntilDurableCleanup() = runTest {
        var fail = true
        var revoked = false
        val broken = object : SecretStore by storage {
            override fun revokeSessionKey() { revoked = true }
            override suspend fun read(slot: Slot) =
                if (revoked && slot == Slot.SESSION) null else storage.read(slot)
            override suspend fun write(slot: Slot, value: String?) {
                if (fail && slot == Slot.SESSION && value == null) throw java.io.IOException()
                storage.write(slot, value)
            }
        }
        val auth = MockLogin(api, broken) { now }
        auth.begin {}
        assertTrue(auth.resolve(callback) is Access.Granted)
        meFailure = Failure.INVALID_SESSION
        assertTrue(runCatching { auth.resolve(null) }.isFailure)
        assertTrue(revoked)
        assertNotNull(records[Slot.SESSION])
        meFailure = null
        transport = java.net.ConnectException()
        assertTrue(runCatching { auth.resolve(null) }.isFailure)
        assertEquals(Access.Locked.SignedOut, MockLogin(api, broken) { now }.resolve(null))
        fail = false
        assertEquals(Access.Locked.SignedOut, auth.resolve(null))
        assertNull(records[Slot.SESSION])
    }
}
