package com.jdcr.jdcrcamerabase

import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.SystemClock
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import com.jdcr.jdcrcamerabase.util.*
import kotlinx.coroutines.flow.MutableSharedFlow

/** 每次绑定使用当次的画幅与节流配置，方向和镜头按帧读取。 */
internal class CameraFrameAnalyzer(
    private val intervalMs: Long,
    private val ratio: Float?,
    private val centerCrop: Boolean,
    private val rotation: () -> JdcrCameraUIRotation,
    private val mirror: () -> Boolean,
    private val output: MutableSharedFlow<Bitmap>,
) : ImageAnalysis.Analyzer {
    private var lastMs: Long? = null

    override fun analyze(image: ImageProxy) {
        try {
            val now = SystemClock.elapsedRealtime()
            lastMs?.let { if (now - it <= intervalMs) return }
            lastMs = now
            val angle = rotation()
            val target = analysisRatio(ratio, centerCrop, angle.value.toInt())
            val bitmap = applyUiRotation(image.toJdcrBitmap(target, mirror()), angle)
            if (angle != rotation() || !output.tryEmit(bitmap)) bitmap.recycle()
        } catch (error: Exception) {
            JdcrCameraLog.e("分析帧转换失败", error)
        } finally {
            image.close()
        }
    }

    private fun applyUiRotation(bitmap: Bitmap, rotation: JdcrCameraUIRotation): Bitmap {
        if (rotation != JdcrCameraUIRotation.DEGREES_0) {
            val matrix = Matrix().apply {
                postRotate(rotation.value, bitmap.width / 2f, bitmap.height / 2f)
            }
            val rotated =
                Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
            if (rotated != bitmap) {
                bitmap.recycle()
            }
            return rotated
        }
        return bitmap
    }
}
