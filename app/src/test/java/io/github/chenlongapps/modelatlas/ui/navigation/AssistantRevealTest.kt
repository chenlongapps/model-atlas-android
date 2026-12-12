package io.github.chenlongapps.modelatlas.ui.navigation

import androidx.compose.animation.core.TargetBasedAnimation
import androidx.compose.animation.core.VectorConverter
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import org.junit.Assert.assertEquals
import org.junit.Test

class AssistantRevealTest {
    @Test fun fastTapAndHeldReleaseStayWithinElasticEnvelope() {
        for (hz in listOf(60, 120)) for (start in listOf(0f, 1f)) {
            val release = TargetBasedAnimation(
                assistantReleaseSpring, Float.VectorConverter, start, 0f, assistantReleaseVelocity(start, 1f),
            )
            val frames = (0..hz).map { release.getValueFromNanos(it * 1_000_000_000L / hz) }
            val widths = frames.map(::assistantScaleX)
            val heights = frames.map(::assistantScaleY)
            org.junit.Assert.assertTrue(widths.max() in 1.05f..1.07f)
            org.junit.Assert.assertTrue(heights.max() in 1.03f..1.05f)
            org.junit.Assert.assertTrue(widths.min() in 0.975f..0.99f)
            org.junit.Assert.assertTrue(heights.min() in 0.98f..0.995f)
            assertEquals(1f, widths.last(), 0.001f)
            assertEquals(1f, heights.last(), 0.001f)
        }
    }

    @Test fun reachesFarthestCornerFromEitherSideInPortraitOrLandscape() {
        assertEquals(850f, assistantRevealEndRadius(Offset(360f, 770f), Size(400f, 840f)), .01f)
        assertEquals(850f, assistantRevealEndRadius(Offset(40f, 770f), Size(400f, 840f)), .01f)
        assertEquals(850f, assistantRevealEndRadius(Offset(770f, 360f), Size(840f, 400f)), .01f)
    }

    @Test fun stillCoversContainerIfAnchorLiesOutsideIt() {
        assertEquals(500f, assistantRevealEndRadius(Offset(-100f, 300f), Size(300f, 200f)), .01f)
    }
}
