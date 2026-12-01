# Inline scanner and unified preview — 0.1.5 (6)

The supplied 10-second CamScanner recording was inspected at half-second intervals. The implemented sequence follows its useful behavior: live green page outline, capture flash, processed-page sweep, and a page shrinking into a thumbnail while the camera stays open for another scan.

## Current flow

- Scan document opens the app camera using the app's surface/background colors, with Gallery, shutter and Files controls. There is no System scanner button or launch path, and Android no longer initializes/prefetches the external ML Kit scanning UI.
- On-device frame detection and configurable auto capture run inline. The outline animates between detected corners; stability progress is visible. After a capture, auto capture waits for the previous page to move or disappear before rearming, avoiding repeated scans of one stationary page. Manual shutter remains available.
- A valid captured/imported page is rendered and saved to the private document before any success animation. An uncertain border preserves the entire visible captured frame; the user can crop it in Edit picture.
- Camera captures animate into an in-camera page thumbnail. Done or the thumbnail opens Scan preview; gallery/file imports open Scan preview directly. Errors keep a retryable draft and do not falsely report a saved page.
- Scan preview is the single saved-document view, with private-save status, page thumbnails, Edit picture, add/reorder/delete, and export/share. The old separate adjustment-preview and saved-document stages are gone.
- Edit picture contains crop with magnifier and keyboard controls, rotation, brightness, contrast and filters. Save changes returns to the same preview. Cancel/swipe out of adjusted-image mode confirms discarding edits and preserves the stored document.
- Selected-page PDF/JPEG export, JPEG Gallery/Photos destination and PDF Files destination remain unchanged.

The app uses its own CameraX/OpenCV and AVFoundation/Vision processing here. Operating-system scanner UI cannot be inserted into a custom camera screen; no external scanner screen is opened. Existing native adapter source is dormant and has no application launch path.

## Validation scope

Regression coverage includes inline manual/auto batch capture, duplicate completion callbacks, cancellation/error handling, same-page auto-capture gating, private metadata, crop/editor behavior, grayscale processing, custom export/share and swipe dismissal. Physical scanning under varied lighting/motion and exact animation timing still need acceptance checks on real phones.

Build/test evidence and artifact checksum are recorded in VALIDATION.md.
