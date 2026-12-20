package app.flickpanel

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material3.Text
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.semantics.getOrNull
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTouchHeightIsEqualTo
import androidx.compose.ui.test.assertTouchWidthIsEqualTo
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import app.flickpanel.config.PanelConfig
import app.flickpanel.config.PanelStore
import app.flickpanel.config.TileKind
import app.flickpanel.config.TileSpec
import app.flickpanel.ha.Area
import app.flickpanel.ha.Catalogue
import app.flickpanel.ha.CoverAction
import app.flickpanel.ha.Entity
import app.flickpanel.ha.Entry
import app.flickpanel.ha.GraphHistory
import app.flickpanel.ha.GraphPoint
import app.flickpanel.ha.HaConnectionState
import app.flickpanel.ha.Link
import app.flickpanel.ha.MediaTransport
import app.flickpanel.ha.PanelCommand
import app.flickpanel.ui.ActionTile
import app.flickpanel.ui.AgendaPreview
import app.flickpanel.ui.ClimateTile
import app.flickpanel.ui.ConnectionStatus
import app.flickpanel.ui.ControlTileContent
import app.flickpanel.ui.CoverTile
import app.flickpanel.ui.Dashboard
import app.flickpanel.ui.DashboardPreview
import app.flickpanel.ui.GraphTile
import app.flickpanel.ui.LevelTile
import app.flickpanel.ui.MiniPlayerTile
import app.flickpanel.ui.MusicPlayback
import app.flickpanel.ui.NumberTile
import app.flickpanel.ui.PanelColors
import app.flickpanel.ui.PanelScreen
import app.flickpanel.ui.PanelProtection
import app.flickpanel.ui.PanelUpdates
import app.flickpanel.ui.RoomControlsEditor
import app.flickpanel.ui.WeatherTile
import app.flickpanel.updates.PanelRelease
import kotlinx.coroutines.cancel
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import java.io.File
import java.util.UUID

class PanelUiSmokeTest {
    @get:Rule val compose = createComposeRule()

    @Test fun kioskStatusAndAvailableActionsFollowAndroidEvenAtLargeTextSizes() {
        val mode = mutableStateOf(PanelTaskMode.FREE)
        compose.setContent {
            PanelColors(PanelConfig().theme) {
                CompositionLocalProvider(LocalDensity provides Density(LocalDensity.current.density, 1.5f)) {
                    Column(Modifier.width(320.dp).height(480.dp).verticalScroll(rememberScrollState())) {
                        PanelProtection(mode.value) {}
                    }
                }
            }
        }
        compose.onNodeWithText("Screen pinning is off").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Android Home app").performScrollTo().assertIsDisplayed()
        compose.runOnIdle { mode.value = PanelTaskMode.PINNED }
        compose.onNodeWithText("Pinned by Android").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Android security settings").assertDoesNotExist()
        compose.runOnIdle { mode.value = PanelTaskMode.MANAGED }
        compose.onNodeWithText("Managed kiosk active").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText("Android Home app").assertDoesNotExist()
        compose.onNodeWithText("Pin Flick Panel").assertDoesNotExist()
    }

    private fun withPanel(config: PanelConfig, test: (PanelViewModel) -> Unit) {
        val instrumentation = InstrumentationRegistry.getInstrumentation()
        val context = instrumentation.targetContext
        val preferences = "panel-ui-test-${UUID.randomUUID()}"
        val application = object : Application() {
            init { attachBaseContext(context) }
            override fun getSharedPreferences(name: String, mode: Int) = context.getSharedPreferences(preferences, mode)
        }
        PanelStore(application).save(config)
        // No Home Assistant credentials or real PIN are needed for these screens.
        assertTrue(application.getSharedPreferences("panel", Context.MODE_PRIVATE).edit()
            .putString("pin_hash", "configured").commit())
        lateinit var model: PanelViewModel
        instrumentation.runOnMainSync {
            model = PanelViewModel(application, SavedStateHandle())
            model.visible(true)
            model.resumed(true)
        }
        try {
            compose.waitUntil(5_000) { model.ui.value.configured }
            test(model)
        } finally {
            instrumentation.runOnMainSync {
                model.resumed(false)
                model.visible(false)
                model.viewModelScope.cancel()
            }
            context.deleteSharedPreferences(preferences)
        }
    }

