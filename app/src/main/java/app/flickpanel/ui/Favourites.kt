package app.flickpanel.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import app.flickpanel.ActiveHomeBadge
import app.flickpanel.PanelUi
import app.flickpanel.PanelViewModel
import app.flickpanel.config.TileKind
import app.flickpanel.config.TileSpec

@Composable
internal fun Favourites(
    tiles: List<TileSpec>, state: PanelUi, model: PanelViewModel, columns: Int, modifier: Modifier,
    alerts: List<ActiveHomeBadge>, previewEdit: ((TileSpec) -> Unit)?,
) {
    Column(modifier.padding(bottom = 12.dp)) {
        if (alerts.isNotEmpty()) HomeWarnings(alerts, Modifier.padding(bottom = tileGap))
        if (tiles.isEmpty() && alerts.isEmpty()) {
            EmptyState("No favourites yet", "Add tiles for the devices you use most.") {
                if (previewEdit == null) TextButton(onClick = model::showUnlock) { Text("Open setup") }
            }
        }
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val density = LocalDensity.current
            val fontScale = density.fontScale
            val height = maxHeight
            val inlineGraph = columns == 4 || height < 300.dp && maxWidth >= 560.dp * fontScale.coerceAtLeast(1f)
            val groups = remember(tiles, columns, inlineGraph) {
                homeTileGroups(tiles, columns, compact = columns == 4, resizeTiles = true, inlineGraph = inlineGraph)
            }
            val covers = remember(columns, tiles) {
                if (columns == 4) tiles.filter { it.kind == TileKind.COVER }.map { it.entity } else emptyList()
            }
            val gates = if (covers.isEmpty()) emptySet() else covers.filterTo(mutableSetOf()) {
                state.catalogue.entity(it)?.isGate == true || state.entities[it]?.isGate == true
            }
            val bands = remember(groups, height, fontScale, gates) {
                homeBands(groups, fontScale, height, gates)
            }
            val scroll = rememberLazyListState()
            val offsets = remember(bands, density) {
                with(density) {
                    val gap = tileGap.roundToPx()
                    IntArray(bands.size + 1).apply {
                        bands.forEachIndexed { index, band ->
                            this[index + 1] = this[index] + band.height.roundToPx() +
                                if (index < bands.lastIndex) gap else 0
                        }
                    }
                }
            }
            val dots by remember(scroll, offsets) {
                derivedStateOf {
                    val offset = offsets.getOrElse(scroll.firstVisibleItemIndex) { 0 } + scroll.firstVisibleItemScrollOffset
                    homeScrollPosition(offsets.last(), scroll.layoutInfo.viewportSize.height, offset)
                }
            }
            LazyColumn(Modifier.fillMaxSize(), state = scroll, verticalArrangement = Arrangement.spacedBy(tileGap)) {
                items(bands, key = { it.lanes.first().first().tiles.first().entity }) { band ->
                    FavouriteBand(band, groups, state, model, previewEdit)
                }
            }
            if (dots.count > 0) {
                FavouritesScrollDots(dots, Modifier.align(Alignment.CenterEnd).offset(x = 10.dp))
            }
        }
    }
}

@Composable
private fun FavouriteBand(
    band: HomeBand, groups: HomeTileGroups, state: PanelUi, model: PanelViewModel, previewEdit: ((TileSpec) -> Unit)?,
) {
    val shortControlHeight = 110.dp * LocalDensity.current.fontScale.coerceAtLeast(1f)
    Row(Modifier.fillMaxWidth().height(band.height), horizontalArrangement = Arrangement.spacedBy(tileGap)) {
        for (lane in band.lanes) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(tileGap)) {
                for (row in lane) {
                    TileRow(row.tiles, state, model, row.columns, groups.compact, groups.resizeTiles,
                        shortcutRow = row.shortcuts, homeAgenda = row.expandedAgenda, modifier = Modifier.height(row.height),
                        compactControls = row.height <= shortControlHeight, previewEdit = previewEdit)
                }
            }
        }
    }
}

@Composable
private fun FavouritesScrollDots(position: HomeScrollPosition, modifier: Modifier) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier,
        verticalArrangement = Arrangement.spacedBy(6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        repeat(position.count) { index ->
            val color = if (index == position.active) colors.primary else colors.onSurfaceVariant.copy(alpha = .55f)
            Box(Modifier.size(5.dp).background(color, CircleShape))
        }
    }
}
