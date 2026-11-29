package com.corejbh.pocketcore

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import com.corejbh.pocketcore.core.NodeController
import com.corejbh.pocketcore.ui.PocketCoreRoot
import com.corejbh.pocketcore.ui.PocketCoreTheme

class MainActivity : ComponentActivity() {

    private val notificationPermission =
        registerForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
            // The node may be running while its card was never allowed to show.
            // The permission is what makes the card visible from now on, so the
            // service is asked for it again as soon as it is granted, without
            // waiting for a start or a state change (versionCode 25).
            if (granted) NodeController.ensureServiceRunning()
        }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        NodeController.init(applicationContext)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(this, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        setContent {
            PocketCoreTheme {
                PocketCoreRoot()
            }
        }
    }

    /**
     * Coming back to the app is the moment a card that went missing is restored:
     * a card removed from the shade, or a service the system retired, leaves a
     * running node that looks like it has neither. The controller decides from
     * its state whether there is anything to restore (versionCode 25).
     */
    override fun onStart() {
        super.onStart()
        NodeController.ensureServiceRunning()
    }
}
