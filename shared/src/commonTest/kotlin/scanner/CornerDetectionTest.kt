package scanner

import kotlin.test.*
import scanner.model.Point

class CornerDetectionTest {
    @Test fun suggestsPaperEdgesAndIgnoresPrintedText() {
        val pixels = IntArray(120*160) { index ->
            val x=index%120;val y=index/120
            if (x in 20..99 && y in 25..134 && !(x in 35..75 && y%15==0)) 235 else 40
        }
        val corners = assertNotNull(detectPaperCorners(pixels,120,160))
        val expected=listOf(Point(20f/119,25f/159),Point(99f/119,25f/159),Point(99f/119,134f/159),Point(20f/119,134f/159))
        expected.zip(corners).forEach { (a,b) -> assertEquals(a.x,b.x,.015f);assertEquals(a.y,b.y,.015f) }
    }
    @Test fun refusesBlankLowContrastAndFrameFillingImages() {
        assertNull(detectPaperCorners(IntArray(10000){240},100,100))
        assertNull(detectPaperCorners(IntArray(10000){if(it%100 in 20..79 && it/100 in 20..79)220 else 210},100,100))
        assertNull(detectPaperCorners(IntArray(10000){if(it%100<80)230 else 40},100,100))
    }
    @Test fun refusesCircularObjects() {
        assertNull(detectPaperCorners(IntArray(10000){val x=it%100-50;val y=it/100-50;if(x*x+y*y<35*35)240 else 20},100,100))
    }
    @Test fun detectsPerspectivePage() {
        val image=IntArray(120*160){i -> val x=i%120;val y=i/120; if(y in 20..140 && x>=20+(y-20)/12 && x<=100-(y-20)/15)240 else 30}
        val corners=assertNotNull(detectPaperCorners(image,120,160))
        assertTrue(corners[0].x < corners[3].x)
        assertTrue(corners[1].x > corners[2].x)
    }
}
