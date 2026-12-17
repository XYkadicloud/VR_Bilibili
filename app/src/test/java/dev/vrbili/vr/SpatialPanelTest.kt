package dev.vrbili.vr

import org.junit.Assert.*
import org.junit.Test

class SpatialPanelTest {
    private val source = PanelSource(100f, 50f, 900f, 500f)

    @Test fun rotatedSideWindowMapsRayBackToItsOwnPixels() {
        val panel = SpatialPanel("right", source, 2.25f, .15f, -3.15f, 1.3f, -35f)
        for (point in listOf(200f to 100f, 500f to 275f, 800f to 450f)) {
            val world = panel.point(point.first, point.second)
            val hit = panel.intersect(world[0], world[1], world[2])!!
            assertEquals(point.first, hit.pixelX, .01f)
            assertEquals(point.second, hit.pixelY, .01f)
        }
    }

    @Test fun gapsAndBackOfWindowDoNotReceiveGaze() {
        val panel = SpatialPanel("main", source, 0f, 0f, -3f, 2.8f)
        assertNull(panel.intersect(5f, 0f, -3f))
        assertNull(panel.intersect(0f, 0f, 1f))
        assertNull(panel.intersect(Float.NaN, 0f, -1f))
    }

    @Test fun overlappingWindowsDispatchToNearestSurface() {
        val front = SpatialPanel("front", source, 0f, 0f, -2f, 2f)
        val back = front.copy(id = "back", z = -3f)
        assertEquals("front", SpatialPanel.nearest(listOf(back, front), 0f, 0f, -1f)?.panel?.id)
    }

    @Test fun cinemaHidesSideWindowsAndPlacesControlsBelowScreen() {
        val rects = mapOf("main" to source, "left" to source, "right" to source,
            "controls" to PanelSource(100f, 600f, 1100f, 800f), "dock" to source)
        val panels = SpatialPanel.layout(rects, true)
        assertEquals(setOf("main", "controls"), panels.map { it.id }.toSet())
        val main = panels.first { it.id == "main" }
        val controls = panels.first { it.id == "controls" }
        assertTrue(controls.y + controls.height / 2f < main.y - main.height / 2f)
        assertEquals(4.8f, main.width, .001f)
    }

    @Test fun workspaceSeparatesFiveSurfacesAndPreservesAspect() {
        val rects = listOf("main", "left", "right", "controls", "dock").associateWith { source }
        val panels = SpatialPanel.layout(rects, false)
        assertEquals(5, panels.size)
        assertTrue(panels.first { it.id == "left" }.yawDegrees > 0f)
        assertTrue(panels.first { it.id == "right" }.yawDegrees < 0f)
        for (panel in panels) assertEquals(source.width / source.height, panel.width / panel.height, .001f)
    }
}
