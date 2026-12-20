package app.flickpanel

import app.flickpanel.ui.protectionStatus
import org.junit.Assert.*
import org.junit.Test

class PanelProtectionTest {
    private val home = PanelUi(configured = true, loading = false)

    @Test fun normalBackStillExitsHomeAndNestedScreensOwnTheirNavigation() {
        assertFalse(home.handlesDashboardBack)
        assertTrue(home.copy(page = Page.ROOMS).handlesDashboardBack)
        assertTrue(home.copy(clock = true).handlesDashboardBack)
        val protected = home.copy(taskMode = PanelTaskMode.PINNED)
        assertTrue(protected.handlesDashboardBack)
        assertFalse(protected.copy(editor = true).handlesDashboardBack)
        assertFalse(protected.copy(unlocking = true).handlesDashboardBack)
        assertFalse(protected.copy(screenBlank = true).handlesDashboardBack)
        assertFalse(protected.copy(viewer = PanelViewer.Music("test")).handlesDashboardBack)
    }

    @Test fun aLiveLockCheckWinsEvenBeforeTheScreenRefreshes() {
        assertNull(PanelTaskMode.FREE.restriction("open another app"))
        for (mode in PanelTaskMode.entries - PanelTaskMode.FREE) {
            assertNotNull(mode.restriction("open another app"))
            val restricted = home.copy(taskMode = mode)
            assertTrue(restricted.handlesDashboardBack)
            assertEquals(90_000L, restricted.copy(editor = true).setupTimeoutMillis)
        }
        assertNotEquals(protectionStatus(PanelTaskMode.MANAGED), protectionStatus(PanelTaskMode.PINNED))
    }

    @Test fun sensitiveScreensRelockWithoutApplyingTheTimerToOrdinaryControls() {
        assertNull(home.setupTimeoutMillis)
        assertFalse(home.protectWindow)
        assertTrue(PanelUi().protectWindow)
        assertTrue(home.copy(editor = true).protectWindow)
        assertTrue(home.copy(unlocking = true).protectWindow)
        assertEquals(60_000L, home.copy(unlocking = true).setupTimeoutMillis)
        assertEquals(60_000L, home.copy(unlocking = true, appUnlockPackage = "org.example").setupTimeoutMillis)
        assertEquals(300_000L, home.copy(editor = true).setupTimeoutMillis)
    }
}
