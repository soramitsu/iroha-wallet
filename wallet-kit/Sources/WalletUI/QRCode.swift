import CoreImage.CIFilterBuiltins
import SwiftUI
import UniformTypeIdentifiers
import WalletCore
import WalletDesign

enum QRCode {
  static func image(_ text: String, side: CGFloat = 1024) -> CGImage? {
    let filter = CIFilter.qrCodeGenerator()
    filter.message = Data(text.utf8)
    filter.correctionLevel = "M"
    guard let code = filter.outputImage else { return nil }
    // The quiet zone is part of the picture, so it stays when the code is shared.
    let zone = code.extent.insetBy(dx: -3, dy: -3)
    let scale = (side / zone.width).rounded(.down)
    let picture = code.composited(over: CIImage(color: .white).cropped(to: zone))
      .samplingNearest()
      .transformed(by: CGAffineTransform(scaleX: scale, y: scale))
    return CIContext().createCGImage(picture, from: picture.extent)
  }

  static func png(_ text: String) -> Data? {
    guard let image = image(text) else { return nil }
    let data = NSMutableData()
    guard
      let destination = CGImageDestinationCreateWithData(
        data, UTType.png.identifier as CFString, 1, nil
      )
    else { return nil }
    CGImageDestinationAddImage(destination, image, nil)
    return CGImageDestinationFinalize(destination) ? data as Data : nil
  }

  /// The text of the one code in a picture.
  static func read(_ data: Data) -> String? {
    guard data.count <= 8 << 20, let image = CIImage(data: data) else { return nil }
    let detector = CIDetector(
      ofType: CIDetectorTypeQRCode, context: nil, options: [CIDetectorAccuracy: CIDetectorAccuracyHigh]
    )
    let codes = detector?.features(in: image).compactMap { ($0 as? CIQRCodeFeature)?.messageString }
    return codes?.count == 1 ? codes?.first : nil
  }
}

struct QRCodeView: View {
  let text: String

  var body: some View {
    if let image = QRCode.image(text) {
      Image(decorative: image, scale: 1)
        .resizable()
        .interpolation(.none)
        .aspectRatio(1, contentMode: .fit)
        .background(WalletColor.qrSurface)
        .clipShape(RoundedRectangle(cornerRadius: 16, style: .continuous))
        .accessibilityElement()
        .accessibilityLabel(t("Wallet address QR code"))
        .accessibilityAddTraits(.isImage)
    }
  }
}

struct DataFile: FileDocument {
  static let readableContentTypes = [UTType.data]
  static let writableContentTypes = [UTType.data, .png, .json]
  let data: Data

  init(_ data: Data) { self.data = data }
  init(configuration: ReadConfiguration) throws {
    data = configuration.file.regularFileContents ?? Data()
  }

  func fileWrapper(configuration: WriteConfiguration) throws -> FileWrapper {
    FileWrapper(regularFileWithContents: data)
  }
}
