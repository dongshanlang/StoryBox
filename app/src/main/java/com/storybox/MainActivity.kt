package com.storybox

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import com.storybox.core.log.AppLog
import com.storybox.ui.LocalAppContainer
import com.storybox.ui.navigation.StoryBoxNavHost
import com.storybox.ui.theme.StoryBoxTheme

class MainActivity : ComponentActivity() {

    private val container: AppContainer
        get() = (application as StoryBoxApp).container

    private val notificationPermissionLauncher = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        AppLog.d(TAG, "POST_NOTIFICATIONS granted=$granted")
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        requestNotificationPermissionIfNeeded()
        setContent {
            CompositionLocalProvider(LocalAppContainer provides container) {
                StoryBoxTheme {
                    Surface(
                        modifier = Modifier.fillMaxSize(),
                        color = MaterialTheme.colorScheme.background
                    ) {
                        StoryBoxNavHost(container = container)
                    }
                }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        container.playbackConnection.connect()
    }

    override fun onStop() {
        container.playbackConnection.disconnect()
        super.onStop()
    }

    private fun requestNotificationPermissionIfNeeded() {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return
        val granted = checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!granted) {
            try {
                notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
            } catch (e: Exception) {
                AppLog.w(TAG, "request POST_NOTIFICATIONS failed", e)
            }
        }
    }

    companion object {
        private const val TAG = "MainActivity"
    }
}
