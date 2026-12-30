import SwiftUI
import UniformTypeIdentifiers
import WalletDesign

#if os(iOS)
  import AVFoundation
#endif

/// Reads an account code from a picture, and on a phone from the camera.
struct ScanButtons: View {
  let title: String
  let detail: String
  let found: (String) -> Void
  @State private var isChoosing = false
  @State private var isScanning = false
  @State private var failed = false

  var body: some View {
    VStack(alignment: .leading, spacing: 8) {
      // Side by side only when no title has to break into two lines.
      ViewThatFits(in: .horizontal) {
        HStack(spacing: 10) { buttons(fill: false) }
        VStack(spacing: 10) { buttons(fill: true) }
      }
      if failed { Notice(t("This picture has no QR code the wallet can read."), tone: .danger) }
    }
    .fileImporter(isPresented: $isChoosing, allowedContentTypes: [.png, .jpeg, .webP]) { result in
      failed = true
      guard let url = try? result.get(), url.startAccessingSecurityScopedResource() else { return }
      defer { url.stopAccessingSecurityScopedResource() }
      if let data = try? Data(contentsOf: url), let text = QRCode.read(data) {
        failed = false
        found(text)
      }
    }
    #if os(iOS)
      .sheet(isPresented: $isScanning) {
        ScannerSheet(title: title, detail: detail) { text in
          isScanning = false
          failed = false
          found(text)
        }
      }
    #endif
  }

  @ViewBuilder private func buttons(fill: Bool) -> some View {
    #if os(iOS)
      Button(title) { isScanning = true }.buttonStyle(SecondaryButtonStyle(fills: fill))
    #endif
    Button(t("Upload QR image")) { isChoosing = true }
      .buttonStyle(SecondaryButtonStyle(fills: fill))
  }
}

#if os(iOS)
  private struct ScannerSheet: View {
    let title: String
    let detail: String
    let found: (String) -> Void
    @Environment(\.dismiss) private var dismiss
    @State private var isDenied = false

    var body: some View {
      VStack(alignment: .leading, spacing: 18) {
        SectionTitle(title, detail: detail)
        if isDenied {
          Notice(t("Allow the camera for this app in the system settings, or choose a picture of the code."), tone: .danger)
        } else {
          CameraView(found: found)
            .clipShape(RoundedRectangle(cornerRadius: WalletRadius.panel, style: .continuous))
            .accessibilityLabel(t("Camera preview"))
        }
        Button(t("Stop scan")) { dismiss() }.buttonStyle(SecondaryButtonStyle(fills: true))
      }
      .padding(24)
      .background { Rectangle().fill(WalletColor.surface).ignoresSafeArea() }
      .task { isDenied = !(await AVCaptureDevice.requestAccess(for: .video)) }
    }
  }

  private struct CameraView: UIViewRepresentable {
    let found: (String) -> Void

    func makeCoordinator() -> Coordinator { Coordinator(found: found) }

    func makeUIView(context: Context) -> PreviewView {
      let view = PreviewView()
      view.preview.session = context.coordinator.session
      view.preview.videoGravity = .resizeAspectFill
      context.coordinator.start()
      return view
    }

    func updateUIView(_ view: PreviewView, context: Context) {}

    static func dismantleUIView(_ view: PreviewView, coordinator: Coordinator) { coordinator.stop() }

    final class PreviewView: UIView {
      override static var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
      // The layer class above makes this cast safe.
      var preview: AVCaptureVideoPreviewLayer { unsafeDowncast(layer, to: AVCaptureVideoPreviewLayer.self) }
    }

    final class Coordinator: NSObject, AVCaptureMetadataOutputObjectsDelegate, @unchecked Sendable {
      let session = AVCaptureSession()
      private let found: (String) -> Void
      private let queue = DispatchQueue(label: "qr-camera")
      private var isDone = false

      init(found: @escaping (String) -> Void) { self.found = found }

      func start() {
        queue.async { [self] in
          guard let camera = AVCaptureDevice.default(for: .video),
            let input = try? AVCaptureDeviceInput(device: camera), session.canAddInput(input)
          else { return }
          session.addInput(input)
          let output = AVCaptureMetadataOutput()
          guard session.canAddOutput(output) else { return }
          session.addOutput(output)
          output.setMetadataObjectsDelegate(self, queue: .main)
          output.metadataObjectTypes = [.qr]
          session.startRunning()
        }
      }

      func stop() { queue.async { [self] in session.stopRunning() } }

      func metadataOutput(
        _ output: AVCaptureMetadataOutput, didOutput objects: [AVMetadataObject],
        from connection: AVCaptureConnection
      ) {
        guard !isDone, let code = objects.first as? AVMetadataMachineReadableCodeObject,
          let text = code.stringValue
        else { return }
        isDone = true
        found(text)
      }
    }
  }
#endif
