# Validation record

Updated for full-screen capture, 25 September 2026.

## Full-screen capture — 0.1.6 (7)

The camera preview now fills the capture screen edge to edge. A compact top bar and bottom camera controls overlay the live image; auto-capture guidance and progress occupy one short row. The page-stack thumbnail and capture animation remain within the visible preview.

Current APK: `Scanner-Android-Test.apk`, SHA-256 `3b87d33121ef12e64677d5d4cea0dcd4f11e5084ecf785c06d37d5318f93a409`. Debug signature verified. Shared desktop tests passed. Android Pixel 7a instrumentation: **25 passed, 0 failed**, including captured-image/viewport aspect matching. Android and signed iOS builds passed. The 0.1.6 build was installed on the connected iPhone 14; automatic launch was denied because the device was locked. Physical-device visual inspection of the new edge-to-edge preview remains pending.

Logs: `build/qa/fullscreen-gradle.log`, `build/qa/fullscreen-desktop-tests.log`, `build/qa/fullscreen-android-tests.log`, `build/qa/ios-fullscreen-build.log`.

## Inline camera and unified preview — 0.1.5 (6)

Current APK: `Scanner-Android-Test.apk`, SHA-256 `6608d34ce9903f6c618d60f0b3a1c8af435b2e73589281e36c8423d42761f1ad`. Debug signature verification passed; permissions are unchanged from 0.1.4.

Shared tests: **27 passed**. Full Android run: **25 passed, 0 failed**. Visual inspection then exposed a second image decode during the capture animation, causing a temporary placeholder; the already-rendered image is now reused. The affected 11 camera/editor tests were rerun at phone dimensions: 10 passed immediately, and the settings test passed after its selector was updated to recognize the compact Settings icon (the tablet text selector had passed previously). All distinct regression tests have passing results; the final UI adjustment was covered by the focused phone runs.

Both Android and signed iOS 0.1.5 builds passed. The Android phone layout and capture animation were inspected; the user reference video was sampled at half-second intervals. Final inspection completed on 25 September: the cached image stays visible throughout the sweep/shrink, the saved thumbnail opens the unified preview, and Edit picture shows the crop/adjustment controls. The interrupted inspection resumed successfully after the approval-review usage limit cleared. On 25 September 2026, the signed 0.1.5 build was installed and successfully launched on the reconnected iPhone 14. This verifies installation/startup, not physical scanning quality. Physical iOS/Android auto-capture accuracy and animation timing remain acceptance checks.

Logs: `build/qa/inline-tests.log`, `build/qa/inline-animation-tests.log`, `build/qa/inline-phone-settings-test.log`, `build/qa/ios-inline-build.log`. Visuals: `build/qa/inline-camera-phone.png`, `build/qa/inline-final.mp4`, `build/qa/unified-preview-phone.png`, `build/qa/editor-phone.png`. Flow details: `INLINE_SCANNER_015.md`.

## Direct camera and Gallery export — 0.1.4 (5)

Current APK: `Scanner-Android-Test.apk`. SHA-256: `643810755ca137cce6318db1fb2da9e9da6f50d5903c81b536444aa9a505a9ae`. APK signature verification passed. Camera and network permissions remain; explicit JPEG saving on Android 8–9 adds `WRITE_EXTERNAL_STORAGE` capped at API 28. Modern Android uses MediaStore without broad storage permission. iOS declares add-only Photos usage.

Final shared suite: **26 passed, 0 failed**. Final Android instrumentation suite: **26 passed, 0 failed, 0 skipped**. Actual MediaStore JPEG writing/decoding, grayscale dark-ink preservation, camera framing, three-visit tips, persisted auto capture, native scan outcomes, swipe protection and custom-page export all passed. A first test exposed overly light thick ink; illumination estimation was refined before the successful final run.

Both platform builds passed. Android was installed and launched; the camera layout was inspected at 1080×2400 (`build/qa/camera-flow-phone.png`). The signed iOS 0.1.4 app was installed successfully on the iPhone 14. A subsequent launch attempt failed because the device connection was lost, and CoreDevice listed the phone as unavailable. Installation is confirmed; startup of this version is not confirmed.

The supplied handwriting photo was rendered locally using the iOS grayscale filter chain and visually inspected (`build/qa/grayscale-reference.jpg`). This validates the filter, not live camera framing. A fresh physical preview/capture comparison, real auto-capture behavior, iOS Photos export permission acceptance, and legacy Android Gallery permission acceptance remain hands-on checks.

Logs: `build/qa/camera-flow-tests.log`, `build/qa/ios-camera-flow-build.log`. Feature details: `CAMERA_FLOW_014.md`.

## Camera framing and export update — 0.1.3 (4)

Current downloadable APK: `Scanner-Android-Test.apk`, SHA-256 `e7f81bab6f79dea069b8077c9ebdfaebdd94eeac8fc923c755963b30b71b031a`. APK signature verification passed. Permissions remain unchanged.

Both platform builds passed. All 23 shared tests passed. The Android full run passed 23 of 24 tests, including actual viewport/capture aspect-ratio comparison and custom-page export/share. The gesture test initially used phone navigation/selectors on a tablet. After correcting the test navigation, all 7 scanner-flow tests passed in the focused rerun, including saved-preview dismissal and unsaved-edit protection. All 24 distinct Android tests have now passed across these runs.

The signed iOS 0.1.3 (4) app was installed and launched on the connected iPhone 14. Physical edge alignment in portrait/landscape still requires hands-on testing. Implementation notes: `FRAMING_AND_EXPORT.md`. Logs: `build/qa/framing-tests.log`, `build/qa/framing-flow-tests.log`, `build/qa/ios-framing-build.log`.

