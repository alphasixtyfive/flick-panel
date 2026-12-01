package app.flickpanel

import app.flickpanel.config.TileAccent
import app.flickpanel.ha.CoverAction
import app.flickpanel.ha.Entity
import app.flickpanel.ui.gateAppearance
import app.flickpanel.ui.powerAppearance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ControlStateAppearanceTest {
    @Test fun powerIconsDistinguishOnOffAndUnavailable() {
        for (domain in listOf("light", "switch", "fan")) {
            val on = powerAppearance(domain, on = true, available = true)
            val off = powerAppearance(domain, on = false, available = true)
            val unavailable = powerAppearance(domain, on = true, available = false)

            assertEquals(3, setOf(on.icon, off.icon, unavailable.icon).size)
            assertEquals(TileAccent.GREEN, on.accent)
            assertNull(off.accent)
            assertNull(unavailable.accent)
            assertEquals(off.icon, powerAppearance(domain, on = true, available = true, icon = off.icon).icon)
        }
    }

    @Test fun gateHasDistinctIconsForRestingAndMovingStates() {
        val closed = Entity("cover.front_gate", "closed")
        val open = closed.copy(state = "open")
        val closedAppearance = gateAppearance(closed, null)
        val openAppearance = gateAppearance(open, null, closedAppearance.icon)
        val opening = gateAppearance(closed, CoverAction.OPEN.progress)
        val closing = gateAppearance(open, CoverAction.CLOSE.progress)
        val offline = gateAppearance(null, null)

        assertEquals(5, setOf(closedAppearance.icon, openAppearance.icon, opening.icon, closing.icon, offline.icon).size)
        assertEquals(TileAccent.TEAL, closedAppearance.accent)
        assertEquals(TileAccent.AMBER, openAppearance.accent)
        assertEquals(TileAccent.BLUE, opening.accent)
        assertEquals(TileAccent.BLUE, closing.accent)
        assertNull(offline.accent)
        assertNotEquals(gateAppearance(closed, null), gateAppearance(closed, CoverAction.OPEN.progress))
    }
}
