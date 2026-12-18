package com.jdcr.jdcrcamerabase

import android.net.Uri
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import com.jdcr.jdcrcamerabase.util.JdcrCameraLog

/** 成功后图像所有权交给调用方，后者使用完毕须关闭 ImageProxy。 */
internal fun imageCallback(result: (Result<ImageProxy>) -> Unit) =
    object : ImageCapture.OnImageCapturedCallback() {
        override fun onCaptureSuccess(image: ImageProxy) {
            super.onCaptureSuccess(image)
            JdcrCameraLog.d("拍照成功,结果:" + image.imageInfo + ",format:" + image.format)
            result(Result.success(image))
        }

        override fun onError(exception: ImageCaptureException) {
            super.onError(exception)
            JdcrCameraLog.e("拍照失败", exception)
            result(Result.failure(exception))
        }
    }

internal fun fileCallback(callback: (Result<Uri?>) -> Unit) =
    object : ImageCapture.OnImageSavedCallback {
        override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
            JdcrCameraLog.d("拍照成功,结果:" + outputFileResults.savedUri.toString())
            callback.invoke(Result.success(outputFileResults.savedUri))
        }

        override fun onError(exception: ImageCaptureException) {
            JdcrCameraLog.e("拍照失败", exception)
            callback.invoke(Result.failure(exception))
        }
    }