    @Test fun tappingNewTubeOpensTheSetupPinPrompt() {
        val shortcut = TileSpec("app:io.github.aleixrodriala.arc", TileKind.APP, label = "NewTube")
        withPanel(PanelConfig(favourites = listOf(shortcut))) { model ->
            compose.setContent {
                val state = model.ui.collectAsState().value
                PanelScreen(state, model, backup = { _ -> }, openInstallPermission = { _ -> })
            }
            compose.onNodeWithContentDescription("Setup PIN required").assertExists().assertIsDisplayed()
            compose.onNodeWithText("NewTube").performClick()
            compose.onNodeWithText("Open NewTube").assertExists().assertIsDisplayed()
            compose.onNodeWithContentDescription("Enter PIN").assertExists().assertIsDisplayed()
            compose.onNodeWithText("1").performClick()
            compose.onNodeWithContentDescription("1 digit entered").assertExists()
            compose.onNodeWithContentDescription("Delete last digit").performClick()
            compose.onNodeWithContentDescription("Enter PIN").assertExists()
            compose.runOnIdle { model.resumed(false) }
            compose.onNodeWithText("Open NewTube").assertDoesNotExist()
            compose.onNodeWithText("NewTube").performClick()
            compose.onNodeWithText("Open NewTube").assertDoesNotExist()
            compose.runOnIdle { model.resumed(true) }
            compose.onNodeWithText("NewTube").performClick()
            compose.onNodeWithText("Cancel").performClick()
            compose.onNodeWithText("Open NewTube").assertDoesNotExist()
        }
    }

    private val spokenUpdate = SemanticsMatcher("Announces the last update time") { node ->
        val description = node.config.getOrNull(SemanticsProperties.StateDescription).orEmpty()
        description.startsWith("Last update ") && description.removePrefix("Last update ").isNotBlank()
    }

    @Test fun offlineStatusShowsTheTimeOnTabletsAndAnnouncesItOnCompactScreens() {
        val timestamp = System.currentTimeMillis()
        val expanded = mutableStateOf(false)
        compose.setContent {
            PanelColors(PanelConfig().theme) {
                ConnectionStatus(Link.OFFLINE, true, timestamp, expanded.value, false, {}, {})
            }
        }
        compose.onNode(hasText("Offline") and spokenUpdate).assertIsDisplayed()
        compose.onNodeWithText("Last update ", substring = true).assertDoesNotExist()
        compose.runOnIdle { expanded.value = true }
        compose.onNodeWithText("Last update ", substring = true).assertIsDisplayed()
    }

    @Test fun lostConnectionShowsDatedReadOnlyValuesAndReconnectRestoresControls() {
        val lamp = TileSpec("switch.entry", TileKind.TOGGLE, "Entry lamp")
        val entity = Entity(lamp.entity, "on")
        val offline = HaConnectionState(Link.ONLINE, mapOf(entity.id to entity), System.currentTimeMillis())
            .withLink(Link.OFFLINE)
        withPanel(PanelConfig(favourites = listOf(lamp))) { model ->
            val panel = mutableStateOf(model.ui.value.copy(
                serverAddress = "https://example.invalid", link = offline.link, lastKnown = offline.lastKnown,
                lastUpdateMillis = offline.lastUpdateMillis,
            ))
            compose.setContent { PanelColors(PanelConfig().theme) { Dashboard(panel.value, model) } }
            compose.onNodeWithText("Offline").assertIsDisplayed()
            val offlineBounds = compose.onNodeWithText("Entry lamp").fetchSemanticsNode().boundsInRoot
            val dated = hasText("Last update ", substring = true) or spokenUpdate
            compose.onNode(dated).assertIsDisplayed()
            compose.onNodeWithText("On").assertIsDisplayed()
            val disabled = compose.onNodeWithText("Entry lamp").assertIsNotEnabled().fetchSemanticsNode()
            assertTrue(!disabled.config.contains(SemanticsActions.OnClick))
            compose.runOnIdle { panel.value = panel.value.copy(link = Link.CONNECTING) }
            assertEquals(offlineBounds, compose.onNodeWithText("Entry lamp").fetchSemanticsNode().boundsInRoot)
            compose.runOnIdle { panel.value = panel.value.copy(link = Link.AUTH_REJECTED) }
            compose.onNodeWithText("Replace token").assertIsDisplayed()
            compose.onNodeWithText("On").assertDoesNotExist()
            compose.onNode(dated).assertDoesNotExist()
            compose.runOnIdle {
                panel.value = panel.value.copy(link = Link.ONLINE, entities = mapOf(entity.id to entity.copy(state = "off")))
            }
            compose.onNodeWithText("Offline").assertDoesNotExist()
            val liveBounds = compose.onNodeWithText("Entry lamp").assertIsEnabled().fetchSemanticsNode().boundsInRoot
            assertEquals(offlineBounds.top, liveBounds.top)
            compose.onNodeWithText("Off").assertIsDisplayed()
        }
    }

