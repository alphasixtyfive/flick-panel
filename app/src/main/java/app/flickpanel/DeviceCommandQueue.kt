package app.flickpanel

import app.flickpanel.ha.Entity
import app.flickpanel.ha.DeviceCommandTarget
import app.flickpanel.ha.HaProblem
import app.flickpanel.ha.Link
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject

/** Runs one command per entity and lets a cover stop supersede its current command. */
internal class DeviceCommandQueue(
    private val scope: CoroutineScope,
    private val client: () -> DeviceCommandTarget?,
    private val onPending: (Map<String, String>) -> Unit,
    private val onResult: (Result<Unit>) -> Unit,
) {
    private data class Request(val job: Job, val label: String, val interruptible: Boolean)
    private val requests = mutableMapOf<String, Request>()

    fun send(
        entity: Entity, service: String, payload: JSONObject = JSONObject(), pending: String = "Sending…",
        matches: ((Entity) -> Boolean)? = null, interruptPending: Boolean = false,
        confirmWithinMillis: Long = 4_500,
    ) {
        val active = client() ?: return
        val id = entity.id
        val current = active.connectionState.value
        if (current.link != Link.ONLINE || current.entities[id]?.available != true) return
        val previous = requests[id]
        if (previous != null && (!interruptPending || !previous.interruptible)) return

        val request = scope.launch(start = CoroutineStart.LAZY) {
            try {
                active.command(id, entity.domain, service, payload)
                if (matches != null) {
                    val confirmed = withTimeoutOrNull(confirmWithinMillis) {
                        active.connectionState.first { it.link == Link.ONLINE && it.entities[id]?.let(matches) == true }
                    }
                    if (confirmed == null) throw HaProblem("Home Assistant hasn't confirmed the change")
                }
                if (requests[id]?.job === coroutineContext[Job] && client() === active) onResult(Result.success(Unit))
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (failure: Exception) {
                if (requests[id]?.job === coroutineContext[Job] && client() === active) onResult(Result.failure(failure))
            } finally {
                if (requests[id]?.job === coroutineContext[Job]) {
                    requests.remove(id)
                    publishPending()
                }
            }
        }
        requests[id] = Request(request, pending, interruptible = !interruptPending)
        publishPending()
        previous?.job?.cancel()
        request.start()
    }

    fun cancel() {
        if (requests.isEmpty()) return
        val active = requests.values.map { it.job }
        requests.clear()
        publishPending()
        active.forEach { it.cancel() }
    }

    private fun publishPending() = onPending(requests.mapValues { (_, request) -> request.label })
}
