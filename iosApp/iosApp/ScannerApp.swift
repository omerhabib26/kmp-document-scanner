import SwiftUI
import GoogleSignIn
import ScannerShared

@main
struct ScannerApp: App {
    var body: some Scene { WindowGroup { ScannerRoot().ignoresSafeArea().onOpenURL { GIDSignIn.sharedInstance.handle($0) } } }
}

struct ScannerRoot: UIViewControllerRepresentable {
    func makeCoordinator() -> ScannerNativeHost { ScannerNativeHost() }
    func makeUIViewController(context: Context) -> UIViewController {
        let controller = MainViewControllerKt.MainViewController(host: context.coordinator)
        context.coordinator.controller = controller
        return controller
    }
    func updateUIViewController(_ uiViewController: UIViewController, context: Context) {}
}
