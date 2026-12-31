package dev.mox.eq

import dev.mox.eq.core.NowPlaying
import dev.mox.eq.ui.KnobGesture
import androidx.compose.ui.geometry.Offset
import kotlin.math.cos
import kotlin.math.sin
import org.junit.Assert.*
import org.junit.Test

class PlaybackGestureTest {
    @Test fun tenSecondForwardAndBackwardStayInsideTrack() {
        assertEquals(30_000L, NowPlaying.clampPosition(20_000L + 10_000L, 60_000L))
        assertEquals(10_000L, NowPlaying.clampPosition(20_000L - 10_000L, 60_000L))
        assertEquals(0L, NowPlaying.clampPosition(5_000L - 10_000L, 60_000L))
        assertEquals(60_000L, NowPlaying.clampPosition(55_000L + 10_000L, 60_000L))
    }
    @Test fun upperHoldScrubsAtTwiceElapsedTimeBothWays() {
        assertEquals(22_000L, NowPlaying.scrubTarget(20_000L, 1, 1_000L, 60_000L))
        assertEquals(18_000L, NowPlaying.scrubTarget(20_000L, -1, 1_000L, 60_000L))
        assertEquals(0L, NowPlaying.scrubTarget(1_000L, -1, 1_000L, 60_000L))
        assertEquals(60_000L, NowPlaying.scrubTarget(59_000L, 1, 1_000L, 60_000L))
    }
    @Test fun circularKnobRecognisesBothDirectionsWithoutAngleWrapJumps() {
        for (direction in listOf(1f, -1f)) {
            val gesture = KnobGesture()
            val centre = Offset(50f, 50f)
            fun point(angle: Float) = centre + Offset(cos(angle) * 40f, sin(angle) * 40f)
            var before = point(3f)
            var circularSteps = 0
            for (i in 1..80) {
                val at = point(3f + direction * i * .07f)
                val turn = gesture.turn(at, at - before, centre, 4f)
                if (turn != null) {
                    assertTrue(turn * direction > 0f)
                    assertTrue(kotlin.math.abs(turn) < .1f)
                    circularSteps++
                }
                before = at
            }
            assertTrue(circularSteps > 40)
        }
    }
    @Test fun straightKnobDragDoesNotBecomeCircular() {
        val gesture = KnobGesture()
        for (i in 1..30) assertNull(gesture.turn(Offset(10f + i * 4f, 50f), Offset(4f, 0f), Offset(50f, 50f), 4f))
    }
    @Test fun recognisedCircleReportsTheAngleTravelledBeforeIt() {
        val gesture = KnobGesture()
        val centre = Offset(50f, 50f)
        fun point(angle: Float) = centre + Offset(cos(angle) * 40f, sin(angle) * 40f)
        var before = point(1.5f)
        var total = 0f
        var last = 1.5f
        for (i in 1..40) {
            last = 1.5f + i * .07f
            val at = point(last)
            val turn = gesture.turn(at, at - before, centre, 4f)
            total += (gesture.caughtUp ?: 0f) + (turn ?: 0f)
            before = at
        }
        assertEquals(last - 1.5f, total, .01f)
    }
}
