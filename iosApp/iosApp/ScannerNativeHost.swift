import Foundation
import GoogleSignIn
import CryptoKit
import ImageIO
import ZIPFoundation
import UniformTypeIdentifiers
import UIKit
import Photos
import PhotosUI
import AVFoundation
import CoreImage
import Vision
import VisionKit
import ScannerShared

private struct EditPoint: Codable { let x: Float; let y: Float }
private struct Edits: Decodable {
    var corners: [EditPoint]?
    var quarterTurns: Int?
    var filter: String?
    var brightness: Float?
    var contrast: Float?
}
private struct Page: Decodable { let original: String; let edits: Edits? }
private struct Document: Decodable { let name: String; let pages: [Page] }

final class ScannerNativeHost: NSObject, NativeHost, UIImagePickerControllerDelegate, UINavigationControllerDelegate, PHPickerViewControllerDelegate, UIDocumentPickerDelegate, VNDocumentCameraViewControllerDelegate {
    weak var controller: UIViewController?
    private var cameraView: ScannerCameraView?
    private var backupImportResult: PhotoResult?
    private var photoResult: PhotoResult?
    private var imageFileResult: PhotoResult?
    private var operationResult: OperationResult?
    private var scanResult: PagesResult?
    private let imageContext = CIContext(options: [.cacheIntermediates: false])
    private let root: URL

