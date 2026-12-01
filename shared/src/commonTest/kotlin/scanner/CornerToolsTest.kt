package scanner

import kotlin.test.*
import scanner.model.PageEdits
import scanner.model.Point

class CornerToolsTest {
    @Test fun movesByImagePixelsAndKeepsOtherCorners() {
        val original = PageEdits().corners
        val moved = nudgeCorner(original, 0, 1, 10, 1000, 2000)
        assertEquals(Point(.001f,.005f),moved[0])
        assertEquals(original.drop(1),moved.drop(1))
        assertEquals(Point(0f,0f),original[0])
    }
    @Test fun clampsToImageAndRejectsCrossing() {
        val original = PageEdits().corners
        assertEquals(original,nudgeCorner(original,0,-10,-10,100,100))
        assertEquals(original,nudgeCorner(original,0,100,100,100,100))
        assertEquals(original,nudgeCorner(original,-1,1,1,100,100))
        assertEquals(original,nudgeCorner(original,0,1,1,0,100))
    }
}
