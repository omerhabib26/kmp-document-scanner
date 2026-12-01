# First development milestone

The user-supplied design handoff is design input, not an instruction to connect accounts, upload documents, purchase services, or ship an app. No such actions are performed by the project setup.

## Architecture

The shared Compose app calls `ScannerPlatform` for protected files and native capabilities. Android implements this in its Activity. The iOS Kotlin adapter calls the `NativeHost` Swift implementation through a narrow callback interface. The image processing pipeline consumes a private source filename and a non-destructive `PageEdits` recipe. PDFs and JPEGs are rendered from that recipe only when explicitly exported.

Metadata changes are persisted before committing the new in-memory library. Invalid metadata is reported rather than silently replaced with an empty library. Export names are sanitized in platform implementations; original filenames are internal identifiers rather than document titles.

The app begins with an empty library. Design sample documents and mock connection states are not shipped as real user data.

## Native processing

Android: EXIF orientation normalization, bounded bitmap decoding, four-point Matrix perspective mapping, colour matrix, rotation, PdfDocument and FileProvider.

iOS: orientation-aware Core Image decode, CIPerspectiveCorrection, CIColorControls, rotation, UIGraphicsPDFRenderer, PHPicker/AVFoundation, document picker and activity sheet.

Both platforms process exported pages sequentially. Preview decoding is coalesced during slider changes. Actual memory and latency still need measurement on older devices and long documents before release.

## Next milestones

1. Verify physical-device scan quality and crop interaction; validate the embedded native camera and conservative corner suggestions, then add live edge tracking and auto capture while retaining the gallery fallback.
2. Complete large-screen preview/action panes, page/filter thumbnails, editing affordances and accessibility testing against all supplied artboards.
3. Strengthen data lifecycle: SQLite metadata, schema migration, interrupted capture recovery, orphan cleanup, whole-document delete/trash and export cancellation cleanup.
4. Configure the user's Google OAuth projects, finalize one-way copy versus full two-way sync semantics, and implement opt-in consent plus robust retry/status handling.
5. Configure real banner ads only in the library, with applicable consent and store disclosures. Keep document contents out of advertising and analytics integrations.
6. Run release acceptance on Android/iPhone/iPad/tablets, including airplane mode, rotation, limited storage, permission denial and large-document exports.

No subscriptions, watermarks, OCR, AI or app-owned cloud document storage are introduced.

## Camera and corner detection

The shared Capture screen embeds CameraX PreviewView (Android) or AVCaptureVideoPreviewLayer (iOS). Camera sessions are scoped to Capture and the app lifecycle. Captured originals are saved directly to private storage; gallery input uses the same downstream crop flow.

`CornerDetection.kt` samples the oriented image, thresholds luminance, finds an interior bright connected component and simplifies its convex hull to four corners. It rejects border-touching, low-contrast, small and non-quadrilateral candidates. This runs after capture/import, never uploads pixels, and always allows manual correction. It is a starting heuristic; physical documents under varied lighting need a benchmark before adding auto capture.

Native camera reference documentation: [CameraX preview](https://developer.android.com/media/camera/camerax/preview), [AVFoundation capture sessions](https://developer.apple.com/documentation/avfoundation/setting-up-a-capture-session).

## Capture precision controls

Flash selection cycles Off → On → Auto using only modes reported by the current camera. Android reads CameraX flash-unit capability; iOS uses AVCapturePhotoOutput.supportedFlashModes. The selected mode is applied to the still-photo request, with Off as the fallback. Devices without flash show a disabled No flash control. Actual flash exposure still requires physical-device validation.

The corner magnifier uses the already decoded private preview and draws at 2.5× its displayed scale. It follows the dragged point inside the image bounds, with a crosshair and dark padding beyond the image edge; it disappears on release/cancellation. Rule-of-thirds guides, labelled directional buttons and keyboard arrow handling support accurate correction. Arrow moves use one preview-image pixel, Shift+arrow ten. Reset crop restores the original full bounds without changing the source file.

## Typography refinement

Following the user’s September 23 screenshot feedback, screen titles and empty-state headings use Instrument Sans Semibold instead of the naturally narrow Instrument Serif. Display headings use 32/40 sp and smaller headings 26/34 sp, with neutral letter spacing. Empty-state copy is centered and constrained to 320 dp with natural wrapping. Original design references remain unchanged.
