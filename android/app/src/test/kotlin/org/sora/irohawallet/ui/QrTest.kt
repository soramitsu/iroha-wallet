package org.sora.irohawallet.ui

import com.google.zxing.RGBLuminanceSource
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class QrTest {
    private fun picture(text: String, cell: Int): RGBLuminanceSource {
        val matrix = qrMatrix(text)
        val side = (matrix.width + 8) * cell
        val pixels = IntArray(side * side) { at ->
            val x = at % side / cell - 4
            val y = at / side / cell - 4
            val isDark = x in 0 until matrix.width && y in 0 until matrix.height && matrix[x, y].toInt() == 1
            if (isDark) 0xFF000000.toInt() else -1
        }
        return RGBLuminanceSource(side, side, pixels)
    }

    @Test
    fun `an account ID survives the camera, kana included`() {
        val accountId = "testQｹﾕRｽﾓaﾍdXﾖXBwﾈﾇiPgSrｾｳhﾖﾁhgﾅﾚvﾀｱｴ33ﾙﾆﾔｺsｾNy5dﾁ2ｳJｽwｺﾎpfｼdW7VF8WY"
        assertEquals(accountId, readQr(picture(accountId, 6)))
    }

    @Test
    fun `a picture without a code is no code`() {
        assertNull(readQr(RGBLuminanceSource(200, 200, IntArray(40_000) { -1 })))
    }
}
