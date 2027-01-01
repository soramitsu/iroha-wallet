import AVFoundation
import SwiftUI
import UniformTypeIdentifiers
import WalletDesign

/// Reads a code from a picture or the camera.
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
    .sheet(isPresented: $isScanning) {
      ScannerSheet(title: title, detail: detail) { text in
        isScanning = false
        failed = false
        found(text)
      }
    }
  }

  @ViewBuilder private func buttons(fill: Bool) -> some View {
    Button(title) { isScanning = true }.buttonStyle(SecondaryButtonStyle(fills: fill))
    Button(t("Upload QR image")) { isChoosing = true }
      .buttonStyle(SecondaryButtonStyle(fills: fill))
  }
}

private struct ScannerSheet: View {
  let title: String
  let detail: String
  let found: (String) -> Void
  @Environment(\.dismiss) private var dismiss
  @State private var problem: String?

  var body: some View {
    VStack(alignment: .leading, spacing: 18) {
      SectionTitle(title, detail: detail)
      if let problem {
        Notice(problem, tone: .danger)
      } else {
        CameraView(found: found)
          .clipShape(RoundedRectangle(cornerRadius: WalletRadius.panel, style: .continuous))
          .accessibilityLabel(t("Camera preview"))
      }
      Button(t("Stop scan")) { dismiss() }.buttonStyle(SecondaryButtonStyle(fills: true))
    }
    .padding(24)
    .background { Rectangle().fill(WalletColor.surface).ignoresSafeArea() }
    #if os(macOS)
      .frame(width: 480)
      .frame(minHeight: problem == nil ? 520 : nil)
    #endif
    .task {
      if AVCaptureDevice.default(for: .video) == nil {
        problem = t("Unable to start scanner.")
      } else if !(await AVCaptureDevice.requestAccess(for: .video)) {
        problem = t("Allow the camera for this app in the system settings, or choose a picture of the code.")
      }
    }
  }
}

private struct CameraView {
  let found: (String) -> Void

  func makeCoordinator() -> Coordinator { Coordinator(found: found) }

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
        guard output.availableMetadataObjectTypes.contains(.qr) else { return }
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

#if os(iOS)
  extension CameraView: UIViewRepresentable {
    final class PreviewView: UIView {
      override static var layerClass: AnyClass { AVCaptureVideoPreviewLayer.self }
      // The layer class above makes this cast safe.
      var preview: AVCaptureVideoPreviewLayer { unsafeDowncast(layer, to: AVCaptureVideoPreviewLayer.self) }
    }

    func makeUIView(context: Context) -> PreviewView {
      let view = PreviewView()
      view.preview.session = context.coordinator.session
      view.preview.videoGravity = .resizeAspectFill
      context.coordinator.start()
      return view
    }

    func updateUIView(_ view: PreviewView, context: Context) {}

    static func dismantleUIView(_ view: PreviewView, coordinator: Coordinator) { coordinator.stop() }
  }
#else
  extension CameraView: NSViewRepresentable {
    func makeNSView(context: Context) -> NSView {
      let preview = AVCaptureVideoPreviewLayer(session: context.coordinator.session)
      preview.videoGravity = .resizeAspectFill
      let view = NSView()
      view.layer = preview
      view.wantsLayer = true
      context.coordinator.start()
      return view
    }

    func updateNSView(_ view: NSView, context: Context) {}

    static func dismantleNSView(_ view: NSView, coordinator: Coordinator) { coordinator.stop() }
  }
#endif
