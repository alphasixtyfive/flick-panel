package app.flickpanel

import androidx.compose.ui.unit.dp
import app.flickpanel.config.PanelConfig
import app.flickpanel.config.TileKind
import app.flickpanel.config.TileSpec
import app.flickpanel.ui.HomeScrollPosition
import app.flickpanel.ui.homeBands
import app.flickpanel.ui.homeScrollPosition
import app.flickpanel.ui.homeTileGroups
import app.flickpanel.ui.moveFavourite
import app.flickpanel.ui.resizeFavourite
import app.flickpanel.ui.tileGap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeBoardTest {
    private val tiles = listOf(
        TileSpec("light.wall", TileKind.TOGGLE),
        TileSpec("light.island", TileKind.TOGGLE),
        TileSpec("button.boost", TileKind.ACTION),
        TileSpec("media_player.kitchen", TileKind.MEDIA),
        TileSpec("cover.front", TileKind.COVER),
        TileSpec("cover.back", TileKind.COVER),
        TileSpec("camera.front", TileKind.CAMERA),
        TileSpec("camera.side", TileKind.CAMERA),
        TileSpec("todo.shopping_list", TileKind.TASKS),
        TileSpec("calendar.home", TileKind.CALENDAR),
        TileSpec("sensor.house_power", TileKind.TREND),
    ) + (1..3).map { TileSpec("app:example.shortcut$it", TileKind.APP) } +
        (1..6).map { TileSpec("person.profile_$it", TileKind.PERSON) }

    @Test
    fun landscapeTabletFitsTheKitchenLayoutWithoutScrolling() {
        val groups = homeTileGroups(tiles, 4, compact = true, resizeTiles = true)
        val gates = setOf("cover.front", "cover.back")
        val bands = homeBands(groups, 1f, 620.dp, gateIds = gates)
        assertEquals(4, bands.first().lanes.single().single().tiles.size)
        assertEquals(80.dp, bands.first().height)
        assertEquals(2, bands[1].lanes.size)
        val peopleLane = bands[1].lanes.last()
        assertEquals(gates, peopleLane.first().tiles.map(TileSpec::entity).toSet())
        assertTrue(peopleLane.drop(1).all { it.height < 86.dp })
        val shown = bands.flatMap { it.lanes.flatten().flatMap { row -> row.tiles } }
        assertEquals(tiles.size, shown.size)
        assertEquals(tiles.toSet(), shown.toSet())
        val content = homeBands(groups, 1f, 573.dp, gateIds = gates)
        val height = content.sumOf { it.height.value.toInt() } + (content.size - 1) * tileGap.value.toInt()
        assertEquals(HomeScrollPosition(0, 0), homeScrollPosition(height, 573, 0))
    }

    @Test
    fun shortLandscapeKeepsThePrimaryKitchenControlsAtTheTop() {
        val height = 249.dp
        val groups = homeTileGroups(tiles, 2, compact = false, resizeTiles = true, inlineGraph = true)
        val bands = homeBands(groups, 1f, height)
        assertEquals(tiles.take(4), bands.take(2).flatMap { it.lanes.flatten().flatMap { row -> row.tiles } })
        assertEquals(TileKind.TREND, groups.shortcuts.last().kind)
    }

    @Test
    fun singleCameraOverviewPairsGatesAndKeepsAllOtherFavouritesOnTheTablet() {
        val favourites = tiles.filterNot { it.entity == "camera.side" }
        val groups = homeTileGroups(favourites, 4, compact = true, resizeTiles = true)
        val gates = setOf("cover.front", "cover.back")
        val height = 609.dp
        val bands = homeBands(groups, 1f, height, gateIds = gates)

        assertEquals(favourites.take(4), bands.first().lanes.single().single().tiles)
        assertEquals(80.dp, bands.first().height)
        val (entry, household) = bands[1].lanes
        assertEquals("camera.front", entry.first().tiles.single().entity)
        assertEquals(2, entry.first().columns)
        assertEquals(gates, entry.last().tiles.map(TileSpec::entity).toSet())
        assertEquals(80.dp, entry.last().height)
        assertTrue(household.first().expandedAgenda)
        assertTrue(household.drop(1).all { it.tiles.size == 2 && it.height >= 64.dp })
        val shown = bands.flatMap { it.lanes.flatten().flatMap { row -> row.tiles } }
        assertEquals(favourites.size, shown.size)
        assertEquals(favourites.toSet(), shown.toSet())
    }

    @Test
    fun narrowWindowsAndLargeTextKeepEveryTileInTheScrollSurface() {
        val groups = homeTileGroups(tiles, 2, compact = false, resizeTiles = true, inlineGraph = true)
        val height = 100.dp
        val bands = homeBands(groups, 1f, height)
        assertTrue(bands.first().height <= height)
        val scaled = homeBands(groups, 1.3f, height)
        assertTrue(scaled.first().height > height)
        val shown = scaled.flatMap { it.lanes.flatten().flatMap { row -> row.tiles } }
        assertEquals(tiles.size, shown.size)
        assertEquals(tiles.toSet(), shown.toSet())
    }

    @Test
    fun moveAndResizeKeepOtherSectionsHiddenTilesAndActionSettingsIntact() {
        val light = tiles.first()
        val camera = TileSpec("camera.side", TileKind.CAMERA)
        val hidden = TileSpec("light.hidden", TileKind.TOGGLE, showOnHome = false)
        val boost = TileSpec("input_button.boost", TileKind.ACTION, "Hot Water Boost", "timer.boost", confirmAction = true)
        val draft = PanelConfig(favourites = listOf(light, camera, hidden, boost))
        val moved = draft.moveFavourite(boost.entity, -1)
        assertEquals(listOf(boost, camera, hidden, light), moved.favourites)
        assertEquals(moved, moved.moveFavourite(boost.entity, -1))
        assertEquals(moved, moved.moveFavourite(camera.entity, 1))
        assertEquals(moved, moved.moveFavourite(hidden.entity, 1))
        assertEquals(draft, moved.moveFavourite(boost.entity, 1))
        val resized = moved.resizeFavourite(boost.entity)
        assertEquals(boost.copy(wideOnTablet = true), resized.favourites.first())
        assertEquals(moved, resized.resizeFavourite(boost.entity))
        assertEquals(moved, moved.resizeFavourite(camera.entity))
    }

    @Test
    fun actionRowsStayCompactWithOrWithoutAdditionalControls() {
        val boost = TileSpec("input_button.boost", TileKind.ACTION, "Hot Water Boost")
        val actions = homeTileGroups(listOf(boost), 2, compact = false, resizeTiles = true)
        assertEquals(68.dp, homeBands(actions, 1f, 560.dp).single().height)
        val controls = homeTileGroups(listOf(boost, tiles.first()), 2, compact = false, resizeTiles = true)
        assertEquals(80.dp, homeBands(controls, 1f, 560.dp).single().height)
        assertEquals(120.dp, homeBands(controls, 1.5f, 560.dp).single().height)
    }

    @Test
    fun scrollDotsAppearOnlyOnOverflowAndTrackTheMeasuredViewport() {
        assertEquals(HomeScrollPosition(0, 0), homeScrollPosition(500, 0, 0))
        assertEquals(HomeScrollPosition(0, 0), homeScrollPosition(500, 500, 0))
        assertEquals(HomeScrollPosition(2, 0), homeScrollPosition(501, 500, 0))
        assertEquals(HomeScrollPosition(2, 1), homeScrollPosition(501, 500, 1))
        assertEquals(HomeScrollPosition(3, 1), homeScrollPosition(1300, 500, 400))
        assertEquals(HomeScrollPosition(5, 4), homeScrollPosition(4000, 500, 3500))
    }
}
