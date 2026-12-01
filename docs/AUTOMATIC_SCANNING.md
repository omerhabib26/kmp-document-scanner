Current flow as of **0.1.5**: see [Inline scanner and unified preview](INLINE_SCANNER_015.md). The external system-scanner action was removed; camera capture, live edges, auto capture and page animations run inline. The rest of this document describes the processing pipeline and earlier navigation.

# Automatic document processing

As of 0.1.4 the app opens its own camera directly, with Gallery/Files controls and configurable live auto capture. ML Kit on Android and VisionKit on iOS remain available through System scanner. See `CAMERA_FLOW_014.md` for the latest flow and validation limits.

In the embedded camera, capturing a photo or choosing one from its gallery button runs document detection on the device. A detected quadrilateral is applied immediately and the app opens **Scan preview** with **Grayscale** and paper cleanup selected. The preview and exported PDF/JPEG use the same stored corner coordinates and filter recipe. **Crop**, **Original**, brightness, contrast and rotation remain available before saving.

When the embedded detector finds no suitable border, the app opens manual corners with an inset suggestion and an explanation. The source photo is preserved; only a confirmed edit recipe is saved. Native scanner pages are stored as supplied by the system scanner, which may already be cropped.

## Native implementation

- Android bundles OpenCV 4.13.0. The detector runs at up to 1,000 pixels on the longest side, combines multiple Canny edge thresholds with intensity contours, and rejects small, non-convex, curved and frame-sized candidates. The selected four-point transform straightens the document. Auto clean estimates local paper illumination at reduced resolution, then normalizes the full-resolution page to reduce shadows while retaining text and colour. The APK is larger because the processing library is bundled for offline use.
- iOS uses Vision document segmentation, with rectangle detection as a fallback, followed by Core Image perspective correction. Local illumination is estimated with morphology and blur, then removed using divide blending. All processing stays on the device.
- Desktop retains the lightweight shared corner detector for development previews. The production Android and iOS apps use their native implementations.

The app camera offers manual capture and optional automatic capture after stable live document detection. Detection also runs after capture/import to refine the crop. The optional native scanner offers its own live detection and automatic capture. Android's ML Kit scanner requires a one-time Play services module download; the bundled OpenCV fallback does not. The Capture hub exposes gallery and image-file buttons alongside the native scanner launcher; both imports use the on-device detection and adjustment pipeline. The embedded fallback also retains both import options. Blurred, cropped-off, curved pages and indistinct boundaries can still require manual correction. Auto clean is intended for paper; choose Original for photographic colour fidelity.

## Verification

Android instrumentation covers known perspective geometry under uneven light, faint borders, rejecting blank frames/round objects, preserving dark ink while cleaning shadowed paper, and producing a corrected image without changing its private original. UI checks cover camera and gallery routing to the automatic preview and uncertain-border fallback. Physical-camera quality still needs testing with varied real documents.

The OpenCV license is included in `androidApp/src/main/assets/licenses/opencv-LICENSE.txt`.