    override init() {
        root = FileManager.default.urls(for: .applicationSupportDirectory, in: .userDomainMask)[0].appendingPathComponent("PrivateLibrary", isDirectory: true)
        super.init()
        try? FileManager.default.createDirectory(at: root, withIntermediateDirectories: true)
        var url = root
        var values = URLResourceValues(); values.isExcludedFromBackup = true
        try? url.setResourceValues(values)
        try? FileManager.default.setAttributes([.protectionKey: FileProtectionType.complete], ofItemAtPath: root.path)
    }
    private var backupRoot: URL {
        let folder = FileManager.default.temporaryDirectory.appendingPathComponent("ScannerBackups", isDirectory: true)
        try? FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
        return folder
    }
    private func archiveURL(_ name: String) throws -> URL {
        guard name.range(of: "^[A-Fa-f0-9-]{36}\\.scannerbackup$", options: .regularExpression) != nil else { throw CocoaError(.fileReadInvalidFileName) }
        return backupRoot.appendingPathComponent(name)
    }
    func doNewDriveArchive() -> String { "\(UUID().uuidString).scannerbackup" }
    func driveArchiveSize(path: String) -> Int64 {
        guard let url = try? archiveURL(path), let values = try? url.resourceValues(forKeys: [.fileSizeKey]) else { return 0 }
        return Int64(values.fileSize ?? 0)
    }
    func removeDriveArchive(path: String) { guard let url = try? archiveURL(path) else { return }; try? FileManager.default.removeItem(at: url) }
    func createDriveArchive(manifest: String, entries: [String: String], result: PhotoResult) {
        DispatchQueue.global(qos: .userInitiated).async { [self] in
            let name = doNewDriveArchive()
            do {
                let url = try archiveURL(name)
                let archive = try Archive(url: url, accessMode: .create)
                let data = Data(manifest.utf8)
                guard data.count <= 2*1024*1024 else { throw CocoaError(.fileWriteOutOfSpace) }
                try archive.addEntry(with: "manifest.json", type: .file, uncompressedSize: Int64(data.count), compressionMethod: .deflate, provider: { position, size in
                    data.subdata(in: Int(position)..<(Int(position)+size))
                })
                for (entry, originalName) in entries {
                    guard entry.range(of: "^originals/[a-f0-9]{64}$", options: .regularExpression) != nil,
                          URL(fileURLWithPath: originalName).lastPathComponent == originalName else { throw CocoaError(.fileReadInvalidFileName) }
                    let source = root.appendingPathComponent(originalName)
                    try archive.addEntry(with: entry, fileURL: source, compressionMethod: .none)
                }
                guard driveArchiveSize(path: name) <= 256*1024*1024 else { throw CocoaError(.fileWriteOutOfSpace) }
                try FileManager.default.setAttributes([.protectionKey: FileProtectionType.complete], ofItemAtPath: url.path)
                DispatchQueue.main.async { result.complete(path: name, error: nil) }
            } catch { removeDriveArchive(path: name); DispatchQueue.main.async { result.complete(path: nil, error: "Could not create backup file: \(error.localizedDescription)") } }
        }
    }
    func readDriveArchive(path: String, entry: String, maxBytes: Int32) -> KotlinByteArray {
        guard entry == "manifest.json" || entry.range(of: "^originals/[a-f0-9]{64}$", options: .regularExpression) != nil,
              maxBytes > 0, maxBytes <= 25*1024*1024,
              let url = try? archiveURL(path), let archive = try? Archive(url: url, accessMode: .read),
              let item = Array(archive).filter({ $0.path == entry && $0.type == .file }).onlyElement else { return KotlinByteArray(size: 0) }
        var data = Data()
        do {
            try archive.extract(item) { chunk in
                guard data.count + chunk.count <= Int(maxBytes) else { throw CocoaError(.fileReadTooLarge) }
                data.append(chunk)
            }
            return data.kotlinBytes()
        } catch { return KotlinByteArray(size: 0) }
    }
    func driveReadArchiveChunk(path: String, offset: Int64, size: Int32) -> KotlinByteArray {
        guard size > 0, size <= 256*1024, offset >= 0, let url = try? archiveURL(path), let file = try? FileHandle(forReadingFrom: url) else { return KotlinByteArray(size: 0) }
        defer { try? file.close() }
        do { try file.seek(toOffset: UInt64(offset)); return try file.read(upToCount: Int(size)).map { $0.kotlinBytes() } ?? KotlinByteArray(size: 0) }
        catch { return KotlinByteArray(size: 0) }
    }
    func driveAppendArchive(path: String, bytes: KotlinByteArray) -> String? {
        do {
            guard bytes.size <= 256*1024 else { throw CocoaError(.fileWriteOutOfSpace) }
            let url = try archiveURL(path)
            if !FileManager.default.fileExists(atPath: url.path) { try Data().write(to: url, options: .completeFileProtection) }
            let file = try FileHandle(forWritingTo: url); defer { try? file.close() }
            try file.seekToEnd(); try file.write(contentsOf: bytes.nativeData())
            return nil
        } catch { return "Could not save downloaded backup data." }
    }
    func pickDriveArchive(result: PhotoResult) {
        guard let controller else { result.complete(path: nil, error: "Cannot open Files."); return }
        backupImportResult = result
        let picker = UIDocumentPickerViewController(forOpeningContentTypes: [.zip, .data])
        picker.delegate = self; controller.present(picker, animated: true)
    }
    func exportDriveArchive(path: String, share: Bool, result: OperationResult) {
        guard let controller, let url = try? archiveURL(path), FileManager.default.fileExists(atPath: url.path) else { result.complete(error: "Backup file is missing."); return }
        operationResult = result
        if share {
            let sheet = UIActivityViewController(activityItems: [url], applicationActivities: nil)
            sheet.popoverPresentationController?.sourceView = controller.view
            sheet.popoverPresentationController?.sourceRect = CGRect(x: controller.view.bounds.midX, y: controller.view.bounds.midY, width: 1, height: 1)
            sheet.completionWithItemsHandler = { _, _, _, error in self.finishExport(error?.localizedDescription) }
            controller.present(sheet, animated: true)
        } else {
            let picker = UIDocumentPickerViewController(forExporting: [url], asCopy: true); picker.delegate = self
            controller.present(picker, animated: true)
        }
    }
    func driveConfigured() -> Bool {
        guard let id = Bundle.main.object(forInfoDictionaryKey: "GIDClientID") as? String else { return false }
        return id.hasSuffix(".apps.googleusercontent.com")
    }
    func loadDriveSettings() -> String? {
        let file = root.appendingPathComponent("drive-settings.json")
        guard FileManager.default.fileExists(atPath: file.path) else { return nil }
        return (try? String(contentsOf: file, encoding: .utf8)) ?? "unreadable-settings"
    }
    func saveDriveSettings(value: String) -> String? {
        do { try Data(value.utf8).write(to: root.appendingPathComponent("drive-settings.json"), options: [.atomic, .completeFileProtection]); return nil }
        catch { return "Could not save Drive settings." }
    }
    func driveToken(interactive: Bool, email: String?, result: PhotoResult) {
        guard driveConfigured(), let controller else { result.complete(path: nil, error: "Google OAuth is not configured for this iOS build."); return }
        let scope = "https://www.googleapis.com/auth/drive.appdata"
        func finish(_ user: GIDGoogleUser?, _ error: Error?) {
            guard error == nil, let user, user.grantedScopes?.contains(scope) == true else {
                result.complete(path: nil, error: "Google Drive permission is required. Tap Connect or Sync now to authorize access."); return
            }
            user.refreshTokensIfNeeded { refreshed, error in
                result.complete(path: refreshed?.accessToken.tokenString, error: error == nil ? nil : "Google authorization expired. Please reconnect.")
            }
        }
        if interactive {
            GIDSignIn.sharedInstance.signIn(withPresenting: controller, hint: email, additionalScopes: [scope]) { response, error in finish(response?.user, error) }
        } else {
            GIDSignIn.sharedInstance.restorePreviousSignIn { user, error in finish(user, error) }
        }
    }
    func disconnectDrive() { GIDSignIn.sharedInstance.signOut() }
    func driveOriginal(name: String) -> KotlinByteArray {
        guard URL(fileURLWithPath: name).lastPathComponent == name,
              let attributes = try? FileManager.default.attributesOfItem(atPath: root.appendingPathComponent(name).path),
              let size = attributes[.size] as? NSNumber, size.intValue > 0, size.intValue <= 25*1024*1024,
              let data = try? Data(contentsOf: root.appendingPathComponent(name)) else { return KotlinByteArray(size: 0) }
        return data.kotlinBytes()
    }
    func storeDriveOriginal(bytes: KotlinByteArray, result: PhotoResult) {
        DispatchQueue.global(qos: .userInitiated).async { [self] in
            let data = bytes.nativeData()
            guard data.count > 0, data.count <= 25*1024*1024, CGImageSourceCreateWithData(data as CFData, nil) != nil else {
                result.complete(path: nil, error: "Backup contains an unsupported photo."); return
            }
            let name = "\(UUID().uuidString).image"
            do { try data.write(to: root.appendingPathComponent(name), options: [.atomic, .completeFileProtection]); result.complete(path: name, error: nil) }
            catch { result.complete(path: nil, error: "Could not save the restored photo.") }
        }
    }
    func removeDriveOriginal(name: String) {
        guard name.hasSuffix(".image"), URL(fileURLWithPath: name).lastPathComponent == name else { return }
        try? FileManager.default.removeItem(at: root.appendingPathComponent(name))
    }
    func sha256(bytes: KotlinByteArray) -> String { SHA256.hash(data: bytes.nativeData()).map { String(format: "%02x", $0) }.joined() }
    func identifier() -> String { UUID().uuidString }
    func timestamp() -> Int64 { Int64(Date().timeIntervalSince1970 * 1000) }
    func loadLibrary() -> String? {
        let path = root.appendingPathComponent("library.json")
        guard FileManager.default.fileExists(atPath: path.path) else { return nil }
        // Invalid JSON keeps the common layer from overwriting an unreadable library.
        return (try? String(contentsOf: path, encoding: .utf8)) ?? "unreadable-library"
    }
    func saveLibrary(value: String) -> String? {
        do { try Data(value.utf8).write(to: root.appendingPathComponent("library.json"), options: [.atomic, .completeFileProtection]); return nil }
        catch { return error.localizedDescription }
    }
    func image(path: String, edits: String) -> KotlinByteArray {
        do {
            let edit = try JSONDecoder().decode(Edits.self, from: Data(edits.utf8))
            let image = try processed(path: path, edits: edit, maxSide: 1200)
            guard let data = image.jpegData(compressionQuality: 0.85) else { return KotlinByteArray(size: 0) }
            return data.kotlinBytes()
        } catch { return KotlinByteArray(size: 0) }
    }
    func cameraPreview(status: OperationResult) -> UIView {
        let view = ScannerCameraView { message in status.complete(error: message) }
        cameraView = view
        return view
    }
    func observeCameraFrames(result: CameraFrameResult?) { cameraView?.setFrameObserver(result) }
    func stopCamera() { cameraView?.stop(); cameraView = nil }
    func flashModes() -> [String] { cameraView?.flashModes ?? ["Off"] }
    func choosePhoto(camera: Bool, flash: String, result: PhotoResult) {
        photoResult = result
        guard let controller else { finishPhoto(error: "Cannot open the photo picker."); return }
        if camera {
            guard let cameraView else { finishPhoto(error: "Wait for the camera to become ready."); return }
            cameraView.capture(flash: flash) { [weak self] result in
                guard let self else { return }
                do {
                    let data = try result.get()
                    let name = "\(UUID().uuidString).image"
                    try data.write(to: self.root.appendingPathComponent(name), options: [.atomic, .completeFileProtection])
                    self.finishPhoto(path: name)
                } catch { self.finishPhoto(error: error.localizedDescription) }
            }
        } else {
            var configuration = PHPickerConfiguration(); configuration.filter = .images; configuration.selectionLimit = 1
            let picker = PHPickerViewController(configuration: configuration); picker.delegate = self
            controller.present(picker, animated: true)
        }
    }
    func picker(_ picker: PHPickerViewController, didFinishPicking results: [PHPickerResult]) {
        picker.dismiss(animated: true)
        guard let item = results.first else { finishPhoto(); return }
        guard item.itemProvider.hasItemConformingToTypeIdentifier("public.image") else { finishPhoto(error: "Select a supported image."); return }
        item.itemProvider.loadFileRepresentation(forTypeIdentifier: "public.image") { [weak self] url, error in
            guard let self else { return }
            do {
                guard let url else { throw error ?? CocoaError(.fileReadUnknown) }
                let name = "\(UUID().uuidString).image"
                let destination = self.root.appendingPathComponent(name)
                try FileManager.default.copyItem(at: url, to: destination)
                try FileManager.default.setAttributes([.protectionKey: FileProtectionType.complete], ofItemAtPath: destination.path)
                DispatchQueue.main.async { self.finishPhoto(path: name) }
            } catch { DispatchQueue.main.async { self.finishPhoto(error: error.localizedDescription) } }
        }
    }
    func imagePickerControllerDidCancel(_ picker: UIImagePickerController) { picker.dismiss(animated: true); finishPhoto() }
    func imagePickerController(_ picker: UIImagePickerController, didFinishPickingMediaWithInfo info: [UIImagePickerController.InfoKey: Any]) {
        picker.dismiss(animated: true)
        guard let image = info[.originalImage] as? UIImage, let data = image.jpegData(compressionQuality: 1) else { finishPhoto(error: "Could not read the captured image."); return }
        let name = "\(UUID().uuidString).image"
        do { try data.write(to: root.appendingPathComponent(name), options: [.atomic, .completeFileProtection]); finishPhoto(path: name) }
        catch { finishPhoto(error: error.localizedDescription) }
    }
    private func finishPhoto(path: String? = nil, error: String? = nil) { photoResult?.complete(path: path, error: error); photoResult = nil }

