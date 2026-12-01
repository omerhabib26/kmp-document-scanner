# Camera flow update — 0.1.4 (5)

The latest request supersedes the earlier native-scanner-first flow. Scan document now opens the app camera, with Gallery and Files beside the shutter. A dismissible instruction dialog is shown on the first three camera visits; the count is persisted with preferences. The optional System scanner action still opens ML Kit/VisionKit and uses that platform UI's own capture controls.

## Framing

The app camera has a visible portrait 3:4 frame. Android binds Preview, ImageCapture and ImageAnalysis to the same CameraX ViewPort; saved JPEG cropping happens before document detection. iOS applies EXIF orientation with Core Image, then center-crops to the preview's aspect ratio, replacing the previous crop in raw sensor coordinates. The preview uses aspect fill. A saved photo cannot recover content outside that cropped original.

The supplied exports show extra notebook content but do not include the live preview or identify the capturing app version. They establish a mismatch in the desired output, not its exact device-level cause. Physical preview-to-output edge alignment remains an acceptance check, especially after rotation.

## Processing and auto capture

New camera/gallery/file scans, and pages returned by the system scanner, default to Grayscale with paper illumination cleanup and contrast enhancement. Original, colour, Auto clean and Black & White remain selectable. Existing document edit recipes are preserved; choose Edit page → Grayscale to update an older page. Paper cleanup uses a wider illumination estimate and a brightness floor to protect thick dark ink.

The app camera analyzes reduced-resolution frames at roughly three frames per second, using bundled OpenCV on Android and Vision rectangles on iOS. A visible polygon shows the candidate. Auto capture requires a fully visible, stable page for at least 1.4 seconds and five observations. Movement/lost edges reset the countdown. A preference toggles auto capture; manual shutter remains available. Analysis callbacks are ignored after the capture screen stops observing them. No scan content is uploaded.

## Save destinations

- JPEG Save writes selected images to Gallery/Photos. Android uses MediaStore (Pictures/Scanner) with pending rows and rollback on batch failures. Android 8–9 request legacy write permission only when exporting; the permission is capped at API 28. Modern Android needs no storage permission for these app-created images.
- iOS requests add-only Photos access on explicit JPEG save, then creates the images in one Photos change request.
- PDF Save uses the system Files/document destination picker.
- Share still uses the share sheet; selected-page ranges apply to all export paths. Working originals remain private.

References: [Android shared media storage](https://developer.android.com/training/data-storage/shared/media), [Apple Photos library changes](https://developer.apple.com/documentation/photos/phphotolibrary).

## Checks

Tests cover the camera capture's oriented aspect ratio, manual/automatic crop routing, grayscale dark ink on cleaned paper, actual Android MediaStore writes, native scanner processing/cancellation, three-visit tips, persisted auto-capture settings, stability countdown, selected-page export, and swipe dismissal. iOS and Android builds and the attached-image grayscale visual check are recorded in `VALIDATION.md`.

Remaining hands-on checks: framing against the actual preview, auto capture in varying light/motion, iOS Photos denial/success, and Android 8–9 legacy permission denial/success. Neither blur-free capture nor perfect automatic borders is guaranteed for every document.
