package app.flickpanel

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.DEFAULT_ARGS_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.MutableCreationExtras
import app.flickpanel.config.PanelBackupAction
import app.flickpanel.ui.PanelScreen
import app.flickpanel.updates.PanelRelease

class MainActivity : ComponentActivity() {
    private val model by viewModels<PanelViewModel>(extrasProducer = {
        MutableCreationExtras(defaultViewModelCreationExtras).apply {
            // Update resume state comes from this activity's saved state.
            this[DEFAULT_ARGS_KEY] = Bundle()
        }
    })
    private val backupWriter = registerForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        model.backupDocument(PanelBackupAction.BACK_UP, uri, ::showBackupMessage)
    }
    private val backupReader = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        model.backupDocument(PanelBackupAction.RESTORE, uri, ::showBackupMessage)
    }
    private val installPermission = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        model.installPermissionReturned()
    }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        setContent {
            val state by model.ui.collectAsStateWithLifecycle()
            val keepScreenOn = state.screenBlank || state.configured && state.keepsDisplayAwake
            val brightness = state.displayBrightness?.div(100f) ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            LaunchedEffect(state.protectWindow) {
                if (state.protectWindow) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
            }
            LaunchedEffect(keepScreenOn) {
                if (keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            }
            LaunchedEffect(brightness) {
                if (window.attributes.screenBrightness != brightness) {
                    window.attributes = window.attributes.apply { screenBrightness = brightness }
                }
            }
            LaunchedEffect(state.configured) {
                updateSystemBars(state.configured)
            }
            PanelScreen(state, model, ::chooseBackupFile, ::openInstallPermission)
        }
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus) {
            model.refreshTaskMode()
            if (model.ui.value.configured) updateSystemBars(configured = true)
        }
    }

    private fun updateSystemBars(configured: Boolean) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        controller.systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        val bars = WindowInsetsCompat.Type.systemBars()
        if (configured) controller.hide(bars) else controller.show(bars)
    }

    override fun onStart() {
        super.onStart()
        model.visible(true)
    }

    override fun onResume() {
        super.onResume()
        model.resumed(true)
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        model.relock()
        model.wake()
    }

    override fun onPause() {
        // A translucent activity can leave this one visible without ever calling onStop.
        model.resumed(false)
        super.onPause()
    }

    override fun onStop() {
        model.visible(false)
        super.onStop()
    }

    override fun onUserInteraction() {
        super.onUserInteraction()
        model.touch()
    }

    private fun chooseBackupFile(action: PanelBackupAction) {
        val restriction = panelTaskMode.restriction("use Android’s file picker")
        if (restriction != null) {
            model.backupDocument(action, null, ::showBackupMessage)
            showBackupMessage(restriction)
            return
        }
        try {
            when (action) {
                PanelBackupAction.BACK_UP -> backupWriter.launch("Flick-Panel-backup.json")
                PanelBackupAction.RESTORE -> backupReader.launch(arrayOf("application/json", "application/octet-stream"))
            }
        } catch (_: SecurityException) {
            model.backupDocument(action, null, ::showBackupMessage)
            showBackupMessage("Android blocked access to the file picker")
        } catch (_: ActivityNotFoundException) {
            model.backupDocument(action, null, ::showBackupMessage)
            showBackupMessage("Android's file picker is unavailable")
        }
    }

    private fun openInstallPermission(release: PanelRelease) {
        model.openInstallPermission(release) {
            installPermission.launch(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
                Uri.fromParts("package", packageName, null)))
        }
    }

    private fun showBackupMessage(message: String) {
        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
    }
}
