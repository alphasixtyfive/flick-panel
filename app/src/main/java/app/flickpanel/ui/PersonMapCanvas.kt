package app.flickpanel.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlin.math.abs
import kotlinx.coroutines.delay

// Reverse the lightness of the street artwork while keeping parks green and water blue.
// Apply only at draw time so theme changes share the same cached tiles and marker colours.
private val nightMap = ColorFilter.colorMatrix(ColorMatrix(floatArrayOf(
     .588f, -.597f, -.851f, 0f, 229f,
    -.362f,  .353f, -.851f, 0f, 243f,
    -.362f, -.597f,  .099f, 0f, 253f,
    0f, 0f, 0f, 1f, 0f,
)))

@Composable
internal fun PersonMapCanvas(
    source: MapTiles, pin: MapViewport, accuracy: Double?, camera: State<MapViewport>,
    animating: Boolean,
    doubleTap: (Offset) -> Unit,
    transform: (Offset, Offset, Float) -> Unit,
) {
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val density = LocalDensity.current.density
    val tileFilter = if (MaterialTheme.colorScheme.surface.luminance() < .179f) nightMap else null
    var bounds by remember { mutableStateOf(IntSize.Zero) }
    // Read the animated position only from the draw phase. Network effects and
    // accessibility state change at the start and end of the motion.
    val settled = if (animating) null else camera.value
    val tiles = remember(bounds, settled, density) { settled?.visibleTiles(bounds, density).orEmpty() }
    val ids = remember(tiles, bounds) {
        // Start the limited network slots near the middle of the map.
        tiles.sortedBy {
            abs(it.left * 2 + it.width - bounds.width) + abs(it.top * 2 + it.height - bounds.height)
        }.mapTo(linkedSetOf()) { it.id }
    }
    val images = remember(source) { mutableStateMapOf<TileId, ImageBitmap?>() }
    val loading = ids.isEmpty() || ids.any { !images.containsKey(it) }
    val failed = ids.any { images.containsKey(it) && images[it] == null }
    val loaded = images.filterValues { it != null }.keys
    val moving = if (animating) loaded.groupBy { it.zoom } else null
    val grid = if (settled != null && (loading || failed)) {
        settled.fallbackTiles(bounds, density, loaded) + tiles
    } else tiles
    val visible = if (animating) loaded.isNotEmpty() else grid.any { it.id in loaded }
    // Keep recently seen edges for the return trip. At most 8 MiB of 256 px
    // ARGB tiles beyond the viewport, discarded when the map closes.
    val recent = remember(source) { linkedSetOf<TileId>() }
    if (!animating) LaunchedEffect(source, ids) {
        recent.removeAll(ids)
        for ((id, image) in images) if (id !in ids && image != null) recent.add(id)
        while (recent.size > 32) recent.remove(recent.first())
        images.keys.toList().filter { it !in ids && it !in recent }.forEach(images::remove)
    }
    // The intermediate animation frames and pinches only scale existing imagery.
    // Panning keeps requests for tiles that are still in view.
    if (settled != null) for (id in ids) key(id) {
        if (!images.containsKey(id)) LaunchedEffect(source, lifecycle, id, settled.zoom) {
            lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                delay(90)
                images[id] = source.load(id)
            }
        }
    }

    val latestDoubleTap by rememberUpdatedState(doubleTap)
    val latestTransform by rememberUpdatedState(transform)
    Box(Modifier.fillMaxSize().onSizeChanged { bounds = it }, contentAlignment = Alignment.Center) {
        Canvas(Modifier.fillMaxSize()
            .semantics {
                contentDescription = "Map showing the person's location"
                stateDescription = when {
                    animating || (loading && visible) -> "Updating map"
                    loading -> "Loading map"
                    failed -> "Map incomplete"
                    else -> "Map loaded"
                }
            }
            .pointerInput(density) {
                detectTapGestures(onDoubleTap = { point ->
                    val middle = Offset(size.width / 2f, size.height / 2f)
                    latestDoubleTap(point - middle)
                })
            }
            .pointerInput(density) {
                detectTransformGestures { focus, pan, zoom, _ ->
                    val middle = Offset(size.width / 2f, size.height / 2f)
                    latestTransform(focus - middle, pan, zoom)
                }
            }) {
            val view = camera.value
            val frame = if (moving != null) view.animationTiles(bounds, density, moving) else grid
            for (tile in frame) {
                val image = images[tile.id] ?: continue
                drawImage(image, dstOffset = IntOffset(tile.left, tile.top),
                    dstSize = IntSize(tile.width, tile.height), colorFilter = tileFilter)
            }
            if (!visible) return@Canvas
            val marker = view.screenPoint(pin, center, density)
            val blue = Color(0xff0969cd)
            val radius = ((accuracy ?: 0.0) / view.metresPerDp * density).toFloat()
                .coerceAtMost(maxOf(size.width, size.height) * 1.25f)
            if (radius > 12.dp.toPx()) {
                drawCircle(blue.copy(alpha = .14f), radius, marker)
                drawCircle(blue.copy(alpha = .6f), radius, marker, style = Stroke(1.dp.toPx()))
            }
            drawCircle(blue.copy(alpha = .18f), 24.dp.toPx(), marker)
            drawCircle(Color(0x66121a21), 14.dp.toPx(), marker)
            drawCircle(Color.White, 12.dp.toPx(), marker)
            drawCircle(blue, 9.dp.toPx(), marker)
        }
        if (loading && !visible) CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
        if (!animating && !loading && failed) {
            Button(
                onClick = { ids.filter { images[it] == null }.forEach(images::remove) },
                modifier = if (!visible) Modifier else Modifier.align(Alignment.BottomCenter).padding(bottom = 90.dp),
            ) { Text("Retry map") }
        }
    }
}
