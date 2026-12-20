package app.flickpanel.ui

import android.app.Activity
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.flickpanel.PanelTaskMode
import app.flickpanel.panelTaskMode

internal fun openPanelAndroidSettings(context: Context, action: String) {
    context.panelTaskMode.restriction("open Android settings")?.let {
        pinningMessage(context, it)
        return
    }
    try {
        context.startActivity(Intent(action))
    } catch (_: ActivityNotFoundException) {
        pinningMessage(context, "Android settings are unavailable")
    } catch (_: SecurityException) {
        pinningMessage(context, "This device restricts access to Android settings")
    }
}

internal fun requestPanelPinning(context: Context): Boolean {
    val activity = context.findActivity() ?: return false
    val keyguard = context.getSystemService(KeyguardManager::class.java)
    val policy = context.getSystemService(DevicePolicyManager::class.java)
    val message = when {
        context.panelTaskMode.restricted -> "Flick Panel is already pinned or managed"
        policy?.isLockTaskPermitted(context.packageName) == true -> "This device manages kiosk access through Android policy"
        keyguard?.isDeviceSecure != true -> "Set a device PIN, pattern or password in Android first"
        keyguard.isKeyguardLocked || !activity.hasWindowFocus() -> "Open Flick Panel in the foreground to pin it"
        else -> null
    }
    if (message != null) {
        pinningMessage(context, message)
        return false
    }
    return try {
        activity.startLockTask()
        true
    } catch (_: IllegalStateException) {
        pinningMessage(context, "Bring Flick Panel to the foreground and try again")
        false
    } catch (_: IllegalArgumentException) {
        pinningMessage(context, "Android couldn't pin Flick Panel")
        false
    } catch (_: SecurityException) {
        pinningMessage(context, "This device restricts screen pinning")
        false
    }
}

private tailrec fun Context.findActivity(): Activity? = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
}

private fun pinningMessage(context: Context, message: String) {
    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
}

internal fun protectionStatus(mode: PanelTaskMode): String = when (mode) {
    PanelTaskMode.MANAGED -> "Managed kiosk active"
    PanelTaskMode.PINNED -> "Pinned by Android"
    PanelTaskMode.UNKNOWN -> "Android status unavailable"
    PanelTaskMode.FREE -> "Screen pinning is off"
}

@Composable
internal fun PanelProtection(mode: PanelTaskMode, relock: () -> Unit) {
    val context = LocalContext.current
    val secure = remember(context) {
        context.getSystemService(KeyguardManager::class.java)?.isDeviceSecure == true
    }
    val managed = remember(context) {
        context.getSystemService(DevicePolicyManager::class.java)?.isLockTaskPermitted(context.packageName) == true
    }
    SettingsListGroup(protectionStatus(mode)) {
        val guidance = when (mode) {
            PanelTaskMode.PINNED -> "Use Android’s unpin gesture and enter the device lock if asked. Your setup PIN is separate."
            PanelTaskMode.MANAGED -> "Android keeps this tablet in kiosk mode. Your administrator controls how to exit."
            PanelTaskMode.UNKNOWN -> "Flick Panel couldn’t check Android’s lock status. External actions are paused."
            PanelTaskMode.FREE -> when {
                managed -> "Android policy allows kiosk mode. Ask your administrator to relaunch Flick Panel in lock task mode."
                !secure -> "Leave pinning off to launch apps. Setup stays protected by your PIN. Set a device lock first if you want to pin this screen."
                else -> "Leave pinning off to launch apps. Setup stays protected by your PIN. For a fixed display, require the device lock to unpin."
            }
        }
        Text(guidance, Modifier.padding(16.dp), style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
        if (!mode.restricted && !managed) {
            SettingLink("Android security settings", null,
                { openPanelAndroidSettings(context, Settings.ACTION_SECURITY_SETTINGS) }, external = true)
            if (secure) SettingLink("Pin Flick Panel", "Close setup and confirm in Android.",
                { if (requestPanelPinning(context)) relock() }, Icons.Rounded.Lock)
        }
    }
    if (!mode.restricted) SettingsListGroup("Launcher") {
        SettingLink("Android Home app", "Return to Flick Panel with the Home gesture",
            { openPanelAndroidSettings(context, Settings.ACTION_HOME_SETTINGS) }, Icons.Rounded.Home, external = true)
    }
}
