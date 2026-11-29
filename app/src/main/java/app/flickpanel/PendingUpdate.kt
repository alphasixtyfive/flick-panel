package app.flickpanel

import android.os.Bundle
import androidx.core.os.bundleOf
import app.flickpanel.updates.PanelRelease

internal const val pendingUpdateKey = "pendingInstallPermission"

internal fun PanelRelease.toPendingUpdate() =
    bundleOf("version" to version, "url" to url, "size" to size, "sha256" to sha256)

internal fun Bundle.pendingPanelRelease(): PanelRelease? {
    return PanelRelease(
        getString("version") ?: return null,
        getString("url") ?: return null,
        getLong("size").takeIf { it > 0 } ?: return null,
        getString("sha256") ?: return null,
    )
}
