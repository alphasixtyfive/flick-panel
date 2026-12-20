package app.flickpanel

import android.app.Application
import android.content.Context
import android.content.Intent
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import app.flickpanel.config.CameraAction
import app.flickpanel.ha.Entity
import app.flickpanel.ha.Link
import app.flickpanel.ui.CameraControls
import app.flickpanel.ui.CameraStatus
import app.flickpanel.ui.IntercomTalkButton
import app.flickpanel.ui.PanelColors
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.hasStateDescription
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.performTouchInput
import androidx.compose.ui.test.doubleClick
import androidx.compose.ui.test.assert
import androidx.compose.ui.test.SemanticsMatcher
import androidx.compose.ui.semantics.SemanticsProperties
import app.flickpanel.ha.PersonLocation
import app.flickpanel.ui.PersonMapScreen
import app.flickpanel.ui.MapTiles
import androidx.compose.ui.graphics.ImageBitmap
import org.json.JSONObject
import androidx.compose.ui.test.performClick
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.test.platform.app.InstrumentationRegistry
import app.flickpanel.config.PanelConfig
import app.flickpanel.config.PanelStore
import app.flickpanel.config.TileKind
import app.flickpanel.config.TileSpec
import app.flickpanel.ui.PanelScreen
import java.util.UUID
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test

class PanelStartupTest {
    @get:Rule val compose = createComposeRule()
    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = "panel-startup-${UUID.randomUUID()}"
    private val launches = mutableListOf<String?>()
    private val app = object : Application() {
        init { attachBaseContext(context) }
        override fun getSharedPreferences(name: String, mode: Int) = context.getSharedPreferences(file, mode)
        override fun startActivity(intent: Intent) { launches += intent.component?.packageName }
    }
    private val prefs get() = app.getSharedPreferences("panel", Context.MODE_PRIVATE)
    private lateinit var model: PanelViewModel

    private fun start() {
        compose.runOnIdle {
            model = PanelViewModel(app, SavedStateHandle())
            model.visible(true)
            model.resumed(true)
        }
        compose.setContent {
            val state = model.ui.collectAsState().value
            PanelScreen(state, model, {}, {})
        }
        compose.waitUntil(5_000) { !model.ui.value.loading }
    }

    @After fun close() {
        if (::model.isInitialized) compose.runOnIdle {
            model.visible(false)
            model.viewModelScope.cancel()
        }
        context.deleteSharedPreferences(file)
    }

    @Test fun onlineMapSupportsZoomAndReturningToFollowMode() {
        val image = ImageBitmap(256, 256)
        val source = MapTiles { image }
        val location = PersonLocation.from(Entity("person.demo", "not_home", JSONObject()
            .put("latitude", 51.508).put("longitude", -0.128).put("gps_accuracy", 30)))
        compose.setContent {
            PanelColors(PanelConfig().theme) { PersonMapScreen("Demo", location, {}, "Away", source) }
        }
        compose.waitUntil(10_000) {
            compose.onAllNodes(hasStateDescription("Map loaded")).fetchSemanticsNodes().isNotEmpty()
        }
        compose.onNodeWithText("© OpenStreetMap contributors").assertIsDisplayed()
        compose.onNode(hasText("Accuracy", substring = true)).assertDoesNotExist()
        val centre = compose.onNodeWithContentDescription("Centre on person")
        val following = SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Following")
        centre.assert(following)
        compose.onNodeWithContentDescription("Map showing the person's location").performTouchInput {
            doubleClick()
        }
        centre.assert(SemanticsMatcher.expectValue(SemanticsProperties.StateDescription, "Free pan"))
        compose.onNodeWithContentDescription("Zoom out").performClick()
        centre.performClick().assert(following)
    }

