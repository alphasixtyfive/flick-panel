package app.flickpanel

import app.flickpanel.ha.GraphHistory
import app.flickpanel.ha.HaPanelTransport
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch

internal const val trendRefreshMillis = 60_000L

internal data class TrendState(
    val history: GraphHistory? = null,
    val refreshing: Boolean = false,
    val failed: Boolean = false,
) {
    fun message(online: Boolean): String? = when {
        history?.points?.isNotEmpty() == true -> if (failed || !online) "History is stale" else null
        !online || failed -> "History unavailable"
        history != null -> "No history"
        else -> "Loading history…"
    }
}

internal class PanelTrends(
    private val scope: CoroutineScope,
    private val now: () -> Long,
    private val client: () -> HaPanelTransport?,
    private val onChange: (Map<String, TrendState>) -> Unit,
) {
    private val requests = mutableMapOf<String, Job>()
    private val attempts = mutableMapOf<String, Long>()
    private var states = emptyMap<String, TrendState>()
    private var selected = emptySet<String>()

    fun refresh(id: String, force: Boolean = false) {
        val active = client() ?: return
        if (id !in selected || id in requests) return
        val started = now()
        if (!force && attempts[id]?.let { started - it < trendRefreshMillis } == true) return
        attempts[id] = started
        val previous = states[id] ?: TrendState()
        val job = scope.launch(start = CoroutineStart.LAZY) {
            try {
                val history = active.history(id)
                if (requests[id] === coroutineContext[Job] && client() === active) {
                    set(id, TrendState(history = history))
                }
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                if (requests[id] === coroutineContext[Job] && client() === active) {
                    set(id, previous.copy(refreshing = false, failed = true))
                }
            } finally {
                if (requests[id] === coroutineContext[Job]) {
                    requests.remove(id)
                    if (states[id]?.refreshing == true) set(id, previous.copy(refreshing = false))
                }
            }
        }
        requests[id] = job
        set(id, previous.copy(refreshing = true))
        job.start()
    }

    fun keep(ids: Set<String>) {
        selected = ids
        for (id in requests.keys.filterNot(ids::contains)) requests.remove(id)?.cancel()
        attempts.keys.retainAll(ids)
        publish(states.filterKeys(ids::contains))
    }

    fun pause() {
        val active = requests.values.toList()
        requests.clear()
        active.forEach(Job::cancel)
        attempts.clear()
        publish(states.mapValues { (_, state) -> state.copy(refreshing = false) })
    }

    private fun set(id: String, state: TrendState) = publish(states + (id to state))

    private fun publish(next: Map<String, TrendState>) {
        if (states == next) return
        states = next
        onChange(next)
    }
}