    // MARK: VisionKit document scanner — fully on-device; live edges, auto capture, crop and deskew.
    func documentScannerAvailable() -> Bool { VNDocumentCameraViewController.isSupported }
    func scanDocument(result: PagesResult) {
        guard VNDocumentCameraViewController.isSupported else { result.complete(paths: nil, cancelled: false, error: nil); return }
        guard scanResult == nil else { result.complete(paths: nil, cancelled: false, error: "The document scanner is already open."); return }
        guard let controller else { result.complete(paths: nil, cancelled: false, error: "Cannot open the document scanner."); return }
        scanResult = result
        let scanner = VNDocumentCameraViewController()
        scanner.delegate = self
        controller.present(scanner, animated: true)
    }
    func documentCameraViewController(_ controller: VNDocumentCameraViewController, didFinishWith scan: VNDocumentCameraScan) {
        controller.dismiss(animated: true) {
            guard scan.pageCount > 0 else { self.finishScan(error: "The scanner returned no pages."); return }
            self.scanResult?.processingStarted()
            DispatchQueue.global(qos: .userInitiated).async { [weak self] in
                guard let self else { return }
                var names: [String] = []
                do {
                    for index in 0..<scan.pageCount {
                        try autoreleasepool {
                            let image = scan.imageOfPage(at: index)
                            guard let data = image.jpegData(compressionQuality: 0.92) else { throw CocoaError(.fileWriteUnknown) }
                            let name = "\(UUID().uuidString).image"
                            try data.write(to: self.root.appendingPathComponent(name), options: [.atomic, .completeFileProtection])
                            names.append(name)
                        }
                    }
                    DispatchQueue.main.async { self.finishScan(paths: names) }
                } catch {
                    names.forEach { try? FileManager.default.removeItem(at: self.root.appendingPathComponent($0)) }
                    DispatchQueue.main.async { self.finishScan(error: "Could not save the scanned pages. \(error.localizedDescription)") }
                }
            }
        }
    }
    func documentCameraViewControllerDidCancel(_ controller: VNDocumentCameraViewController) {
        controller.dismiss(animated: true)
        finishScan(cancelled: true)
    }
    func documentCameraViewController(_ controller: VNDocumentCameraViewController, didFailWithError error: Error) {
        controller.dismiss(animated: true)
        finishScan(error: error.localizedDescription)
    }
    private func finishScan(paths: [String]? = nil, cancelled: Bool = false, error: String? = nil) {
        let callback = scanResult; scanResult = nil
        callback?.complete(paths: paths, cancelled: cancelled, error: error)
    }
    func detectDocumentCorners(path: String) -> String? {
        guard URL(fileURLWithPath: path).lastPathComponent == path,
              var image = CIImage(contentsOf: root.appendingPathComponent(path), options: [.applyOrientationProperty: true]) else { return nil }
        let scale = min(1, 1200 / max(image.extent.width, image.extent.height))
        image = image.transformed(by: CGAffineTransform(scaleX: scale, y: scale))
        let handler = VNImageRequestHandler(ciImage: image, options: [:])
        let document = VNDetectDocumentSegmentationRequest()
        try? handler.perform([document])
        var candidates = document.results?.filter { $0.confidence >= 0.5 } ?? []
        if candidates.isEmpty {
            let rectangles = VNDetectRectanglesRequest()
            rectangles.minimumConfidence = 0.7
            rectangles.minimumSize = 0.15
            rectangles.minimumAspectRatio = 0.2
            rectangles.quadratureTolerance = 35
            rectangles.maximumObservations = 6
            try? handler.perform([rectangles])
            candidates = rectangles.results ?? []
        }
        let eligible = candidates.filter { observation in
            let points = [observation.topLeft, observation.topRight, observation.bottomRight, observation.bottomLeft]
            let area = abs((0..<4).reduce(CGFloat(0)) { sum, i in
                sum + points[i].x * points[(i+1)%4].y - points[i].y * points[(i+1)%4].x
            }) / 2
            return area >= 0.08 && area <= 0.97
        }
        guard let best = eligible.max(by: { $0.boundingBox.width * $0.boundingBox.height < $1.boundingBox.width * $1.boundingBox.height }) else { return nil }
        let points = [best.topLeft, best.topRight, best.bottomRight, best.bottomLeft].map { EditPoint(x: Float($0.x), y: Float(1-$0.y)) }
        guard let json = try? JSONEncoder().encode(points) else { return nil }
        return String(data: json, encoding: .utf8)
    }
    private func processed(path: String, edits: Edits?, maxSide: CGFloat) throws -> UIImage {
        guard URL(fileURLWithPath: path).lastPathComponent == path,
              var image = CIImage(contentsOf: root.appendingPathComponent(path), options: [.applyOrientationProperty: true]) else { throw CocoaError(.fileReadCorruptFile) }
        let scale = min(1, maxSide / max(image.extent.width, image.extent.height))
        image = image.transformed(by: CGAffineTransform(scaleX: scale, y: scale))
        if let corners = edits?.corners, corners.count == 4 {
            let width = image.extent.width; let height = image.extent.height
            func vector(_ point: EditPoint) -> CIVector { CIVector(x: CGFloat(point.x)*width + image.extent.minX, y: (1-CGFloat(point.y))*height + image.extent.minY) }
            image = image.applyingFilter("CIPerspectiveCorrection", parameters: ["inputTopLeft": vector(corners[0]), "inputTopRight": vector(corners[1]), "inputBottomRight": vector(corners[2]), "inputBottomLeft": vector(corners[3])])
        }
        let filter = edits?.filter ?? "Original"
        if filter == "Auto" || filter == "Grayscale" {
            let extent = image.extent
            let radius = max(12, min(50, min(extent.width, extent.height) / 40))
            let paper = image.applyingFilter("CIColorControls", parameters: [kCIInputSaturationKey: 0])
                .clampedToExtent()
                .applyingFilter("CIMorphologyMaximum", parameters: [kCIInputRadiusKey: radius])
                .applyingFilter("CIMorphologyMinimum", parameters: [kCIInputRadiusKey: radius])
                .applyingFilter("CIGaussianBlur", parameters: [kCIInputRadiusKey: radius / 1.5])
                .cropped(to: extent)
                .applyingFilter("CIColorClamp", parameters: ["inputMinComponents": CIVector(x:0.5,y:0.5,z:0.5,w:1)])
            // Core Image's divide blend is background / foreground.
            image = paper.applyingFilter("CIDivideBlendMode", parameters: [kCIInputBackgroundImageKey: image])
                .cropped(to: extent)
                .applyingFilter("CIColorControls", parameters: [kCIInputContrastKey: 1.08, kCIInputBrightnessKey: -0.007])
        }
        image = image.applyingFilter("CIColorControls", parameters: [kCIInputSaturationKey: filter == "Grayscale" || filter == "BlackWhite" ? 0 : filter == "Colour" ? 1.15 : 1, kCIInputBrightnessKey: edits?.brightness ?? 0, kCIInputContrastKey: (edits?.contrast ?? 1) * (filter == "BlackWhite" ? 3.5 : filter == "Grayscale" ? 1.15 : filter == "Colour" ? 1.1 : 1)])
        let turns = (edits?.quarterTurns ?? 0) % 4
        if turns != 0 { image = image.transformed(by: CGAffineTransform(rotationAngle: -CGFloat(turns)*CGFloat.pi/2)) }
        guard let cgImage = imageContext.createCGImage(image, from: image.extent) else { throw CocoaError(.fileReadCorruptFile) }
        return UIImage(cgImage: cgImage)
    }
    func exportDocument(document: String, format: String, quality: String, share: Bool, result: OperationResult) {
        guard operationResult == nil else { result.complete(error: "An export is already open."); return }
        operationResult = result
        DispatchQueue.global(qos: .userInitiated).async { [weak self] in
            guard let self else { return }
            do {
                let doc = try JSONDecoder().decode(Document.self, from: Data(document.utf8))
                guard !doc.pages.isEmpty else { throw CocoaError(.fileReadCorruptFile) }
                let folder = FileManager.default.temporaryDirectory.appendingPathComponent("Export-\(UUID().uuidString)", isDirectory: true)
                try FileManager.default.createDirectory(at: folder, withIntermediateDirectories: true)
                let name = ScanImportKt.safeExportName(name: doc.name)
                let resolution: CGFloat = quality == "High" ? 3200 : quality == "Small" ? 1200 : 2000
                var urls = [URL]()
                if format == "PDF" {
                    let url = folder.appendingPathComponent("\(name).pdf")
                    let renderer = UIGraphicsPDFRenderer(bounds: CGRect(x: 0, y: 0, width: 595, height: 842))
                    // Render one page at a time rather than keeping the entire document in RAM.
                    var processingError: Error?
                    try renderer.writePDF(to: url) { context in
                        for page in doc.pages {
                            autoreleasepool {
                                do {
                                    let image = try self.processed(path: page.original, edits: page.edits, maxSide: resolution)
                                    let fit = ScanImportKt.fitOnA4(imageWidth: Float(image.size.width), imageHeight: Float(image.size.height), portraitWidth: 595.28, portraitHeight: 841.89)
                                    let sheet = CGRect(x: 0, y: 0, width: CGFloat(fit.pageWidth), height: CGFloat(fit.pageHeight))
                                    context.beginPage(withBounds: sheet, pageInfo: [:])
                                    UIColor.white.setFill(); context.cgContext.fill(sheet)
                                    image.draw(in: CGRect(x: CGFloat(fit.left), y: CGFloat(fit.top), width: CGFloat(fit.width), height: CGFloat(fit.height)))
                                } catch { processingError = error }
                            }
                            if processingError != nil { break }
                        }
                    }
                    if let processingError { throw processingError }; urls = [url]
                } else {
                    for (index, page) in doc.pages.enumerated() {
                        try autoreleasepool {
                            let image = try self.processed(path: page.original, edits: page.edits, maxSide: resolution)
                            let url = folder.appendingPathComponent("\(name)_p\(index+1).jpg")
                            guard let data = image.jpegData(compressionQuality: quality == "High" ? 0.95 : quality == "Small" ? 0.65 : 0.85) else { throw CocoaError(.fileWriteUnknown) }
                            try data.write(to: url, options: .completeFileProtection); urls.append(url)
                        }
                    }
                }
                DispatchQueue.main.async {
                    guard let controller = self.controller else { self.finishExport("Cannot open export."); return }
                    if share {
                        let sheet = UIActivityViewController(activityItems: urls, applicationActivities: nil)
                        sheet.popoverPresentationController?.sourceView = controller.view
                        sheet.popoverPresentationController?.sourceRect = CGRect(x: controller.view.bounds.midX, y: controller.view.bounds.midY, width: 1, height: 1)
                        sheet.completionWithItemsHandler = { _, _, _, error in self.finishExport(error?.localizedDescription) }
                        controller.present(sheet, animated: true)
                    } else if format == "JPEG" {
                        PHPhotoLibrary.requestAuthorization(for: .addOnly) { status in
                            guard status == .authorized || status == .limited else {
                                DispatchQueue.main.async { self.finishExport("Photos access was denied. Enable Add Photos in Settings, or use Share.") }; return
                            }
                            PHPhotoLibrary.shared().performChanges {
                                urls.forEach { url in
                                    let request = PHAssetCreationRequest.forAsset()
                                    request.addResource(with: .photo, fileURL: url, options: nil)
                                }
                            } completionHandler: { success, error in
                                DispatchQueue.main.async { self.finishExport(success ? nil : error?.localizedDescription ?? "Could not save images to Photos.") }
                            }
                        }
                    } else {
                        let picker = UIDocumentPickerViewController(forExporting: urls, asCopy: true); picker.delegate = self
                        controller.present(picker, animated: true)
                    }
                }
            } catch { DispatchQueue.main.async { self.finishExport(error.localizedDescription) } }
        }
    }
    func chooseImageFile(result: PhotoResult) {
        guard imageFileResult == nil else { result.complete(path: nil, error: "An image picker is already open."); return }
        guard let controller else { result.complete(path: nil, error: "Cannot open Files."); return }
        imageFileResult = result
        let picker = UIDocumentPickerViewController(forOpeningContentTypes: [.image], asCopy: true)
        picker.delegate = self
        controller.present(picker, animated: true)
    }
    func documentPicker(_ controller: UIDocumentPickerViewController, didPickDocumentsAt urls: [URL]) {
        if let callback = imageFileResult {
            imageFileResult = nil
            guard let source = urls.first else { callback.complete(path: nil, error: nil); return }
            DispatchQueue.global(qos: .userInitiated).async {
                let access = source.startAccessingSecurityScopedResource()
                defer { if access { source.stopAccessingSecurityScopedResource() } }
                let name = "\(UUID().uuidString).image"
                let destination = self.root.appendingPathComponent(name)
                let temporary = self.root.appendingPathComponent("\(name).partial")
                do {
                    try FileManager.default.copyItem(at: source, to: temporary)
                    guard let image = CGImageSourceCreateWithURL(temporary as CFURL, nil), CGImageSourceGetCount(image) > 0 else { throw CocoaError(.fileReadCorruptFile) }
                    try FileManager.default.setAttributes([.protectionKey: FileProtectionType.complete], ofItemAtPath: temporary.path)
                    try FileManager.default.moveItem(at: temporary, to: destination)
                    DispatchQueue.main.async { callback.complete(path: name, error: nil) }
                } catch {
                    try? FileManager.default.removeItem(at: temporary)
                    DispatchQueue.main.async { callback.complete(path: nil, error: "Could not open the selected image.") }
                }
            }
            return
        }
        if let callback = backupImportResult {
            backupImportResult = nil
            guard let source = urls.first else { callback.complete(path: nil, error: "No file selected."); return }
            let name = doNewDriveArchive()
            let access = source.startAccessingSecurityScopedResource(); defer { if access { source.stopAccessingSecurityScopedResource() } }
            do {
                let size = try source.resourceValues(forKeys: [.fileSizeKey]).fileSize ?? 0
                guard size > 0 && size <= 256*1024*1024 else { throw CocoaError(.fileReadTooLarge) }
                try FileManager.default.copyItem(at: source, to: archiveURL(name))
                callback.complete(path: name, error: nil)
            } catch { removeDriveArchive(path: name); callback.complete(path: nil, error: "Could not open this backup file.") }
        } else { finishExport(nil) }
    }
    func documentPickerWasCancelled(_ controller: UIDocumentPickerViewController) {
        if let callback = imageFileResult { imageFileResult = nil; callback.complete(path: nil, error: nil); return }
        if let callback = backupImportResult { backupImportResult = nil; callback.complete(path: nil, error: nil) }
        else { finishExport("Export cancelled. Your original remains private.") }
    }
    private func finishExport(_ error: String?) { let callback = operationResult; operationResult = nil; callback?.complete(error: error) }
}

