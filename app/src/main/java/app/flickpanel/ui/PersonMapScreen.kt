package app.flickpanel.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.MyLocation
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import app.flickpanel.ha.PersonLocation

internal const val mapCredit = "© OpenStreetMap contributors"
internal const val mapCopyright = "https://www.openstreetmap.org/copyright"

@Composable
internal fun PersonMapScreen(
    title: String, location: PersonLocation?, close: () -> Unit, status: String? = null,
    source: MapTiles = OsmTiles.get(LocalContext.current.cacheDir),
    reduceMotion: Boolean = false,
) {
    BoxWithConstraints(
        Modifier.fillMaxSize().clipToBounds().background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center,
    ) {
        if (location == null) EmptyState("Location unavailable", null)
        else InteractivePersonMap(source, location, reduceMotion)
        val inset = if (maxHeight < 480.dp || maxWidth < 600.dp) 16.dp else 24.dp
        val statusWidth = minOf(144.dp, maxWidth / 3)
        Row(
            Modifier.align(Alignment.TopCenter).fillMaxWidth().background(viewerHeaderShade)
                .windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal))
                .padding(start = inset, top = if (maxHeight < 300.dp) 12.dp else inset, end = inset, bottom = 36.dp),
            horizontalArrangement = Arrangement.spacedBy(16.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(title, Modifier.weight(1f).semantics { heading() }, color = Color.White,
                style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (status != null) {
                Text(status, Modifier.widthIn(max = statusWidth), color = Color.White,
                    style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            ViewerIconButton(Icons.Rounded.Close, "Close map", close, Modifier.size(48.dp))
        }
    }
}

private data class ZoomTarget(val level: Double, val anchor: Offset, val origin: MapViewport)

@Composable
private fun InteractivePersonMap(source: MapTiles, location: PersonLocation, reduceMotion: Boolean) {
    val density = LocalDensity.current.density
    val pin = MapViewport.opening(location)
    val camera = remember { mutableStateOf(pin) }
    var viewport by camera
    var following by remember { mutableStateOf(true) }
    var target by remember { mutableStateOf<ZoomTarget?>(null) }
    val requested = target?.level ?: viewport.zoom

    fun zoomBy(step: Int, anchor: Offset = Offset.Zero) {
        val from = target?.level ?: viewport.zoom
        val level = (from + step).coerceIn(minMapZoom, maxMapZoom)
        if (level != from) target = ZoomTarget(level, anchor, viewport)
    }

    LaunchedEffect(pin) {
        if (following) viewport = pin.copy(zoom = viewport.zoom)
    }
    LaunchedEffect(target, density, reduceMotion) {
        val goal = target ?: return@LaunchedEffect
        val start = viewport.zoom
        if (!reduceMotion) {
            animate(0f, 1f, animationSpec = tween(210)) { fraction, _ ->
                if (target == goal) {
                    viewport = viewport.zoomTo(start + (goal.level - start) * fraction, goal.anchor, density)
                }
            }
        }
        if (target == goal) {
            viewport = viewport.zoomTo(goal.level, goal.anchor, density)
            target = null
        }
    }
    PersonMapCanvas(
        source, pin, location.accuracyMetres, camera, animating = target != null,
        doubleTap = { anchor ->
            following = false
            zoomBy(1, anchor)
        },
        transform = { anchor, pan, factor ->
            // Use the last input even when several events arrive before the next draw.
            target = null
            following = false
            viewport = viewport.transform(Offset.Zero, anchor, pan, factor, density)
        },
    )
    // Keep layout and button state out of the frame loop. Update the scale once the view settles.
    MapOverlay(mapScale((target?.origin ?: viewport).metresPerDp)) {
        ViewerIconButton(Icons.Rounded.Add, "Zoom in", enabled = requested < maxMapZoom,
            onClick = { zoomBy(1) })
        ViewerIconButton(Icons.Rounded.Remove, "Zoom out", enabled = requested > minMapZoom,
            onClick = { zoomBy(-1) })
        ViewerIconButton(Icons.Rounded.MyLocation, "Centre on person",
            modifier = Modifier.semantics { stateDescription = if (following) "Following" else "Free pan" },
            selected = following, onClick = {
                target = null
                following = true
                viewport = pin
            })
    }
}

@Composable
private fun MapOverlay(scale: MapScale, tools: @Composable () -> Unit) {
    val openLink = rememberOpenWebLink()
    BoxWithConstraints(Modifier.fillMaxSize().safeDrawingPadding()) {
        val short = maxHeight < 340.dp
        val inset = if (short || maxWidth < mediumWindowWidthDp.dp) 16.dp else 24.dp
        val toolbar = Modifier.align(Alignment.BottomEnd).padding(inset)
        if (short && maxWidth >= 360.dp) {
            Row(toolbar, horizontalArrangement = Arrangement.spacedBy(6.dp)) { tools() }
        } else {
            Column(toolbar, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                tools()
            }
        }
        val reserved = if (short && maxWidth >= 360.dp) 168.dp else 60.dp
        Surface(
            Modifier.align(Alignment.BottomStart).padding(inset)
                .widthIn(max = minOf(390.dp, (maxWidth - inset * 2 - reserved).coerceAtLeast(0.dp)))
                .heightIn(min = 48.dp)
                .clickable(onClickLabel = "Map data credits") { openLink(mapCopyright) },
            shape = panelCardShape,
            color = viewerSurface,
            contentColor = Color.White,
        ) {
            Row(Modifier.padding(horizontal = 14.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (this@BoxWithConstraints.maxWidth >= 560.dp) ScaleBar(scale)
                Text(mapCredit, style = MaterialTheme.typography.labelSmall, color = Color(0xffe8eff5))
            }
        }
    }
}

@Composable
private fun ScaleBar(scale: MapScale) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(mapDistance(scale.distanceMetres.toDouble()), style = MaterialTheme.typography.labelMedium)
        Canvas(Modifier.width(scale.widthDp.dp).height(6.dp)) {
            val stroke = 2.dp.toPx()
            val end = size.width - stroke / 2
            val y = size.height - stroke / 2
            drawLine(Color.White, Offset(0f, y), Offset(size.width, y), stroke)
            for (x in listOf(stroke / 2, end)) drawLine(Color.White, Offset(x, 0f), Offset(x, size.height), stroke)
        }
    }
}
