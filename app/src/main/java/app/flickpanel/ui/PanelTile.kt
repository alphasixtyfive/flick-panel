package app.flickpanel.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.flickpanel.PanelUi
import app.flickpanel.PanelViewModel
import app.flickpanel.TrendState
import app.flickpanel.config.TileAccent
import app.flickpanel.config.TileKind
import app.flickpanel.config.TileSpec
import app.flickpanel.ha.Entity
import app.flickpanel.ha.Link
import app.flickpanel.ha.canDim
import app.flickpanel.ha.personPicture
import app.flickpanel.ha.readContent

internal val panelCardShape = RoundedCornerShape(26.dp)
internal val tileContentPadding = 16.dp
internal val tileIconSize = 40.dp
internal val tileHeadingIconSize = 32.dp
internal val compactTileIconSize = 28.dp
internal val informationTileVerticalPadding = 10.dp

@Composable
internal fun PanelTile(
    tile: TileSpec, state: PanelUi, model: PanelViewModel, modifier: Modifier,
    label: String, compactHistory: Boolean = false, expandedAgenda: Boolean = false, compactControls: Boolean = false,
) {
    if (tile.kind == TileKind.CAMERA) {
        CameraTile(tile, state, model, modifier)
        return
    }
    if (tile.kind == TileKind.APP) {
        AppTile(tile, modifier, model::openApp)
        return
    }
    if (state.link != Link.ONLINE) {
        val last = state.lastKnown[tile.entity]?.takeIf { state.lastUpdateMillis != null && state.link != Link.AUTH_REJECTED }
        val reading = remember(tile.kind, last) { lastReading(tile.kind, last) }
        val graph = state.graphs[tile.entity]
        if (tile.kind == TileKind.TREND && reading != null && graph?.history != null) {
            GraphTile(tile, label, last, state.link, graph, model::loadGraph, modifier, compactHistory)
        } else OfflineTile(label, reading, modifier)
        return
    }
    val pending = state.pending[tile.entity]
    val frame = if (pending == null) modifier else modifier
        .border(2.dp, MaterialTheme.colorScheme.primary, panelCardShape)
        .semantics { liveRegion = LiveRegionMode.Polite }
    TileContent(
        tile = tile,
        label = label,
        entity = state.entities[tile.entity],
        status = (tile.statusEntity ?: tile.vacuumBattery)?.let(state.entities::get),
        pending = pending,
        history = state.graphs[tile.entity],
        reduceMotion = state.config.reduceMotion,
        model = model,
        modifier = frame,
        compactHistory = compactHistory,
        expandedAgenda = expandedAgenda,
        compactControls = compactControls,
    )
}

@Composable
private fun TileContent(
    tile: TileSpec, label: String, entity: Entity?, status: Entity?, pending: String?,
    history: TrendState?, reduceMotion: Boolean, model: PanelViewModel,
    modifier: Modifier, compactHistory: Boolean, expandedAgenda: Boolean, compactControls: Boolean,
) {
    val available = entity?.available == true
    val ready = available && pending == null
    val icon = tile.icon?.symbol
    when (tile.kind) {
        TileKind.ACTION -> ActionTile(tile, label, status, pending, available, modifier) {
            entity?.let(model::action)
        }
        TileKind.TOGGLE -> {
            val on = entity?.state == "on"
            val adjust = if (entity?.canDim == true) ({ model.openLight(tile.entity) }) else null
            SwitchTile(tile, label, on, pending, available, reduceMotion, modifier, adjust) {
                entity?.let { model.toggle(it, !on) }
            }
        }
        TileKind.SLIDER -> BrightnessTile(label, entity, entity, pending, ready, model, modifier, tile.accent, icon)
        TileKind.FAN -> FanTile(label, entity, entity, pending, ready, model, modifier, tile.accent, icon)
        TileKind.CLIMATE -> ClimateTile(label, entity, entity, pending, ready, modifier, tile.accent, icon) { increase ->
            model.stepTemperature(tile.entity, increase)
        }
        TileKind.MEDIA -> MusicTile(label, entity, pending, available, model, modifier, tile.accent, icon)
        TileKind.CHOICE -> ChoiceTile(label, entity, pending, ready, modifier, tile.accent, icon) { option ->
            entity?.let { model.selectOption(it, option) }
        }
        TileKind.NUMBER -> NumberTile(label, entity, pending, ready, modifier, tile.accent, icon) { increase ->
            entity?.let { model.stepNumber(it, increase) }
        }
        TileKind.COVER -> CoverTile(label, entity, entity, true, pending, modifier, tile.accent, compactControls, icon) { action ->
            model.controlCover(tile.entity, action)
        }
        TileKind.TASKS, TileKind.CALENDAR -> AgendaTile(tile, label, available, model, modifier, expandedAgenda)
        TileKind.PERSON -> {
            val photo = rememberPanelImage(entity?.personPicture,
                model::cachedPersonAvatar, model::loadPersonAvatar)
            PersonTile(label, entity, true, modifier, avatar = photo) { model.openContent(tile.entity) }
        }
        TileKind.READER -> ReaderTile(label, readContent(entity, tile.readerAttribute), modifier, tile.accent, icon) {
            model.openContent(tile.entity)
        }
        TileKind.VACUUM -> VacuumTile(
            label, entity, status,
            tile.accent, modifier, compact = compactControls, icon = icon,
        ) { model.openVacuum(tile.entity) }
        TileKind.IMAGE -> ImageTile(tile.entity, label, entity?.state, available, model, modifier)
        TileKind.WEATHER -> WeatherTile(label, entity, modifier)
        TileKind.TIMER -> TimerTile(label, entity, modifier, tile.accent, icon)
        TileKind.VALUE -> ValueTile(label, entity, Link.ONLINE, modifier, tile.accent, icon)
        TileKind.PERCENTAGE -> PercentageTile(label, entity, Link.ONLINE, modifier, tile.accent, icon)
        TileKind.TREND -> GraphTile(tile, label, entity, Link.ONLINE, history, model::loadGraph, modifier, compactHistory)
        TileKind.APP, TileKind.CAMERA -> Unit
    }
}

