package com.jdcr.jdcrcameracommon

import android.content.Context
import androidx.compose.runtime.*
import androidx.compose.material3.*
import kotlinx.coroutines.*
import android.graphics.Bitmap
import android.graphics.Color
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.ui.platform.LocalContext
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.jdcr.jdcrcamerabase.config.*
import com.jdcr.jdcrcamerabase.util.*
import com.jdcr.jdcrcameragesture.JdcrGestureRecognizerHelper
import com.jdcr.jdcrcameragesture.exception.JdcrNoneHandException
import com.jdcr.jdcrqrcode.JdcrQRCodeHelper
import kotlinx.coroutines.flow.first

internal fun checks(context: Context) = geometryChecks() + recognitionChecks(context)

internal fun geometryChecks() = listOf(
    DemoCase("画面", "中心裁切与旋转", "横屏裁掉两侧，旋转后保持完整画幅") {
        val crop = cameraCrop(1920, 1080, 0, 1f)
        check(crop == CameraCrop(420, 0, 1080, 1080))
        check(cameraCrop(1920, 1080, 90, 9f / 16).width == 1920)
        check(runCatching { cameraCrop(1, 1, 0, -1f) }.isFailure)
        crop.toString()
    },
    DemoCase("画面", "启动预设隔离", "修改一个预设，不影响下一次读取") {
        val first = JdcrCameraStartConfig.Analysis
        first.analysisConfig.enable = false
        check(JdcrCameraStartConfig.Analysis.analysisConfig.enable)
        check(!JdcrCameraStartConfig.AnalysisNoPreview.previewConfig.enable)
        check(JdcrCameraStartConfig.Capture.captureConfig.enable)
        check(JdcrCameraStartConfig.QRCode.lensFacingBack && JdcrCameraStartConfig.Test.analysisConfig.enable)
        "5 种预设已检查"
    },
)

private fun recognitionChecks(context: Context) = listOf(
    DemoCase("识别", "二维码往返", "生成图片后解码，空白图应返回失败") {
        val helper = JdcrQRCodeHelper()
        val image = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        try {
            image.eraseColor(Color.WHITE)
            check(helper.scan(image).isFailure)
            val code = QRCodeWriter().encode("jdcr-camera-test", BarcodeFormat.QR_CODE, 256, 256)
            val pixels = IntArray(256 * 256) { if (code[it % 256, it / 256]) Color.BLACK else Color.WHITE }
            image.setPixels(pixels, 0, 256, 0, 0, 256, 256)
            check(helper.scan(image).getOrThrow() == "jdcr-camera-test")
            "二维码内容一致"
        } finally { image.recycle() }
    },
    DemoCase("识别", "手势模型与双模式", "静态和异步回调均应识别为空手势") {
        val options = JdcrGestureRecognizerHelper.Builder()
            .setModelAssetPath("mediapipe/model/gesture_recognizer.task")
            .setMaxHand(1).modelMatchScore(0.6f).build()
        val helper = JdcrGestureRecognizerHelper(context.applicationContext, options)
        val image = Bitmap.createBitmap(256, 256, Bitmap.Config.ARGB_8888)
        try {
            image.eraseColor(Color.WHITE)
            check(helper.recognizeBitmap(image).exceptionOrNull() is JdcrNoneHandException)
            coroutineScope {
                val response = async(start = CoroutineStart.UNDISPATCHED) { helper.getResultFlow().first() }
                helper.recognizeAsyncBitmap(image)
                check(response.await().exceptionOrNull() is JdcrNoneHandException)
            }
            "静态和异步完成，GPU = ${helper.isDelegateGPU()}"
        } finally { helper.close(); image.recycle() }
    }
)

@Composable
internal fun DeviceActions() {
    val context = LocalContext.current
    var message by remember { mutableStateOf("") }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {
        if (it) context.startActivity(android.content.Intent(context, CameraLab::class.java))
        else message = "未授权，未启动相机"
    }
    Button({ permission.launch(android.Manifest.permission.CAMERA) }) { Text("授权并进入镜头控制页") }
    Text(message)
}
