package com.jdcr.jdcrqrcode

import android.graphics.Bitmap
import com.google.zxing.BinaryBitmap
import com.google.zxing.MultiFormatReader
import com.google.zxing.NotFoundException
import com.google.zxing.RGBLuminanceSource
import com.google.zxing.common.HybridBinarizer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

class JdcrQRCodeHelper {

    /** Decodes ARGB pixels on the calling thread without logging the payload. */
    fun scan(width: Int, height: Int, pixels: IntArray): Result<String> {
        require(width > 0 && height > 0 && width.toLong() * height <= pixels.size)
        val source = RGBLuminanceSource(width, height, pixels)
        return try {
            Result.success(MultiFormatReader().decode(BinaryBitmap(HybridBinarizer(source))).text)
        } catch (error: com.google.zxing.ReaderException) {
            Result.failure(error)
        }
    }

    suspend fun scan(bitmap: Bitmap): Result<String> {
        return withContext(Dispatchers.Default) {
            try {
                val width = bitmap.width
                val height = bitmap.height
                val pixels = IntArray(width * height)
                bitmap.getPixels(pixels, 0, width, 0, 0, width, height)

                val result = scan(width, height, pixels).getOrThrow()
                JdcrQRCodeLog.i("二维码识别成功")
                Result.success(result)
            } catch (e: NotFoundException) {
                JdcrQRCodeLog.w("未发现二维码")
                Result.failure(e)
            } catch (e: Exception) {
                JdcrQRCodeLog.e("扫描发生错误", e)
                Result.failure(e)
            }
        }
    }

}