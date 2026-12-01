package app.flickpanel

import app.flickpanel.config.PanelConfig
import app.flickpanel.config.PanelConfigCodec
import app.flickpanel.config.TileKind
import app.flickpanel.config.TileSpec
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppShortcutPinTest {
    @Test fun existingNewTubeShortcutRequiresTheSetupPinByDefault() {
        val oldLayout = """{"version":1,"tiles":[{"entity":"app:io.github.aleixrodriala.arc","kind":"APP"},
            {"entity":"app:com.google.android.youtube","kind":"APP"}]}"""
        val tiles = PanelConfigCodec.decode(oldLayout).favourites
        assertTrue(tiles[0].requiresAppPin)
        assertFalse(tiles[1].requiresAppPin)
    }

    @Test fun explicitChoicesSurviveSavingAndRestoring() {
        val tiles = listOf(
            TileSpec("app:io.github.aleixrodriala.arc", TileKind.APP, appPin = false),
            TileSpec("app:com.example.music", TileKind.APP, appPin = true),
        )
        val restored = PanelConfigCodec.decode(PanelConfigCodec.encode(PanelConfig(favourites = tiles))).favourites
        assertEquals(tiles, restored)
        assertFalse(restored[0].requiresAppPin)
        assertTrue(restored[1].requiresAppPin)
    }
}
