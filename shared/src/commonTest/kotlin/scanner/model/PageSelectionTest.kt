package scanner.model

import kotlin.test.*

class PageSelectionTest {
    @Test fun rangesAreDeduplicatedAndKeepDocumentOrder() {
        assertEquals(listOf(0,2,3,4),parsePageSelection("5, 1, 3-5",5))
        assertEquals(listOf(0),parsePageSelection("1",1))
    }
    @Test fun invalidSelectionsCannotExport() {
        for (value in listOf("", "0", "6", "3-1", "1,", "1-99999999999", "x", "1,,2"))
            assertFails { parsePageSelection(value,5) }
    }
}
