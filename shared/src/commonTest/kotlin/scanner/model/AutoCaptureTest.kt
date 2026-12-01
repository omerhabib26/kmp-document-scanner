package scanner.model
import kotlin.test.*

class AutoCaptureTest {
    private val page=listOf(Point(.1f,.1f),Point(.9f,.1f),Point(.9f,.9f),Point(.1f,.9f))
    @Test fun steadyPageCapturesOnceAfterDelay() {
        val tracker=AutoCaptureTracker()
        for(time in listOf(0L,300L,600L,900L,1200L)) assertFalse(tracker.update(page,time))
        assertTrue(tracker.update(page,1500)); assertFalse(tracker.update(page,3000))
    }
    @Test fun motionLossAndClippedPagesPreventCapture() {
        val tracker=AutoCaptureTracker()
        tracker.update(page,0);tracker.update(page,600);tracker.update(null,900)
        assertFalse(tracker.update(page,1600))
        assertFalse(tracker.update(page.map{it.copy(x=it.x-.05f)},2000))
        assertFalse(tracker.update(PageEdits().corners,4000))
    }
    @Test fun batchGateRequiresPageMovementOrSustainedLoss() {
        val gate=NextPageGate();assertTrue(gate.accept(page));gate.captured(page)
        repeat(8){assertFalse(gate.accept(page))}
        assertFalse(gate.accept(null));assertFalse(gate.accept(null));assertTrue(gate.accept(null))
        gate.captured(page);assertTrue(gate.accept(page.map{it.copy(x=it.x+.2f)}))
    }
    @Test fun oldPreferencesReceiveSafeDefaultsAndNewSettingsPersist() {
        val old=LibraryCodec.decode("""{"documents":[],"preferences":{"grid":false}}""")
        assertEquals(0,old.preferences.scanTipsSeen);assertTrue(old.preferences.autoCapture)
        val updated=old.copy(preferences=old.preferences.copy(autoCapture=false,scanTipsSeen=3))
        assertEquals(updated,LibraryCodec.decode(LibraryCodec.encode(updated)))
    }
}
