package app.flickpanel.ui

import android.text.format.DateUtils
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Sync
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.flickpanel.ha.Link

// One fixed-height control takes the weather slot. A reconnect never inserts a row above the grid.
@Composable
internal fun ConnectionStatus(
    link: Link, hasConnection: Boolean, lastUpdateMillis: Long?, expanded: Boolean, preview: Boolean,
    retry: () -> Unit, openConnection: () -> Unit,
) {
    if (link == Link.ONLINE) return
    val rejected = link == Link.AUTH_REJECTED
    val connecting = link == Link.CONNECTING
    val setup = rejected || !hasConnection
    val label = when {
        rejected -> "Replace token"
        !hasConnection -> "Set up"
        connecting && lastUpdateMillis == null -> "Connecting"
        else -> "Offline"
    }
    val context = LocalContext.current
    val updated = remember(context, lastUpdateMillis, setup) {
        if (setup || lastUpdateMillis == null) null else DateUtils.formatDateTime(context, lastUpdateMillis,
            DateUtils.FORMAT_SHOW_DATE or DateUtils.FORMAT_NO_YEAR or DateUtils.FORMAT_ABBREV_MONTH or DateUtils.FORMAT_SHOW_TIME)
    }
    val action = when {
        preview || connecting -> Modifier
        setup -> Modifier.clickable(role = Role.Button, onClickLabel = "Open connection settings", onClick = openConnection)
        else -> Modifier.clickable(role = Role.Button, onClickLabel = "Retry connection", onClick = retry)
    }
    val ink = Color(0xff321c00)
    Row(
        Modifier.height(dashboardPillHeight).clip(CircleShape)
            .background(if (rejected) Color(0xffffb7a6) else Color(0xffffcd69))
            .then(action).semantics(mergeDescendants = true) {
                liveRegion = LiveRegionMode.Polite
                if (rejected) stateDescription = "Home Assistant rejected the token"
                else if (!expanded && updated != null) stateDescription = "Last update $updated"
            }.padding(horizontal = if (expanded) 16.dp else 10.dp),
        horizontalArrangement = Arrangement.spacedBy(if (expanded) 10.dp else 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(if (connecting) Icons.Rounded.Sync else Icons.Rounded.LinkOff, null,
            modifier = Modifier.size(22.dp), tint = ink)
        Text(label, color = ink, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (expanded && updated != null) {
            Text("Last update $updated", color = ink, style = MaterialTheme.typography.labelLarge,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        if (expanded && !preview && !setup && !connecting) {
            Icon(Icons.Rounded.Refresh, null, modifier = Modifier.size(21.dp), tint = ink)
        }
    }
}
