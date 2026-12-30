package com.demo.singletest

import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.NotFoundException
import com.google.zxing.qrcode.QRCodeWriter
import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer

class WifiShareQrTest {
    private val raw = """{"account":"null","ssid":"车机热点","password":"a1b2c3*^D9","ipAddress":"10.87.62.165","port":31001,"transFilesSize":123,"wifiTransferPictures":"true"}"""

    @Test
    fun decodesExactQrTextWithPaddedRows() {
        verifyFrame(pixelStride = 1)
    }

    @Test
    fun decodesExactQrTextWithPixelStride() {
        verifyFrame(pixelStride = 2)
    }

    @Test(expected = NotFoundException::class)
    fun rejectsFrameWithoutQrCode() {
        QrFrameDecoder().decode(ByteBuffer.wrap(ByteArray(64 * 64) { 0xff.toByte() }), 64, 64, 64, 1)
    }

    private fun verifyFrame(pixelStride: Int) {
        val size = 400
        val matrix = QRCodeWriter().encode(raw, BarcodeFormat.QR_CODE, size, size,
            mapOf(EncodeHintType.CHARACTER_SET to "UTF-8"))
        val rowStride = size * pixelStride + 7
        val offset = 5
        val bytes = ByteArray(offset + rowStride * size) { 0xff.toByte() }
        for (y in 0 until size) {
            for (x in 0 until size) {
                bytes[offset + y * rowStride + x * pixelStride] = if (matrix[x, y]) 0 else 0xff.toByte()
            }
        }
        val buffer = ByteBuffer.wrap(bytes).apply { position(offset) }
        assertEquals(raw, QrFrameDecoder().decode(buffer, size, size, rowStride, pixelStride))
    }
}
