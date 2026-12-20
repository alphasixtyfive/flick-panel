package app.flickpanel.camera

import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive

/** One clock per playback attempt. Decoder callbacks never retain pixels or schedule work. */
internal class CameraFrameWatchdog(startedAtMillis: Long) {
    @Volatile private var lastProgress = startedAtMillis
    private var live = false
    @Volatile var lastTimestamp = 0L
        private set

    @Synchronized fun frame(timestamp: Long, nowMillis: Long): Long {
        val previous = lastTimestamp
        lastTimestamp = timestamp
        // A camera can reset its media clock or omit timestamps. Only repeated, valid
        // timestamps indicate a frozen frame. Use local elapsed time for the deadline.
        if (live && (timestamp <= 0L || timestamp != previous)) lastProgress = nowMillis
        return previous
    }

    @Synchronized fun rendered(nowMillis: Long) {
        lastProgress = nowMillis
        live = true
    }

    @Synchronized fun restarting(nowMillis: Long) {
        live = false
        lastProgress = nowMillis
    }

    /** Allow one decoder restart, including when a stream never delivers its first frame. */
    suspend fun awaitHlsFailure(now: () -> Long, restart: () -> Boolean) {
        awaitStall(now)
        if (restart()) awaitStall(now)
    }

    suspend fun awaitStall(now: () -> Long) {
        while (true) {
            currentCoroutineContext().ensureActive()
            val remaining = 15_000L - (now() - lastProgress)
            if (remaining <= 0) return
            delay(remaining)
        }
    }
}
