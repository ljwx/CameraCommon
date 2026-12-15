@file:OptIn(kotlinx.cinterop.ExperimentalForeignApi::class, kotlinx.cinterop.BetaInteropApi::class)
package com.jdcr.jdcrcamerabase

import com.jdcr.jdcrcamerabase.state.JdcrCameraState
import kotlinx.coroutines.flow.*
import platform.AVFoundation.*
import platform.CoreImage.*
import platform.Foundation.*
import platform.darwin.NSObject
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** 宿主申请权限。所有会话操作由同一串行队列执行，预览图层在主线程布局。 */
class IosCamera {
    private val session = AVCaptureSession()
    private val photos = AVCapturePhotoOutput()
    private val captureLock = Mutex()
    private var pending: PhotoRequest? = null
    private var input: AVCaptureDeviceInput? = null
    private val state = MutableStateFlow<JdcrCameraState>(JdcrCameraState.IDLE)
    val states = state.asStateFlow()
    val preview = AVCaptureVideoPreviewLayer(session = session)

    fun start(back: Boolean = true) {
        check(AVCaptureDevice.authorizationStatusForMediaType(AVMediaTypeVideo) == AVAuthorizationStatusAuthorized)
        val desired = if (back) AVCaptureDevicePositionBack else AVCaptureDevicePositionFront
        if (input?.device?.position != desired) {
            val camera = AVCaptureDevice.devicesWithMediaType(AVMediaTypeVideo)
                .filterIsInstance<AVCaptureDevice>().first { it.position == desired }
            val next = requireNotNull(AVCaptureDeviceInput.deviceInputWithDevice(camera, null))
            val previous = input
            session.beginConfiguration()
            try {
                previous?.let { session.removeInput(it) }
                if (!session.canAddInput(next)) {
                    previous?.let { session.addInput(it) }
                    error("镜头不可用")
                }
                session.addInput(next)
                if (photos !in session.outputs && session.canAddOutput(photos)) session.addOutput(photos)
                input = next
            } finally { session.commitConfiguration() }
        }
        if (!session.running) {
            state.value = JdcrCameraState.Opening
            session.startRunning()
        }
        state.value = if (session.running) JdcrCameraState.Opened
            else JdcrCameraState.Error(com.jdcr.jdcrcamerabase.state.JdcrCameraStateError.Unknown())
    }

    /** 同一会话的拍摄串行执行。返回系统编码的照片，是否落盘由宿主决定。 */
    suspend fun capture(): NSData = captureLock.withLock {
        check(session.running && photos in session.outputs) { "当前相机不可拍照" }
        val request = PhotoRequest()
        pending = request
        try {
            photos.capturePhotoWithSettings(AVCapturePhotoSettings.photoSettings(), request)
            request.result.await()
        } finally {
            pending = null
        }
    }

    fun close() {
        pending?.result?.cancel()
        state.value = JdcrCameraState.Closing
        if (session.running) session.stopRunning()
        input?.let { session.removeInput(it) }
        input = null
        state.value = JdcrCameraState.Closed
    }
}

fun scanQrCodes(image: CIImage): List<String> {
    val detector = checkNotNull(CIDetector.detectorOfType(CIDetectorTypeQRCode, null, null))
    return detector.featuresInImage(image).filterIsInstance<CIQRCodeFeature>().mapNotNull { it.messageString }
}

private class PhotoRequest : NSObject(), AVCapturePhotoCaptureDelegateProtocol {
    val result = CompletableDeferred<NSData>()

    override fun captureOutput(output: AVCapturePhotoOutput, didFinishProcessingPhoto: AVCapturePhoto, error: NSError?) {
        val bytes = didFinishProcessingPhoto.fileDataRepresentation()
        if (error == null && bytes != null) result.complete(bytes)
        else result.completeExceptionally(IllegalStateException(error?.localizedDescription ?: "未收到照片"))
    }

    override fun captureOutput(output: AVCapturePhotoOutput, didFinishCaptureForResolvedSettings: AVCaptureResolvedPhotoSettings, error: NSError?) {
        if (!result.isCompleted) result.completeExceptionally(IllegalStateException(error?.localizedDescription ?: "拍照已结束"))
    }
}
