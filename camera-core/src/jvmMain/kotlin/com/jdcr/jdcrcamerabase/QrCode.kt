package com.jdcr.jdcrcamerabase

import com.google.zxing.*
import com.google.zxing.common.HybridBinarizer
import com.google.zxing.qrcode.QRCodeReader
import java.awt.image.BufferedImage

fun scanQrCodes(image: BufferedImage): List<String> {
    val pixels = image.getRGB(0, 0, image.width, image.height, null, 0, image.width)
    val bitmap = BinaryBitmap(HybridBinarizer(RGBLuminanceSource(image.width, image.height, pixels)))
    return try {
        listOf(QRCodeReader().decode(bitmap).text)
    } catch (_: ReaderException) {
        emptyList()
    }
}
