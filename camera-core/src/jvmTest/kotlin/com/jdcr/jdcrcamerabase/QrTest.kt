package com.jdcr.jdcrcamerabase

import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.awt.image.BufferedImage
import kotlin.test.*

class QrTest {
    @Test fun roundTrip() {
        val image = BufferedImage(256, 256, BufferedImage.TYPE_INT_RGB)
        assertTrue(scanQrCodes(image).isEmpty())
        val code = QRCodeWriter().encode("jdcr-test", BarcodeFormat.QR_CODE, 256, 256)
        repeat(256) { y -> repeat(256) { x -> image.setRGB(x, y, if (code[x,y]) 0 else -1) } }
        assertEquals(listOf("jdcr-test"), scanQrCodes(image))
    }
}
