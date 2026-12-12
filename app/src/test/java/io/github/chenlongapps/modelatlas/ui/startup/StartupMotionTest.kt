package io.github.chenlongapps.modelatlas.ui.startup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class StartupMotionTest {
    @Test fun contentOverlapsTheLogoAndSettlesInOrder() = with(StartupMotion) {
        assertEquals(0f, exit(0f), 0f)
        assertEquals(1f, exit(220f), 0f)
        assertEquals(0f, title.progress(60f), 0f)
        assertEquals(0f, controls.progress(100f), 0f)
        assertEquals(0f, navigation.progress(120f), 0f)
        assertEquals(0f, card.progress(140f), 0f)
        assertTrue(title.progress(180f) > controls.progress(180f))
        assertTrue(controls.progress(180f) > card.progress(180f))
        assertTrue(card.progress(180f) > 0f && exit(180f) < 1f)
        assertEquals(1f, title.progress(340f), 0f)
        assertEquals(1f, controls.progress(380f), 0f)
        assertEquals(1f, card.progress(440f), 0f)
        assertEquals(1f, navigation.progress(470f), 0f)
    }

    @Test fun staggerIsBoundedOnTallScreens() = with(StartupMotion) {
        assertEquals(0f, card.progress(170f, 1), 0f)
        assertEquals(card.progress(170f), card.progress(200f, 1), 0f)
        assertTrue(End in 450..550)
        assertEquals(1f, card.progress(End.toFloat(), 12), 0f)
    }

    @Test fun navigationHasOnlyASmallOvershootAtBothFrameRates() = with(StartupMotion) {
        for (hz in listOf(60, 120)) {
            val trace = (0..hz).map { navigationLift(it * 1000f / hz) }
            assertEquals(0f, trace.first(), 0f)
            assertTrue(trace.max() in 1.001f..1.02f)
            assertEquals(1f, navigationLift(470f), 0f)
            assertTrue(trace.zipWithNext().all { (a, b) -> b - a in -0.01f..0.15f })
        }
    }
}
