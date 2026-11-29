package app.flickpanel

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.test.platform.app.InstrumentationRegistry
import app.flickpanel.config.PanelConfig
import app.flickpanel.config.TileKind
import app.flickpanel.config.TileSpec
import app.flickpanel.ha.Area
import app.flickpanel.ha.Catalogue
import app.flickpanel.ha.CoverAction
import app.flickpanel.ha.Entity
import app.flickpanel.ha.Entry
import app.flickpanel.ha.GraphHistory
import app.flickpanel.ha.GraphPoint
import app.flickpanel.ha.Link
import app.flickpanel.ha.MediaTransport
import app.flickpanel.ui.AgendaPreview
import app.flickpanel.ui.ClimateTile
import app.flickpanel.ui.ControlTileContent
import app.flickpanel.ui.CoverTile
import app.flickpanel.ui.GraphTile
import app.flickpanel.ui.LevelTile
import app.flickpanel.ui.MiniPlayerTile
import app.flickpanel.ui.MusicPlayback
import app.flickpanel.ui.NumberTile
import app.flickpanel.ui.PanelColors
import app.flickpanel.ui.PanelUpdates
import app.flickpanel.ui.RoomControlsEditor
import app.flickpanel.ui.ToggleActionTile
import app.flickpanel.ui.WeatherTile
import app.flickpanel.updates.PanelRelease
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

class PanelUiSmokeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun dashboardBadgesLeadAndTheMusicTileOpensFromASingleTapTarget() {
        var opened = false
        val attributes = JSONObject().put("supported_features", MediaTransport.PAUSE.bit)
            .put("media_title", "Blue Hour")
        val playing = MusicPlayback("Kitchen", Entity("media_player.kitchen", "playing", attributes), available = true)
        compose.setContent {
            PanelColors(PanelConfig().theme) {
                Column {
                    Box(Modifier.width(200.dp).height(80.dp)) {
                        ControlTileContent("Kitchen lights", compact = true, badge = { Text("Light badge") }) { Text("Off") }
                    }
                    MiniPlayerTile(playing, null, Modifier.width(200.dp).height(88.dp), accent = null,
                        open = { opened = true })
                }
            }
        }
        val badge = compose.onNodeWithText("Light badge").fetchSemanticsNode().boundsInRoot
        val lightTitle = compose.onNodeWithText("Kitchen lights").fetchSemanticsNode().boundsInRoot
        assertTrue(badge.right < lightTitle.left)
        compose.onNodeWithContentDescription("Pause").assertDoesNotExist()
        compose.onNodeWithContentDescription("Browse music").assertDoesNotExist()
        compose.onNodeWithText("Kitchen").assertIsDisplayed()
        compose.onNodeWithText("Playing").assertDoesNotExist()
        compose.onNodeWithText("Blue Hour").performClick()
        assertTrue(opened)
    }

    @Test fun gateTileStillOpensFromTheCardAndDisablesDuringMovement() {
        val attributes = JSONObject().put("device_class", "gate").put("supported_features", 11L)
        val live = mutableStateOf(Entity("cover.front_gate", "closed", attributes))
        var sent: CoverAction? = null
        compose.setContent {
            PanelColors(PanelConfig().theme) {
                CoverTile("Front gate", live.value, live.value, online = true, pending = null,
                    modifier = Modifier.width(200.dp).height(80.dp), accent = null, compact = true, move = { sent = it })
            }
        }
        compose.onNodeWithText("Front gate").performClick()
        assertEquals(CoverAction.OPEN, sent)
        compose.runOnIdle { live.value = live.value.copy(state = "opening") }
        compose.onNodeWithText("Front gate").assertIsNotEnabled()
        compose.onNodeWithText("Stop").assertDoesNotExist()
    }

    @Test fun sceneTitleStaysCenteredWithAStatusLineOnlyWhenNeeded() {
        val pending = mutableStateOf<String?>(null)
        compose.setContent {
            PanelColors(PanelConfig().theme) {
                ToggleActionTile(
                    TileSpec("scene.dinner", TileKind.ACTION), "Dinner", on = false, timer = null,
                    pending = pending.value, available = true, reduceMotion = true,
                    modifier = Modifier.width(230.dp).height(110.dp).testTag("scene"), compact = false,
                    activate = {},
                )
            }
        }
        val tile = compose.onNodeWithTag("scene").fetchSemanticsNode().boundsInRoot
        val title = compose.onNodeWithText("Dinner", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(tile.center.y, title.center.y, 1f)
        compose.runOnIdle { pending.value = "Sending…" }
        val pendingTitle = compose.onNodeWithText("Dinner", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val status = compose.onNodeWithText("Sending…", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(pendingTitle.left, status.left, 1f)
        assertTrue(status.top >= pendingTitle.bottom)
    }

    @Test fun dimmerStatusLinesUpUnderTheTitleAndTheAdjustControlStillOpens() {
        var adjusted = false
        var toggled = false
        compose.setContent {
            PanelColors(PanelConfig().theme) {
                LevelTile("Wall lights", Entity("light.wall", "on"), 35, pending = null, enabled = true,
                    icon = Icons.Rounded.Lightbulb, modifier = Modifier.width(240.dp).height(90.dp),
                    toggle = { toggled = true }, setLevel = {}, adjust = { adjusted = true })
            }
        }
        val title = compose.onNodeWithText("Wall lights", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val detail = compose.onNodeWithText("35%", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        assertEquals(title.left, detail.left, 1f)
        assertTrue(detail.top >= title.bottom)
        compose.onNodeWithContentDescription("Adjust Wall lights")
            .assertTouchWidthIsEqualTo(48.dp).assertTouchHeightIsEqualTo(48.dp).performClick()
        assertTrue(adjusted)
        assertTrue(!toggled)
    }

    @Test fun calendarWeatherAndCompactTrendHaveTheSameHeaderInset() {
        val sensor = Entity("sensor.outside", "21")
        compose.setContent {
            PanelColors(PanelConfig().theme) {
                Column {
                    AgendaPreview("Calendar", TileKind.CALENDAR, AgendaState(), online = false,
                        modifier = Modifier.width(230.dp).height(120.dp).testTag("calendar"),
                        expanded = false, wide = false, accent = null, open = {})
                    WeatherTile("Forecast", Entity("weather.home", "sunny"),
                        Modifier.width(230.dp).height(120.dp).testTag("weather"))
                    GraphTile(TileSpec(sensor.id, TileKind.TREND), "Outside", sensor, Link.OFFLINE,
                        history = null, loadHistory = { _, _ -> },
                        modifier = Modifier.width(230.dp).height(68.dp).testTag("trend"), compact = true)
                }
            }
        }
        fun titleInset(label: String, tag: String): Pair<Float, Float> {
            val title = compose.onNodeWithText(label, useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
            val tile = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            return (title.left - tile.left) to (title.top - tile.top)
        }
        val (left, top) = titleInset("Calendar", "calendar")
        for ((label, tag) in listOf("Forecast" to "weather", "Outside" to "trend")) {
            val (otherLeft, otherTop) = titleInset(label, tag)
            assertEquals(left, otherLeft, 1f)
            assertEquals(top, otherTop, 1f)
        }
    }

    @Test fun thermostatAndNumberButtonsShareTheSamePositionAndActionOrder() {
        val thermostat = Entity("climate.kitchen", "heat", JSONObject().put("temperature", 22))
        val number = Entity("number.speed", "7", JSONObject().put("min", 0).put("max", 10).put("step", 1))
        val calls = mutableListOf<Pair<String, Boolean>>()
        compose.setContent {
            PanelColors(PanelConfig().theme) {
                Column {
                    ClimateTile("Heating", thermostat, thermostat, pending = null, enabled = true,
                        modifier = Modifier.width(230.dp).height(140.dp).testTag("heating"), accent = null,
                        step = { calls += "heating" to it })
                    NumberTile("Speed", number, pending = null, enabled = true,
                        modifier = Modifier.width(230.dp).height(140.dp).testTag("number"), accent = null,
                        step = { calls += "number" to it })
                }
            }
        }
        fun buttonInset(label: String, tag: String): Pair<Float, Float> {
            val button = compose.onNodeWithContentDescription(label).fetchSemanticsNode().boundsInRoot
            val tile = compose.onNodeWithTag(tag).fetchSemanticsNode().boundsInRoot
            return (button.center.x - tile.left) to (button.center.y - tile.top)
        }
        for ((thermostatLabel, numberLabel) in listOf(
            "Lower set temperature" to "Decrease Speed", "Raise set temperature" to "Increase Speed",
        )) {
            val (x, y) = buttonInset(thermostatLabel, "heating")
            val (otherX, otherY) = buttonInset(numberLabel, "number")
            assertEquals(x, otherX, 1f)
            assertEquals(y, otherY, 1f)
        }
        compose.onNodeWithContentDescription("Lower set temperature").performClick()
        compose.onNodeWithContentDescription("Increase Speed").performClick()
        assertEquals(listOf("heating" to false, "number" to true), calls)
    }

    @Test fun trendKeepsItsChartOnDisconnectAndOffersRetryAfterFailure() {
        val tile = TileSpec("sensor.test", TileKind.TREND)
        val link = mutableStateOf(Link.OFFLINE)
        val history = GraphHistory(0, 2, listOf(GraphPoint(1, 20.0), GraphPoint(2, 21.0)))
        val state = mutableStateOf(TrendState(history))
        var retried: String? = null
        compose.setContent {
            PanelColors(PanelConfig().theme) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                    Box(Modifier.width(320.dp)) {
                        GraphTile(tile, "Test temperature", Entity(tile.entity, "21"), link.value, state.value,
                            { id, forced -> if (forced) retried = id }, Modifier, compact = false)
                    }
                }
            }
        }
        compose.onNodeWithText("History is stale").assertIsDisplayed()
        compose.onNodeWithText("Retry").assertDoesNotExist()
        compose.runOnIdle {
            link.value = Link.ONLINE
            state.value = state.value.copy(failed = true)
        }
        compose.onNodeWithContentDescription("Retry history for Test temperature").performClick()
        assertEquals(tile.entity, retried)
        compose.runOnIdle { state.value = TrendState(history) }
        compose.onNodeWithText("History is stale").assertDoesNotExist()
        compose.onNodeWithContentDescription("Last six hours").assertIsDisplayed()
    }

    @Test fun roomSearchCanReplaceAVisibleControlWithAnEntityPastTheLimit() {
        val room = Area("test", "Test room")
        val entries = (1..40).map { Entry(Entity("light.test_$it", "off"), room.id, false, true) }
        val catalogue = Catalogue(entries, listOf(room))
        val draft = mutableStateOf(PanelConfig(roomIds = listOf(room.id)))
        compose.setContent {
            PanelColors(draft.value.theme) {
                RoomControlsEditor(room, draft.value, PanelUi(layout = RoomLayout(draft.value, catalogue)),
                    selectedTile = null, openTile = {}, reset = {}, onInput = {},
                    update = { draft.value = draft.value.copy(roomTiles = mapOf(room.id to it)) })
            }
        }
        compose.onNodeWithContentDescription("Find a hidden control").performTextInput("light.test_40")
        compose.onNodeWithText("Test 40").assertIsDisplayed()
        compose.onNodeWithText("Replace").performClick()
        compose.onNodeWithText("Replace Test 1").performClick()
        compose.runOnIdle {
            val visible = RoomLayout(draft.value, catalogue).sections.single().tiles.map { it.entity }
            assertEquals(32, visible.size)
            assertEquals("light.test_40", visible.first())
        }
    }

    @Test fun savedUpdateImmediatelyUsesTheDownloadedApk() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val digest = UUID.randomUUID().toString().replace("-", "").repeat(2)
        val release = PanelRelease("9.0.0", "https://github.com/test/unused", 3, digest)
        val apk = File(context.cacheDir, "panel-updates/$digest.apk")
        assertTrue(apk.parentFile?.isDirectory == true || apk.parentFile?.mkdirs() == true)
        apk.writeBytes(byteArrayOf(1, 2, 3))
        try {
            val saved = checkNotNull(release.toPendingUpdate().pendingPanelRelease())
            assertEquals(release, saved)
            compose.setContent {
                PanelColors(PanelConfig().theme) {
                    PanelUpdates(hasChanges = false, resumedRelease = saved, openInstallPermission = {})
                }
            }
            compose.waitUntil(5_000) {
                compose.onAllNodes(hasText("Version 9.0.0 is ready to install."))
                    .fetchSemanticsNodes().isNotEmpty()
            }
            compose.onNodeWithText("Install update").assertIsDisplayed()
        } finally {
            apk.delete()
        }
    }
}