private extension Data {
    func kotlinBytes() -> KotlinByteArray {
        let bytes = KotlinByteArray(size: Int32(count))
        for (index, value) in enumerated() { bytes.set(index: Int32(index), value: Int8(bitPattern: value)) }
        return bytes
    }
}


/// AVFoundation stays inside the app; capture bytes go directly to the protected library.
private final class ScannerCameraView: UIView, AVCapturePhotoCaptureDelegate, AVCaptureVideoDataOutputSampleBufferDelegate {
    override class var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
    private var preview: AVCaptureVideoPreviewLayer { layer as! AVCaptureVideoPreviewLayer }
    private let session = AVCaptureSession()
    private let output = AVCapturePhotoOutput()
    private let videoOutput = AVCaptureVideoDataOutput()
    private let analysisQueue = DispatchQueue(label: "scanner.camera.analysis")
    private var frameObserver: CameraFrameResult?
    private var analysisAspect: CGFloat = 0.75
    private var lastAnalysis = CFAbsoluteTimeGetCurrent()
    func setFrameObserver(_ observer: CameraFrameResult?) { analysisQueue.async { self.frameObserver = observer } }
    private let queue = DispatchQueue(label: "scanner.camera.session")
    private let captureContext = CIContext(options: [.cacheIntermediates: false])
    private var capturedAspect: CGFloat = 0.75
    private var configured = false
    private(set) var flashModes = ["Off"]
    private var completion: ((Result<Data, Error>) -> Void)?
    private let status: (String?) -> Void
    private var observers = [NSObjectProtocol]()
    init(status: @escaping (String?) -> Void) {
        self.status = status
        super.init(frame: .zero)
        preview.session = session
        preview.videoGravity = .resizeAspectFill
        backgroundColor = .black
        let center = NotificationCenter.default
        observers.append(center.addObserver(forName: UIApplication.didEnterBackgroundNotification, object: nil, queue: .main) { [weak self] _ in self?.stop() })
        observers.append(center.addObserver(forName: UIApplication.willEnterForegroundNotification, object: nil, queue: .main) { [weak self] _ in
            guard let self, self.window != nil else { return }; self.start()
        })
        observers.append(center.addObserver(forName: .AVCaptureSessionWasInterrupted, object: session, queue: .main) { [weak self] _ in self?.status("Camera interrupted. Return to the scanner to try again, or choose a gallery photo.") })
        observers.append(center.addObserver(forName: .AVCaptureSessionInterruptionEnded, object: session, queue: .main) { [weak self] _ in
            guard let self, self.window != nil else { return }; self.start()
        })
        observers.append(center.addObserver(forName: .AVCaptureSessionRuntimeError, object: session, queue: .main) { [weak self] _ in self?.status("Camera unavailable. Reopen the scanner, or choose a gallery photo.") })
    }
    required init?(coder: NSCoder) { fatalError("init(coder:) has not been implemented") }
    deinit { observers.forEach(NotificationCenter.default.removeObserver) }
    override func didMoveToWindow() {
        super.didMoveToWindow()
        if window == nil { stop() } else { start() }
    }
    override func layoutSubviews() {
        super.layoutSubviews()
        let rotation = orientation()
        if let connection = preview.connection, connection.isVideoOrientationSupported { connection.videoOrientation = rotation }
        let aspect = bounds.height > 0 ? bounds.width / bounds.height : 0.75
        queue.async { [self] in
            if let connection = videoOutput.connection(with: .video), connection.isVideoOrientationSupported { connection.videoOrientation = rotation }
            analysisQueue.async { self.analysisAspect = aspect }
        }
    }
    private func orientation() -> AVCaptureVideoOrientation {
        switch window?.windowScene?.interfaceOrientation {
        case .landscapeLeft: return .landscapeLeft
        case .landscapeRight: return .landscapeRight
        case .portraitUpsideDown: return .portraitUpsideDown
        default: return .portrait
        }
    }
    private func start() {
        switch AVCaptureDevice.authorizationStatus(for: .video) {
        case .notDetermined:
            AVCaptureDevice.requestAccess(for: .video) { [weak self] _ in DispatchQueue.main.async {
                guard let self, self.window != nil else { return }; self.start()
            } }
            return
        case .authorized: break
        default: status("Camera access is off. Enable it in device Settings, or choose a gallery photo below."); return
        }
        status("Starting camera…")
        queue.async { [weak self] in
            guard let self else { return }
            do {
                if !self.configured {
                    guard let device = AVCaptureDevice.default(.builtInWideAngleCamera, for: .video, position: .back) ?? AVCaptureDevice.default(for: .video) else {
                        throw NSError(domain: "ScannerCamera", code: 1, userInfo: [NSLocalizedDescriptionKey: "No camera is available. Choose a gallery photo below."])
                    }
                    let input = try AVCaptureDeviceInput(device: device)
                    self.session.beginConfiguration()
                    self.session.sessionPreset = .photo
                    guard self.session.canAddInput(input), self.session.canAddOutput(self.output) else {
                        self.session.commitConfiguration()
                        throw NSError(domain: "ScannerCamera", code: 2, userInfo: [NSLocalizedDescriptionKey: "Camera setup failed. Choose a gallery photo below."])
                    }
                    self.session.addInput(input); self.session.addOutput(self.output)
                    self.videoOutput.alwaysDiscardsLateVideoFrames = true
                    self.videoOutput.videoSettings = [kCVPixelBufferPixelFormatTypeKey as String: kCVPixelFormatType_32BGRA]
                    if self.session.canAddOutput(self.videoOutput) {
                        self.session.addOutput(self.videoOutput)
                        self.videoOutput.setSampleBufferDelegate(self, queue: self.analysisQueue)
                    }
                    self.session.commitConfiguration(); self.configured = true
                }
                if !self.session.isRunning { self.session.startRunning() }
                let modes = self.output.supportedFlashModes
                DispatchQueue.main.async {
                    self.flashModes = ["Off"] + (modes.contains(.on) ? ["On"] : []) + (modes.contains(.auto) ? ["Auto"] : [])
                    self.setNeedsLayout(); self.status(nil)
                }
            } catch { DispatchQueue.main.async { self.status(error.localizedDescription) } }
        }
    }
    func stop() { queue.async { [self] in if session.isRunning { session.stopRunning() } } }
    func capture(flash: String, completion: @escaping (Result<Data, Error>) -> Void) {
        guard self.completion == nil else { return }
        self.completion = completion
        let rotation = orientation()
        // Freeze the visible sensor rectangle at shutter time, before rotation/layout can change.
        capturedAspect = bounds.height > 0 ? bounds.width / bounds.height : 0.75
        queue.async { [self] in
            guard session.isRunning, configured else {
                finish(.failure(NSError(domain: "ScannerCamera", code: 3, userInfo: [NSLocalizedDescriptionKey: "Wait for the camera to become ready."])))
                return
            }
            if let connection = output.connection(with: .video), connection.isVideoOrientationSupported { connection.videoOrientation = rotation }
            let settings = AVCapturePhotoSettings()
            let requested: AVCaptureDevice.FlashMode = flash == "On" ? .on : flash == "Auto" ? .auto : .off
            settings.flashMode = output.supportedFlashModes.contains(requested) ? requested : .off
            output.capturePhoto(with: settings, delegate: self)
        }
    }
    func photoOutput(_ output: AVCapturePhotoOutput, didFinishProcessingPhoto photo: AVCapturePhoto, error: Error?) {
        if let error { finish(.failure(error)) }
        else if let data = photo.fileDataRepresentation(), let image = CIImage(data:data,options:[.applyOrientationProperty:true]) {
            // EXIF is applied before cropping, so portrait and landscape use preview coordinates.
            let rect = Self.visibleRect(image.extent,aspect:capturedAspect)
            guard let cropped = captureContext.createCGImage(image,from:rect), let jpeg = UIImage(cgImage:cropped).jpegData(compressionQuality:0.95) else { finish(.failure(CocoaError(.fileWriteUnknown))); return }
            finish(.success(jpeg))
        }
        else { finish(.failure(CocoaError(.fileReadCorruptFile))) }
    }
    private static func visibleRect(_ extent: CGRect, aspect: CGFloat) -> CGRect {
        let width = min(extent.width,extent.height*aspect)
        let height = min(extent.height,extent.width/aspect)
        return CGRect(x:extent.midX-width/2,y:extent.midY-height/2,width:width,height:height)
    }
    func captureOutput(_ output: AVCaptureOutput, didOutput sampleBuffer: CMSampleBuffer, from connection: AVCaptureConnection) {
        guard let observer = frameObserver, CFAbsoluteTimeGetCurrent()-lastAnalysis >= 0.3,
              let buffer = CMSampleBufferGetImageBuffer(sampleBuffer) else { return }
        lastAnalysis = CFAbsoluteTimeGetCurrent()
        var image = CIImage(cvPixelBuffer:buffer)
        image = image.cropped(to: Self.visibleRect(image.extent,aspect:analysisAspect))
        image = image.transformed(by:CGAffineTransform(translationX:-image.extent.minX,y:-image.extent.minY))
        let scale = min(1,640/max(image.extent.width,image.extent.height))
        image = image.transformed(by:CGAffineTransform(scaleX:scale,y:scale))
        let request = VNDetectRectanglesRequest()
        request.minimumConfidence = 0.8; request.minimumSize = 0.25
        request.minimumAspectRatio = 0.35; request.maximumObservations = 4
        try? VNImageRequestHandler(ciImage:image,options:[:]).perform([request])
        let best = request.results?.max { $0.boundingBox.width*$0.boundingBox.height < $1.boundingBox.width*$1.boundingBox.height }
        let points = best.map { [$0.topLeft,$0.topRight,$0.bottomRight,$0.bottomLeft].map { EditPoint(x:Float($0.x),y:Float(1-$0.y)) } }
        let json = points.flatMap { try? JSONEncoder().encode($0) }.flatMap { String(data:$0,encoding:.utf8) }
        DispatchQueue.main.async { observer.frame(corners:json) }
    }
    private func finish(_ result: Result<Data, Error>) {
        DispatchQueue.main.async { [self] in let callback = completion; completion = nil; callback?(result) }
    }
}

private extension KotlinByteArray {
    func nativeData() -> Data {
        var data = Data(count: Int(size))
        data.withUnsafeMutableBytes { raw in
            let buffer = raw.bindMemory(to: UInt8.self)
            for index in 0..<Int(size) { buffer[index] = UInt8(bitPattern: get(index: Int32(index))) }
        }
        return data
    }
}

private extension Array {
    var onlyElement: Element? { count == 1 ? first : nil }
}
