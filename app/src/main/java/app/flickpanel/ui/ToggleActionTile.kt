package app.flickpanel.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.toggleableState
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.flickpanel.config.TileSpec
import app.flickpanel.ha.Entity

@Composable
internal fun ActionTile(
    tile: TileSpec, label: String, timer: Entity?, pending: String?, available: Boolean,
    modifier: Modifier, activate: () -> Unit,
) {
    val enabled = available && pending == null
    val timed = tile.statusEntity != null
    val countdown = if (timed && available && timer?.state != "idle") {
        timerReadout(timer, unavailableLabel = "Timer unavailable")
    } else null
    val status = pending ?: if (!available) "Unavailable" else countdown?.label
    var confirming by remember(tile.entity) { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    val surface = tileContainerColour(tile.accent)
    val fill = tileContainerColour(tile.accent, active = true)
    val tint = tileAccentColour(tile.accent, surface, filledSurface = fill)
    Surface(
        onClick = { if (tile.confirmAction) confirming = true else activate() },
        enabled = enabled,
        modifier = modifier.semantics {
            role = Role.Button
            if (status != null) stateDescription = status
            if (enabled) onClick(label = "Run $label", action = null)
        },
        shape = panelCardShape, color = surface, contentColor = colors.onSurface,
    ) {
        Row(
            Modifier.fillMaxSize().tileFill(countdown?.progress ?: 0f, fill)
                .padding(horizontal = 10.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(tile.icon?.symbol ?: actionTileIcon(tile.entity.substringBefore('.'), timed),
                null, Modifier.size(20.dp), tint = if (available) tint else colors.onSurfaceVariant)
            TileTitle(label, Modifier.weight(1f), maxLines = 1)
            if (status != null) {
                Text(status, Modifier.widthIn(max = 110.dp), style = MaterialTheme.typography.labelMedium,
                    color = if (countdown?.running == true || pending != null) colors.onSurface else colors.onSurfaceVariant,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
    if (confirming) {
        ConfirmTileAction(label, enabled, dismiss = { confirming = false }) {
            confirming = false
            activate()
        }
    }
}

@Composable
internal fun SwitchTile(
    tile: TileSpec, label: String, on: Boolean, pending: String?, available: Boolean,
    reduceMotion: Boolean, modifier: Modifier, adjust: (() -> Unit)?, activate: () -> Unit,
) {
    val ready = available && pending == null
    val colors = MaterialTheme.colorScheme
    val power = powerAppearance(tile.entity.substringBefore('.'), on, available, tile.icon?.symbol)
    val active = power.accent != null
    val surface = tileContainerColour((tile.accent ?: power.accent).takeIf { active }, active)
    val tint = controlStateColour(power.accent, surface)
    val background by animateColorAsState(
        surface,
        animationSpec = tween(durationMillis = if (reduceMotion) 0 else 140),
        label = "Tile state",
    )
    val text = pending ?: when {
        !available -> "Unavailable"
        on -> "On"
        else -> "Off"
    }
    Surface(onClick = activate, enabled = ready, modifier = modifier.semantics {
        stateDescription = text
        role = Role.Switch
        toggleableState = if (available) ToggleableState(on) else ToggleableState.Indeterminate
    }, shape = panelCardShape, color = background, contentColor = colors.onSurface) {
        ControlTileContent(label, compact = true, badge = {
            ControlTileBadge(label, power.icon, surface, tint, adjust, ready)
        }) {
            CompactControlStatus(text, color = if (ready) tint else colors.onSurfaceVariant)
        }
    }
}

internal fun actionTileIcon(domain: String, hasTimer: Boolean = false) = when {
    hasTimer -> Icons.Rounded.Timer
    domain == "scene" -> Icons.Rounded.AutoAwesome
    domain == "button" || domain == "input_button" -> Icons.Rounded.TouchApp
    else -> Icons.Rounded.PlayArrow
}
