package com.platinumtracker.app.auth

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.emptyPreferences
import com.platinumtracker.app.MainActivity
import com.platinumtracker.app.core.preferences.PreferenceEnvironment

internal fun platformAuth(context: Context, preferences: com.platinumtracker.app.core.preferences.PreferencesModule): AuthBackend {
    val app = context.applicationContext
    val key = AndroidKey("platinum.auth.mock.v1")
    val attemptKey = AndroidKey("platinum.auth.mock.attempt.v1")
    val data = PreferenceDataStoreFactory.create(
        corruptionHandler = ReplaceFileCorruptionHandler { emptyPreferences() },
    ) { app.noBackupFilesDir.resolve("mock_auth_v1.preferences_pb") }
    val login = MockLogin(MockServer(),
        SessionStore(data, PreferenceEnvironment.MOCK, key::obtain, attemptKey::obtain, key::revoke, attemptKey::revoke),
        preferences::erase)
    return object : AuthBackend {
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
