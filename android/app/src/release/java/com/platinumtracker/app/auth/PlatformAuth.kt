package com.platinumtracker.app.auth

import android.content.Context

// The live provider is not authorized. Never substitute the development provider.
@Suppress("UNUSED_PARAMETER")
internal fun platformAuth(context: Context, preferences: com.platinumtracker.app.core.preferences.PreferencesModule): AuthBackend = object : AuthBackend {
    override suspend fun resolve(callback: String?) = Access.Locked.Disabled
    override suspend fun expire(grant: Access.Granted) = Unit
    override suspend fun begin(open: suspend (String) -> Unit) = Unit
}
