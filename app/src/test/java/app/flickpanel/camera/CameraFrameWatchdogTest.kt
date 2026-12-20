package app.flickpanel.camera

import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.currentTime
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class CameraFrameWatchdogTest {
    @Test fun pendingVideoMetadataCannotKeepAnUnrenderedStreamAlive() = runTest {
        val frames = CameraFrameWatchdog(currentTime)
        var restarts = 0
        val player = launch {
            frames.awaitHlsFailure({ currentTime }) {
                restarts++
                frames.restarting(currentTime)
                true
            }
        }
        advanceTimeBy(14_999)
        frames.frame(1, currentTime)
        assertEquals(0, restarts)
        advanceTimeBy(1)
        runCurrent()
        assertEquals(1, restarts)
        advanceTimeBy(14_999)
        frames.frame(2, currentTime)
        assertTrue(player.isActive)
        advanceTimeBy(1)
        runCurrent()
        assertTrue(player.isCompleted)
        assertEquals(1, restarts)
    }

    @Test fun repeatedTimestampDoesNotHideAFrozenPicture() = runTest {
        val frames = CameraFrameWatchdog(currentTime)
        frames.frame(42, currentTime)
        frames.rendered(currentTime)
        val monitor = launch { frames.awaitStall { currentTime } }
        repeat(14) {
            advanceTimeBy(1_000)
            frames.frame(42, currentTime)
        }
        assertTrue(monitor.isActive)
        advanceTimeBy(1_000)
        runCurrent()
        assertTrue(monitor.isCompleted)
    }

    @Test fun anHourOfSlowVideoWithClockResetsSurvivesUntilFramesStopArriving() = runTest {
        fun now() = 4_000_000_000L + currentTime
        val frames = CameraFrameWatchdog(now())
        frames.rendered(now())
        val monitor = launch { frames.awaitStall(::now) }
        repeat(300) {
            advanceTimeBy(12_000)
            frames.frame(if (it % 10 < 2) 0L else (it % 10).toLong(), now())
        }
        advanceTimeBy(14_999)
        assertTrue(monitor.isActive)
        advanceTimeBy(1)
        runCurrent()
        assertTrue(monitor.isCompleted)
    }

    @Test fun dismissalCancelsTheDeadlineWithoutRestarting() = runTest {
        val frames = CameraFrameWatchdog(currentTime)
        var restarted = false
        val monitor = launch {
            frames.awaitHlsFailure({ currentTime }) { restarted = true; true }
        }
        advanceTimeBy(14_999)
        monitor.cancelAndJoin()
        advanceTimeBy(60_000)
        assertFalse(restarted)
    }
}
