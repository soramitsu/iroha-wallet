package org.sora.irohawallet.live

import com.google.zxing.RGBLuminanceSource
import org.hyperledger.iroha.sdk.json.Json
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.sora.irohawallet.ui.qrMatrix
import org.sora.irohawallet.ui.readQr

/** The QR pictures in iroha/fixtures/sdk/payment_qr_v1.json. Their content is tested in BridgeTest. */
class SharedPaymentCodeTest {
    private val rows = requireNotNull(javaClass.classLoader?.getResourceAsStream("payment_qr_v1.json"))
        .use { Answer.of(Json.parse(it.readBytes()), "fixture").rows("valid") }

    /** One line of hexadecimal for each row of squares, padded at its end. */
    private fun squares(row: Answer): List<String> = row.texts("modules").map { line ->
        line.map { it.digitToInt(16).toString(2).padStart(4, '0') }.joinToString("")
    }

    @Test
    fun `the pictures of the other SDKs can be read`() {
        assertTrue(rows.isNotEmpty())
        for (row in rows) {
            val squares = squares(row)
            val side = (squares.size + 8) * CELL
            val pixels = IntArray(side * side) { at ->
                if (squares.getOrNull(at / side / CELL - 4)?.getOrNull(at % side / CELL - 4) == '1') 0xFF000000.toInt() else -1
            }
            assertEquals(row.text("name"), row.text("digits"), readQr(RGBLuminanceSource(side, side, pixels)))
        }
    }

    @Test
    fun `this app draws them no larger`() {
        for (row in rows) assertTrue(row.text("name"), qrMatrix(row.text("digits")).width <= squares(row).size)
    }

    private companion object {
        const val CELL = 4
    }
}
