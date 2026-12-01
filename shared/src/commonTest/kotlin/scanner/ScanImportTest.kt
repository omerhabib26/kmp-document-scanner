package scanner

import kotlin.test.*
import scanner.model.*

class ScanImportTest {
    private var sequence = 0
    private fun id() = "id-${sequence++}"
    @Test fun batchCreatesOneDocumentInOrderWithNeutralEdits() {
        val result = Library().addScannedPages(listOf("one.image","two.image"), null, 0, ::id)
        assertEquals("scan_1970-01-01_000000",result.document.name)
        assertEquals(listOf("one.image","two.image"),result.document.pages.map { it.original })
        assertTrue(result.document.pages.all { it.edits == PageEdits() && validCorners(it.edits.corners) })
        assertEquals(0,result.firstNewPage)
        assertEquals(result.library,LibraryCodec.decode(LibraryCodec.encode(result.library)))
    }
    @Test fun appendPreservesExistingEditsAndStartsAtFirstNewPage() {
        val original=ScanPage("page","old.image",PageEdits(filter=ScanFilter.BlackWhite,quarterTurns=1))
        val library=Library(listOf(ScanDocument("doc","Invoice",7,listOf(original))),Preferences(quality="High"))
        val result=library.addScannedPages(listOf("one.image","two.image"),"doc",9,::id)
        assertEquals(listOf(original)+result.document.pages.drop(1),result.document.pages)
        assertEquals(listOf("old.image","one.image","two.image"),result.document.pages.map { it.original })
        assertEquals("Invoice",result.document.name);assertEquals(7,result.document.createdAt)
        assertEquals(1,result.firstNewPage);assertEquals(library.preferences,result.library.preferences)
    }
    @Test fun rejectsEmptyDuplicateAndStaleTargetBatches() {
        assertFailsWith<IllegalArgumentException> { Library().addScannedPages(emptyList(),null,0,::id) }
        assertFailsWith<IllegalArgumentException> { Library().addScannedPages(listOf("a","a"),null,0,::id) }
        assertFails { Library().addScannedPages(listOf("a"),"missing",0,::id) }
    }
    @Test fun timestampCollisionsAndExportCollisionsGetReadableSuffixes() {
        val first=Library().addScannedPages(listOf("a"),null,0,::id)
        val next=first.library.addScannedPages(listOf("b"),null,0,::id)
        assertEquals("scan_1970-01-01_000000 (1)",next.document.name)
        assertEquals("invoice_p1 (2).jpg",uniqueName("invoice_p1.jpg",setOf("invoice_p1.jpg","invoice_p1 (1).jpg")))
        assertEquals("scan",safeExportName(".."))
        assertFalse(safeExportName("../folder/name").contains('/'))
    }
    @Test fun a4FitPreservesContentAndAspectInBothOrientations() {
        val portrait=fitOnA4(400f,800f)
        assertEquals(595.28f,portrait.pageWidth);assertEquals(841.89f,portrait.pageHeight)
        assertEquals(.5f,portrait.width/portrait.height,.001f)
        assertTrue(portrait.left>0);assertEquals(0f,portrait.top,.001f)
        val landscape=fitOnA4(800f,400f)
        assertEquals(841.89f,landscape.pageWidth);assertEquals(595.28f,landscape.pageHeight)
        assertEquals(2f,landscape.width/landscape.height,.001f)
        assertTrue(landscape.top>0);assertEquals(0f,landscape.left,.001f)
        assertFailsWith<IllegalArgumentException>{fitOnA4(0f,300f)}
    }
}
