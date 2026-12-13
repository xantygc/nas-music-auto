package com.example.synologymusic

import android.Manifest
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.unit.dp
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Services.init(this)
        val crash = CrashLog.read(this)
        if (crash == null) PlayerConnection.connect(this)
        if (Build.VERSION.SDK_INT >= 33) requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), 1)
        setContent {
            AppTheme {
                var report by remember { mutableStateOf(crash) }
                report?.let { text ->
                    val clip = androidx.compose.ui.platform.LocalClipboardManager.current
                    androidx.compose.material3.AlertDialog(
                        onDismissRequest = {},
                        title = { androidx.compose.material3.Text("La app se cerró la última vez") },
                        text = { androidx.compose.foundation.layout.Box(androidx.compose.ui.Modifier.heightIn(max = 320.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                            androidx.compose.material3.Text(text, style = androidx.compose.material3.MaterialTheme.typography.bodySmall) } },
                        confirmButton = { androidx.compose.material3.TextButton({ CrashLog.clear(this@MainActivity); PlayerConnection.connect(this@MainActivity); report = null }) { androidx.compose.material3.Text("Continuar") } },
                        dismissButton = { androidx.compose.material3.TextButton({ clip.setText(androidx.compose.ui.text.AnnotatedString(text)) }) { androidx.compose.material3.Text("Copiar error") } })
                }
                var loggedIn by remember { mutableStateOf(Services.settings.isConfigured) }
                if (loggedIn) MainScreen(onLogout = { if (Services.settings.offline) Services.setOffline(false) else { Services.settings.clear(); Services.client.logout() }; loggedIn = false })
                else LoginScreen(onDone = { loggedIn = true })
            }
        }
    }
}