    @Test fun tappingAnActionInLayoutPreviewEditsWithoutRunningIt() {
        val boost = TileSpec("input_button.boost", TileKind.ACTION, "Hot Water Boost", confirmAction = true)
        withPanel(PanelConfig(favourites = listOf(boost))) { model ->
            var selected: TileSpec? = null
            compose.setContent {
                PanelColors(PanelConfig().theme) {
                    Dashboard(model.ui.collectAsState().value, model, DashboardPreview(close = {}, edit = { selected = it }))
                }
            }
            compose.onNodeWithText("Tap a tile to edit it").assertIsDisplayed()
            compose.onNodeWithContentDescription("Hot Water Boost").performClick()
            assertEquals(boost, selected)
            compose.onNodeWithText("Run Hot Water Boost?").assertDoesNotExist()
        }
    }

    @Test fun openingAnotherListRemotelyClosesThePreviousListsDraft() {
        val shopping = TileSpec("todo.shopping", TileKind.TASKS, "Shopping")
        val chores = TileSpec("todo.chores", TileKind.TASKS, "Chores")
        val config = PanelConfig(favourites = listOf(shopping, chores))
        withPanel(config) { model ->
            val lists = config.favourites.associate {
                it.entity to Entity(it.entity, "0", JSONObject().put("supported_features", 1))
            }
            val linked = model.ui.value.copy(link = Link.ONLINE, remoteName = "Kitchen", entities = lists)
            val panel = mutableStateOf(linked.remoteCommand(PanelCommand.OpenTile(shopping.entity), 1))
            compose.setContent { PanelScreen(panel.value, model, {}, {}) }
            compose.onNodeWithText("Add item").performClick()
            compose.onNode(hasSetTextAction()).performTextInput("Milk")
            compose.runOnIdle { panel.value = panel.value.remoteCommand(PanelCommand.OpenTile(chores.entity), 2) }
            compose.onNodeWithText("Chores").assertIsDisplayed()
            compose.onNode(hasSetTextAction()).assertDoesNotExist()
            compose.onNodeWithText("Add item").performClick()
            compose.onNode(hasSetTextAction()).assertExists()
            compose.onNodeWithText("Milk").assertDoesNotExist()
        }
    }

    @Test fun switchingReadersRemotelyStartsTheNewTextAtTheTop() {
        val first = TileSpec("input_text.first", TileKind.READER, "First")
        val second = TileSpec("input_text.second", TileKind.READER, "Second")
        val config = PanelConfig(favourites = listOf(first, second))
        withPanel(config) { model ->
            val texts = config.favourites.associate { it.entity to Entity(it.entity, "${it.label}\n".repeat(100)) }
            val linked = model.ui.value.copy(link = Link.ONLINE, remoteName = "Kitchen", entities = texts)
            val panel = mutableStateOf(linked.remoteCommand(PanelCommand.OpenTile(first.entity), 1))
            compose.setContent { PanelScreen(panel.value, model, {}, {}) }
            fun scrollOffset() = compose.onNode(hasScrollAction()).fetchSemanticsNode()
                .config[SemanticsProperties.VerticalScrollAxisRange].value()
            compose.onNode(hasScrollAction()).performSemanticsAction(SemanticsActions.ScrollBy) { it(0f, 300f) }
            assertTrue(scrollOffset() > 0f)
            compose.runOnIdle { panel.value = panel.value.remoteCommand(PanelCommand.OpenTile(second.entity), 2) }
            compose.onNodeWithText("Second").assertIsDisplayed()
            assertEquals(0f, scrollOffset(), 0f)
        }
    }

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

    @Test fun gateTileShowsStateAndOffersTheMatchingAction() {
        val attributes = JSONObject().put("device_class", "gate").put("supported_features", 11L)
        val live = mutableStateOf(Entity("cover.front_gate", "closed", attributes))
        var sent: CoverAction? = null
        compose.setContent {
            PanelColors(PanelConfig().theme) {
                CoverTile("Front gate", live.value, live.value, online = true, pending = null,
                    modifier = Modifier.width(200.dp).height(80.dp), accent = null, compact = true, move = { sent = it })
            }
        }
        compose.onNodeWithText("Closed").assertIsDisplayed()
        compose.onNodeWithText("Front gate").performClick()
        assertEquals(CoverAction.OPEN, sent)
        compose.runOnIdle { live.value = live.value.copy(state = "opening") }
        compose.onNodeWithText("Front gate").assertIsNotEnabled()
        compose.onNodeWithText("Stop").assertDoesNotExist()
        compose.runOnIdle { live.value = live.value.copy(state = "open") }
        compose.onNodeWithText("Open").assertIsDisplayed()
        compose.onNodeWithText("Front gate").performClick()
        assertEquals(CoverAction.CLOSE, sent)
    }

