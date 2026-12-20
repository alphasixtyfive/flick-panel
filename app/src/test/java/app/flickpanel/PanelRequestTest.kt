package app.flickpanel

import app.flickpanel.ha.Area
import app.flickpanel.ha.Catalogue
import app.flickpanel.ha.CoverAction
import app.flickpanel.ha.Entity
import app.flickpanel.ha.GraphHistory
import app.flickpanel.ha.GraphPoint
import app.flickpanel.ha.HaConnectionState
import app.flickpanel.ha.HaPanelTransport
import app.flickpanel.ha.HaProblem
import app.flickpanel.ha.Link
import app.flickpanel.ha.PanelCommand
import app.flickpanel.ha.PanelRemoteState
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class PanelRequestTest {
    @Test fun commandFeedbackIsImmediateAndDisconnectCannotReplayAPress() = runTest {
        val button = Entity("input_button.boost", "idle")
        val target = FakeTransport(button)
        var sent = 0
        target.send = { sent++; awaitCancellation() }
        var pending = emptyMap<String, String>()
        val queue = DeviceCommandQueue(this, { target }, { pending = it }, { error("Cancelled request produced a result") })
        queue.send(button, "press")
        assertEquals("Sending…", pending[button.id])
        assertEquals(0, sent)
        queue.send(button, "press")
        runCurrent()
        assertEquals(1, sent)
        val online = target.connectionState.value
        target.connectionState.value = online.withLink(Link.OFFLINE)
        queue.cancel()
        assertTrue(pending.isEmpty())
        queue.send(button, "press")
        target.connectionState.value = online
        runCurrent()
        assertTrue(pending.isEmpty())
        assertEquals(1, sent)
    }

    @Test fun stopSupersedesMovementAndKeepsItsOwnPendingState() = runTest {
        val cover = Entity("cover.test_shade", "closed")
        val target = FakeTransport(cover)
        val stop = CompletableDeferred<Unit>()
        val sent = mutableListOf<String>()
        target.send = {
            sent += it
            if (it == CoverAction.OPEN.service) awaitCancellation()
            stop.await()
        }
        var pending = emptyMap<String, String>()
        val results = mutableListOf<Result<Unit>>()
        val queue = DeviceCommandQueue(this, { target }, { pending = it }, { results += it })
        val open = CoverAction.OPEN
        val stopAction = CoverAction.STOP
        queue.send(cover, open.service, pending = open.progress)
        runCurrent()
        assertEquals(open.progress, pending[cover.id])
        queue.send(cover, stopAction.service, pending = stopAction.progress, interruptPending = true)
        runCurrent()
        queue.send(cover, stopAction.service, pending = stopAction.progress, interruptPending = true)
        runCurrent()
        assertEquals(listOf(open.service, stopAction.service), sent)
        assertEquals(stopAction.progress, pending[cover.id])
        assertTrue(results.isEmpty())
        stop.complete(Unit)
        runCurrent()
        assertTrue(pending.isEmpty())
        assertTrue(results.single().isSuccess)
    }

    @Test fun unconfirmedCommandsExpireAndClearPending() = runTest {
        val player = Entity("media_player.test", "off")
        val target = FakeTransport(player)
        var pending = emptyMap<String, String>()
        val results = mutableListOf<Result<Unit>>()
        val queue = DeviceCommandQueue(this, { target }, { pending = it }, { results += it })
        queue.send(player, "turn_on", matches = { it.state == "idle" }, confirmWithinMillis = 15_000)
        runCurrent()
        advanceTimeBy(14_999)
        assertTrue(player.id in pending)
        advanceTimeBy(1)
        runCurrent()
        assertTrue(pending.isEmpty())
        assertEquals("Home Assistant hasn't confirmed the change", results.single().exceptionOrNull()?.message)
    }

    @Test fun historyFailureKeepsTheLastGraphAndManualRetryBypassesBackoff() = runTest {
        val id = "sensor.test"
        val history = GraphHistory(0, 2, listOf(GraphPoint(1, 4.0)))
        val target = FakeTransport()
        var count = 0
        target.readHistory = {
            count++
            if (count == 2) throw HaProblem("History unavailable")
            history
        }
        var views = emptyMap<String, TrendState>()
        val trends = PanelTrends(this, { currentTime }, { target }) { views = it }
        trends.keep(setOf(id))
        trends.refresh(id)
        runCurrent()
        assertEquals(history, views[id]?.history)
        advanceTimeBy(trendRefreshMillis)
        trends.refresh(id)
        runCurrent()
        assertEquals("History is stale", views[id]?.message(online = true))
        assertEquals(history, views[id]?.history)
        trends.refresh(id)
        runCurrent()
        assertEquals(2, count)
        trends.refresh(id, force = true)
        runCurrent()
        assertEquals(3, count)
        assertFalse(checkNotNull(views[id]).failed)
        assertEquals("History is stale", views[id]?.message(online = false))
    }

    @Test fun pausedPanelDropsRemoteActionsWithoutRestartingItsConnection() = runTest {
        val transport = FakeTransport()
        val received = mutableListOf<PanelCommand>()
        val session = PanelHaSession<FakeTransport>(
            backgroundScope, {}, {}, { received += it }, {}, {}, { throw it }, { _, _ -> },
        )
        val launch = PanelCommand.LaunchApp("org.example.player")
        session.replace(transport, emptySet(), "test-webhook")
        session.visible(true)
        runCurrent()
        transport.panelCommands.emit(launch)
        runCurrent()
        session.resumed(true)
        transport.panelCommands.emit(PanelCommand.Wake)
        runCurrent()
        session.resumed(false)
        transport.panelCommands.emit(launch)
        transport.panelCommands.emit(PanelCommand.Sleep)
        runCurrent()
        assertEquals(listOf(PanelCommand.Wake), received)
        assertEquals(transport, session.onlineClient)

        session.resumed(true)
        transport.panelCommands.emit(launch)
        runCurrent()
        assertEquals(listOf(PanelCommand.Wake, launch), received)
        assertEquals(1, transport.starts)
        assertEquals(0, transport.stops)
        session.visible(false)
        assertFalse(session.interactive)
    }

    @Test fun catalogueIsReloadableAfterDisconnectAndOldSessionCannotPublish() = runTest {
        val first = FakeTransport()
        val second = FakeTransport()
        var requested = 0
        first.readCatalogue = { requested++; awaitCancellation() }
        val expected = Catalogue(areas = listOf(Area("test", "Test")))
        second.readCatalogue = { expected }
        val updates = mutableListOf<Catalogue>()
        val loading = mutableListOf<Boolean>()
        val session = PanelHaSession<FakeTransport>(
            backgroundScope, {}, {}, {}, { updates += it }, { loading += it }, { throw it }, { _, _ -> },
        )
        session.replace(first, setOf("sensor.test"), null)
        session.visible(true)
        runCurrent()
        session.loadCatalogue()
        runCurrent()
        first.connectionState.value = HaConnectionState(Link.CONNECTING)
        runCurrent()
        first.connectionState.value = HaConnectionState(Link.ONLINE)
        runCurrent()
        session.loadCatalogue()
        runCurrent()
        assertEquals(2, requested)
        session.replace(second, emptySet(), null)
        runCurrent()
        session.loadCatalogue()
        runCurrent()
        assertEquals(listOf(expected), updates)
        assertEquals(listOf(true, false, true, false, true, false), loading)
        assertEquals(1, first.stops)
        assertEquals(1, second.starts)
    }

    private class FakeTransport(vararg entities: Entity) : HaPanelTransport {
        override val connectionState = MutableStateFlow(HaConnectionState(Link.ONLINE, entities.associateBy(Entity::id)))
        override val panelRemoteState = MutableStateFlow(PanelRemoteState.DISABLED)
        override val panelCommands = MutableSharedFlow<PanelCommand>()
        var readCatalogue: suspend () -> Catalogue = { Catalogue() }
        var readHistory: suspend () -> GraphHistory = { error("Unexpected history request") }
        var send: suspend (String) -> Unit = {}
        var starts = 0
        var stops = 0

        override fun start() { starts++ }
        override fun stop() { stops++ }
        override fun retry() = Unit
        override fun select(ids: Set<String>) = Unit
        override fun setPanelWebhook(webhookId: String?) = Unit
        override suspend fun catalogue() = readCatalogue()
        override suspend fun history(entity: String) = readHistory()
        override suspend fun command(entity: String, domain: String, service: String, values: JSONObject) = send(service)
    }
}
