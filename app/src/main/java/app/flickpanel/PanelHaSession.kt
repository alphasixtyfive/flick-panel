package app.flickpanel

import app.flickpanel.ha.Catalogue
import app.flickpanel.ha.HaConnectionState
import app.flickpanel.ha.HaPanelTransport
import app.flickpanel.ha.Link
import app.flickpanel.ha.PanelCommand
import app.flickpanel.ha.PanelRemoteState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

/** Coordinates the current connection and discards work from a replaced connection. */
internal class PanelHaSession<T : HaPanelTransport>(
    private val scope: CoroutineScope,
    private val onConnection: (HaConnectionState) -> Unit,
    private val onRemoteState: (PanelRemoteState) -> Unit,
    private val onRemoteCommand: (PanelCommand) -> Unit,
    private val onCatalogue: (Catalogue) -> Unit,
    private val onCatalogueLoading: (Boolean) -> Unit,
    private val reportFailure: (Exception) -> Unit,
    private val publishTelemetry: suspend (T, String) -> Unit,
) {
    var client: T? = null
        private set
    var foreground: Boolean = false
        private set
    var interactive: Boolean = false
        private set
    val onlineClient get() = client?.takeIf { foreground && it.connectionState.value.link == Link.ONLINE }
    private var observers: Job? = null
    private var telemetry: Job? = null
    private var catalogue: Job? = null

    fun replace(next: T, ids: Set<String>, webhookId: String?) {
        observers?.cancel()
        cancelCatalogue()
        client?.stop()
        client = next
        setWebhook(webhookId)
        next.select(ids)
        observers = scope.launch {
            launch {
                next.connectionState.collect { state ->
                    if (client !== next) return@collect
                    if (state.link != Link.ONLINE) cancelCatalogue()
                    onConnection(state)
                }
            }
            launch { next.panelRemoteState.collect { if (client === next) onRemoteState(it) } }
            next.panelCommands.collect { if (client === next && interactive) onRemoteCommand(it) }
        }
        if (foreground) next.start()
    }

    fun visible(value: Boolean) {
        if (foreground == value) return
        foreground = value
        if (value) client?.start() else {
            interactive = false
            cancelCatalogue()
            client?.stop()
        }
    }

    // Keep the socket alive behind Android dialogs, but discard commands received while paused.
    fun resumed(value: Boolean) {
        interactive = foreground && value
    }

    fun setWebhook(webhookId: String?) {
        val active = client ?: return
        telemetry?.cancel()
        active.setPanelWebhook(webhookId)
        telemetry = webhookId?.let { scope.launch { publishTelemetry(active, it) } }
    }

    fun loadCatalogue() {
        val active = onlineClient ?: return
        if (catalogue != null) return
        val request = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val output = active.catalogue()
                if (catalogue === coroutineContext[Job] && onlineClient === active) onCatalogue(output)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (catalogue === coroutineContext[Job] && onlineClient === active) reportFailure(failure)
            } finally {
                if (catalogue === coroutineContext[Job]) {
                    catalogue = null
                    onCatalogueLoading(false)
                }
            }
        }
        catalogue = request
        onCatalogueLoading(true)
        request.start()
    }

    private fun cancelCatalogue() {
        val request = catalogue ?: return
        catalogue = null
        request.cancel()
        onCatalogueLoading(false)
    }
}
