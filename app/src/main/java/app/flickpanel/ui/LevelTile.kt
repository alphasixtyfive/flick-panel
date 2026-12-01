package app.flickpanel.ui

import androidx.compose.foundation.focusable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import app.flickpanel.PanelViewModel
import app.flickpanel.config.TileAccent
import app.flickpanel.ha.Entity

@Composable
internal fun BrightnessTile(
    label: String,
    entity: Entity?,
    live: Entity?,
    pending: String?,
    enabled: Boolean,
    model: PanelViewModel,
    modifier: Modifier,
    accent: TileAccent?,
    icon: ImageVector? = null,
) = LevelTile(
    label, entity, entity?.brightness, pending, enabled, icon, modifier,
    toggle = live?.let { { model.toggle(it, entity?.state != "on") } },
    setLevel = live?.let { { level -> model.dim(it, level) } },
    adjust = entity?.let { { model.openLight(it.id) } },
    accent = accent,
)

@Composable
internal fun LevelTile(
    label: String, entity: Entity?, reportedLevel: Int?, pending: String?, enabled: Boolean,
    icon: ImageVector?, modifier: Modifier, toggle: (() -> Unit)?, setLevel: ((Int) -> Unit)?,
    adjust: (() -> Unit)? = null, accent: TileAccent? = null, step: Int = 5,
) {
    val colors = MaterialTheme.colorScheme
    val preview = remember(entity?.id) { mutableStateOf<Int?>(null) }
    val draggingLevel = preview.value
    val on = entity?.state == "on"
    val power = powerAppearance(entity?.domain.orEmpty(), on, enabled || pending != null, icon)
    val activeAccent = accent ?: TileAccent.GREEN
    val surface = tileContainerColour(activeAccent.takeIf { power.accent != null })
    val fill = tileContainerColour(activeAccent, active = true)
    val level = if (enabled || pending != null) {
        draggingLevel ?: pending?.removeSuffix("%")?.toIntOrNull() ?: reportedLevel
    } else null
    val filledLevel = level?.takeIf { power.accent != null || draggingLevel != null || pending != null } ?: 0
    val status = when {
        draggingLevel != null -> "$draggingLevel%"
        pending != null -> pending
        !enabled -> "Unavailable"
        !on -> "Off"
        level != null -> "$level%"
        else -> "On"
    }
    val controls = when {
        toggle != null -> Modifier.toggleable(on, enabled = enabled, role = Role.Switch) { toggle() }
        setLevel != null -> Modifier.focusable(enabled = enabled)
        else -> Modifier
    }
    Surface(
        modifier = modifier.tileSlider(enabled && setLevel != null, level ?: 0, preview, step) { value ->
            setLevel?.invoke(value)
        }.then(controls).semantics { stateDescription = status },
        shape = panelCardShape,
        color = surface,
        contentColor = colors.onSurface,
    ) {
        val tint = controlStateColour(power.accent, surface, fill)
        ControlTileContent(label, compact = true, modifier = Modifier.tileFill(filledLevel / 100f, fill), badge = {
            ControlTileBadge(label, power.icon, surface, tint, adjust, enabled)
        }) {
            CompactControlStatus(status, color = tint)
        }
    }
}
