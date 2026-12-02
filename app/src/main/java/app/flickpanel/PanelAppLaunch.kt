package app.flickpanel

import android.app.ActivityManager
import android.content.ActivityNotFoundException
import android.content.Context

internal val Context.isPanelTaskLocked: Boolean
    get() = when (getSystemService(ActivityManager::class.java)?.lockTaskModeState) {
        ActivityManager.LOCK_TASK_MODE_PINNED, ActivityManager.LOCK_TASK_MODE_LOCKED -> true
        else -> false
    }

internal fun Context.openPanelApp(packageName: String) {
    val intent = packageManager.getLaunchIntentForPackage(packageName) ?: throw ActivityNotFoundException()
    startActivity(intent)
}