    @Test fun mapStaysVisibleWhileZoomLoadsAndRecoversAfterRetry() {
        val image = ImageBitmap(256, 256)
        val pending = CompletableDeferred<Unit>()
        val started = CompletableDeferred<Unit>()
        var retry = false
        var initialLoads = 0
        val source = MapTiles { id ->
            if (id.zoom == 16) initialLoads++
            if (id.zoom == 16 || retry) image else {
                started.complete(Unit)
                pending.await()
                null
            }
        }
        val location = PersonLocation.from(Entity("person.demo", "not_home", JSONObject()
            .put("latitude", 51.508).put("longitude", -0.128)))
        compose.setContent {
            PanelColors(PanelConfig().theme) { PersonMapScreen("Demo", location, {}, source = source) }
        }
        fun waitForMap(description: String) = compose.waitUntil(10_000) {
            compose.onAllNodes(hasStateDescription(description)).fetchSemanticsNodes().isNotEmpty()
        }
        waitForMap("Map loaded")
        val initial = compose.runOnIdle { initialLoads }
        compose.onNodeWithContentDescription("Zoom in").performClick()
        compose.waitUntil(10_000) { started.isCompleted }
        compose.onNode(hasStateDescription("Updating map")).assertIsDisplayed()
        pending.complete(Unit)
        waitForMap("Map incomplete")
        compose.runOnIdle { retry = true }
        compose.onNodeWithText("Retry map").performClick()
        waitForMap("Map loaded")
        compose.onNodeWithContentDescription("Zoom out").performClick()
        waitForMap("Map loaded")
        compose.onNodeWithContentDescription("Centre on person").assert(hasStateDescription("Following"))
        compose.runOnIdle {
            assertTrue(initial > 0)
            assertEquals((initial - 32).coerceAtLeast(0), initialLoads - initial)
        }
    }

    @Test fun roundCameraControlsHaveOneCaptionAndNoSecondStatusLine() {
        val panel = PanelUi(configured = true, link = Link.ONLINE, entities = mapOf(
            "light.porch" to Entity("light.porch", "on"),
            "cover.gate" to Entity("cover.gate", "closed"),
        ))
        compose.setContent {
            PanelColors(panel.config.theme) {
                CameraControls("Front gate", CameraStatus.LIVE, false, false, null, null, {}, panel,
                    listOf(CameraAction("light.porch", "Porch light"), CameraAction("cover.gate", "Open gate")),
                    runAction = { error("Unexpected camera action") },
                    talkControl = { compact -> IntercomTalkButton(false, true, false, compact) {} },
                    speakerControl = null)
            }
        }
        compose.onNodeWithText("Talk").assertIsDisplayed().assertIsEnabled()
        compose.onNodeWithText("Open gate").assertIsDisplayed()
        val light = compose.onNodeWithText("Porch light", useUnmergedTree = true).fetchSemanticsNode().boundsInRoot
        val button = compose.onNodeWithText("Porch light").fetchSemanticsNode().boundsInRoot
        assertTrue(light.top > button.center.y)
        assertEquals(button.center.x, light.center.x, 2f)
        compose.onNodeWithText("On", useUnmergedTree = true).assertDoesNotExist()
        compose.onNodeWithText("Closed", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun partialSettingsKeepSetupClosedUntilARetryCanReadThem() {
        PanelStore(app).save(PanelConfig())
        start()
        compose.onNodeWithText("Confirm PIN").assertDoesNotExist()
        compose.runOnIdle {
            model.connect("", "", "1234", "1234")
            assertTrue(model.ui.value.startupFailed)
            assertFalse(model.ui.value.busy)
        }
        assertTrue(prefs.edit().putString("pin_hash", "configured").commit())
        compose.onNodeWithText("Try again").performClick()
        compose.waitUntil(5_000) { model.ui.value.configured }
        compose.onNodeWithText("Try again").assertDoesNotExist()
    }

    @Test fun ordinaryShortcutLaunchesOnceWithoutAPinWhileResumed() {
        // Resolve this test target's own launcher entry and intercept the intent before it leaves the app.
        val tile = TileSpec("app:${app.packageName}", TileKind.APP, label = "Player")
        PanelStore(app).save(PanelConfig(favourites = listOf(tile)))
        assertTrue(prefs.edit().putString("pin_hash", "configured").commit())
        start()
        compose.runOnIdle {
            model.resumed(false)
            model.openApp(app.packageName)
            assertTrue(launches.isEmpty())
            model.resumed(true)
        }
        compose.onNodeWithText("Player").performClick()
        compose.runOnIdle {
            assertFalse(model.ui.value.unlocking)
            assertEquals(listOf(app.packageName), launches)
        }
    }
}
