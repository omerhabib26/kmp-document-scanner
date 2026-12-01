package scanner.android

import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.compose.setContent
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import scanner.ScannerApp
import scanner.model.*
import java.io.ByteArrayOutputStream

class CameraWorkflowTest {
    @get:Rule val compose=createAndroidComposeRule<MainActivity>()
    private fun open(p:Fixture) {
        compose.activity.runOnUiThread { compose.activity.setContent { ScannerApp(p) { _,status -> LaunchedEffect(Unit){status(null)} } } }
        val start=(hasText("Scan your first document") or hasText("Scan document")) and isEnabled() and hasClickAction()
        compose.waitUntil(15_000){compose.onAllNodes(start).fetchSemanticsNodes().isNotEmpty()}
        compose.onAllNodes(start).onFirst().performClick()
        compose.onNodeWithText("System scanner").assertDoesNotExist()
    }
    private fun capture(p:Fixture) {
        val count=p.pages().size
        compose.onNodeWithContentDescription("Capture photo").performClick()
        compose.waitUntil(15_000){p.pages().size==count+1}
        compose.waitUntil(15_000){compose.onAllNodes(hasContentDescription("Capture photo") and isEnabled()).fetchSemanticsNodes().isNotEmpty()}
    }
    private fun review(){compose.onNodeWithText("Done (",substring=true).performClick();compose.onNodeWithText("Scan preview").assertIsDisplayed()}
    @Test fun capturesBatchInlineThenOpensSingleSavedPreview() {
        val p=Fixture();open(p);capture(p);capture(p)
        assertEquals(2,p.pages().size)
        assertTrue(p.pages().all{it.edits.filter==ScanFilter.Grayscale})
        compose.onNodeWithText("Scan document").assertIsDisplayed()
        compose.onNodeWithContentDescription("Preview 2 scanned pages").assertIsDisplayed()
        review()
        compose.onNodeWithText("Saved privately · 2 pages").assertIsDisplayed()
        listOf("Crop","Rotate","Brightness","Contrast").forEach{compose.onNodeWithText(it).assertDoesNotExist()}
    }
    @Test fun editorContainsToolsAndCancelPreservesSavedPage() {
        val p=Fixture();open(p);capture(p);review();val saved=p.saved
        compose.onNodeWithText("Edit picture").performClick()
        compose.onNodeWithText("Edit picture").assertIsDisplayed()
        compose.onNodeWithText("Rotate").performClick()
        compose.onNodeWithText("Brightness").performClick()
        compose.onNodeWithContentDescription("Brightness").assertIsDisplayed()
        compose.onNodeWithText("Contrast").performClick()
        compose.onNodeWithContentDescription("Contrast").assertIsDisplayed()
        compose.onNodeWithTag("dismissible-preview").performTouchInput{swipeDown()}
        compose.onNodeWithText("Discard this edit?").assertIsDisplayed()
        compose.onNodeWithText("Discard").performClick()
        compose.onNodeWithText("Scan preview").assertIsDisplayed();assertEquals(saved,p.saved)
        compose.onNodeWithText("Edit picture").performClick();compose.onNodeWithText("Rotate").performClick()
        compose.onNodeWithText("Save changes").performClick()
        compose.waitUntil(10_000){p.pages().single().edits.quarterTurns==1}
        compose.onNodeWithText("Scan preview").assertIsDisplayed()
    }
    @Test fun customExportAndShareDoNotChangeWholeDocument() {
        val p=Fixture();open(p);repeat(3){capture(p)};review()
        compose.onNodeWithText("Export or share").performClick();compose.onNodeWithText("Custom pages").performClick()
        compose.onNodeWithText("Page numbers").performTextInput("3,1")
        compose.onNodeWithText("Save PDF to Files").performScrollTo().performClick()
        compose.runOnIdle{assertEquals(listOf("source-1","source-3"),p.exported!!.pages.map{it.original});assertFalse(p.shared)}
        compose.onNodeWithText("Done").performClick();compose.onNodeWithText("Share").performScrollTo().performClick()
        compose.runOnIdle{assertTrue(p.shared);assertEquals(3,p.pages().size)}
    }
    @Test fun galleryAndFilesOpenSavedPreviewWithoutAnIntermediateEditor() {
        val p=Fixture();open(p);compose.onNodeWithContentDescription("Choose photo from gallery").performClick()
        compose.waitUntil(10_000){p.pages().size==1};compose.onNodeWithText("Scan preview").assertIsDisplayed()
        compose.onNodeWithContentDescription("Add page").performClick()
        compose.onNodeWithContentDescription("Browse image files").performClick()
        compose.waitUntil(10_000){p.pages().size==2};compose.onNodeWithText("Scan preview").assertIsDisplayed()
    }
    @Test fun cancelledAndFailedCapturesDoNotSaveAndDuplicateCallbacksSaveOnce() {
        val p=Fixture();p.deferred=true;open(p)
        compose.onNodeWithContentDescription("Capture photo").performClick()
        compose.runOnIdle{p.callback!!(Result.success(null))}
        compose.onNodeWithContentDescription("Capture photo").assertIsEnabled();assertEquals(0,p.pages().size)
        compose.onNodeWithContentDescription("Capture photo").performClick()
        compose.runOnIdle{p.callback!!(Result.failure(IllegalStateException("Camera interrupted")))}
        compose.onNodeWithText("Camera interrupted").assertIsDisplayed();compose.onNodeWithText("OK").performClick()
        compose.onNodeWithContentDescription("Capture photo").performClick()
        compose.runOnIdle{val cb=p.callback!!;cb(Result.success("a"));cb(Result.success("a"))}
        compose.waitUntil(10_000){p.pages().size==1};assertEquals(1,p.writes)
    }
    @Test fun autoCaptureRunsInlineOnceUntilThePageChanges() {
        val p=Fixture(auto=true);open(p)
        val points=listOf(Point(.1f,.1f),Point(.9f,.1f),Point(.9f,.9f),Point(.1f,.9f))
        compose.waitUntil(10_000){p.observer!=null}
        for(t in 0L..1500L step 300L)compose.runOnIdle{p.clock=t;p.observer?.invoke(points)}
        compose.waitUntil(10_000){p.pages().size==1}
        compose.waitUntil(10_000){compose.onAllNodes(hasContentDescription("Capture photo") and isEnabled()).fetchSemanticsNodes().isNotEmpty()}
        for(t in 1800L..3900L step 300L)compose.runOnIdle{p.clock=t;p.observer?.invoke(points)}
        assertEquals(1,p.pages().size)
        compose.onNodeWithText("Move to the next page").assertIsDisplayed()
    }
    @Test fun tipsStopAfterThreeVisitsAndAutoSettingPersists() {
        val p=Fixture(tips=0);open(p)
        repeat(4){visit->
            if(visit>0)compose.onAllNodes((hasText("Scan your first document") or hasText("Scan document")) and hasClickAction()).onFirst().performClick()
            if(visit<3)compose.onNodeWithText("Got it").performClick() else compose.onNodeWithText("Got it").assertDoesNotExist()
            compose.onNodeWithContentDescription("Back").performClick()
        }
        assertEquals(3,LibraryCodec.decode(p.saved!!).preferences.scanTipsSeen)
        compose.onNode((hasText("Settings") or hasContentDescription("Settings")) and hasClickAction()).performClick();compose.onNodeWithContentDescription("Auto capture").performScrollTo().performClick()
        compose.waitUntil(10_000){LibraryCodec.decode(p.saved!!).preferences.autoCapture}
    }
    private class Fixture(val auto:Boolean=false,val tips:Int=3):ScannerPlatform {
        var id=0;var captures=0;var writes=0;var saved:String?=null;var clock=0L;var deferred=false
        var callback:((Result<String?>)->Unit)?=null;var observer:((List<Point>?)->Unit)?=null
        var exported:ScanDocument?=null;var shared=false
        val image=Bitmap.createBitmap(20,30,Bitmap.Config.ARGB_8888).let{b->b.eraseColor(Color.WHITE);ByteArrayOutputStream().use{b.compress(Bitmap.CompressFormat.PNG,100,it);b.recycle();it.toByteArray()}}
        fun pages()=saved?.let{LibraryCodec.decode(it).documents.firstOrNull()?.pages}.orEmpty()
        override fun readLibrary()=saved ?: LibraryCodec.encode(Library(preferences=Preferences(scanTipsSeen=tips,autoCapture=auto)))
        override fun writeLibrary(value:String){saved=value;writes++}
        override fun now()=clock
        override fun newId()="id-${id++}"
        override suspend fun readImage(path:String,edits:PageEdits)=image
        override suspend fun detectDocumentCorners(path:String)=listOf(Point(.1f,.1f),Point(.9f,.1f),Point(.9f,.9f),Point(.1f,.9f))
        override fun observeCameraFrames(observer:((List<Point>?)->Unit)?){this.observer=observer}
        override fun takePhoto(flash:FlashMode,result:(Result<String?>)->Unit){captures++;callback=result;if(!deferred)result(Result.success("source-$captures"))}
        override fun pickPhoto(result:(Result<String?>)->Unit)=takePhoto(FlashMode.Off,result)
        override fun export(document:ScanDocument,format:ExportFormat,quality:String,share:Boolean,result:(Result<Unit>)->Unit){exported=document;shared=share;result(Result.success(Unit))}
    }
}
