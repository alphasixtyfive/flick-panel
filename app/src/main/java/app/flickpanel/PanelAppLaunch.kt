package app.flickpanel

import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.Context

internal enum class PanelTaskMode {
    FREE, PINNED, MANAGED, UNKNOWN;

    val restricted get() = this != FREE

    fun restriction(action: String): String? = when (this) {
        FREE -> null
        PINNED -> "Unpin Flick Panel to $action"
        MANAGED -> "Ask your device administrator to $action"
        UNKNOWN -> "Android screen lock status is unavailable"
    }
}

internal val Context.panelTaskMode: PanelTaskMode
    get() = when (getSystemService(ActivityManager::class.java)?.lockTaskModeState) {
        ActivityManager.LOCK_TASK_MODE_NONE -> PanelTaskMode.FREE
        ActivityManager.LOCK_TASK_MODE_PINNED -> PanelTaskMode.PINNED
        ActivityManager.LOCK_TASK_MODE_LOCKED -> PanelTaskMode.MANAGED
        else -> PanelTaskMode.UNKNOWN
    }

internal fun Context.openPanelApp(packageName: String) {
    val intent = packageManager.getLaunchIntentForPackage(packageName) ?: throw ActivityNotFoundException()
    startActivity(intent)
}
