package com.example.synologymusic

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Services.init(this)
        PlayerConnection.connect(this)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        setContent {
            AppTheme {
                var loggedIn by remember { mutableStateOf(Services.settings.isConfigured) }
                if (loggedIn) MainScreen(onLogout = { Services.settings.clear(); Services.client.logout(); loggedIn = false })
                else LoginScreen(onDone = { loggedIn = true })
            }
        }
    }
}