## Earlier Android APK — 0.1.2

`Scanner-Android-Test.apk` is a 162 MiB debug-signed sideload build, version **0.1.2 (3)** (application ID `com.scanner.privateapp`, Android 8.0/API 26 minimum). SHA-256: `fa26e524220451002c772d69f236b64d368ca22861347ab327a96dbf5109f622`. Bundled OpenCV libraries for multiple CPU architectures account for most of the size.

APK signature verification passed. Manifest permissions are `CAMERA`, `INTERNET`, `ACCESS_NETWORK_STATE`, and the app's signature-protected internal receiver permission; no broad storage or media-library permissions are requested. Working scans remain in private app storage.

Latest shared JVM suite: **21 passed, 0 failed**. Latest Android instrumentation suite: **22 passed, 0 failed** on the isolated Android 11 Medium_Tablet emulator. Coverage includes native-result orchestration through a fake scanner (processing, cancellation, failure, unavailable fallback and duplicate callbacks), gallery/files entry access, ordered private page imports with rollback, neutral edits and collision-safe names, actual rendered A4 PDFs, plus existing document detection, image processing, backup and capture tests. These tests do not automate Google's native scanner UI.

The APK was reinstalled after instrumentation and launched successfully. The Capture hub was visually inspected at 1080×2400 phone dimensions; scanner, gallery and image-file controls are visible. Screenshot: `build/qa/native-scanner-capture-phone.png`.

The iOS device build passed, and version **0.1.2 (3)** was installed and successfully launched on the connected iPhone 14. Installation/startup is verified; real document scanning and native scanner image quality still need hands-on device validation.

Google Drive remains disabled until the Google Cloud project and OAuth clients are configured. Live upload/download and another-device restore remain unverified.

Logs: `build/qa/native-scanner-tests.log`, `build/qa/ios-native-scanner-build.log`.

## Earlier milestone checks

- Android debug APK builds successfully.
- Shared JVM test suite: 10 passed, covering saved edits/original references, valid crop geometry, page reordering, rejection of corrupt metadata, and conservative paper-corner detection (printed text, perspective, low contrast, frame edges and circular objects), and pixel-based crop movement/clamping.
- iOS simulator app builds through Xcode, including the Swift native host.
- Android tablet library and Capture screens were launched and inspected in screenshots.
- iPhone simulator startup was tested. The required Compose `CADisableMinimumFrameDurationOnPhone` entry was added after the first launch exposed it.
- Bundled Instrument fonts render in both platform screenshots.
- The landscape-phone screenshot exposed a tablet-classification problem; the layout now considers available height as well as width.

## Earlier capture milestone

Latest run on the running Pixel 7a emulator (Android 15): **5 passed, 0 failed, 0 skipped**. Shared JVM tests: **10 passed, 0 failed**. The full iOS simulator app, including AVFoundation camera and flash controls, builds successfully.

`CameraFlowTest` opens the embedded preview, captures a real emulator-camera frame into private storage, waits for the crop UI, verifies the image decodes, and returns to a working preview using Retake. It does not save a document to library metadata. Camera permission is pre-granted for this test; denial/revocation still needs separate coverage. The updated Android APK was reinstalled after testing.

The first warm-daemon test runs did not discover the newly added test files. A fresh Gradle process with `--no-daemon --no-watch-fs` discovered and ran both suites; the counts above come from that final XML report.

`CaptureControlsTest` uses a synthetic local image to verify Off → On → Auto selection reaches the capture API, unavailable flash stays disabled, the loupe appears during dragging and disappears on release, directional controls remain usable, and Reset crop restores the full image. It never writes library metadata.

`ImagePipelineTest` exercises crop/rotation/grayscale processing while checking that the original private image is unchanged, and verifies that image reads reject paths outside the private library. Run on an isolated emulator:

```sh
ANDROID_SERIAL=<serial> ./gradlew :androidApp:connectedDebugAndroidTest
```

## Still required before release

- Full embedded camera/gallery → crop → save → export/share flow on physical Android and iOS devices. Android emulator capture→crop→retake is covered, but full save/export and real-camera quality are not.
- Physical flash exposure for Off/On/Auto, keyboard/switch navigation on both platforms, and visual loupe accuracy on phones/tablets.
- Camera denial/revocation, iOS interruptions and camera orientation across phone/tablet rotations.
- Corner-detection accuracy on a representative document-photo set; the heuristic is intentionally conservative and is not live edge tracking.
- Native iOS image-pipeline accuracy and PDF output verification.
- Background/foreground and process-death recovery during camera/picker/export operations.
- Low-memory, large-document, low-storage and access-denied behaviour.
- Complete phone/tablet dark-mode and accessibility coverage against the design kit.
- Google Drive authorization/upload/download acceptance tests after OAuth configuration, and advertising acceptance tests after the ad integration exists.

Interactive desktop inspection was unavailable because macOS Computer Use permissions were pending. This does not invalidate successful builds/tests, but a complete interactive smoke test has not been claimed.

Local logs and screenshots are in ignored `build/qa/`; test reports are under the respective modules' `build/reports` directories.

Latest logs: `build/qa/camera-fresh-tests.log` and `build/qa/ios-camera-build.log`. Android results: `androidApp/build/outputs/androidTest-results/connected/debug/TEST-Pixel_7a(AVD) - 15-_androidApp-.xml`.

Capture-control milestone logs: `build/qa/capture-controls-build.log`, `build/qa/capture-controls-tests.log`, `build/qa/ios-capture-controls.log`. Total: 10 shared + 5 Android tests, all passing.
