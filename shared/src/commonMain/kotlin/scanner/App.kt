@file:OptIn(androidx.compose.material3.ExperimentalMaterial3Api::class)
package scanner

import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.grid.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.key.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.delay
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import scanner.model.*
import scanner.sync.*
import scanner.ui.theme.*
import kotlin.math.*

private data class RenderedScan(val page: ScanPage, val bitmap: ImageBitmap)

private enum class Screen { Library, Capture, Corners, Adjust, Document, Export, Settings }

@Composable
fun ScannerApp(
    platform: ScannerPlatform,
    cameraPreview: @Composable (Modifier, (String?) -> Unit) -> Unit = { _, status ->
        LaunchedEffect(Unit) { status("Camera preview is available on Android and iOS. Choose a gallery photo here.") }
    },
) {
    var library by remember { mutableStateOf(Library()) }
    var loading by remember { mutableStateOf(true) }
    var loadFailed by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var screen by rememberSaveable(stateSaver = Saver<Screen, String>(save = { it.name }, restore = { Screen.valueOf(it) })) { mutableStateOf(Screen.Library) }
    var selectedId by rememberSaveable { mutableStateOf<String?>(null) }
    var draft by rememberSaveable(stateSaver = Saver<ScanPage?, String>(save = { it?.let { p -> Json.encodeToString(p) } ?: "" }, restore = { if(it.isEmpty()) null else Json.decodeFromString<ScanPage>(it) })) { mutableStateOf<ScanPage?>(null) }
    var gallerySource by rememberSaveable { mutableStateOf(false) }
    var fileSource by rememberSaveable { mutableStateOf(false) }
    var editingIndex by rememberSaveable { mutableStateOf<Int?>(null) }
    var pageIndex by rememberSaveable { mutableIntStateOf(0) }
    var discard by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    var capturedPreview by remember { mutableStateOf<RenderedScan?>(null) }
    var captureAnimation by remember { mutableStateOf<ScanPage?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var showScanTips by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()
    val drive = remember(platform) { DriveController(platform) }
    val driveState by drive.state.collectAsState()
    DisposableEffect(drive) { onDispose { drive.close() } }
    val document = library.documents.find { it.id == selectedId }
    val appearance = AppearanceSetting.entries.find { it.name == library.preferences.appearance } ?: AppearanceSetting.System
    HandleSystemBack(screen != Screen.Library) {
        if (busy || captureAnimation != null) return@HandleSystemBack
        if (draft != null && screen in listOf(Screen.Capture, Screen.Corners, Screen.Adjust)) discard = true
        else screen = when(screen) { Screen.Export -> Screen.Document; Screen.Capture -> if(document != null) Screen.Document else Screen.Library; else -> Screen.Library }
    }

    LaunchedEffect(platform) {
        runCatching { withContext(Dispatchers.Default) { platform.readLibrary()?.let(LibraryCodec::decode) ?: Library() } }
            .onSuccess { library = it }.onFailure { loadFailed = true; error = "Could not open your library. Your saved files have not been changed. ${it.message.orEmpty()}" }
        loading = false
    }
    fun save(next: Library, complete: () -> Unit = {}) {
        if (busy || loadFailed) return
        busy = true
        scope.launch {
            runCatching { withContext(Dispatchers.Default) { platform.writeLibrary(LibraryCodec.encode(next)) } }
                .onSuccess { library = next; complete() }.onFailure { error = "Could not save changes. Please try again. ${it.message.orEmpty()}" }
            busy = false

        }
    }
    fun acquire(gallery: Boolean, flash: FlashMode = FlashMode.Off, fromFiles: Boolean = false) {
        if (busy || captureAnimation != null) return
        gallerySource = gallery; fileSource = fromFiles; busy = true
        var completed = false
        val callback: (Result<String?>) -> Unit = { result ->
            scope.launch {
                if (!completed) {
                    completed = true
                    try {
                        val path = result.getOrThrow()
                        if (path != null) {
                            val corners = withContext(Dispatchers.Default) { platform.detectDocumentCorners(path)?.takeIf(::validCorners) }
                            // An uncertain detector must not silently cut away the page's edges.
                            val page = ScanPage(platform.newId(),path,PageEdits(corners=corners ?: PageEdits().corners,filter=ScanFilter.Grayscale))
                            draft = page; editingIndex = null
                            // Render before committing so corrupt imports never become saved document pages.
                            val rendered = withContext(Dispatchers.Default) { decodeImage(platform.readImage(path,page.edits)) }
                            val existing = document
                            val changed = existing?.copy(pages=existing.pages+page) ?: ScanDocument(platform.newId(),uniqueName(scanDocumentName(platform.now()),library.documents.map{it.name}.toSet()),platform.now(),listOf(page))
                            val next = library.copy(documents=listOf(changed)+library.documents.filterNot{it.id==changed.id})
                            withContext(Dispatchers.Default) { platform.writeLibrary(LibraryCodec.encode(next)) }
                            capturedPreview=RenderedScan(page,rendered)
                            library=next; selectedId=changed.id; pageIndex=changed.pages.lastIndex; draft=null
                            if(gallery) screen=Screen.Document else captureAnimation=page
                        }
                    } catch(failure: Exception) {
                        error=failure.message ?: "Could not process the scan. Please try again."
                        if(draft != null) screen=Screen.Adjust
                    } finally { busy=false }
                }
            }
        }
        runCatching { when { fromFiles -> platform.pickImageFile(callback); gallery -> platform.pickPhoto(callback); else -> platform.takePhoto(flash,callback) } }
            .onFailure { callback(Result.failure(it)) }
    }
    // Keep gallery and Files on Capture even when the platform scanner is available.
    fun addPages() {
        screen = Screen.Capture
        showScanTips = library.preferences.scanTipsSeen < 3
        if (showScanTips) save(library.copy(preferences = library.preferences.copy(scanTipsSeen = library.preferences.scanTipsSeen + 1)))
    }
    fun startScan() { selectedId = null; draft = null; editingIndex = null; addPages() }
    fun finishPage() {
        val page = draft ?: return
        val existing = document
        val changed = if (existing == null) ScanDocument(platform.newId(), uniqueName(scanDocumentName(platform.now()), library.documents.map { it.name }.toSet()), platform.now(), listOf(page))
        else existing.copy(pages = existing.pages.toMutableList().apply {
            val index = editingIndex
            if (index != null && index in indices) set(index, page) else add(page)
        })
        val next = library.copy(documents = listOf(changed) + library.documents.filterNot { it.id == changed.id })
        save(next) { selectedId = changed.id; pageIndex = (editingIndex ?: changed.pages.lastIndex); draft = null; editingIndex = null; screen = Screen.Document }
    }
    ScannerTheme(appearance) {
        val c = ScannerTheme.colors
        Surface(color = c.ground, modifier = Modifier.fillMaxSize()) {
            BoxWithConstraints((if (screen == Screen.Capture) Modifier else Modifier.safeDrawingPadding()).fillMaxSize()) {
                // Landscape phones remain compact; width alone can misclassify them as tablets.
                val layout = if (maxHeight < 600.dp) PaneLayout.Compact else paneLayoutFor(maxWidth)
                val task = screen in listOf(Screen.Capture, Screen.Corners, Screen.Adjust)
                Row(Modifier.fillMaxSize()) {
                    if (layout != PaneLayout.Compact && !task) {
                        Column(Modifier.width(if (layout == PaneLayout.Medium) 220.dp else Sizes.sideNavWidth).fillMaxHeight().background(c.surface).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            Text("Scanner", style = MaterialTheme.typography.displaySmall)
                            Primary("Scan document", Icons.Outlined.DocumentScanner, !busy && !loadFailed, ::startScan)
                            TextButton(onClick = { screen = Screen.Library }) { Icon(Icons.Outlined.Description, null); Spacer(Modifier.width(8.dp)); Text("Documents") }
                            TextButton(onClick = { screen = Screen.Settings }) { Icon(Icons.Outlined.Settings, null); Spacer(Modifier.width(8.dp)); Text("Settings") }
                            Spacer(Modifier.weight(1f))
                            PrivacyNotice("Offline scanning.\nPrivate by default.")
                        }
                    }
                    Box(Modifier.weight(1f).fillMaxHeight()) {
                        when (screen) {
                            Screen.Library -> LibraryScreen(library, platform, loading, layout, busy || loadFailed, { save(library.copy(preferences = library.preferences.copy(grid = !library.preferences.grid))) }, ::startScan, { screen = Screen.Settings }, { selectedId = it.id; pageIndex = 0; screen = Screen.Document })
                            Screen.Capture -> CaptureScreen(document?.pages.orEmpty(), busy || showScanTips, platform, cameraPreview,
                                animationPage = captureAnimation, capturedPreview = capturedPreview, animationDone = { captureAnimation = null }, autoCapture = library.preferences.autoCapture,
                                back = { if (!busy && captureAnimation == null) { if (draft != null) discard = true else screen = if (document != null) Screen.Document else Screen.Library } },
                                capture = { acquire(false, it) }, gallery = { acquire(true) }, files = { acquire(true, fromFiles = true) }, review = { if (!busy && captureAnimation == null) screen = Screen.Document })
                            Screen.Corners -> draft?.let { page -> EditPictureScreen(page, platform, busy, { discard = true }, { draft = page.copy(edits = it) }, ::finishPage) }
                            Screen.Adjust -> draft?.let { page -> EditPictureScreen(page, platform, busy, { discard = true }, { draft = page.copy(edits = it) }, ::finishPage) }
                            Screen.Document -> document?.let { doc -> DocumentScreen(doc, platform, pageIndex.coerceIn(doc.pages.indices), busy, { screen = Screen.Library }, { pageIndex = it }, { name -> if (name.trim().isNotEmpty()) save(library.copy(documents = library.documents.map { if (it.id == doc.id) it.copy(name = name.trim()) else it })) }, { editingIndex = pageIndex; draft = doc.pages[pageIndex]; screen = Screen.Adjust }, { editingIndex = null; addPages() }, { from, to -> save(library.copy(documents = library.documents.map { if (it.id == doc.id) it.movePage(from, to) else it })) { pageIndex = to } }, { val pages = doc.pages.filterIndexed { i, _ -> i != pageIndex }; if (pages.isNotEmpty()) save(library.copy(documents = library.documents.map { if (it.id == doc.id) it.copy(pages = pages) else it })) { pageIndex = pageIndex.coerceAtMost(pages.lastIndex) } }, { screen = Screen.Export }) }
                            Screen.Export -> document?.let { doc -> ExportScreen(doc, library.preferences.quality, busy, { screen = Screen.Document }) { name, format, quality, share, pages ->
                                busy = true
                                platform.export(doc.copy(name = name, pages = pages.map { doc.pages[it] }), format, quality, share) { result -> busy = false; result.onSuccess { notice = if (share) "Share sheet opened" else "Export completed" }.onFailure { error = it.message ?: "Export failed. Please try again." } }
                            } }
                            Screen.Settings -> SettingsScreen(library.preferences, null, { if (!busy) screen = Screen.Library }, { save(library.copy(preferences = it)) }) {
                                DriveSettingsPanel(driveState, !busy && !loading && !loadFailed,
                                    connect = { scope.launch { drive.connect() } },
                                    exportLocal = { share -> scope.launch { drive.exportLocal(library,share) } },
                                    upload = { existing -> scope.launch { drive.upload(library,existing) } },
                                    findBackups = { scope.launch { drive.listBackups() } },
                                    download = { id -> scope.launch { drive.download(id) } },
                                    restore = { id -> scope.launch {
                                        busy = true
                                        try { drive.restore(id, library) { next ->
                                            withContext(Dispatchers.Default) { platform.writeLibrary(LibraryCodec.encode(next)) }
                                            withContext(Dispatchers.Main) { library = next }
                                        } } finally { busy = false }
                                    } }, disconnect = drive::disconnect,
                                )
                            }
                        }
                    }
                }
                if (busy) LinearProgressIndicator(Modifier.align(Alignment.TopCenter).fillMaxWidth().semantics { liveRegion = LiveRegionMode.Polite })
            }
        }
        if (showScanTips && screen == Screen.Capture) AlertDialog(
            onDismissRequest = { showScanTips = false },
            title = { Text("Scan a document") },
            text = { Text("Keep one page inside the camera frame. Hold steady for auto capture, or tap the shutter. Gallery and Files are beside the shutter. You can turn auto capture off in Settings. These tips appear on your first three visits.") },
            confirmButton = { TextButton(onClick = { showScanTips = false }) { Text("Got it") } },
        )
        if (discard) AlertDialog(onDismissRequest = { discard = false }, title = { Text("Discard this edit?") }, text = { Text("Your saved document will not change.") }, confirmButton = { TextButton(onClick = { draft = null; discard = false; screen = if (document != null) Screen.Document else Screen.Library }) { Text("Discard") } }, dismissButton = { TextButton(onClick = { discard = false }) { Text("Keep editing") } })
        error?.let { message -> AlertDialog(onDismissRequest = { error = null }, title = { Text("Something needs attention") }, text = { Text(message) }, confirmButton = { TextButton(onClick = { error = null }) { Text("OK") } }) }
        notice?.let { message -> AlertDialog(onDismissRequest = { notice = null }, text = { Text(message) }, confirmButton = { TextButton(onClick = { notice = null }) { Text("Done") } }) }
    }
}

@Composable private fun Primary(label: String, icon: ImageVector? = null, enabled: Boolean = true, action: () -> Unit) {
    Button(onClick = action, enabled = enabled, modifier = Modifier.fillMaxWidth().heightIn(min = Sizes.primaryButton), shape = RoundedCornerShape(Radius.card)) {
        icon?.let { Icon(it, null, Modifier.size(22.dp)); Spacer(Modifier.width(10.dp)) }; Text(label)
    }
}
@Composable private fun TopBar(title: String, back: () -> Unit, trailing: @Composable () -> Unit = {}) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = back) { Icon(Icons.Outlined.ArrowBack, "Back") }
        Text(title, Modifier.weight(1f), style = MaterialTheme.typography.titleMedium)
        trailing()
    }
}
@Composable private fun PrivacyNotice(text: String) {
    val c = ScannerTheme.colors
    Row(Modifier.fillMaxWidth().background(c.sunken, RoundedCornerShape(14.dp)).padding(14.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        Icon(Icons.Outlined.Lock, null, Modifier.size(18.dp), c.inkMuted)
        Text(text, style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
    }
}
@Composable private fun PageImage(platform: ScannerPlatform, page: ScanPage, modifier: Modifier = Modifier, original: Boolean = false) {
    var bitmap by remember(page.original, original) { mutableStateOf<ImageBitmap?>(null) }
    var failed by remember(page.original, original) { mutableStateOf(false) }
    LaunchedEffect(page, original) {
        delay(80) // Coalesce slider updates before decoding another full preview.
        runCatching { withContext(Dispatchers.Default) { decodeImage(platform.readImage(page.original, if (original) PageEdits() else page.edits)) } }
            .onSuccess { bitmap = it }.onFailure { failed = true }
    }
    Box(modifier.background(ScannerTheme.colors.sunken, RoundedCornerShape(Radius.thumb)), contentAlignment = Alignment.Center) {
        bitmap?.let { Image(it, "Scanned page", Modifier.fillMaxSize().padding(8.dp), contentScale = ContentScale.Fit) }
            ?: if (failed) Text("Preview unavailable", style = MaterialTheme.typography.bodySmall) else CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
    }
}

@Composable private fun LibraryScreen(library: Library, platform: ScannerPlatform, loading: Boolean, layout: PaneLayout, disabled: Boolean, toggle: () -> Unit, scan: () -> Unit, settings: () -> Unit, open: (ScanDocument) -> Unit) {
    var highlighted by remember { mutableStateOf<String?>(null) }
    val document = library.documents.find { it.id == highlighted } ?: library.documents.firstOrNull()
    BoxWithConstraints(Modifier.fillMaxSize()) {
        // A third pane needs enough room after the navigation rail, not just a tablet label.
        if (maxWidth >= 760.dp && document != null) {
            Row(Modifier.fillMaxSize()) {
                Box(Modifier.weight(1f)) { LibraryContent(library, platform, loading, layout, disabled, toggle, scan, settings) { highlighted = it.id } }
                Column(Modifier.width(300.dp).fillMaxHeight().background(ScannerTheme.colors.surface).padding(20.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Text("DOCUMENT PREVIEW", style = MaterialTheme.typography.labelSmall, color = ScannerTheme.colors.inkMuted)
                    Text(document.name, style = MaterialTheme.typography.headlineSmall)
                    Text("${document.pages.size} pages · Saved privately", style = MaterialTheme.typography.bodySmall)
                    PageImage(platform, document.pages.first(), Modifier.weight(1f).fillMaxWidth())
                    PrivacyNotice("The original stays in your private library.")
                    Primary("Open document", Icons.Outlined.Description) { open(document) }
                }
            }
        } else LibraryContent(library, platform, loading, layout, disabled, toggle, scan, settings, open)
    }
}

@Composable private fun LibraryContent(library: Library, platform: ScannerPlatform, loading: Boolean, layout: PaneLayout, disabled: Boolean, toggle: () -> Unit, scan: () -> Unit, settings: () -> Unit, open: (ScanDocument) -> Unit) {
    var search by remember { mutableStateOf("") }
    val c = ScannerTheme.colors
    val docs = library.documents.filter { it.name.contains(search, ignoreCase = true) }.sortedByDescending { it.createdAt }
    Column(Modifier.fillMaxSize().padding(Spacing.gutter), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) { Text("Documents", style = MaterialTheme.typography.displaySmall); Spacer(Modifier.height(6.dp)); Text("Scan offline. Stored privately on this device.", style = MaterialTheme.typography.bodySmall, color = c.inkMuted) }
            if (layout == PaneLayout.Compact) IconButton(onClick = settings) { Icon(Icons.Outlined.Tune, "Settings") }
        }
        if (library.documents.isNotEmpty()) {
            OutlinedTextField(search, { search = it }, Modifier.fillMaxWidth(), placeholder = { Text("Search documents") }, leadingIcon = { Icon(Icons.Outlined.Search, null) }, singleLine = true, shape = RoundedCornerShape(Radius.field))
            Row(verticalAlignment = Alignment.CenterVertically) { Text("${docs.size} documents · Newest first", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall); IconButton(onClick = toggle, enabled = !disabled) { Icon(if (library.preferences.grid) Icons.Outlined.ViewList else Icons.Outlined.GridView, if (library.preferences.grid) "Use list layout" else "Use grid layout") } }
        }
        Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
            when {
                loading -> CircularProgressIndicator()
                library.documents.isEmpty() -> Column(Modifier.verticalScroll(rememberScrollState()), horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(16.dp)) {
                    Icon(Icons.Outlined.DocumentScanner, null, Modifier.size(64.dp), tint = c.accent)
                    Text("Your first scan starts here", modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(), style = MaterialTheme.typography.headlineSmall, textAlign = TextAlign.Center)
                    Text("Capture a document, or choose a photo from the scanner's gallery button.", modifier = Modifier.widthIn(max = 320.dp).fillMaxWidth(), style = MaterialTheme.typography.bodyMedium, color = c.inkMuted, textAlign = TextAlign.Center)
                    PrivacyNotice("Offline scanning. Private by default.\nGoogle Drive backup is optional.")
                }
                docs.isEmpty() -> Text("No matching names. Search checks document names only.", color = c.inkMuted)
                library.preferences.grid -> LazyVerticalGrid(GridCells.Adaptive(if (layout == PaneLayout.Compact) 145.dp else 170.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    items(docs, key = { it.id }) { doc -> DocumentCard(doc, platform, false) { open(doc) } }
                }
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) { items(docs, key = { it.id }) { doc -> DocumentCard(doc, platform, true) { open(doc) } } }
            }
        }
        if (layout == PaneLayout.Compact) Primary(if (library.documents.isEmpty()) "Scan your first document" else "Scan document", Icons.Outlined.DocumentScanner, !loading && !disabled, scan)
        // Reserve the design's banner position. Do not load an ad SDK without its release configuration.
        Spacer(Modifier.height(4.dp)); HorizontalDivider(color = c.line)
        Box(Modifier.fillMaxWidth().height(Sizes.adBannerHeight).background(c.sunken, RoundedCornerShape(12.dp)).semantics { contentDescription = "Advertisement placement, development build" }, contentAlignment = Alignment.Center) {
            Text("AD   ·   Banner placement — development build", style = MaterialTheme.typography.bodySmall, color = c.inkMuted)
        }
    }
}
@Composable private fun DocumentCard(doc: ScanDocument, platform: ScannerPlatform, list: Boolean, open: () -> Unit) {
    Surface(onClick = open, shape = RoundedCornerShape(Radius.card), border = BorderStroke(1.dp, ScannerTheme.colors.line), color = ScannerTheme.colors.surface) {
        if (list) Row(Modifier.fillMaxWidth().padding(10.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            PageImage(platform, doc.pages.first(), Modifier.size(58.dp,72.dp)); Column(Modifier.weight(1f)) { Text(doc.name, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("${doc.pages.size} pages", style = MaterialTheme.typography.bodySmall, color = ScannerTheme.colors.inkMuted) }; Icon(Icons.Outlined.ChevronRight, null)
        } else Column(Modifier.padding(10.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PageImage(platform, doc.pages.first(), Modifier.fillMaxWidth().height(132.dp)); Text(doc.name, maxLines = 1, overflow = TextOverflow.Ellipsis); Text("${doc.pages.size} pages · On device", style = MaterialTheme.typography.bodySmall, color = ScannerTheme.colors.inkMuted)
        }
    }
}

@Composable private fun CaptureScreen(pages: List<ScanPage>, busy: Boolean, platform: ScannerPlatform, preview: @Composable (Modifier, (String?) -> Unit) -> Unit, animationPage: ScanPage?, capturedPreview: RenderedScan?, animationDone: () -> Unit, autoCapture: Boolean, back: () -> Unit, capture: (FlashMode) -> Unit, gallery: () -> Unit, files: () -> Unit, review: () -> Unit) {
    val c=ScannerTheme.colors
    var cameraStatus by remember { mutableStateOf<String?>("Starting camera…") }
    var flashName by rememberSaveable { mutableStateOf(FlashMode.Off.name) }
    val flashModes=if(cameraStatus==null)platform.availableFlashModes() else listOf(FlashMode.Off)
    val flash=FlashMode.entries.find{it.name==flashName && it in flashModes} ?: FlashMode.Off
    var liveCorners by remember { mutableStateOf<List<Point>?>(null) }
    var progress by remember { mutableFloatStateOf(0f) }
    var waitingForPage by remember { mutableStateOf(false) }
    val gate=remember { NextPageGate() }
    var flashToken by remember { mutableIntStateOf(0) }
    val flashOpacity=remember { Animatable(0f) }
    val locked=busy || animationPage!=null
    val latestCapture by rememberUpdatedState(capture)
    val latestFlash by rememberUpdatedState(flash)
    fun takePage() { gate.captured(liveCorners);waitingForPage=true;flashToken++;latestCapture(latestFlash) }
    val take by rememberUpdatedState(::takePage)
    LaunchedEffect(flashToken) { if(flashToken>0) { flashOpacity.snapTo(.8f);flashOpacity.animateTo(0f,tween(180)) } }
    DisposableEffect(platform,locked,autoCapture,cameraStatus) {
        val tracker=AutoCaptureTracker();var active=true
        if(!locked && cameraStatus==null) platform.observeCameraFrames { points ->
            if(!active) return@observeCameraFrames
            liveCorners=points
            waitingForPage=!gate.accept(points)
            if(!waitingForPage && autoCapture) {
                val ready=tracker.update(points,platform.now());progress=tracker.progress
                if(ready) take()
            } else progress=0f
        } else { platform.observeCameraFrames(null);progress=0f }
        onDispose { active=false;platform.observeCameraFrames(null) }
    }
    Box(Modifier.fillMaxSize().background(Color.Black)) {
        preview(Modifier.fillMaxSize().testTag("camera-viewport")) { cameraStatus=it }
        val target=liveCorners ?: PageEdits().corners
        val animated=target.map { point -> Point(animateFloatAsState(point.x,tween(180)).value,animateFloatAsState(point.y,tween(180)).value) }
        Canvas(Modifier.fillMaxSize()) {
            if(liveCorners!=null && !locked) {
                val path=Path().apply{moveTo(animated[0].x*size.width,animated[0].y*size.height);animated.drop(1).forEach{lineTo(it.x*size.width,it.y*size.height)};close()}
                drawPath(path,c.accent.copy(alpha=.13f));drawPath(path,c.accent,style=Stroke(3.dp.toPx()))
            }
        }
        if(flashOpacity.value>0) Box(Modifier.fillMaxSize().background(Color.White.copy(alpha=flashOpacity.value)))
        Box(Modifier.align(Alignment.TopCenter).fillMaxWidth().height(148.dp).background(Brush.verticalGradient(listOf(Color.Black.copy(alpha=.72f),Color.Transparent))))
        Box(Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(if(pages.isEmpty()) 200.dp else 254.dp).background(Brush.verticalGradient(listOf(Color.Transparent,Color.Black.copy(alpha=.76f)))))
        Row(Modifier.align(Alignment.TopCenter).fillMaxWidth().statusBarsPadding().padding(horizontal=12.dp,vertical=4.dp),verticalAlignment=Alignment.CenterVertically) {
            IconButton(onClick=back,enabled=!locked,modifier=Modifier.size(44.dp)) { Icon(Icons.Outlined.ArrowBack,"Back",tint=Color.White) }
            Text("Scan document",Modifier.weight(1f).padding(start=4.dp),color=Color.White,style=MaterialTheme.typography.titleMedium)
            TextButton(onClick={flashName=flashModes[(flashModes.indexOf(flash)+1)%flashModes.size].name},enabled=!locked&&cameraStatus==null&&flashModes.size>1,modifier=Modifier.semantics{contentDescription=if(flashModes.size>1)"Flash ${flash.name}" else "Flash unavailable"}) {
                Icon(when(flash){FlashMode.Off->Icons.Outlined.FlashOff;FlashMode.On->Icons.Outlined.FlashOn;FlashMode.Auto->Icons.Outlined.FlashAuto},null,tint=Color.White)
                Spacer(Modifier.width(4.dp));Text(if(flashModes.size>1)flash.name else "No flash",color=Color.White)
            }
        }
        cameraStatus?.let { Text(it,Modifier.align(Alignment.Center).background(c.surface.copy(alpha=.95f),RoundedCornerShape(12.dp)).padding(16.dp),color=c.ink) }
        if(busy && cameraStatus==null) Column(Modifier.align(Alignment.Center).background(c.surface.copy(alpha=.95f),RoundedCornerShape(16.dp)).padding(20.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            CircularProgressIndicator(Modifier.size(26.dp));Spacer(Modifier.height(10.dp));Text("Cleaning scan…",style=MaterialTheme.typography.bodySmall)
        }
        if(pages.isNotEmpty() && animationPage==null) {
            Column(Modifier.align(Alignment.BottomEnd).navigationBarsPadding().padding(end=16.dp,bottom=160.dp).width(64.dp).clip(RoundedCornerShape(8.dp)).background(c.surface).border(1.dp,c.line,RoundedCornerShape(8.dp)).clickable(enabled=!locked,onClick=review).padding(4.dp).semantics{contentDescription="Preview ${pages.size} scanned pages"},horizontalAlignment=Alignment.CenterHorizontally) {
                val cached=capturedPreview?.takeIf{it.page==pages.last()}?.bitmap
                if(cached!=null) Image(cached,"Scanned page",Modifier.fillMaxWidth().height(68.dp),contentScale=ContentScale.Fit)
                else PageImage(platform,pages.last(),Modifier.fillMaxWidth().height(68.dp))
                Text("${pages.size}",style=MaterialTheme.typography.labelSmall)
            }
        }
        animationPage?.let { CapturePageAnimation(platform,it,capturedPreview?.takeIf{cache->cache.page==it}?.bitmap,animationDone) }
        Column(Modifier.align(Alignment.BottomCenter).fillMaxWidth().navigationBarsPadding().padding(horizontal=16.dp,vertical=8.dp),verticalArrangement=Arrangement.spacedBy(4.dp),horizontalAlignment=Alignment.CenterHorizontally) {
            Text(when { animationPage!=null -> "Scan added · Saved privately"; busy -> "Saving privately on this device"; waitingForPage&&autoCapture -> "Move to the next page"; liveCorners!=null&&autoCapture -> "Hold steady…"; autoCapture -> "Auto capture · Hold steady"; else -> "Tap the shutter to scan" },style=MaterialTheme.typography.labelMedium,color=Color.White)
            LinearProgressIndicator(progress={progress},modifier=Modifier.fillMaxWidth().height(2.dp),color=Color.White,trackColor=Color.White.copy(alpha=.25f))
            Row(Modifier.fillMaxWidth().height(72.dp),horizontalArrangement=Arrangement.SpaceEvenly,verticalAlignment=Alignment.CenterVertically) {
                IconButton(onClick=gallery,enabled=!locked,modifier=Modifier.size(48.dp)) { Icon(Icons.Outlined.PhotoLibrary,"Choose photo from gallery",tint=Color.White) }
                FilledIconButton(onClick={takePage()},enabled=!locked&&cameraStatus==null,modifier=Modifier.size(68.dp),colors=IconButtonDefaults.filledIconButtonColors(containerColor=c.accent,contentColor=Color.White)) { Icon(Icons.Outlined.CameraAlt,"Capture photo",Modifier.size(30.dp)) }
                IconButton(onClick=files,enabled=!locked,modifier=Modifier.size(48.dp)) { Icon(Icons.Outlined.FolderOpen,"Browse image files",tint=Color.White) }
            }
            if(pages.isNotEmpty()) TextButton(onClick=review,enabled=!locked,modifier=Modifier.fillMaxWidth().height(40.dp).background(c.accent,RoundedCornerShape(12.dp))) { Text("Done (${pages.size})",color=Color.White) }
        }
    }
}

/** Sweep across the processed page, then tuck it into the in-camera page stack. */
@Composable private fun BoxScope.CapturePageAnimation(platform: ScannerPlatform,page: ScanPage,bitmap: ImageBitmap?,finished: () -> Unit) {
    val sweep=remember(page.id){Animatable(0f)};val shrink=remember(page.id){Animatable(0f)}
    val complete by rememberUpdatedState(finished)
    LaunchedEffect(page.id) {
        delay(160);sweep.animateTo(1f,tween(550, easing=LinearEasing));delay(100)
        shrink.animateTo(1f,tween(450,easing=FastOutSlowInEasing));complete()
    }
    BoxWithConstraints(Modifier.fillMaxSize().testTag("capture-animation")) {
        val density=androidx.compose.ui.platform.LocalDensity.current
        val dx=with(density){(maxWidth/2-48.dp).toPx()};val dy=with(density){(maxHeight/2-62.dp).toPx()}
        val endScale=minOf(72.dp/maxWidth,94.dp/maxHeight)
        Box(Modifier.fillMaxSize().padding(18.dp).graphicsLayer { scaleX=1f-shrink.value*(1f-endScale);scaleY=scaleX;translationX=dx*shrink.value;translationY=dy*shrink.value }.clip(RoundedCornerShape(8.dp)).background(Color.White)) {
            if(bitmap!=null) Image(bitmap,"Scanned page",Modifier.fillMaxSize().padding(8.dp),contentScale=ContentScale.Fit) else PageImage(platform,page,Modifier.fillMaxSize())
            Canvas(Modifier.fillMaxSize()) {
                if(shrink.value==0f) {
                    val y=sweep.value*size.height
                    drawRect(Color.White.copy(alpha=.22f),topLeft=Offset(0f,y),size=androidx.compose.ui.geometry.Size(size.width,size.height-y))
                    drawLine(Color(0xFF62C9B1),Offset(0f,y),Offset(size.width,y),4.dp.toPx())
                }
            }
        }
    }
}

@Composable private fun CropPanel(page: ScanPage, platform: ScannerPlatform, modifier: Modifier, update: (List<Point>) -> Unit) {
    var points by remember(page.id) { mutableStateOf(page.edits.corners) }
    var active by remember(page.id) { mutableIntStateOf(0) }
    var dragging by remember(page.id) { mutableStateOf(false) }
    var bitmap by remember(page.id) { mutableStateOf<ImageBitmap?>(null) }
    var imageFailed by remember(page.id) { mutableStateOf(false) }
    LaunchedEffect(page.id) { runCatching { withContext(Dispatchers.Default) { decodeImage(platform.readImage(page.original, PageEdits())) } }.onSuccess { bitmap = it }.onFailure { imageFailed = true } }
    Column(modifier,verticalArrangement=Arrangement.spacedBy(8.dp)) {
        TextButton(onClick={points=PageEdits().corners;active=0;update(points)},enabled=bitmap!=null) { Text("Reset crop") }
            BoxWithConstraints(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                val image = bitmap
                if (image != null) {
                    val ratio = image.width.toFloat()/image.height
                    val width = min(maxWidth.value, maxHeight.value * ratio).dp
                    Box(Modifier.width(width).aspectRatio(ratio)) {
                        Image(image, "Original photo", Modifier.fillMaxSize())
                        Canvas(Modifier.fillMaxSize()) {
                            val path = Path().apply { points.forEachIndexed { i,p -> if(i==0) moveTo(p.x*size.width,p.y*size.height) else lineTo(p.x*size.width,p.y*size.height) }; close() }
                            drawPath(path, CameraColors.guideFill); drawPath(path, CameraColors.guide, style = Stroke(2.dp.toPx()))
                            fun between(a: Point, b: Point, t: Float) = Offset((a.x+(b.x-a.x)*t)*size.width, (a.y+(b.y-a.y)*t)*size.height)
                            for (t in listOf(1f/3, 2f/3)) {
                                drawLine(CameraColors.guide.copy(alpha=.4f), between(points[0],points[3],t), between(points[1],points[2],t), 1.dp.toPx())
                                drawLine(CameraColors.guide.copy(alpha=.4f), between(points[0],points[1],t), between(points[3],points[2],t), 1.dp.toPx())
                            }
                        }
                        BoxWithConstraints(Modifier.fillMaxSize()) {
                            val w=maxWidth;val h=maxHeight
                            points.forEachIndexed { index, point ->
                                Box(Modifier.offset(x = w*point.x-22.dp,y=h*point.y-22.dp).size(44.dp).semantics { contentDescription="Corner ${index+1}"; selected = active==index }.pointerInput(index,w,h) {
                                    detectDragGestures(onDragStart={active=index;dragging=true}, onDragEnd={dragging=false}, onDragCancel={dragging=false}) { change, drag -> change.consume(); val p=points[index];val next=points.toMutableList();next[index]=Point((p.x+drag.x/w.toPx()).coerceIn(0f,1f),(p.y+drag.y/h.toPx()).coerceIn(0f,1f));if(validCorners(next)){points=next;update(next)} }
                                }.onKeyEvent { event ->
                                    val step = if (event.isShiftPressed) 10 else 1
                                    val direction = when (event.key) {
                                        Key.DirectionLeft -> -step to 0; Key.DirectionRight -> step to 0
                                        Key.DirectionUp -> 0 to -step; Key.DirectionDown -> 0 to step
                                        else -> null
                                    }
                                    if (event.type == KeyEventType.KeyDown && direction != null) {
                                        active = index
                                        points = nudgeCorner(points,index,direction.first,direction.second,image.width,image.height)
                                        update(points); true
                                    } else false
                                }.clickable { active=index }, contentAlignment=Alignment.Center) { Box(Modifier.size(20.dp).background(CameraColors.guide,RoundedCornerShape(50)).border(3.dp,CameraColors.shell,RoundedCornerShape(50))) }
                            }
                            if (dragging) {
                                val point = points[active]
                                val diameter = min(96f, min(w.value, h.value))
                                val x = (w.value*point.x-diameter/2).coerceIn(0f, max(0f,w.value-diameter))
                                val above = h.value*point.y-diameter-28f
                                val y = (if (above >= 0f) above else h.value*point.y+28f).coerceIn(0f,max(0f,h.value-diameter))
                                val density = androidx.compose.ui.platform.LocalDensity.current
                                val zoom = with(density) { w.toPx() } / image.width * 2.5f
                                CornerLoupe(image, point, active, zoom, Modifier.offset(x.dp,y.dp).size(diameter.dp))
                            }
                        }
                    }
                } else if (imageFailed) Text("This photo could not be opened. Choose another image.", color = CameraColors.onShellMuted)
                else CircularProgressIndicator(color = CameraColors.guide)
            }
            Text("Drag the corners to fit one page.",style=MaterialTheme.typography.bodySmall,color=ScannerTheme.colors.inkMuted)
            Row(horizontalArrangement=Arrangement.Center, modifier=Modifier.fillMaxWidth()) {
                val directions = listOf(Triple(Icons.Outlined.ArrowBack, "left", -1 to 0), Triple(Icons.Outlined.ArrowUpward, "up", 0 to -1), Triple(Icons.Outlined.ArrowDownward, "down", 0 to 1), Triple(Icons.Outlined.ArrowForward, "right", 1 to 0))
                directions.forEach { (icon, label, delta) ->
                    IconButton(enabled = bitmap != null, onClick = {
                        bitmap?.let { image -> points = nudgeCorner(points,active,delta.first,delta.second,image.width,image.height); update(points) }
                    }) { Icon(icon, "Move corner ${active+1} $label") }
                }
            }
    }
}

@Composable private fun EditPictureScreen(page: ScanPage, platform: ScannerPlatform, busy: Boolean, back: () -> Unit, update: (PageEdits) -> Unit, save: () -> Unit) {
    var tool by rememberSaveable(page.id) { mutableStateOf("Crop") }
    Column(Modifier.fillMaxSize().padding(20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        TopBar("Edit picture",back)
        if(tool=="Crop") CropPanel(page,platform,Modifier.weight(1f).fillMaxWidth()) { update(page.edits.copy(corners=it)) }
        else DismissiblePage(platform,page,Modifier.weight(1f).fillMaxWidth(),!busy,back)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            listOf("Crop","Rotate","Brightness","Contrast","Filters").forEach { name ->
                FilterChip(selected=tool==name,onClick={
                    if(name=="Rotate") { update(page.edits.copy(quarterTurns=(page.edits.quarterTurns+1)%4));tool="Preview" } else tool=name
                },enabled=!busy,label={Text(name)})
            }
        }
        if(tool=="Brightness" || tool=="Contrast") {
            Slider(value=if(tool=="Brightness")page.edits.brightness else page.edits.contrast,onValueChange={update(if(tool=="Brightness")page.edits.copy(brightness=it) else page.edits.copy(contrast=it))},enabled=!busy,valueRange=if(tool=="Brightness")-.5f.. .5f else .5f..2f,modifier=Modifier.semantics{contentDescription=tool})
        }
        if(tool=="Filters") FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) { ScanFilter.entries.forEach { filter -> FilterChip(selected=page.edits.filter==filter,onClick={update(page.edits.copy(filter=filter))},enabled=!busy,label={Text(filter.label())}) } }
        Primary("Save changes",Icons.Outlined.Check,!busy,save)
    }
}
/** Only the image handles the gesture; sliders and page thumbnails retain their own gestures. */
@Composable private fun DismissiblePage(platform: ScannerPlatform, page: ScanPage, modifier: Modifier, enabled: Boolean, dismiss: () -> Unit) {
    var distance by remember(page.id) { mutableFloatStateOf(0f) }
    val onDismiss by rememberUpdatedState(dismiss)
    val threshold = with(androidx.compose.ui.platform.LocalDensity.current) { 100.dp.toPx() }
    Box(modifier.testTag("dismissible-preview").pointerInput(page.id, enabled) {
        if (enabled) detectVerticalDragGestures(
            onDragStart = { distance = 0f },
            onVerticalDrag = { change, amount -> change.consume(); distance = (distance + amount).coerceAtLeast(0f) },
            onDragCancel = { distance = 0f },
            onDragEnd = { val close = distance >= threshold; distance = 0f; if (close) onDismiss() },
        )
    }) {
        PageImage(platform,page,Modifier.fillMaxSize().graphicsLayer { translationY = distance; alpha = (1f - distance / (threshold * 4)).coerceIn(.4f,1f) })
        Text("Swipe down to dismiss",Modifier.align(Alignment.BottomCenter).background(ScannerTheme.colors.ground.copy(alpha=.9f)).padding(6.dp),style=MaterialTheme.typography.bodySmall)
    }
}

private fun ScanFilter.label()=when(this){ScanFilter.BlackWhite->"Black & White";ScanFilter.Auto->"Auto clean";else->name}

@Composable private fun DocumentScreen(doc: ScanDocument,platform: ScannerPlatform,index: Int,busy:Boolean,back:()->Unit,select:(Int)->Unit,rename:(String)->Unit,edit:()->Unit,add:()->Unit,move:(Int,Int)->Unit,delete:()->Unit,export:()->Unit) {
    var name by remember(doc.id,doc.name) { mutableStateOf(doc.name) };var reorder by remember { mutableStateOf(false) };var deleting by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(20.dp),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        TopBar("Scan preview",back) { Icon(Icons.Outlined.Lock,null,tint=ScannerTheme.colors.accent) }
        OutlinedTextField(name,{name=it},Modifier.fillMaxWidth(),textStyle=MaterialTheme.typography.headlineSmall,singleLine=true,trailingIcon={IconButton(onClick={rename(name)},enabled=name.isNotBlank()&&name!=doc.name&&!busy){Icon(Icons.Outlined.Check,"Save document name")}})
        Text("Saved privately · ${doc.pages.size} pages",style=MaterialTheme.typography.bodySmall,color=ScannerTheme.colors.inkMuted)
        DismissiblePage(platform,doc.pages[index],Modifier.weight(1f).fillMaxWidth(),!busy,back)
        Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
            doc.pages.forEachIndexed { i,page -> Column(Modifier.width(62.dp).clickable{select(i)}.border(if(i==index)2.dp else 1.dp,if(i==index)ScannerTheme.colors.accent else ScannerTheme.colors.line,RoundedCornerShape(10.dp)).padding(3.dp).semantics{selected=i==index},horizontalAlignment=Alignment.CenterHorizontally) { PageImage(platform,page,Modifier.size(56.dp,68.dp));Text("${i+1}",style=MaterialTheme.typography.bodySmall) } }
            OutlinedButton(onClick=add,modifier=Modifier.height(80.dp)) { Icon(Icons.Outlined.Add,"Add page") }
        }
        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
            TextButton(onClick=edit,enabled=!busy){Text("Edit picture")};TextButton(onClick={reorder=!reorder}){Text("Reorder")};TextButton(onClick={deleting=true},enabled=doc.pages.size>1&&!busy){Text("Delete page")}
        }
        if(reorder)Row { TextButton(onClick={move(index,index-1)},enabled=index>0&&!busy){Text("Move left")};TextButton(onClick={move(index,index+1)},enabled=index<doc.pages.lastIndex&&!busy){Text("Move right")} }
        Primary("Export or share",Icons.Outlined.IosShare,!busy,export)
    }
    if(deleting)AlertDialog(onDismissRequest={deleting=false},title={Text("Delete this page?")},text={Text("The other pages will remain in this document.")},confirmButton={TextButton(onClick={deleting=false;delete()}){Text("Delete")}},dismissButton={TextButton(onClick={deleting=false}){Text("Cancel")}})
}

