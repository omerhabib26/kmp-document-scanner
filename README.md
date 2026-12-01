# Scanner — Kotlin Multiplatform document scanner

A document scanner for Android and iOS built on Kotlin Multiplatform and Compose Multiplatform: one
shared UI and document model, with platform-specific capture and image processing behind a common
contract. Capture, detection, editing and export all run on-device — no OCR, analytics, advertising
SDK or account requirement.

This is an active development build, not a published release. The sections below describe what is
implemented and what is deliberately unfinished.

## Architecture

| Layer | Implementation |
| --- | --- |
| Shared UI, navigation, document model, geometry | `shared/src/commonMain` — Compose Multiplatform, kotlinx-serialization |
| Android host | `androidApp` — CameraX capture, OpenCV detection, MediaStore/FileProvider export |
| iOS host | `iosApp` + `shared/src/iosMain` — SwiftUI host, AVFoundation capture, Apple Vision detection, Core Image |
| Desktop | `shared/src/desktopMain` — JVM harness for reviewing shared layouts, not a supported product |

The UI is built from a design kit in `design/scanner-ui-kit` — artboards for every screen in
light and dark, and `DesignTokens.kt` carrying the colours, type scale, spacing, radii and
breakpoints they use, consumed directly by the shared Compose theme.

Targets: `androidTarget`, `iosArm64`, `iosSimulatorArm64`, and a `desktop` JVM target. iOS consumes
the shared code as a static `ScannerShared` framework.

## Android capture pipeline

The capture screen owns the camera binding; leaving it releases only its own use cases.

- `Preview`, `ImageCapture` and `ImageAnalysis` are bound as a single `UseCaseGroup` sharing one
  `ViewPort`, so the preview, the analysed frames and the saved image agree on framing.
- Analysis uses `STRATEGY_KEEP_ONLY_LATEST` and is throttled to roughly three frames per second.
  Each frame is read straight from the luma plane using `rowStride`/`pixelStride`, step-downsampled
  to about 640 px on the long edge, rotated by `imageInfo.rotationDegrees`, and recycled — detection
  never blocks the camera thread, and frames are always closed.
- Flash modes are offered only when `cameraInfo.hasFlashUnit()` reports one; capture sets
  `targetRotation` from the current display rotation.
- Camera permission is requested on first entry and re-checked on `ON_RESUME`, so returning from
  system settings recovers without a restart. Missing permission or no available camera falls back
  to gallery and file import rather than a dead screen.
- The back camera is preferred, with a front-camera fallback, and every binding failure surfaces a
  readable status message instead of an exception.

## Document detection

Two independent paths, selectable at runtime:

**Bundled OpenCV (default, fully offline).** Grayscale, Gaussian blur, then Canny at three
thresholds plus an Otsu binarisation and its inverse, each closed morphologically and searched for
contours. Quadrilateral candidates come from `approxPolyDP` at three epsilons and are scored on
relative area, how tightly the quad fits its contour, corner angles, and how many corners sit on the
frame border — which rejects the common failure of thresholding the whole background as a page. All
native `Mat` handles are released in `finally` blocks.

**ML Kit `GmsDocumentScanner`.** The Play services scanner UI, with its module prefetched on an
unmetered connection so later scans work offline, plus availability checks that fall back to the
embedded camera on unsupported devices.

Auto clean estimates local paper illumination with a morphological close on a downscaled grayscale
copy, divides it out of the original, and keeps ink and colour.

## Features

- Private library with search, grid/list preference, editable names, multipage documents, and
  page add/edit/delete/reorder.
- Inline batch scanning: detected page flashes, is cleaned, then shrinks into a thumbnail while the
  camera stays open for the next page.
- Manual four-corner perspective correction with a magnifier, alignment guides, and pixel-level
  keyboard nudges.
- Rotation, brightness, contrast and filters, stored as non-destructive edit recipes alongside the
  retained original.
- A4 PDF export with centred portrait/landscape pages, ordered JPEG export, selected page ranges,
  timestamped names with readable collision suffixes, and native share sheets.
- Optional, user-triggered Google Drive backup (disabled until OAuth clients are configured — see
  `docs/GOOGLE_DRIVE_SETUP.md`).

## Privacy boundaries

Android originals live in `noBackupFilesDir`; metadata is written through `AtomicFile`. The manifest
excludes automatic backup and device transfer, and `FileProvider` grants are scoped to cache export
directories, never the private library. On iOS originals live in Application Support with file
protection and backup exclusion, and file sharing is disabled. Imported source photos are left where
the user keeps them. Export and share explicitly create copies outside the app.

## Tests

51 tests across the shared and Android instrumentation suites: corner geometry and validation,
auto-capture state, page selection, document persistence and reordering, scan import, Drive backup,
and Android camera flow, capture controls, image pipeline, native page store and export layout.

```sh
./gradlew :shared:desktopTest          # shared unit tests
./gradlew :androidApp:assembleDebug    # Android build
./gradlew :androidApp:connectedAndroidTest   # instrumentation, needs a device
```

## Build

Requires JDK 17 and an Android SDK with platform 35; Xcode for iOS. Targets Android 8+ (minSdk 26)
and iOS 17.2+. Set `sdk.dir` in an untracked `local.properties`, or set `ANDROID_HOME`.

For iOS, open `iosApp/Scanner.xcodeproj`, select the Scanner scheme and a simulator; the build phase
generates and links the shared framework. Choose a signing team and unique bundle identifier before
installing on a physical device.

## Deliberately unfinished

- Live edges and auto capture work, but physical motion, blur, curved pages and low-light accuracy
  still need device acceptance testing.
- Storage uses a versionable JSON metadata file sized for a small library; SQLite indexing and
  migrations should precede large-library release testing.
- Drive backup is manual upload/download only — no automatic two-way sync or cloud deletion.
- Crash and process-death recovery while a native picker is open, orphan-original cleanup,
  document-level trash, and long-document memory profiling remain follow-ups.
- Tablet preview/action panes, filter thumbnails and some loading/error treatments are incomplete.

## Project map

- `shared/src/commonMain` — Compose UI, theme, models, platform contract
- `shared/src/commonTest` — persistence, reordering, geometry and crop validation
- `androidApp` — Android host, camera, OpenCV processing, exports
- `iosApp` — SwiftUI host, UIKit pickers, Core Image processing, exports
- `design/scanner-ui-kit` — the original design kit this implements: browsable artboards at real
  pixel size, per-screen HTML sources, and the tokens they encode
- `docs/DEVELOPMENT.md` — implementation decisions and next steps

Working name is Scanner; bundle IDs and branding are development defaults.

## Licences

The bundled Instrument Sans and Instrument Serif fonts are used under the SIL Open Font
Licence; the full licence texts are in `licenses/`.

