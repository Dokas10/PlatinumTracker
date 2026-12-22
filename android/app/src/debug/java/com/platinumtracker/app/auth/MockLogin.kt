package com.platinumtracker.app.auth

import com.platinumtracker.app.core.preferences.PreferenceAccount
import com.platinumtracker.app.core.preferences.PreferenceEnvironment
import java.net.ConnectException
import java.net.NoRouteToHostException
import java.net.UnknownHostException
import java.io.IOException
import java.security.MessageDigest
import java.security.SecureRandom
import java.time.Instant
import java.util.Base64
import java.util.UUID
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal const val Callback = "platinumtracker://auth/callback"
internal const val MockOrigin = "https://10.0.2.2:8000/"
internal class Attempt(val id: UUID, val url: String, val expiry: Instant)
internal class Grant(val token: String, val expiry: Instant, val subject: String)
internal enum class Failure { RESTART, INVALID_SESSION, INVALID_RESPONSE, UNAVAILABLE }
internal class AuthFailure(val reason: Failure) : IOException()

internal interface AuthServer {
    suspend fun end(token: String, delete: Boolean): Access.Locked
    suspend fun login(state: String, challenge: String): Attempt
    suspend fun exchange(id: UUID, verifier: String): Grant
    suspend fun me(token: String, expectedSubject: String): UUID
}

internal fun canonicalId(text: String): UUID {
    val id = UUID.fromString(text)
    require(id.toString() == text)
    return id
}

