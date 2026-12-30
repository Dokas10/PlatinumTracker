package com.platinumtracker.app

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import com.platinumtracker.app.auth.AuthViewModel
import com.platinumtracker.app.settings.ui.ThemePreferenceViewModel
import com.platinumtracker.app.ui.auth.AuthGate

class MainActivity : ComponentActivity() {
    private val auth: AuthViewModel by viewModels { (application as TrackerApplication).authFactory }
    private val preferences: ThemePreferenceViewModel by viewModels {
        (application as TrackerApplication).themePreferenceViewModelFactory
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            AuthGate(
                access = auth.access.collectAsState().value,
                library = auth.library,
                tracking = auth.tracking,
                home = auth.home,
                homeAction = auth::homeAction,
                requestTracking = auth::requestTracking,
                mode = preferences.themeMode.collectAsState().value,
                retry = { auth.resume() },
                end = auth::end,
                signIn = {
                    auth.begin { url ->
                        check(!isFinishing && !isDestroyed)
                        startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addCategory(Intent.CATEGORY_BROWSABLE))
                    }
                },
            )
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    override fun onResume() {
        super.onResume()
        val callback = intent.takeIf { it.action == Intent.ACTION_VIEW }?.dataString?.takeIf { it.length <= 96 }
        setIntent(Intent(this, MainActivity::class.java))
        auth.resume(callback)
    }

    override fun onPause() {
        auth.lock()
        super.onPause()
    }
}
