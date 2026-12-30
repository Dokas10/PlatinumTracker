package com.platinumtracker.app.tracking

import com.google.gson.JsonArray
import com.google.gson.JsonObject
import com.google.gson.JsonParser
import com.platinumtracker.app.auth.Access
import com.platinumtracker.app.auth.MockLogin
import com.platinumtracker.app.library.LibraryCache
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import okhttp3.ResponseBody
import retrofit2.Response

internal class TrackingRepository(
    private val api: TrackingApi,
    private val auth: MockLogin,
    private val cache: LibraryCache,
    private val forget: suspend (com.platinumtracker.app.core.preferences.PreferenceAccount, TrackedGame) -> Unit = { _, _ -> },
) : TrackingData {
    private val operations = Mutex()
    // Never inherit write permission from Room, a prior session or an inconclusive request.
    private var validatedGrant: Access.Granted? = null
    private var validatedVersion: String? = null

    override suspend fun load(grant: Access.Granted) = run(grant, null)

    override suspend fun change(grant: Access.Granted, change: TrackingChange) = run(
        grant, if (change is TrackingChange.Order) change.copy(ids = change.ids.toList()) else change,
    )

    private suspend fun run(grant: Access.Granted, change: TrackingChange?) = operations.withLock {
        val saved = auth.withLibrarySession(grant) {
            attempt { cache.read(grant.account)?.let(TrackingCodec::decode) }
        }
        if (grant.offline) return@withLock TrackingState(TrackingStatus.Offline, saved)
        val result = when {
            change == null -> refresh(grant, saved)
            validatedGrant !== grant || validatedVersion != change.version ||
                saved == null || saved.version != change.version ->
                refresh(grant, saved, TrackingStatus.Conflict, "tracking_version_conflict")
            else -> mutate(grant, saved, change)
        }
        if (result.status == TrackingStatus.Invalid) result else auth.withLibrarySession(grant) { result }
    }

    private suspend fun mutate(
        grant: Access.Granted, saved: TrackingSnapshot, change: TrackingChange,
    ): TrackingState {
        validatedGrant = null
        // Send exactly once. A response lost after commit must never cause a second write.
        val response = attempt {
            auth.libraryRequest(grant) { token ->
                val bearer = "Bearer $token"
                when (change) {
                    is TrackingChange.Put -> api.put(bearer, change.version, change.appId, JsonObject().apply {
                        change.state?.let { addProperty("state", it.name.lowercase()) }
                        change.pauseAppId?.let { addProperty("pause_app_id", it) }
                    })
                    is TrackingChange.Remove -> api.remove(bearer, change.version, change.appId).also { result ->
                        if (result.code() == 204) {
                            saved.items.find { it.appId == change.appId }?.let { forget(grant.account, it) }
                        }
                    }
                    is TrackingChange.Order -> api.order(bearer, change.version, JsonObject().apply {
                        add("app_ids", JsonArray().apply { change.ids.forEach { add(it) } })
                    })
                }
            }
        }
        if (response == null) return refresh(grant, saved, TrackingStatus.Uncertain)
        if (!response.isSuccessful) {
            val reason = attempt {
                response.errorBody().use { body ->
                    JsonParser.parseString(requireNotNull(body).string()).asJsonObject
                        .getAsJsonObject("error").get("code").asString.takeIf { it in reasons }
                }
            }
            return when (response.code()) {
                401 -> TrackingState(TrackingStatus.Invalid)
                412 -> refresh(grant, saved, TrackingStatus.Conflict, "tracking_version_conflict")
                409, 400, 428 -> {
                    validatedGrant = grant
                    TrackingState(TrackingStatus.Conflict, saved, reason, writable = true)
                }
                else -> refresh(grant, saved, TrackingStatus.Uncertain)
            }
        }
        val confirmed = attempt {
            response.body().use { body ->
                val tag = response.tag()
                when (change) {
                    is TrackingChange.Remove -> require(response.code() == 204)
                    is TrackingChange.Put -> {
                        require(response.code() == 200)
                        val item = TrackingCodec.collection(tag, requireNotNull(body).string(), true).items.single()
                        require(item.appId == change.appId && (change.state == null || item.state == change.state))
                    }
                    is TrackingChange.Order -> {
                        require(response.code() == 200)
                        val result = TrackingCodec.collection(tag, requireNotNull(body).string())
                        require(result.items.map { it.appId } == change.ids)
                    }
                }
                true
            }
        }
        // Never patch individual rows or pair a mutation ETag with an older collection.
        return refresh(grant, saved, if (confirmed == true) TrackingStatus.Available else TrackingStatus.Uncertain)
    }

    private suspend fun refresh(
        grant: Access.Granted, saved: TrackingSnapshot?,
        status: TrackingStatus = TrackingStatus.Available, reason: String? = null,
    ): TrackingState = attempt {
        validatedGrant = null
        val response = auth.libraryRequest(grant) { api.list("Bearer $it") }
        response.errorBody()?.close()
        if (response.code() == 401) return@attempt TrackingState(TrackingStatus.Invalid)
        val raw = response.body().use { body ->
            require(response.code() == 200)
            requireNotNull(body).string()
        }
        val result = TrackingCodec.collection(response.tag(), raw)
        if (result.version == saved?.version) require(result == saved)
        auth.withLibrarySession(grant) {
            cache.replace(grant.account, result.version + "\n" + raw)
        }
        validatedGrant = grant
        validatedVersion = result.version
        TrackingState(status, result, reason, writable = true)
    } ?: TrackingState(
        if (status == TrackingStatus.Available) TrackingStatus.Unavailable else status, saved, reason,
    )

    private fun Response<*>.tag() = TrackingCodec.version(headers().values("ETag").single())

    private suspend fun <T> attempt(operation: suspend () -> T): T? = try {
        operation()
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        null
    }

    private val reasons = setOf(
        "tracking_version_required", "invalid_request", "tracking_version_conflict", "invalid_order",
        "invalid_transition", "completion_required", "library_unavailable", "ineligible_game",
        "active_limit_reached", "invalid_pause_choice",
    )
}
