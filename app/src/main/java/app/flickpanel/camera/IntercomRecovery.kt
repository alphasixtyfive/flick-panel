package app.flickpanel.camera

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first

internal class IntercomConnectionProblem(message: String, val retryable: Boolean = true) : Exception(message)

/** A new peer must see Talk off before it can start recording, even if the old UI state is replayed. */
internal suspend fun StateFlow<CameraAudio>.awaitTalkOff() { first { !it.talk } }

internal suspend fun connectIntercom(
    allowRetry: () -> Boolean,
    onRetry: (IntercomConnectionProblem) -> Unit,
    connect: suspend () -> Unit,
) {
    try {
        connect()
    } catch (problem: IntercomConnectionProblem) {
        currentCoroutineContext().ensureActive()
        if (!problem.retryable || !allowRetry()) throw problem
        onRetry(problem)
        delay(350)
        connect()
    }
}