@Composable
internal fun ControlTileContent(
    label: String,
    compact: Boolean,
    modifier: Modifier = Modifier,
    titleLines: Int = if (compact) 1 else 2,
    regularPadding: Dp = 12.dp,
    badge: @Composable () -> Unit,
    detail: @Composable () -> Unit,
) {
    val content = modifier.fillMaxSize().padding(
        horizontal = tileContentPadding,
        vertical = if (compact) 10.dp else regularPadding,
    )
    val iconGap = Arrangement.spacedBy(8.dp)
    if (compact) {
        Row(content, horizontalArrangement = iconGap, verticalAlignment = Alignment.CenterVertically) {
            badge()
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                TileTitle(label, maxLines = titleLines)
                detail()
            }
        }
    } else {
        Column(content, verticalArrangement = Arrangement.SpaceBetween) {
            Row(horizontalArrangement = iconGap, verticalAlignment = Alignment.CenterVertically) {
                badge()
                TileTitle(label, Modifier.weight(1f).align(Alignment.Top), maxLines = titleLines)
            }
            detail()
        }
    }
}

@Composable
internal fun CompactControlStatus(
    text: String, modifier: Modifier = Modifier, color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Text(text, modifier, style = MaterialTheme.typography.bodyLarge, color = color,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun InformationTileHeader(
    label: String, icon: ImageVector, surface: Color, accent: TileAccent? = null, maxLines: Int = 1,
    trailing: @Composable () -> Unit = {},
) {
    Row(
        Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        TileIconBadge(icon, surface, tileAccentColour(accent, surface), size = tileHeadingIconSize)
        TileTitle(label, Modifier.weight(1f), maxLines = maxLines)
        trailing()
    }
}

@Composable
internal fun ControlTileBadge(
    label: String, icon: ImageVector, surface: Color, tint: Color,
    adjust: (() -> Unit)?, enabled: Boolean,
) {
    if (adjust == null) TileIconBadge(icon, surface, tint)
    else IconButton(onClick = adjust, enabled = enabled, modifier = Modifier.size(tileIconSize)) {
        Box {
            TileIconBadge(icon, surface, tint, description = "Adjust $label")
            Icon(Icons.Rounded.Tune, null, Modifier.align(Alignment.BottomEnd).size(16.dp)
                .background(surface, CircleShape).padding(2.dp), tint = tint)
        }
    }
}

@Composable
internal fun TileTitle(label: String, modifier: Modifier = Modifier, maxLines: Int = 2, color: Color = Color.Unspecified) {
    Text(label, modifier, style = MaterialTheme.typography.titleMedium, color = color,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun TileStatus(
    text: String, modifier: Modifier = Modifier, maxLines: Int = 2,
    color: Color = MaterialTheme.colorScheme.onSurfaceVariant,
) {
    Text(text, modifier, style = MaterialTheme.typography.bodyMedium, color = color,
        maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}

@Composable
internal fun TileValue(
    text: String, modifier: Modifier = Modifier, prominent: Boolean = false, maxLines: Int = 1, color: Color = Color.Unspecified,
) {
    val typography = MaterialTheme.typography
    val style = if (prominent) typography.headlineSmall else typography.titleLarge
    Text(text, modifier, color = color, style = style.copy(fontWeight = FontWeight.Medium, fontFeatureSettings = "'tnum'"),
        maxLines = maxLines, overflow = TextOverflow.Ellipsis)
}
