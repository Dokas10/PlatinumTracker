package com.platinumtracker.app.auth

import com.google.gson.JsonObject
import java.time.Instant
import java.util.UUID
import java.util.concurrent.TimeUnit
import okhttp3.OkHttpClient
import retrofit2.Response
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.POST
import retrofit2.http.DELETE
import okhttp3.ResponseBody
import com.google.gson.JsonParser

internal const val LegacySubject = "fixture-user-001"
internal val mockSubjects = setOf(LegacySubject, "fixture-user-002")

internal interface MockApi {
    @POST("api/v1/auth/logout")
    suspend fun logout(@Header("Authorization") authorization: String): Response<ResponseBody>

    @DELETE("api/v1/account")
    suspend fun delete(@Header("Authorization") authorization: String): Response<ResponseBody>

    @POST("api/v1/auth/steam/login")
    suspend fun login(@Body request: Map<String, String>): Response<JsonObject>

    @POST("api/v1/auth/steam/exchange")
    suspend fun exchange(@Body request: Map<String, String>): Response<JsonObject>

    @GET("api/v1/me")
    suspend fun me(@Header("Authorization") authorization: String): Response<JsonObject>
}

internal class MockServer(private val api: MockApi = createApi()) : AuthServer {
    override suspend fun end(token: String, delete: Boolean): Access.Locked {
        val bearer = "Bearer $token"
        val response = if (delete) api.delete(bearer) else api.logout(bearer)
        response.body()?.close()
        return response.errorBody().use { body ->
            when {
                response.code() == 401 -> Access.Locked.Invalid
                response.code() == 204 -> if (delete) Access.Locked.Deleted else Access.Locked.LoggedOut
                !delete -> Access.Locked.LocalLogout
                response.code() != 503 -> Access.Locked.Reconcile
                else -> when (JsonParser.parseString(body?.string()).asJsonObject
                    .getAsJsonObject("error").string("code")) {
                    "deletion_incomplete" -> Access.Locked.Incomplete
                    "deletion_not_started" -> Access.Locked.NotStarted
                    "deletion_status_unknown" -> Access.Locked.InitialUnknown
                    "deletion_finalization_unknown" -> Access.Locked.FinalUnknown
                    else -> Access.Locked.Reconcile
                }
            }
        }
    }

    override suspend fun login(state: String, challenge: String): Attempt {
        val body = api.login(mapOf("state" to state, "code_challenge" to challenge, "redirect_uri" to Callback))
            .checked(201)
        return Attempt(canonicalId(body.string("attempt_id")), body.string("authorization_url"),
            Instant.parse(body.string("expires_at")))
    }

    override suspend fun exchange(id: UUID, verifier: String): Grant {
        val body = api.exchange(mapOf("attempt_id" to id.toString(), "code_verifier" to verifier)).checked(200)
        val subject = body.requireMock()
        val token = body.string("access_token")
        if (body.string("token_type") != "Bearer" || !token.matches(Regex("[A-Za-z0-9_-]+"))) {
            throw AuthFailure(Failure.INVALID_RESPONSE)
        }
        return Grant(token, Instant.parse(body.string("expires_at")), subject)
    }

    override suspend fun me(token: String, expectedSubject: String): UUID {
        val response = api.me("Bearer $token")
        if (response.code() != 200 && response.code() != 401) {
            response.errorBody()?.close()
            throw AuthFailure(Failure.UNAVAILABLE)
        }
        val body = response.checked(200)
        if (body.requireMock() != expectedSubject) throw AuthFailure(Failure.INVALID_RESPONSE)
        return canonicalId(body.string("user_id"))
    }

    private fun JsonObject.requireMock(): String {
        val subject = string("mock_subject")
        if (string("identity_source") != "mock" || subject !in mockSubjects ||
            get("steamid64")?.isJsonNull != true) throw AuthFailure(Failure.INVALID_RESPONSE)
        return subject
    }

    private fun JsonObject.string(name: String): String {
        val field = get(name)
        if (field == null || !field.isJsonPrimitive || !field.asJsonPrimitive.isString) {
            throw AuthFailure(Failure.INVALID_RESPONSE)
        }
        return field.asString
    }

    private fun Response<JsonObject>.checked(expected: Int): JsonObject {
        if (code() == expected) return body() ?: throw AuthFailure(Failure.INVALID_RESPONSE)
        errorBody()?.close()
        throw AuthFailure(when (code()) {
            410 -> Failure.RESTART
            401 -> Failure.INVALID_SESSION
            400 -> Failure.INVALID_RESPONSE
            else -> Failure.UNAVAILABLE
        })
    }

    companion object {
        private fun createApi(): MockApi = retrofit().create(MockApi::class.java)

        fun retrofit(): Retrofit {
            val client = OkHttpClient.Builder()
                .followRedirects(false).followSslRedirects(false).retryOnConnectionFailure(false)
                // OkHttp can otherwise repeat a 503 with Retry-After: 0.
                .addNetworkInterceptor { chain ->
                    val response = chain.proceed(chain.request())
                    if (response.code == 503 && chain.request().method in setOf("DELETE", "PUT"))
                        response.newBuilder().removeHeader("Retry-After").build() else response
                }
                .callTimeout(20, TimeUnit.SECONDS).build()
            return Retrofit.Builder().baseUrl(MockOrigin).client(client)
                .addConverterFactory(GsonConverterFactory.create()).build()
        }
    }
}
