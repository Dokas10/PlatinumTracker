package com.platinumtracker.app.auth

import com.google.gson.JsonNull
import com.google.gson.JsonObject
import java.util.UUID
import kotlinx.coroutines.test.runTest
import org.junit.Assert.*
import org.junit.Test
import retrofit2.Response
import okhttp3.ResponseBody.Companion.toResponseBody

class MockServerTest {
    private val id = UUID.randomUUID()
    private fun identity() = JsonObject().apply {
        addProperty("user_id", id.toString())
        addProperty("identity_source", "mock")
        addProperty("mock_subject", "fixture-user-001")
        add("steamid64", JsonNull.INSTANCE)
    }

    private var status = 200
    private var reply = identity()
    private var code = ""
    private val server = MockServer(object : MockApi {
        override suspend fun logout(authorization: String) = response(authorization)
        override suspend fun delete(authorization: String) = response(authorization)
        private fun response(header: String): Response<okhttp3.ResponseBody> {
            assertEquals("Bearer sample", header)
            return if (status == 204) Response.success<okhttp3.ResponseBody>(204, null)
            else Response.error(status, """{"error":{"code":"$code"}}""".toResponseBody())
        }
        override suspend fun login(request: Map<String, String>): Response<JsonObject> = error("unexpected")
        override suspend fun exchange(request: Map<String, String>): Response<JsonObject> = Response.success(reply)
        override suspend fun me(authorization: String): Response<JsonObject> {
            assertEquals("Bearer sample", authorization)
            if (status != 200) return Response.error(status, "".toResponseBody())
            return Response.success(reply)
        }
    })

    @Test
    fun onlyApprovedSubjectsCanExchangeAndMustMatchMe() = runTest {
        for (subject in listOf("fixture-user-001", "fixture-user-002", "fixture-user-003")) {
            reply = identity().apply {
                remove("user_id")
                addProperty("mock_subject", subject)
                addProperty("access_token", "sample")
                addProperty("token_type", "Bearer")
                addProperty("expires_at", "2026-01-01T00:00:00Z")
            }
            val result = runCatching { server.exchange(id, "verifier") }
            if (subject == "fixture-user-003") {
                assertTrue(result.exceptionOrNull() is AuthFailure)
                continue
            }
            assertEquals(subject, result.getOrThrow().subject)
            reply = identity().apply { addProperty("mock_subject", subject) }
            assertEquals(id, server.me("sample", subject))
            if (subject != LegacySubject) {
                assertTrue(runCatching { server.me("sample", LegacySubject) }.exceptionOrNull() is AuthFailure)
            }
        }
    }

    @Test
    fun outcomesAreBoundToHttpStatusAndAction() = runTest {
        status = 204
        assertEquals(Access.Locked.LoggedOut, server.end("sample", false))
        assertEquals(Access.Locked.Deleted, server.end("sample", true))
        status = 503
        for ((key, expected) in mapOf(
            "deletion_status_unknown" to Access.Locked.InitialUnknown,
            "deletion_finalization_unknown" to Access.Locked.FinalUnknown,
            "deletion_not_started" to Access.Locked.NotStarted,
            "deletion_incomplete" to Access.Locked.Incomplete,
            "other" to Access.Locked.Reconcile,
        )) {
            code = key
            assertEquals(expected, server.end("sample", true))
            assertEquals(Access.Locked.LocalLogout, server.end("sample", false))
        }
        code = "deletion_not_started"
        status = 500
        assertEquals(Access.Locked.Reconcile, server.end("sample", true))
        status = 401
        assertEquals(Access.Locked.Invalid, server.end("sample", true))
    }

    @Test
    fun rateLimitIsNotRevocation() = runTest {
        status = 429
        val error = runCatching { server.me("sample", LegacySubject) }.exceptionOrNull() as AuthFailure
        assertEquals(Failure.UNAVAILABLE, error.reason)
        status = 200
        assertEquals(id, server.me("sample", LegacySubject))
    }

    @Test
    fun onlyCanonicalMockIdentityCanOwnSession() = runTest {
        assertEquals(id, server.me("sample", LegacySubject))
        for (invalid in listOf(
            identity().apply { remove("user_id") },
            identity().apply { addProperty("user_id", "1-1-1-1-1") },
            identity().apply { addProperty("user_id", 123) },
            identity().apply { remove("steamid64") },
            identity().apply { addProperty("steamid64", "unexpected") },
            identity().apply { addProperty("mock_subject", "different") },
            identity().apply { addProperty("identity_source", "steam") },
        )) {
            reply = invalid
            assertTrue(runCatching { server.me("sample", LegacySubject) }.isFailure)
        }
    }
}
