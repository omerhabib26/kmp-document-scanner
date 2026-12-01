package scanner

import kotlin.test.*
import scanner.model.*

class DocumentsTest {
    @Test fun originalsAndEditsSurviveRestart() {
        val edits = PageEdits(filter = ScanFilter.BlackWhite, brightness = .2f, quarterTurns = 3)
        val library = Library(listOf(ScanDocument("d", "Receipt", 42, listOf(ScanPage("p", "private/original.jpg", edits)))))
        assertEquals(library, LibraryCodec.decode(LibraryCodec.encode(library)))
    }
    @Test fun rejectsCrossedAndDegenerateCorners() {
        assertTrue(validCorners(PageEdits().corners))
        assertFalse(validCorners(listOf(Point(0f,0f),Point(1f,1f),Point(1f,0f),Point(0f,1f))))
        assertFalse(validCorners(List(4) { Point(.5f,.5f) }))
        assertFalse(validCorners(listOf(Point(Float.NaN,0f),Point(1f,0f),Point(1f,1f),Point(0f,1f))))
    }
    @Test fun reorderingKeepsOriginalPageIdentityAndEdits() {
        val pages = (1..3).map { ScanPage("$it", "$it.jpg") }
        val document = ScanDocument("d", "Notes", 42, pages)
        assertEquals(listOf(pages[1],pages[2],pages[0]), document.movePage(0,2).pages)
        assertEquals(document, document.movePage(-1,2))
    }
    @Test fun invalidSavedDataIsNotSilentlyAnEmptyLibrary() {
        assertFails { LibraryCodec.decode("not-json") }
        assertFails { LibraryCodec.decode(LibraryCodec.encode(Library(listOf(ScanDocument("d","Empty",0,emptyList()))))) }
    }
}

class ScanFallbackTest {
    @kotlin.test.Test fun fallbackCornersAreAValidInsetCrop() {
        kotlin.test.assertTrue(scanner.model.validCorners(scanner.model.fallbackCorners))
        kotlin.test.assertTrue(scanner.model.fallbackCorners.all { it.x in .04f..0.96f && it.y in .04f..0.96f })
    }
}
