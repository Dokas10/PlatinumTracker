package com.platinumtracker.app.auth

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import com.platinumtracker.app.MainActivity
import com.platinumtracker.app.core.preferences.PreferenceEnvironment
import com.platinumtracker.app.core.database.DatabaseModule
import com.platinumtracker.app.library.LibraryApi
import com.platinumtracker.app.library.LibraryRepository
import com.platinumtracker.app.library.RoomLibraryCache
import com.platinumtracker.app.tracking.TrackingApi
import com.platinumtracker.app.tracking.TrackingRepository

// Propagate corruption. Replacing unreadable records could discard a cleanup fence.
internal fun mockAuthData(file: File, scope: CoroutineScope = CoroutineScope(Dispatchers.IO + SupervisorJob())) =
    PreferenceDataStoreFactory.create(scope = scope) { file }

internal fun platformAuth(context: Context, preferences: com.platinumtracker.app.core.preferences.PreferencesModule): AuthBackend {
    val app = context.applicationContext
    val key = AndroidKey("platinum.auth.mock.v1")
    val attemptKey = AndroidKey("platinum.auth.mock.attempt.v1")
    val data = mockAuthData(app.noBackupFilesDir.resolve("mock_auth_v1.preferences_pb"))
    val database by lazy { DatabaseModule.create(app) }
    val cache = RoomLibraryCache(dao = { database.libraryDao() })
    val trackingCache = RoomLibraryCache(dao = { database.libraryDao() }, tracking = true)
    val retrofit = MockServer.retrofit()
    val login = MockLogin(MockServer(retrofit.create(MockApi::class.java)),
        SessionStore(data, PreferenceEnvironment.MOCK, key::obtain, attemptKey::obtain, key::revoke,
            attemptKey::revoke, AndroidKey("platinum.auth.mock.logout.v1")::obtain),
        preferences::erase, { account ->
            try {
                cache.clear(account)
            } finally {
                trackingCache.clear(account)
            }
        })
    val library = LibraryRepository(retrofit.create(LibraryApi::class.java), login, cache)
    return object : AuthBackend {
        override val loadLibrary = library::load
        override val tracking = TrackingRepository(retrofit.create(TrackingApi::class.java), login, trackingCache, preferences::forgetMembership)
        override suspend fun end(grant: Access.Granted, delete: Boolean) = login.end(grant, delete)
        override suspend fun resolve(callback: String?) = login.resolve(callback)
        override suspend fun expire(grant: Access.Granted) = login.expire(grant)
        override suspend fun begin(open: suspend (String) -> Unit) = login.begin(open)
    }
}

class MockCallbackActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val uri = intent.dataString
        if (intent.action == Intent.ACTION_VIEW && uri != null && uri.length <= 96 &&
            (uri == Callback || uri.startsWith("$Callback?attempt_id="))) {
            startActivity(Intent(this, MainActivity::class.java).apply {
                action = Intent.ACTION_VIEW
                data = android.net.Uri.parse(uri)
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            })
        }
        finish()
    }
}