@Composable private fun ExportScreen(doc:ScanDocument,defaultQuality:String,busy:Boolean,back:()->Unit,export:(String,ExportFormat,String,Boolean,List<Int>)->Unit) {
    var name by remember { mutableStateOf(doc.name) };var format by remember { mutableStateOf(ExportFormat.PDF) };var quality by remember { mutableStateOf(defaultQuality) }
    var custom by rememberSaveable(doc.id) { mutableStateOf(false) }
    var pageRange by rememberSaveable(doc.id) { mutableStateOf("") }
    val selection = if (custom) runCatching { parsePageSelection(pageRange, doc.pages.size) } else Result.success(doc.pages.indices.toList())
    val pages = selection.getOrNull().orEmpty()
    val canExport = !busy && name.isNotBlank() && pages.isNotEmpty()
    Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(20.dp)) {
        TopBar("Export or share",back)
        Text("PAGES",style=MaterialTheme.typography.labelSmall)
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
            FilterChip(selected=!custom,onClick={custom=false},label={Text("Whole document")})
            FilterChip(selected=custom,onClick={custom=true},label={Text("Custom pages")})
        }
        if(custom) OutlinedTextField(pageRange,{pageRange=it},Modifier.fillMaxWidth(),label={Text("Page numbers")},placeholder={Text("Example: 1, 3-5")},supportingText={Text(selection.exceptionOrNull()?.message ?: "${pages.size} selected · Document order is preserved")},isError=selection.isFailure,singleLine=true)

        OutlinedTextField(name,{name=it},Modifier.fillMaxWidth(),label={Text("File name")},suffix={Text(if(format==ExportFormat.PDF)".pdf" else ".jpg")},singleLine=true)
        Text("FORMAT",style=MaterialTheme.typography.labelSmall)
        Row(horizontalArrangement=Arrangement.spacedBy(12.dp)) { ExportFormat.entries.forEach { f -> FilterChip(selected=f==format,onClick={format=f},label={Text(if(f==ExportFormat.PDF)"PDF" else "JPEG")}) } }
        Text("QUALITY",style=MaterialTheme.typography.labelSmall)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){listOf("Small","Standard","High").forEach { q->FilterChip(selected=q==quality,onClick={quality=q},label={Text(q)}) }}
        Text("${pages.size} pages · ${if (format == ExportFormat.PDF) "A4 PDF" else "JPEG"} · No watermark",style=MaterialTheme.typography.bodyMedium)
        PrivacyNotice("Exporting saves a copy outside the app, where other apps can reach it. The original stays in your private library.")
        Primary(if(format==ExportFormat.JPEG) "Save to Gallery / Photos" else "Save PDF to Files",Icons.Outlined.Download,canExport){export(name.trim(),format,quality,false,pages)}
        OutlinedButton(onClick={export(name.trim(),format,quality,true,pages)},enabled=canExport,modifier=Modifier.fillMaxWidth().heightIn(min=52.dp)){Icon(Icons.Outlined.Share,null);Spacer(Modifier.width(8.dp));Text("Share")}
    }
}

