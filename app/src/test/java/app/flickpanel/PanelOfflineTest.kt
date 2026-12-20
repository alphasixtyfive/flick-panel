package app.flickpanel

import app.flickpanel.config.TileKind
import app.flickpanel.ha.Entity
import app.flickpanel.ha.HaConnectionState
import app.flickpanel.ha.Link
import app.flickpanel.ha.offlineReadings
import app.flickpanel.ui.lastReading
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

class PanelOfflineTest {
    @Test fun losingConnectionRemovesLiveControlsAndKeepsOnlySafeReadingsUntilAuthFails() {
        val temperature = Entity("sensor.office", "21", JSONObject()
            .put("unit_of_measurement", "°C").put("friendly_name", "Office").put("token", "private"))
        val entities = listOf(
            temperature, Entity("input_text.pin", "1234", JSONObject().put("mode", "password")),
            Entity("input_text.note", "private"), Entity("person.user", "home"), Entity("sensor.message", "text"),
            Entity("media_player.kitchen", "playing"), Entity("calendar.home", "on"), Entity("todo.tasks", "4"),
            Entity("camera.front", "idle"), Entity("timer.boost", "active"), Entity("scene.dinner", "unknown"),
            Entity("sensor.invalid", "NaN"), Entity("sensor.gone", "unavailable"), Entity("cover.entrance", "opening"),
        ).associateBy(Entity::id)
        val live = HaConnectionState(Link.ONLINE, entities, lastUpdateMillis = 123L)
        val offline = live.withLink(Link.OFFLINE)
        assertTrue(offline.entities.isEmpty())
        assertEquals(setOf(temperature.id), offline.lastKnown.keys)
        val reading = offline.lastKnown.getValue(temperature.id)
        assertFalse(reading.attributes.has("token"))
        assertEquals("Office", reading.name)
        assertEquals("21 °C", lastReading(TileKind.VALUE, reading))
        assertNull(lastReading(TileKind.READER, reading))
        assertNull(lastReading(TileKind.ACTION, reading))
        val retry = offline.withLink(Link.CONNECTING)
        assertSame(offline.lastKnown, retry.lastKnown)
        assertEquals(123L, retry.lastUpdateMillis)
        val rejected = retry.withLink(Link.AUTH_REJECTED)
        assertTrue(rejected.lastKnown.isEmpty())
        assertNull(rejected.lastUpdateMillis)
        assertTrue(rejected.withLink(Link.CONNECTING).lastKnown.isEmpty())
    }

    @Test fun readOnlyControlsKeepConfirmedValuesAndDropNonNumericOrPrivateData() {
        val light = Entity("light.entry", "on", JSONObject().put("brightness", 127))
        val fan = Entity("fan.home", "on", JSONObject().put("percentage", 40))
        val climate = Entity("climate.home", "heat", JSONObject().put("current_temperature", 22).put("temperature", 25))
        val cover = Entity("cover.garage", "closed")
        val values = listOf(light, fan, climate, cover).associateBy(Entity::id).offlineReadings()
        assertEquals("50%", lastReading(TileKind.SLIDER, values[light.id]))
        assertEquals("40%", lastReading(TileKind.FAN, values[fan.id]))
        assertEquals("22°", lastReading(TileKind.CLIMATE, values[climate.id]))
        assertEquals("Closed", lastReading(TileKind.COVER, values[cover.id]))
        assertNull(lastReading(TileKind.VALUE, Entity("input_text.pin", "1234")))
        assertNull(lastReading(TileKind.VALUE, Entity("sensor.note", "private")))
        assertTrue(mapOf("sensor.wrong" to light).offlineReadings().isEmpty())
    }
}