    @Test fun sceneTitleAndPendingFeedbackShareASingleRow() {
        val pending = mutableStateOf<String?>(null)
        compose.setContent {
            PanelColors(PanelConfig().theme) {
                ActionTile(
                    TileSpec("scene.dinner", TileKind.ACTION), "Dinner", timer = null,
                    pending = pending.value, available = true,
                    modifier = Modifier.width(230.dp).height(80.dp).testTag("scene"),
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
        assertEquals(pendingTitle.center.y, status.center.y, 1f)
        assertTrue(status.left >= pendingTitle.right)
        compose.onNodeWithTag("scene").assertIsNotEnabled()
    }

    @Test fun hotWaterBoostHasOneActionAndOnlyShowsMeaningfulStatus() {
        val timer = mutableStateOf(Entity("timer.boost", "idle"))
        val boost = TileSpec("input_button.boost", TileKind.ACTION, "Hot Water Boost", "timer.boost", confirmAction = true)
        var runs = 0
        compose.setContent {
            PanelColors(PanelConfig().theme) {
                ActionTile(boost, "Hot Water Boost", timer.value, null, true, Modifier.width(300.dp).height(80.dp)) { runs++ }
            }
        }
        compose.onNodeWithText("Ready").assertDoesNotExist()
        compose.onNodeWithText("Idle").assertDoesNotExist()
        compose.onNodeWithText("Hot Water Boost").performClick()
        assertEquals(0, runs)
        compose.onNodeWithText("Run").performClick()
        assertEquals(1, runs)
        compose.runOnIdle { timer.value = Entity("timer.boost", "paused", JSONObject().put("remaining", "00:01:12")) }
        compose.onNodeWithText("Paused at 1:12").assertIsDisplayed()
        compose.runOnIdle { timer.value = Entity("timer.boost", "unavailable") }
        compose.onNodeWithText("Timer unavailable").assertIsDisplayed()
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

    @Test fun compactTrendAlignsTheReadingBelowTheTitleAndKeepsTheHistoryChart() {
        val sensor = Entity("sensor.house_power", "1.25", JSONObject().put("unit_of_measurement", "kW"))
        val graph = GraphHistory(0, 2, listOf(GraphPoint(1, 1.2), GraphPoint(2, 1.25)))
        compose.setContent {
            PanelColors(PanelConfig().theme) {
                Column {
                    AgendaPreview("Calendar", TileKind.CALENDAR, AgendaState(), online = false,
                        modifier = Modifier.width(230.dp).height(120.dp).testTag("calendar"),
                        expanded = false, wide = false, accent = null, open = {})
                    WeatherTile("Forecast", Entity("weather.home", "sunny"),
                        Modifier.width(230.dp).height(120.dp).testTag("weather"))
                    GraphTile(TileSpec(sensor.id, TileKind.TREND), "House power", sensor, Link.ONLINE,
                        history = TrendState(graph), loadHistory = { _, _ -> },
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
        val (weatherLeft, weatherTop) = titleInset("Forecast", "weather")
        assertEquals(left, weatherLeft, 1f)
        assertEquals(top, weatherTop, 1f)
        val (trendLeft, _) = titleInset("House power", "trend")
        assertTrue(trendLeft > left)
        val title = compose.onNodeWithText("House power").fetchSemanticsNode().boundsInRoot
        val reading = compose.onNodeWithText("1.25 kW").assertIsDisplayed().fetchSemanticsNode().boundsInRoot
        assertEquals(title.left, reading.left, 1f)
        assertTrue(reading.top >= title.bottom)
        compose.onNodeWithContentDescription("Last six hours").assertIsDisplayed()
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
        val bytes = byteArrayOf(1, 2, 3)
        val digest = java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        val release = PanelRelease("9.0.0", "https://github.com/test/unused", 3, digest)
        val apk = File(context.cacheDir, "panel-updates/$digest.apk")
        assertTrue(apk.parentFile?.isDirectory == true || apk.parentFile?.mkdirs() == true)
        apk.writeBytes(bytes)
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
