package app.flickpanel.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.dp
import app.flickpanel.PanelUi
import app.flickpanel.PanelViewModel
import app.flickpanel.config.TileKind
import app.flickpanel.config.TileSpec
import app.flickpanel.ha.Area
import app.flickpanel.ha.Link
import app.flickpanel.tileName

internal val tileGap = 14.dp
internal val personTileHeight = 86.dp
internal val homeAgendaHeight = 172.dp
private val cellHeight = 132.dp
private val compactCellHeight = 110.dp
private val shortcutHeight = 64.dp

@Composable
private fun LayoutPreviewTile(tile: TileSpec, state: PanelUi, label: String, modifier: Modifier, compact: Boolean) {
    val entity = state.entity(tile.entity)?.takeIf { state.link == Link.ONLINE }
    val colors = MaterialTheme.colorScheme
    val domain = tile.entity.substringBefore('.')
    val customIcon = tile.icon?.symbol
    val appearance = when (tile.kind) {
        TileKind.TOGGLE, TileKind.SLIDER, TileKind.FAN ->
            powerAppearance(domain, entity?.state == "on", entity?.available == true, customIcon)
        TileKind.COVER -> if (entity?.isGate == true) gateAppearance(entity, null, customIcon) else null
        else -> null
    }
    val active = appearance?.accent != null && entity?.state in setOf("on", "open")
    val surface = tileContainerColour(tile.accent ?: appearance?.accent, active)
    val statusColor = controlStateColour(appearance?.accent, surface)
    val icon = appearance?.icon ?: customIcon ?: entityIcon(domain)
    val detail = when (tile.kind) {
        TileKind.COVER -> entity?.coverStatus()
        TileKind.SLIDER -> entity?.brightness?.let { "$it%" }
        TileKind.TOGGLE, TileKind.FAN, TileKind.VALUE, TileKind.PERCENTAGE, TileKind.TREND, TileKind.WEATHER ->
            displayValue(entity).takeIf { entity?.available == true }
        else -> null
    }
    Surface(modifier, shape = panelCardShape, color = surface) {
        ControlTileContent(label, compact, badge = {
            TileIconBadge(icon, surface, if (appearance != null) statusColor else tileAccentColour(tile.accent, surface, colors.primary))
        }) {
            TileStatus(detail ?: tile.kind.label, maxLines = 1, color = statusColor)
        }
    }
}

internal fun LazyListScope.tileRows(
    rows: List<List<TileSpec>>, state: PanelUi, model: PanelViewModel,
    columns: Int, compact: Boolean, resizeTiles: Boolean, keyPrefix: String = "tile:", shortcutRow: Boolean = false,
    homeAgenda: Boolean = false, room: Area? = null,
) {
    items(rows, key = { keyPrefix + it.first().entity }, contentType = { "tiles" }) { row ->
        TileRow(row, state, model, columns, compact, resizeTiles, shortcutRow = shortcutRow, homeAgenda = homeAgenda,
            room = room)
    }
}

@Composable
internal fun TileRow(
    row: List<TileSpec>, state: PanelUi, model: PanelViewModel, columns: Int, compact: Boolean, resizeTiles: Boolean,
    modifier: Modifier = Modifier,
    shortcutRow: Boolean = false, homeAgenda: Boolean = false, room: Area? = null, compactControls: Boolean = false,
    previewEdit: ((TileSpec) -> Unit)? = null,
) {
    Layout(modifier = modifier.fillMaxWidth(), content = {
        for (tile in row) key(tile.entity) {
            val minimum = when (tile.kind) {
                TileKind.ACTION -> 68.dp
                TileKind.TOGGLE, TileKind.SLIDER, TileKind.FAN, TileKind.MEDIA -> 80.dp
                TileKind.APP -> if (compact) shortcutHeight else 76.dp
                TileKind.TREND -> if (shortcutRow) shortcutHeight else if (compact) compactCellHeight else cellHeight
                TileKind.CAMERA -> 142.dp
                TileKind.PERSON -> personTileHeight
                TileKind.IMAGE -> if (compact && tile.wideOnTablet) 190.dp else 144.dp
                TileKind.TASKS, TileKind.CALENDAR -> when {
                    homeAgenda -> homeAgendaHeight
                    compact -> 126.dp
                    else -> 144.dp
                }
                else -> if (compact) compactCellHeight else cellHeight
            }
            val label = tile.label ?: state.entityName(tile.entity).let { room?.tileName(it) ?: it }
            val cell = Modifier.heightIn(min = minimum)
            if (previewEdit != null) {
                Box(cell) {
                    val face = Modifier.fillMaxSize().clearAndSetSemantics {}
                    when (tile.kind) {
                        TileKind.CAMERA -> CameraTile(tile, state, model, face, preview = true)
                        TileKind.APP -> AppTile(tile, face) { previewEdit(tile) }
                        TileKind.ACTION -> ActionTile(tile.copy(confirmAction = false), label,
                            tile.statusEntity?.let(state.entities::get), null, true, face) { previewEdit(tile) }
                        else -> LayoutPreviewTile(tile, state, label, face, compactControls)
                    }
                    Box(Modifier.matchParentSize().clip(panelCardShape)
                        .clickable(role = Role.Button, onClickLabel = "Edit $label") { previewEdit(tile) }
                        .semantics { contentDescription = label })
                }
            } else {
                PanelTile(tile, state, model, cell,
                    label = label, compactHistory = shortcutRow && tile.kind == TileKind.TREND,
                    expandedAgenda = homeAgenda, compactControls = compactControls)
            }
        }
    }) { children, constraints ->
        val width = constraints.maxWidth
        val gap = tileGap.roundToPx().coerceAtMost(width / columns)
        val cells = width - gap * (columns - 1)
        var column = 0
        val slots = row.map { tile ->
            val start = cells * column / columns + gap * column
            column += tileSpan(tile, columns, compact, resizeTiles)
            val end = cells * column / columns + gap * (column - 1)
            start to (end - start)
        }
        val height = if (constraints.hasFixedHeight) constraints.maxHeight else
            constraints.constrainHeight(children.indices.maxOf { children[it].minIntrinsicHeight(slots[it].second) })
        val measured = children.mapIndexed { index, child -> child.measure(Constraints.fixed(slots[index].second, height)) }
        layout(width, height) {
            measured.forEachIndexed { index, child -> child.placeRelative(slots[index].first, 0) }
        }
    }
}
