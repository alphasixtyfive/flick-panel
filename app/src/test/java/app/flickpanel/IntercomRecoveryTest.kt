package app.flickpanel

import app.flickpanel.camera.CameraAudio
import app.flickpanel.camera.IntercomConnectionProblem
import app.flickpanel.camera.awaitTalkOff
import app.flickpanel.camera.connectIntercom
import app.flickpanel.config.CameraActionKind
import app.flickpanel.ha.Entity
import app.flickpanel.ha.cameraActionKind
import app.flickpanel.ha.cameraActionReady
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class IntercomRecoveryTest {
    @Test
    fun aTransientReadOnlyFailureGetsOneRetry() = runTest {
        var attempts = 0
        var retries = 0
        connectIntercom(allowRetry = { true }, onRetry = { retries++ }) {
            if (++attempts == 1) throw IntercomConnectionProblem("First frame timed out")
        }
        assertEquals(2, attempts)
        assertEquals(1, retries)
    }

    @Test
    fun retryStopsAfterTheSecondAttempt() = runTest {
        var attempts = 0
        val failure = runCatching {
            connectIntercom(allowRetry = { true }, onRetry = {}) {
                attempts++
                throw IntercomConnectionProblem("Transport interrupted")
            }
        }.exceptionOrNull()
        assertTrue(failure is IntercomConnectionProblem)
        assertEquals(2, attempts)
    }

    @Test
    fun disabledRetriesAndPermanentErrorsEndTheAttemptImmediately() = runTest {
        for ((allowRetry, temporary) in listOf(false to true, true to false)) {
            var attempts = 0
            var retries = 0
            val failure = runCatching {
                connectIntercom(allowRetry = { allowRetry }, onRetry = { retries++ }) {
                    attempts++
                    throw IntercomConnectionProblem("Unavailable", retryable = temporary)
                }
            }.exceptionOrNull()
            assertTrue(failure is IntercomConnectionProblem)
            assertEquals(1, attempts)
            assertEquals(0, retries)
        }
    }

    @Test
    fun networkInterruptionReleasesTheOldPeerBeforeReconnecting() = runTest {
        val events = mutableListOf<String>()
        var live = false
        connectIntercom(allowRetry = { live }, onRetry = { events += "retry" }) {
            events += "open"
            if (!live) {
                try {
                    live = true
                    throw IntercomConnectionProblem("Camera media connection lost")
                } finally { events += "close" }
            }
        }
        assertEquals(listOf("open", "close", "retry", "open"), events)
    }

    @Test
    fun anOldTalkRequestCannotEnableTheNewMicrophone() = runTest {
        val audio = MutableStateFlow(CameraAudio(talk = true))
        val waiting = launch { audio.awaitTalkOff() }
        runCurrent()
        audio.value = CameraAudio(listen = true, talk = true)
        runCurrent()
        assertTrue(waiting.isActive)
        audio.value = CameraAudio(listen = true)
        runCurrent()
        assertTrue(waiting.isCompleted)
    }

    @Test
    fun cancellationDuringBackoffPreventsReconnection() = runTest {
        var attempts = 0
        val playback = launch {
            connectIntercom(allowRetry = { true }, onRetry = {}) {
                attempts++
                throw IntercomConnectionProblem("Network interrupted")
            }
        }
        advanceTimeBy(100)
        playback.cancelAndJoin()
        advanceTimeBy(60_000)
        assertEquals(1, attempts)
    }

    @Test
    fun gateSelectionAndExecutionUseTheSameCapability() {
        val gate = Entity("cover.entry", "closed", JSONObject("""{"device_class":"gate","supported_features":1}"""))
        assertEquals(CameraActionKind.OPEN_GATE, gate.cameraActionKind)
        assertTrue(gate.cameraActionReady)
        assertFalse(gate.copy(state = "open").cameraActionReady)

        val unsupported = gate.copy(attributes = JSONObject("""{"device_class":"gate","supported_features":2}"""))
        assertNull(unsupported.cameraActionKind)
        assertFalse(unsupported.cameraActionReady)
        assertEquals(CameraActionKind.RUN, Entity("script.announce", "off").cameraActionKind)
        assertEquals(CameraActionKind.TOGGLE, Entity("light.entry", "off").cameraActionKind)
    }
}
