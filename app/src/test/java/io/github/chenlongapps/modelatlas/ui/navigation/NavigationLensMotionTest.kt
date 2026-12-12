package io.github.chenlongapps.modelatlas.ui.navigation

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationLensMotionTest {
    @Test fun tapEdgesStretchThenCompressAtTheSameTimeAcrossRefreshRates() {
        fun trace(hz: Int, distance: Float): List<Float> {
            val spec = NavigationLensSpec()
            val center = NavigationLensSpring().apply { target = distance }
            val right = NavigationLensSpring()
            val left = NavigationLensSpring()
            val dt = 1f / hz
            return List(hz) {
                val x = center.value
                val v = center.velocity
                center.step(dt, spec.travelStiffness, spec.travelDampingRatio)
                right.travelEdge(1f, x, v, center, true, spec, dt)
                left.travelEdge(-1f, x, v, center, false, spec, dt)
                boundedEdge(right.value, spec.stretchLimit) + boundedEdge(left.value, spec.stretchLimit)
            }
        }
        for (distance in listOf(1f, 3f)) {
            val sixty = trace(60, distance)
            val fast = trace(120, distance)
            sixty.forEachIndexed { index, width -> assertEquals(width, fast[2 * index + 1], 0.001f) }
            assertTrue(sixty.max() in 0.14f..0.30f)
            assertTrue(sixty.min() in -0.065f..-0.015f)
            assertEquals(0f, sixty.last(), 0.001f)
        }
    }

    @Test fun springResponseIsFrameRateIndependent() {
        val sixty = NavigationLensSpring(0f).apply { target = 1f }
        repeat(60) { sixty.step(1f / 60f, 340f, 0.88f) }
        val oneTwenty = NavigationLensSpring(0f).apply { target = 1f }
        repeat(120) { oneTwenty.step(1f / 120f, 340f, 0.88f) }
        assertEquals(sixty.value, oneTwenty.value, 0.002f)
        assertEquals(sixty.velocity, oneTwenty.velocity, 0.01f)
    }

    @Test fun retargetKeepsCurrentVelocityInsteadOfRestarting() {
        val spring = NavigationLensSpring(0f).apply { target = 1f }
        repeat(6) { spring.step(1f / 60f, 340f, 0.88f) }
        val movingVelocity = spring.velocity
        val movingValue = spring.value
        spring.target = 3f
        assertEquals(movingValue, spring.value, 0f)
        assertEquals(movingVelocity, spring.velocity, 0f)
        spring.step(1f / 60f, 340f, 0.88f)
        assertTrue("重定向后应保留正向速度", spring.velocity > movingVelocity)
    }

    @Test fun underdampedShapeSpringOvershootsIntoASqueeze() {
        val spring = NavigationLensSpring(0f).apply {
            value = 0.08f
            target = 0f
        }
        var minimum = 0f
        repeat(90) {
            spring.step(1f / 60f, 480f, 0.58f)
            minimum = minOf(minimum, spring.value)
        }
        assertTrue("后沿收拢应短暂压过静止宽度", minimum < -0.004f)
        assertEquals(0f, spring.value, 0.0005f)
    }

    @Test fun restGeometryMatchesTheTabAndKeepsTheBaseHeight() {
        val tabs = NavigationTabGeometry(400f, 4f, 5, isRtl = false)
        val geometry = navigationLensGeometry(
            tabs = tabs,
            position = 2f,
            forwardExtra = 0f,
            backwardExtra = 0f,
            press = 0f,
            lift = 0f,
            baseHeight = 56f,
            spec = NavigationLensSpec(),
        )
        assertEquals(tabs.itemWidth, geometry.width, 0.01f)
        assertEquals(56f, geometry.height, 0.01f)
        assertEquals(tabs.logicalX(tabs.center(2f)), geometry.centerX, 0.01f)
    }

    @Test fun leadingEdgeStretchesMoreThanTheTrailingEdge() {
        val tabs = NavigationTabGeometry(400f, 4f, 5, isRtl = false)
        val rest = navigationLensGeometry(tabs, 2f, 0f, 0f, 0f, 0f, 56f, NavigationLensSpec())
        val moving = navigationLensGeometry(tabs, 3f, 0.07f, 0.02f, 0f, 0f, 56f, NavigationLensSpec())
        assertTrue(moving.right - tabs.logicalX(tabs.center(3f)) > tabs.itemWidth / 2f)
        assertTrue(moving.right - tabs.logicalX(tabs.center(3f)) > tabs.logicalX(tabs.center(3f)) - moving.left)
        assertEquals(tabs.itemWidth, rest.width, 0.01f)
    }

    @Test fun rtlMirrorsTheLeadingEdgeWithoutChangingTheSpringValues() {
        val ltr = NavigationTabGeometry(400f, 4f, 5, isRtl = false)
        val rtl = NavigationTabGeometry(400f, 4f, 5, isRtl = true)
        val ltrGeometry = navigationLensGeometry(ltr, 2f, 0.07f, 0.02f, 0f, 0f, 56f, NavigationLensSpec())
        val rtlGeometry = navigationLensGeometry(rtl, 2f, 0.07f, 0.02f, 0f, 0f, 56f, NavigationLensSpec())
        assertEquals(ltrGeometry.left, 400f - rtlGeometry.right, 0.01f)
        assertEquals(ltrGeometry.right, 400f - rtlGeometry.left, 0.01f)
        assertEquals(ltrGeometry.height, rtlGeometry.height, 0.01f)
    }

    @Test fun pressingExpandsTheLensWithoutMovingItsCentre() {
        val tabs = NavigationTabGeometry(400f, 4f, 5, isRtl = false)
        val rest = navigationLensGeometry(tabs, 2f, 0f, 0f, 0f, 0f, 56f, NavigationLensSpec())
        val pressed = navigationLensGeometry(tabs, 2f, 0f, 0f, 1f, 1f, 56f, NavigationLensSpec())
        assertTrue(pressed.width > rest.width)
        assertTrue(pressed.height > rest.height)
        assertEquals(rest.centerX, pressed.centerX, 0.01f)
    }

    @Test fun trailingCornerTightensOnTheTrailingSideOnly() {
        val spec = NavigationLensSpec()
        assertEquals(50, navigationLensTrailPercent(0f, 0f, spec.stretchLimit))
        val symmetric = navigationLensTrailPercent(0.05f, 0.05f, spec.stretchLimit)
        assertEquals(50, symmetric)
        val moving = navigationLensTrailPercent(0.07f, 0.02f, spec.stretchLimit)
        assertTrue(moving < 50)
        assertTrue(moving >= 36)
    }

    @Test fun iconFillFollowsLensCoverage() {
        assertEquals(1f, navigationLensCoverage(2f, 2), 0.001f)
        assertEquals(0f, navigationLensCoverage(2f, 0), 0.001f)
        assertTrue(navigationLensCoverage(2.2f, 2) > navigationLensCoverage(2.4f, 2))
        assertFalse(navigationLensCoverage(2.5f, 2) > 0.99f)
    }
}