@Composable private fun SettingsScreen(prefs:Preferences,nativeNotice:String?,back:()->Unit,update:(Preferences)->Unit,drivePanel:@Composable ()->Unit) {
    Column(Modifier.fillMaxSize().padding(20.dp).verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(20.dp)) {
        TopBar("Settings",back)
        Text("APPEARANCE",style=MaterialTheme.typography.labelSmall)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){AppearanceSetting.entries.forEach { setting->FilterChip(selected=setting.name==prefs.appearance,onClick={update(prefs.copy(appearance=setting.name))},label={Text(setting.name)}) }}
        nativeNotice?.let { PrivacyNotice(it) }
        Text("CAPTURE",style=MaterialTheme.typography.labelSmall)
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) { Text("Auto capture"); Text("Take a photo when a page is fully visible and steady in the app camera.",style=MaterialTheme.typography.bodySmall) }
            Switch(checked=prefs.autoCapture,onCheckedChange={update(prefs.copy(autoCapture=it))},modifier=Modifier.semantics { contentDescription="Auto capture" })
        }
        Text("DEFAULT EXPORT QUALITY",style=MaterialTheme.typography.labelSmall)
        Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){listOf("Small","Standard","High").forEach { quality->FilterChip(selected=quality==prefs.quality,onClick={update(prefs.copy(quality=quality))},label={Text(quality)}) }}
        HorizontalDivider()
        drivePanel()
        PrivacyNotice("Scans stay inside the app until you explicitly export, share or back them up. They don't appear in Gallery or Files until you export or share them.")
        HorizontalDivider();Text("ABOUT",style=MaterialTheme.typography.labelSmall)
        Text("Scanner · Development build",style=MaterialTheme.typography.bodyLarge)
        Text("Offline scanning. Private by default.",style=MaterialTheme.typography.bodyMedium)
        PrivacyNotice("Back up or export anything important before you uninstall Scanner. Uninstalling removes this app's local documents.")
    }
}
