package app.flickpanel.ui

import android.app.Activity
import android.app.KeyguardManager
import android.app.admin.DevicePolicyManager
import android.content.ActivityNotFoundException
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.widget.Toast
import app.flickpanel.isPanelTaskLocked

internal fun openPanelAndroidSettings(context: Context, action: String) {
    if (context.isPanelTaskLocked) {
        pinningMessage(context, "Unpin Flick Panel to open Android settings")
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
        context.isPanelTaskLocked -> "Flick Panel is already pinned or managed"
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