internal class MockLogin(
    private val server: AuthServer,
    private val storage: SecretStore,
    private val erase: suspend (PreferenceAccount) -> Unit = { error("Missing account cleanup") },
    private val now: () -> Instant = { Instant.now() },
) {
    private val mutex = Mutex()
    private var activeGrant: Access.Granted? = null

    private var erasurePending = false
    private var logoutPending = false

    // Replace the encrypted session before DELETE. Never replay a destructive
    // request after process death. Only local, idempotent cleanup can resume.
    private suspend fun recovery(): Access.Locked? {
        val record = storage.read(Slot.SESSION) ?: return null
        if (!record.startsWith("delete|")) return null
        val (_, state, payload) = record.split('|', limit = 3)
        val result = Access.Locked.valueOf(state)
        if (result == Access.Locked.Deleted) {
            erase(PreferenceAccount(PreferenceEnvironment.MOCK, canonicalId(payload)))
            storage.write(Slot.SESSION, null)
        }
        return result
    }

    suspend fun end(grant: Access.Granted, delete: Boolean): Access.Locked = mutex.withLock {
        withContext(NonCancellable) {
            check(activeGrant === grant && !erasurePending)
            check(!delete || !grant.offline)
            if (!delete) {
                activeGrant = null
                val token = try {
                    if (grant.offline) null else Session.restore(storage, now(), grant.account.uuid)?.token
                } catch (_: Exception) {
                    null
                } finally {
                    logoutPending = true
                    invalidate()
                }
                if (token == null) return@withContext Access.Locked.LocalLogout
                return@withContext try {
                    server.end(token, false)
                } catch (_: Exception) {
                    Access.Locked.LocalLogout
                }
            }
            val record = checkNotNull(storage.read(Slot.SESSION))
            val session = Session.decode(record)
            check(grant.account == PreferenceAccount(PreferenceEnvironment.MOCK, session.owner))
            activeGrant = null
            storage.write(Slot.ATTEMPT, null)
            if (!session.validAt(now())) {
                invalidate()
                return@withContext Access.Locked.Expired
            }
            storage.write(Slot.SESSION, "delete|Interrupted|$record")
            val result = try {
                server.end(session.token, true)
            } catch (_: Exception) {
                Access.Locked.Interrupted
            }
            when (result) {
                Access.Locked.Deleted -> {
                    storage.write(Slot.SESSION, "delete|Deleted|${session.owner}")
                    recovery()
                }
                Access.Locked.Invalid, Access.Locked.Incomplete -> invalidate()
                Access.Locked.NotStarted -> storage.write(Slot.SESSION, Session.CHECKING + record)
                Access.Locked.InitialUnknown, Access.Locked.FinalUnknown, Access.Locked.Reconcile ->
                    storage.write(Slot.SESSION, "delete|$result|$record")
                else -> Unit
            }
            result
        }
    }

    // A pause cannot cancel invalidation after a definitive rejection. If the
    // store is unavailable, retry erasure before considering any local record.
    private suspend fun invalidate() = withContext(NonCancellable) {
        erasurePending = true
        activeGrant = null
        try {
            if (logoutPending) storage.clearLogin() else storage.write(Slot.SESSION, null)
        } catch (failure: Exception) {
            // Make stale ciphertext unreadable even after process death.
            if (!logoutPending) storage.revokeSessionKey()
            throw failure
        }
        logoutPending = false
        erasurePending = false
    }

    suspend fun expire(grant: Access.Granted) = mutex.withLock {
        if (activeGrant === grant) invalidate()
    }

    private val random = SecureRandom()
    private val encoder = Base64.getUrlEncoder().withoutPadding()
    private fun nonce() = encoder.encodeToString(ByteArray(32).also(random::nextBytes))

    suspend fun restoredOwner(): UUID? = mutex.withLock {
        if (erasurePending) invalidate()
        if (recovery() != null) return@withLock null
        Session.restore(storage, now())?.owner
    }

    suspend fun begin(openBrowser: suspend (String) -> Unit) = mutex.withLock {
        if (erasurePending) invalidate()
        check(recovery() == null)
        val verifier = nonce()
        val challenge = encoder.encodeToString(MessageDigest.getInstance("SHA-256").digest(verifier.toByteArray()))
        val attempt = server.login(nonce(), challenge)
        val expected = "${MockOrigin}api/v1/auth/mock/authorize?attempt_id=${attempt.id}"
        if (attempt.url != expected) throw AuthFailure(Failure.INVALID_RESPONSE)
        storage.write(Slot.ATTEMPT, "${attempt.id}|${attempt.expiry}|$verifier")
        try {
            openBrowser(expected)
        } catch (error: Exception) {
            storage.write(Slot.ATTEMPT, null)
            throw error
        }
    }

    suspend fun resolve(callback: String?): Access = mutex.withLock {
        if (erasurePending) invalidate()
        recovery()?.let { return@withLock it }
        val exchanged = try {
            callback?.let { completeLocked(it) }
        } catch (failure: AuthFailure) {
            if (failure.reason != Failure.RESTART) throw failure
            if (storage.read(Slot.SESSION) == null) return@withLock Access.Locked.Expired
            null
        }
        val record = storage.read(Slot.SESSION) ?: return@withLock if (storage.read(Slot.ATTEMPT) != null)
            Access.Locked.Waiting else Access.Locked.SignedOut
        val interrupted = record.startsWith(Session.CHECKING)
        val session = Session.decode(record.removePrefix(Session.CHECKING))
        suspend fun reject(reason: Access.Locked): Access {
            invalidate()
            return reason
        }
        if (!session.validAt(now())) return@withLock reject(Access.Locked.Expired)
        // Persist the offline barrier before dispatch. A rejected token stays
        // quarantined even if both erasure and key revocation subsequently fail.
        withContext(NonCancellable) { validate(session, record, exchanged, interrupted) }
    }

    private suspend fun validate(session: Session, record: String, exchanged: UUID?, interrupted: Boolean): Access {
        suspend fun reject(reason: Access.Locked): Access {
            invalidate()
            return reason
        }
        if (exchanged == null && !interrupted) storage.write(Slot.SESSION, Session.CHECKING + record)
        // Phase 1C encrypted records predate the chooser and only admitted fixture 001.
        val subject = session.subject ?: LegacySubject
        if (subject !in mockSubjects) return reject(Access.Locked.Invalid)
        var offline = false
        val owner = try {
            exchanged ?: server.me(session.token, subject)
        } catch (e: AuthFailure) {
            if (e.reason == Failure.INVALID_SESSION || e.reason == Failure.INVALID_RESPONSE) {
                return reject(Access.Locked.Invalid)
            }
            throw e
        } catch (e: IOException) {
            // Never turn TLS, HTTP or decoding failures into offline authorization.
            if (interrupted) throw e
            if (e !is ConnectException && e !is UnknownHostException && e !is NoRouteToHostException) throw e
            offline = true
            session.owner
        }
        if (owner != session.owner) return reject(Access.Locked.Invalid)
        if (!session.validAt(now())) return reject(Access.Locked.Expired)
        if (exchanged == null) storage.write(Slot.SESSION, session.encode())
        return Access.Granted(PreferenceAccount(PreferenceEnvironment.MOCK, owner), subject, session.deadline, offline)
            .also { activeGrant = it }
    }

    // The intent is only a wake-up signal. Never take credentials or a replacement ID from it.
    suspend fun complete(uri: String): UUID? = mutex.withLock { completeLocked(uri) }

    private suspend fun completeLocked(uri: String): UUID? {
        if (erasurePending) invalidate()
        if (recovery() != null) return null
        val pending = storage.read(Slot.ATTEMPT)?.split('|') ?: return null
        val id = canonicalId(pending[0])
        if (uri != Callback && uri != "$Callback?attempt_id=$id") return null
        // The server alone determines attempt and handoff expiry. An interrupted
        // transport leaves the reference available for a subsequent callback.
        val grant = try {
            server.exchange(id, pending[2])
        } catch (error: AuthFailure) {
            if (error.reason != Failure.UNAVAILABLE) storage.write(Slot.ATTEMPT, null)
            throw error
        }
        storage.write(Slot.ATTEMPT, null)
        val owner = server.me(grant.token, grant.subject)
        val issued = now()
        if (!issued.isBefore(grant.expiry)) throw AuthFailure(Failure.INVALID_SESSION)
        activeGrant = null
        storage.write(Slot.SESSION, Session(owner, grant.token, issued, grant.expiry, grant.subject).encode())
        return owner
    }
}
