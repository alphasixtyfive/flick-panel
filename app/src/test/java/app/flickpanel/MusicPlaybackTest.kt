package app.flickpanel

import app.flickpanel.ha.Entity
import app.flickpanel.ha.MediaTransport
import app.flickpanel.ui.MusicPlayback
import app.flickpanel.ui.PlaybackStatus
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MusicPlaybackTest {
    private val id = "media_player.kitchen"

    @Test fun playingAndBufferingAreDistinctEvenWithoutTrackMetadata() {
        val playing = MusicPlayback("Kitchen", Entity(id, "playing"), available = true)
        val buffering = playing.copy(entity = Entity(id, "buffering"))

        assertEquals(PlaybackStatus.PLAYING, playing.status)
        assertEquals(PlaybackStatus.BUFFERING, buffering.status)
        assertEquals("Kitchen", playing.title)
        assertEquals(MediaTransport.PAUSE, buffering.action)
    }

    @Test fun turnOnIsAvailableOnlyForAnOffPowerCapablePlayer() {
        val power = JSONObject().put("supported_features", 128)
        val off = MusicPlayback("Kitchen", Entity(id, "off", power), available = true)

        assertTrue(off.canTurnOn)
        assertTrue(off.ready)
        assertFalse(off.copy(entity = Entity(id, "off")).canTurnOn)
        assertFalse(off.copy(entity = Entity(id, "idle", power)).canTurnOn)
        assertFalse(off.copy(available = false).canTurnOn)
        assertFalse(off.copy(pendingLabel = "Turning on…").ready)
    }

    @Test fun pausedKeepsTheTrackAndInactiveStatesClearStaleMetadata() {
        val track = JSONObject().put("media_title", "The track")
        val paused = MusicPlayback("Kitchen", Entity(id, "paused", track), available = true)
        val idle = paused.copy(entity = Entity(id, "idle", track))
        val off = paused.copy(entity = Entity(id, "off", track))
        val offline = paused.copy(available = false)

        assertEquals(PlaybackStatus.PAUSED, paused.status)
        assertEquals("The track", paused.trackTitle)
        assertEquals(MediaTransport.PLAY, paused.action)
        for (playback in listOf(idle, off, offline)) {
            assertNull(playback.status)
            assertNull(playback.trackTitle)
        }
        assertEquals("Nothing playing", idle.title)
        assertEquals("Speaker off", off.title)
        assertEquals("Player unavailable", offline.title)
    }

    @Test fun tileUsesOneDetailLineForTrackStateOrPendingAction() {
        val attributes = JSONObject().put("media_title", "Blue Hour")
        val playing = MusicPlayback("Kitchen", Entity(id, "playing", attributes), available = true)
        assertEquals("Blue Hour", playing.tileDetail)
        assertEquals("Paused · Blue Hour", playing.copy(entity = Entity(id, "paused", attributes)).tileDetail)
        assertEquals("Buffering · Blue Hour", playing.copy(entity = Entity(id, "buffering", attributes)).tileDetail)
        assertEquals("Playing", playing.copy(entity = Entity(id, "playing")).tileDetail)
        assertEquals("Nothing playing", playing.copy(entity = Entity(id, "idle", attributes)).tileDetail)
        assertEquals("Speaker off", playing.copy(entity = Entity(id, "off", attributes)).tileDetail)
        assertEquals("Player unavailable", playing.copy(available = false).tileDetail)
        assertEquals("Pausing…", playing.copy(pendingLabel = "Pausing…").tileDetail)
    }
}
