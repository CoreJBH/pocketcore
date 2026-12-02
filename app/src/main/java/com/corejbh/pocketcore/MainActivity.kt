package com.corejbh.pocketcore

import android.Manifest
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.core.content.ContextCompat
import androidx.lifecycle.lifecycleScope
import com.corejbh.pocketcore.core.NodeController
import com.corejbh.pocketcore.core.secureWindowFlag
import com.corejbh.pocketcore.ui.PocketCoreRoot
import com.corejbh.pocketcore.ui.PocketCoreTheme
import kotlinx.coroutines.launch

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
        // Before the first frame, and before the settings have been read: the
        // flag is on unless the stored setting says otherwise, so the screen is
        // never drawn once with a balance on it that the thumbnail kept
        // (versionCode 30).
        applyScreenPrivacy(true)
        lifecycleScope.launch {
            NodeController.settings.state.collect { settings -> applyScreenPrivacy(settings.screenPrivacy) }
        }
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
     * Hides this window's content from the recent-apps thumbnail, from
     * screenshots and from a screen recorder while screen privacy is on.
     *
     * `FLAG_SECURE` is what Android offers for this: the thumbnail shows the app
     * as blank, a screenshot fails, and a recording of the app is black - which
     * is the point, because the descriptor, the balance and the wallet list are
     * on these screens. It is applied to the window rather than to a screen, so
     * whichever tab is open is covered, and it is changed in place when the
     * setting is flipped: no restart, no recreation.
     */
    private fun applyScreenPrivacy(enabled: Boolean) {
        val flag = secureWindowFlag(enabled)
        if (flag != 0) {
            window.addFlags(flag)
        } else {
            window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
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
