package app.flickpanel

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.unit.IntSize
import app.flickpanel.ui.MapViewport
import app.flickpanel.ui.TileId
import app.flickpanel.ui.mapScale
import app.flickpanel.ui.maxMapZoom
import app.flickpanel.ui.minMapZoom
import app.flickpanel.ui.osmRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class MapViewportTest {
    @Test fun requestsContainOnlyTileCoordinatesAndIdentifyTheApp() {
        val request = osmRequest(TileId(16, 1234, 2345))
        assertEquals("https://tile.openstreetmap.org/16/1234/2345.png", request.url.toString())
        assertTrue(request.header("User-Agent")!!.startsWith("FlickPanel/"))
        assertNull(request.header("Authorization"))
        assertNull(request.header("Referer"))
        assertNull(request.header("Cache-Control"))
        assertThrows(IllegalArgumentException::class.java) { osmRequest(TileId(2, 4, -1)) }
    }

    @Test fun requestsOnlyIntersectingTilesAndWrapsAtTheDateLine() {
        val half = IntSize(512, 512)
        val grid = MapViewport.at(0.0, 0.0, 2.0).visibleTiles(half, 1f)
        assertEquals(listOf(TileId(2,1,1), TileId(2,2,1), TileId(2,1,2), TileId(2,2,2)), grid.map { it.id })
        val wrapped = MapViewport.at(0.0, 180.0, 2.0).visibleTiles(half, 1f)
        assertEquals(setOf(0, 3), wrapped.map { it.id.x }.toSet())
        assertTrue(MapViewport.at(0.0, 0.0, 16.0).visibleTiles(IntSize.Zero, 1f).isEmpty())
    }

    @Test fun allTilesAreValidAndHaveNoHorizontalGapsAtFractionalZoom() {
        for (latitude in listOf(-90.0, 43.2, 51.5, 90.0)) {
            val view = MapViewport.at(latitude, 179.999, 15.6)
            val tiles = view.visibleTiles(IntSize(2000, 1176), 1.5f)
            assertTrue(tiles.size in 1..60)
            for (row in tiles.groupBy { it.id.y }.values) {
                assertTrue(row.all { it.id.y in 0..65535 && it.id.x in 0..65535 })
                assertTrue(row.first().left <= 0)
                assertTrue(row.last().left + row.last().width >= 2000)
                for ((a, b) in row.zipWithNext()) assertEquals(a.left + a.width, b.left)
            }
        }
    }

    @Test fun pinchKeepsTheLocationUnderTheFingersStable() {
        val view = MapViewport.at(51.508, -.128, 16.0)
        val anchor = MapViewport.at(51.509, -.129, 16.0)
        val centre = Offset(600f, 400f)
        val focus = view.screenPoint(anchor, centre, 1.5f)
        val pan = Offset(60f, -40f)
        val after = view.transform(centre, focus, pan, 2f, 1.5f)
        val target = after.screenPoint(anchor, centre, 1.5f)
        assertEquals(focus.x + pan.x, target.x, .01f)
        assertEquals(focus.y + pan.y, target.y, .01f)
        assertEquals(17.0, after.zoom, .001)
    }

    @Test fun everyStepOfDoubleTapZoomKeepsTheAnchorAcrossTheDateLine() {
        var view = MapViewport.at(0.0, 179.999, 16.0)
        val pin = MapViewport.at(.001, -179.999, 16.0)
        val centre = Offset(612f, 403f)
        val focus = view.screenPoint(pin, centre, 1.5f)
        for (step in 1..30) {
            view = view.zoomTo(16 + step / 10.0, focus - centre, 1.5f)
            val marker = view.screenPoint(pin, centre, 1.5f)
            assertEquals(focus.x, marker.x, .01f)
            assertEquals(focus.y, marker.y, .01f)
        }
        assertEquals(maxMapZoom, view.zoom, 0.0)
        assertEquals(view, view.transform(centre, focus, Offset.Zero, Float.NaN, 1.5f))
    }

    @Test fun zoomInKeepsOnlyExistingTilesAndAlignsThemWithNewStreets() {
        val size = IntSize(512, 512)
        val view = MapViewport.at(0.0, 180.0, 15.0)
        val loaded = view.visibleTiles(size, 1f).map { it.id }
        val zoomed = view.copy(zoom = 16.0)
        val old = zoomed.fallbackTiles(size, 1f, loaded)
        assertEquals(4, old.size)
        assertEquals(loaded.toSet(), old.map { it.id }.toSet())
        assertTrue(old.all { it.width == 512 && it.height == 512 })
        for (child in zoomed.visibleTiles(size, 1f)) {
            val parent = old.single { it.id.x == child.id.x / 2 && it.id.y == child.id.y / 2 }
            assertEquals(parent.left + (child.id.x % 2) * child.width, child.left)
            assertEquals(parent.top + (child.id.y % 2) * child.height, child.top)
        }
        assertTrue(view.fallbackTiles(size, 1f, loaded).isEmpty())
        assertTrue(zoomed.copy(x = .5).fallbackTiles(size, 1f, loaded).isEmpty())
    }

    @Test fun animationDrawsOnlyOneCompleteGridAndKeepsPartialEdgesIfNeeded() {
        val size = IntSize(1080, 800)
        val view = MapViewport.at(51.508, -.128, 16.0)
        val coarse = view.visibleTiles(size, 1.5f).map { it.id }
        val close = view.copy(zoom = 17.0).visibleTiles(size, 1.5f).map { it.id }
        val both = (coarse + close).groupBy { it.zoom }
        val wide = view.copy(zoom = 16.1).animationTiles(size, 1.5f, both)
        assertEquals(setOf(16), wide.map { it.id.zoom }.toSet())
        val near = view.copy(zoom = 17.1).animationTiles(size, 1.5f, both)
        assertEquals(setOf(17), near.map { it.id.zoom }.toSet())
        val partial = listOf(coarse.first(), close.last()).groupBy { it.zoom }
        assertEquals(2, view.animationTiles(size, 1.5f, partial).size)
        assertTrue(view.animationTiles(size, 1.5f, emptyMap()).isEmpty())
    }

    @Test fun zoomOutDrawsOnlyCachedDetailWithTheNearestLevelLast() {
        val size = IntSize(512, 512)
        val view = MapViewport.at(0.0, 0.0, 15.0)
        val first = view.visibleTiles(size, 1f).first().id
        val second = view.copy(zoom = 16.0).visibleTiles(size, 1f).first().id
        val old = view.copy(zoom = 14.0).fallbackTiles(size, 1f, listOf(first, second))
        assertEquals(listOf(second, first), old.map { it.id })
        assertEquals(listOf(64, 128), old.map { it.width })
        assertTrue(old.all { it.left + it.width == 256 && it.top + it.height == 256 })
        assertTrue(view.copy(zoom = minMapZoom).fallbackTiles(size, 1f, listOf(second)).isEmpty())
    }

    @Test fun worldAndCloseZoomAreBoundedAndSmallDragsStillWork() {
        val pin = MapViewport.at(43.2, 27.9, 30.0)
        assertEquals(maxMapZoom, pin.zoom, 0.0)
        assertEquals(minMapZoom, MapViewport.at(90.0, 180.0, -4.0).zoom, 0.0)
        val centre = Offset(800f, 500f)
        var view = pin
        repeat(15) { view = view.transform(centre, centre, Offset(1f, -1f), 1f, 1.5f) }
        val target = view.screenPoint(pin, centre, 1.5f)
        assertEquals(815f, target.x, .01f)
        assertEquals(485f, target.y, .01f)
    }

    @Test fun distanceBarTracksScaleAndLatitude() {
        for (latitude in listOf(0.0, 45.0, 85.0)) for (zoom in listOf(2.0, 15.0, 19.0)) {
            val metres = MapViewport.at(latitude, 0.0, zoom).metresPerDp
            val bar = mapScale(metres)
            assertTrue(bar.widthDp in 40f..112f)
            assertEquals(bar.distanceMetres.toDouble(), bar.widthDp * metres, .5)
        }
    }
}
