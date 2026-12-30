package com.platinumtracker.app.library

import com.google.gson.JsonObject
import com.platinumtracker.app.auth.Access
import com.platinumtracker.app.auth.MockLogin
import java.io.IOException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import retrofit2.Response
import retrofit2.http.GET
import retrofit2.http.Header
import retrofit2.http.Query

internal interface LibraryApi {
    @GET("api/v1/library")
    suspend fun page(
        @Header("Authorization") authorization: String,
        @Query("snapshot_id") snapshot: String?,
        @Query("cursor") cursor: String?,
        @Query("limit") limit: Int,
    ): Response<JsonObject>
}

internal class LibraryRepository(
    private val api: LibraryApi,
    private val auth: MockLogin,
    private val cache: LibraryCache,
) {
    private val reads = Mutex()

    suspend fun load(grant: Access.Granted): LibraryState = reads.withLock {
        var unreadable = false
        val saved = auth.withLibrarySession(grant) {
            try {
                cache.read(grant.account)?.let(LibraryPages::restore)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                unreadable = true
                null
            }
        }
        if (grant.offline) return@withLock LibraryState(LibraryStatus.Offline, saved, cacheUnreadable = unreadable)
        val result = try {
            fetch(grant, saved)
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: IOException) {
            LibraryState(LibraryStatus.Unavailable, saved)
        } catch (_: Exception) {
            LibraryState(LibraryStatus.Inconsistent, saved)
        }
        if (result.status == LibraryStatus.Invalid) result else auth.withLibrarySession(grant) {
            result.copy(cacheUnreadable = unreadable && result.snapshot == null)
        }
    }

    private suspend fun fetch(grant: Access.Granted, saved: LibrarySnapshot?): LibraryState {
        var pages = LibraryPages()
        var restarted = false
        while (true) {
            val response = auth.libraryRequest(grant) { token ->
                api.page("Bearer $token", pages.id?.toString(), pages.cursor, PAGE_SIZE)
            }
            when (response.code()) {
                401 -> {
                    response.errorBody()?.close()
                    return LibraryState(LibraryStatus.Invalid)
                }
                409 -> {
                    val id = response.errorBody().use { conflictId(requireNotNull(it).string()) }
                    if (restarted) return LibraryState(LibraryStatus.Changed, saved)
                    require(pages.id != null && id != pages.id)
                    pages = LibraryPages(id)
                    restarted = true
                    continue
                }
                200 -> pages.append(requireNotNull(response.body()))
                else -> {
                    response.errorBody()?.close()
                    return LibraryState(LibraryStatus.Unavailable, saved)
                }
            }
            if (pages.cursor != null) continue
            val result = pages.complete()
            val snapshot = result.snapshot ?: return result.copy(snapshot = saved)
            // A new ID must not roll back a later failed/private refresh.
            if (saved != null) {
                require(snapshot.syncedAt >= saved.syncedAt)
                require(snapshot.refresh.checkedAt >= saved.refresh.checkedAt)
                if (snapshot.refresh.checkedAt == saved.refresh.checkedAt) require(snapshot.refresh == saved.refresh)
            }
            if (saved?.id == snapshot.id) {
                require(snapshot.syncedAt == saved.syncedAt && snapshot.games == saved.games)
                // ADR-005 assigns a new ID to every successful refresh.
                require(!saved.stale || snapshot.stale)
            }
            val encoded = pages.encode()
            auth.withLibrarySession(grant) { cache.replace(grant.account, encoded) }
            return result
        }
    }
}
