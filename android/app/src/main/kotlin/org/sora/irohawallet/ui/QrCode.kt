package org.sora.irohawallet.ui

import android.graphics.Bitmap
import android.graphics.Color
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.google.zxing.BinaryBitmap
import com.google.zxing.DecodeHintType
import com.google.zxing.EncodeHintType
import com.google.zxing.LuminanceSource
import com.google.zxing.ReaderException
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.encoder.ByteMatrix
import com.google.zxing.qrcode.encoder.Encoder
import org.sora.irohawallet.design.generated.WalletColor

/** The dark squares of a QR code at error correction M, without its quiet zone. */
fun qrMatrix(text: String): ByteMatrix =
    Encoder.encode(text, ErrorCorrectionLevel.M, mapOf(EncodeHintType.CHARACTER_SET to "UTF-8")).matrix

/** The text of the QR code in an image, or null when there is none. */
fun readQr(source: LuminanceSource): String? = try {
    QRCodeReader().decode(BinaryBitmap(HybridBinarizer(source)), mapOf(DecodeHintType.TRY_HARDER to true)).text
} catch (_: ReaderException) {
    null
}

/** Black on white in both themes, with the four-square quiet zone that scanners need. */
@Composable
fun QrCode(text: String, description: String, modifier: Modifier = Modifier) {
    val matrix = remember(text) { qrMatrix(text) }
    Canvas(
        modifier
            .aspectRatio(1f)
            .clip(RoundedCornerShape(18.dp))
            .background(WalletColor.qrSurface.color)
            .semantics { contentDescription = description },
    ) {
        val cell = size.width / (matrix.width + 2 * QUIET_ZONE)
        for (y in 0 until matrix.height) {
            for (x in 0 until matrix.width) {
                if (matrix[x, y].toInt() == 1) {
                    drawRect(
                        androidx.compose.ui.graphics.Color.Black,
                        Offset((x + QUIET_ZONE) * cell, (y + QUIET_ZONE) * cell),
                        // A hair wider, so no light line shows between squares.
                        Size(cell + 0.4f, cell + 0.4f),
                    )
                }
            }
        }
    }
}

/** The same code as a picture, for sharing. */
fun qrBitmap(text: String, cell: Int = 16): Bitmap {
    val matrix = qrMatrix(text)
    val side = (matrix.width + 2 * QUIET_ZONE) * cell
    val pixels = IntArray(side * side) { at ->
        val x = at % side / cell - QUIET_ZONE
        val y = at / side / cell - QUIET_ZONE
        val isDark = x in 0 until matrix.width && y in 0 until matrix.height && matrix[x, y].toInt() == 1
        if (isDark) Color.BLACK else Color.WHITE
    }
    return Bitmap.createBitmap(pixels, side, side, Bitmap.Config.ARGB_8888)
}

private const val QUIET_ZONE = 4
