package app.flickpanel.ui

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import app.flickpanel.ha.PersonLocation
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.asinh
import kotlin.math.ceil
import kotlin.math.cosh
import kotlin.math.floor
import kotlin.math.ln
import kotlin.math.log2
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.tan

internal const val minMapZoom = 2.0
internal const val maxMapZoom = 19.0
private const val mapCircumference = 40_075_016.686
private const val mercatorLimit = 85.05112878

internal data class TileId(val zoom: Int, val x: Int, val y: Int)
internal data class VisibleTile(val id: TileId, val left: Int, val top: Int, val width: Int, val height: Int)

// Normalized Web Mercator. Keep precision until the last conversion to screen pixels.
internal data class MapViewport(val x: Double, val y: Double, val zoom: Double) {
    override fun toString() = "MapViewport"

    private val worldDp get() = 256.0 * 2.0.pow(zoom)
    val metresPerDp get() = mapCircumference / cosh(PI * (1 - 2 * y)) / worldDp

    fun screenPoint(point: MapViewport, centre: Offset, density: Float): Offset {
        val dx = point.x - x
        val size = worldDp * density
        return centre + Offset(((dx - floor(dx + .5)) * size).toFloat(), ((point.y - y) * size).toFloat())
    }

    fun transform(centre: Offset, focus: Offset, pan: Offset, factor: Float, density: Float): MapViewport {
        if (!factor.isFinite() || factor <= 0f) return this
        return zoomTo(zoom + log2(factor.toDouble()), focus - centre, density, pan)
    }

    // The anchor is relative to the middle of the screen, in pixels.
    fun zoomTo(target: Double, point: Offset, density: Float, pan: Offset = Offset.Zero): MapViewport {
        val next = target.coerceIn(minMapZoom, maxMapZoom)
        val before = worldDp * density
        val after = 256.0 * 2.0.pow(next) * density
        val nx = x + point.x / before - (point.x + pan.x) / after
        val ny = y + point.y / before - (point.y + pan.y) / after
        return MapViewport(nx - floor(nx), ny.coerceIn(0.0, 1.0), next)
    }

    fun visibleTiles(size: IntSize, density: Float) = tilesAt(size, density, zoom.roundToInt())

    // Only reproject pictures we already have. Never enumerate or request a whole
    // higher resolution grid when a user zooms out several steps in one gesture.
    fun fallbackTiles(size: IntSize, density: Float, loaded: Collection<TileId>): List<VisibleTile> {
        val level = zoom.roundToInt()
        return loaded.filter { it.zoom != level && abs(it.zoom - level) <= 5 }
            .groupBy { it.zoom }.entries.sortedByDescending { abs(it.key - zoom) }
            .flatMap { (old, ids) -> tilesAt(size, density, old, ids) }
    }

    // During a zoom the renderer can use a single complete level. Drawing every
    // cached level over the same pixels is especially expensive on a wall tablet.
    fun animationTiles(
        size: IntSize, density: Float, cached: Map<Int, List<TileId>>,
    ): List<VisibleTile> {
        val levels = cached.keys.filter { abs(it - zoom) <= 5 }.sortedBy { abs(it - zoom) }
        val partial = mutableListOf<List<VisibleTile>>()
        for (level in levels) {
            val tiles = tilesAt(size, density, level, cached.getValue(level))
            val area = tiles.sumOf {
                val width = minOf(it.left + it.width, size.width) - maxOf(it.left, 0)
                val height = minOf(it.top + it.height, size.height) - maxOf(it.top, 0)
                width * height
            }
            if (area == size.width * size.height) return tiles
            partial.add(tiles)
        }
        return partial.asReversed().flatten()
    }

    private fun tilesAt(
        size: IntSize, density: Float, level: Int, cached: List<TileId>? = null,
    ): List<VisibleTile> {
        if (size.width <= 0 || size.height <= 0) return emptyList()
        val count = 1 shl level
        val edge = worldDp * density / count
        val left = x * count - size.width / (2 * edge)
        val top = y * count - size.height / (2 * edge)
        val columns = floor(left).toInt() until ceil(left + size.width / edge).toInt()
        val rows = floor(top).toInt().coerceAtLeast(0) until ceil(top + size.height / edge).toInt().coerceAtMost(count)
        val result = mutableListOf<VisibleTile>()
        fun place(column: Int, row: Int) {
            val x0 = ((column - left) * edge).roundToInt()
            val x1 = ((column + 1 - left) * edge).roundToInt()
            val y0 = ((row - top) * edge).roundToInt()
            val y1 = ((row + 1 - top) * edge).roundToInt()
            if (x1 <= 0 || y1 <= 0 || x0 >= size.width || y0 >= size.height) return
            val id = TileId(level, Math.floorMod(column, count), row)
            result.add(VisibleTile(id, x0, y0, x1 - x0, y1 - y0))
        }
        if (cached == null) {
            for (row in rows) for (column in columns) place(column, row)
        } else {
            for (id in cached) {
                if (id.y !in rows) continue
                val first = columns.first + Math.floorMod(id.x - columns.first, count)
                for (column in first..columns.last step count) place(column, id.y)
            }
        }
        return result
    }

    companion object {
        fun at(latitude: Double, longitude: Double, zoom: Double): MapViewport {
            val radians = Math.toRadians(latitude.coerceIn(-mercatorLimit, mercatorLimit))
            val y = ((1.0 - asinh(tan(radians)) / PI) / 2).coerceIn(0.0, 1.0)
            return MapViewport(((longitude + 180) / 360) % 1, y, zoom.coerceIn(minMapZoom, maxMapZoom))
        }

        fun opening(location: PersonLocation): MapViewport {
            val initial = at(location.latitude, location.longitude, 16.0)
            val accuracy = location.accuracyMetres ?: return initial
            val adjust = floor(ln(initial.metresPerDp * 140 / accuracy) / ln(2.0))
            return initial.copy(zoom = (initial.zoom + adjust).coerceIn(minMapZoom, initial.zoom))
        }
    }
}

internal data class MapScale(val widthDp: Float, val distanceMetres: Int)

internal fun mapScale(metresPerDp: Double): MapScale {
    val limit = 112 * metresPerDp
    val base = 10.0.pow(floor(log10(limit)))
    val distance = when {
        5 * base <= limit -> 5 * base
        2 * base <= limit -> 2 * base
        else -> base
    }
    return MapScale((distance / metresPerDp).toFloat(), distance.roundToInt())
}

internal fun mapDistance(metres: Double): String {
    val rounded = metres.roundToInt().coerceAtLeast(1)
    return if (rounded < 1000) "$rounded m" else "${formatNumber(rounded / 1000.0, 1)} km"
}
