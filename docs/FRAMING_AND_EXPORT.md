# Camera framing, preview gestures and export selection

Version 0.1.3 (4).

- Android embedded camera uses a shared CameraX ViewPort and UseCaseGroup for Preview and ImageCapture. FILL_CENTER preview and the saved JPEG cover the same sensor region. CameraX applies the capture crop before writing the private file.
- iOS embedded camera freezes the preview layer's visible sensor rectangle when the shutter is pressed. The captured image is cropped to that rectangle and orientation-normalized before private storage. Native ML Kit/VisionKit scanning continues to use the platform's own capture UI.
- Swipe down at least 100 dp on the large page image to dismiss a saved-document preview. Swiping an unsaved scan/edit opens the discard confirmation; Keep editing preserves the draft. Short or cancelled swipes return the image to its position. Sliders, thumbnail scrolling and crop handles keep their existing gestures.
- Export and Share both support Whole document or Custom pages, for PDF and JPEG. Enter one-based page numbers/ranges such as `1, 3-5`. Duplicates are removed and source document order is preserved. Invalid or empty selections disable export. Exporting selected pages never removes pages from the saved document.

References: [CameraX viewport configuration](https://developer.android.com/media/camera/camerax/configuration), [CameraX saved-image transformations](https://developer.android.com/media/camera/camerax/transform-output), [Apple metadata coordinate conversion](https://developer.apple.com/documentation/avfoundation/avcapturevideopreviewlayer/metadataoutputrectconverted(fromlayerrect:)).

Physical-device acceptance: compare objects at all four preview edges against the saved image in portrait and landscape, on both platforms. Automated Android coverage additionally compares the captured JPEG's oriented aspect ratio with the actual visible viewport.

Validation: 23 shared tests passed; all 24 distinct Android tests passed across the full run and the corrected 7-test UI rerun. Both platform builds passed, APK signature verified, and iOS 0.1.3 was installed and launched on the connected iPhone.
