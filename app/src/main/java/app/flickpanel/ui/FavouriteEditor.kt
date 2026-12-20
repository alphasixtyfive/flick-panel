package app.flickpanel.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloseFullscreen
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.OpenInFull
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.flickpanel.PanelUi
import app.flickpanel.config.PanelConfig
import app.flickpanel.config.TileKind
import app.flickpanel.config.TileSpec

internal fun PanelConfig.moveFavourite(id: String, delta: Int): PanelConfig {
    if (delta != 1 && delta != -1) return this
    val from = favourites.indexOfFirst { it.entity == id && it.showOnHome }
    if (from < 0) return this
    val group = favourites[from].kind.homeGroup
    var to = from + delta
    while (to in favourites.indices) {
        val other = favourites[to]
        if (other.showOnHome && other.kind.homeGroup == group) {
            return copy(favourites = favourites.toMutableList().apply { java.util.Collections.swap(this, from, to) })
        }
        to += delta
    }
    return this
}

internal fun PanelConfig.resizeFavourite(id: String): PanelConfig {
    val index = favourites.indexOfFirst { it.entity == id && it.kind.resizable && it.showOnHome }
    if (index < 0) return this
    val tile = favourites[index]
    return copy(favourites = favourites.toMutableList().apply { this[index] = tile.copy(wideOnTablet = !tile.wideOnTablet) })
}

internal fun PanelConfig.undoRemoval(index: Int, tile: TileSpec): PanelConfig? {
    if (tile.kind == TileKind.VACUUM && vacuumTile != null) return null
    if (favourites.any { it.entity == tile.entity }) return null
    return copy(favourites = favourites.toMutableList().apply { add(index.coerceIn(0, size), tile) })
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun FavouriteEditor(
    draft: PanelConfig, state: PanelUi, add: () -> Unit, preview: () -> Unit, edit: (TileSpec) -> Unit,
    resize: (TileSpec) -> Unit, remove: (TileSpec) -> Unit, move: (String, Int) -> Unit, undo: (() -> Unit)?,
) {
    val groups = remember(draft.favourites) {
        draft.favourites.filter { it.showOnHome }.groupBy { it.kind.homeGroup }.toSortedMap()
    }
    Column(Modifier.fillMaxSize().padding(horizontal = setupPadding)) {
        FlowRow(Modifier.fillMaxWidth().padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilledTonalButton(onClick = add, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Rounded.Add, null, Modifier.padding(end = 7.dp))
                Text("Add tile")
            }
            TextButton(onClick = preview, enabled = groups.isNotEmpty(), modifier = Modifier.heightIn(min = 48.dp)) { Text("Preview layout") }
            if (undo != null) TextButton(onClick = undo) { Text("Undo removal") }
        }
        if (groups.isEmpty()) {
            Text("Add something you use on this panel.", Modifier.padding(top = 12.dp),
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val scale = LocalDensity.current.fontScale.coerceAtLeast(1f)
            val showMoves = maxWidth >= 440.dp * scale
            val showSize = maxWidth >= 304.dp * scale
            LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 14.dp)) {
                for ((group, tiles) in groups) {
                    item(key = "group:${group.name}") {
                        Text(group.label, Modifier.padding(start = 16.dp, top = 12.dp, bottom = 6.dp).semantics { heading() },
                            style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
                    }
                    itemsIndexed(tiles, key = { _, tile -> tile.entity }) { index, tile ->
                        FavouriteRow(
                            tile, state.label(tile), before = index > 0, after = index < tiles.lastIndex,
                            showMoves = showMoves, showSize = showSize,
                            modifier = if (draft.reduceMotion) Modifier else Modifier.animateItem(),
                            edit = { edit(tile) }, resize = { resize(tile) }, remove = { remove(tile) },
                            move = { move(tile.entity, it) },
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun FavouriteRow(
    tile: TileSpec, label: String, before: Boolean, after: Boolean, showMoves: Boolean, showSize: Boolean,
    modifier: Modifier, edit: () -> Unit, resize: () -> Unit, remove: () -> Unit, move: (Int) -> Unit,
) {
    val top = if (before) 4.dp else 20.dp
    val bottom = if (after) 4.dp else 20.dp
    val shape = remember(top, bottom) { RoundedCornerShape(top, top, bottom, bottom) }
    Surface(modifier.fillMaxWidth().padding(bottom = 2.dp), shape = shape,
        color = MaterialTheme.colorScheme.surfaceContainerLow) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (before || after) ReorderGrip(label, before, after, move) else Spacer(Modifier.width(8.dp))
            Column(Modifier.weight(1f).heightIn(min = 60.dp).clip(MaterialTheme.shapes.medium)
                .clickable(role = Role.Button, onClickLabel = "Edit $label", onClick = edit)
                .padding(8.dp), verticalArrangement = Arrangement.Center) {
                Text(label, style = MaterialTheme.typography.bodyLarge, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val detail = when {
                    tile.requiresAppPin -> "App (PIN required)"
                    tile.wideOnTablet -> "${tile.kind.label} (Wide)"
                    else -> tile.kind.label
                }
                Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
            if (showMoves && (before || after)) {
                IconButton(onClick = { move(-1) }, enabled = before) { Icon(Icons.Rounded.KeyboardArrowUp, "Move $label up") }
                IconButton(onClick = { move(1) }, enabled = after) { Icon(Icons.Rounded.KeyboardArrowDown, "Move $label down") }
            }
            if (showSize && tile.kind.resizable) {
                IconButton(onClick = resize) {
                    if (tile.wideOnTablet) Icon(Icons.Rounded.CloseFullscreen, "Make $label standard")
                    else Icon(Icons.Rounded.OpenInFull, "Make $label wide")
                }
            }
            TileOptions(label, tile, edit, resize.takeUnless { showSize }, remove)
        }
    }
}

@Composable
private fun TileOptions(label: String, tile: TileSpec, edit: () -> Unit, resize: (() -> Unit)?, remove: () -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        IconButton(onClick = { expanded = true }) { Icon(Icons.Rounded.MoreVert, "Options for $label") }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            DropdownMenuItem(text = { Text("Edit tile") }, onClick = { expanded = false; edit() })
            if (tile.kind.resizable && resize != null) {
                DropdownMenuItem(
                    text = { Text(if (tile.wideOnTablet) "Make standard" else "Make wide") },
                    onClick = { expanded = false; resize() },
                )
            }
            DropdownMenuItem(text = { Text("Remove tile", color = MaterialTheme.colorScheme.error) },
                onClick = { expanded = false; remove() })
        }
    }
}
