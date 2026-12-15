package com.jdcr.jdcrcamerabase

import android.content.Context
import android.graphics.Bitmap
import android.net.Uri
import android.os.Looper
import android.view.Surface
import android.view.ViewGroup
import androidx.camera.core.Camera
import androidx.camera.core.CameraSelector
import androidx.camera.core.CameraState
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.UseCase
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.core.content.ContextCompat
import androidx.core.view.doOnNextLayout
import androidx.lifecycle.LifecycleOwner
import com.jdcr.jdcrcamerabase.config.JdcrCameraStartConfig
import com.jdcr.jdcrcamerabase.config.snapshot
import com.jdcr.jdcrcamerabase.exception.JdcrCameraException
import com.jdcr.jdcrcamerabase.state.JdcrCameraOperation
import com.jdcr.jdcrcamerabase.state.JdcrCameraState
import com.jdcr.jdcrcamerabase.state.JdcrCameraStateError
import com.jdcr.jdcrcamerabase.util.JdcrCameraLog
import com.jdcr.jdcrcamerabase.util.JdcrCameraUIRotation
import com.jdcr.jdcrcamerabase.util.JdcrCameraUtils
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.withContext
import kotlinx.coroutines.selects.select
import java.util.concurrent.Executors

class JdcrCameraHelper(
    private val context: Context,
    private val lifecycleOwner: LifecycleOwner,
    private val displayView: JdcrCustomPreviewView,
) {

    val coroutineExceptionHandler = CoroutineExceptionHandler { _, e ->
        e.printStackTrace()
        JdcrCameraLog.e("JdcrCameraHelper协程收到异常", e)
    }
    private val initialized = kotlinx.coroutines.CompletableDeferred<Result<ProcessCameraProvider>>()
    private var destroyed = false
    private var cameraProvider: ProcessCameraProvider? = null
    private val cameraStateObserver = androidx.lifecycle.Observer<CameraState> { state ->
        updateState(state.toSessionState())
    }

    private var config = JdcrCameraStartConfig.Capture
    private var camera: Camera? = null
    private var preview: Preview? = null
    private var capture: ImageCapture? = null
    private var imageAnalysis: ImageAnalysis? = null

    @Volatile
    private var currentLensFacingBack = true
    private var boundUseCases: List<UseCase> = emptyList()
    private var diagnostics: PreviewDiagnostics? = null

    @Volatile
    private var uiRotationDegrees: JdcrCameraUIRotation = JdcrCameraUIRotation.DEGREES_0 //ui旋转角度

    @Volatile
    private var requestedUiRotationDegrees: JdcrCameraUIRotation = JdcrCameraUIRotation.DEGREES_0

    private val cameraExecutor = Executors.newSingleThreadExecutor()

    private val stateFlow = MutableStateFlow<JdcrCameraState>(JdcrCameraState.IDLE)
    private val analysisImageFlow = MutableSharedFlow<Bitmap>(
        extraBufferCapacity = 1,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )

    private var lastOperation: JdcrCameraOperation = JdcrCameraOperation.Close

    init {
        val app = context.applicationContext
        try {
            val future = ProcessCameraProvider.getInstance(app)
            future.addListener({
                if (!destroyed) {
                    val result = runCatching { future.get() }
                    cameraProvider = result.getOrNull()
                    initialized.complete(result)
                }
            }, ContextCompat.getMainExecutor(app))
        } catch (error: Exception) {
            initialized.complete(Result.failure(error))
        }
    }

    private inline fun <T> runMain(crossinline block: () -> T): T {
        return if (Looper.myLooper() == Looper.getMainLooper()) {
            block()
        } else {
            runBlocking(Dispatchers.Main.immediate) {
                block()
            }
        }
    }

    private fun getPreviewView(): PreviewView {
        return displayView.getPreviewView()
    }

    private fun getPreview(): Preview {
        val previewView = getPreviewView()
        previewView.scaleType = config.previewConfig.scaleType
        val rotation = resolveDisplayRotation(previewView)
        JdcrCameraLog.d(
            "创建Preview,display.rotation=" + rotationName(rotation) +
                ",viewAttached=" + previewView.isAttachedToWindow +
                ",implMode=" + previewView.implementationMode
        )
        preview = preview ?: Preview.Builder()
            .setTargetRotation(rotation) // 关键：自动适配方向
            .build().also {
                it.setSurfaceProvider(previewView.surfaceProvider)
            }
        return preview!!
    }

    /**
     * display 在 view 尚未 attach 时可能为空(尤其浮窗预览),回退到 ROTATION_0 并记录,避免 NPE 与拿到错误基准。
     */
    private fun resolveDisplayRotation(previewView: PreviewView): Int {
        return previewView.display?.rotation ?: run {
            JdcrCameraLog.e(
                "预览视图display为空(可能尚未attach),方向基准回退ROTATION_0",
                IllegalStateException("previewView.display == null")
            )
            Surface.ROTATION_0
        }
    }

    private fun getCameraSelector(): CameraSelector {
        val lensFacing =
            if (currentLensFacingBack) CameraSelector.LENS_FACING_BACK else CameraSelector.LENS_FACING_FRONT
        return CameraSelector.Builder().requireLensFacing(lensFacing).build()
    }

    private fun getCapture(): ImageCapture {
        capture = capture ?: ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .build()
        return capture!!
    }

    private fun getImageAnalysis(): ImageAnalysis {
        val previewRatio = if (config.previewConfig.enable && displayView.width > 0 && displayView.height > 0) {
            displayView.width.toFloat() / displayView.height
        } else null
        val analysis = imageAnalysis ?: ImageAnalysis.Builder()
            .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
            .build().also { imageAnalysis = it }
        analysis.setAnalyzer(cameraExecutor, CameraFrameAnalyzer(
            intervalMs = config.analysisConfig.throttler,
            ratio = previewRatio ?: config.analysisConfig.targetAspectRatio,
            centerCrop = previewRatio != null && config.previewConfig.scaleType == PreviewView.ScaleType.FILL_CENTER,
            rotation = { uiRotationDegrees },
            mirror = { !currentLensFacingBack },
            output = analysisImageFlow,
        ))
        return analysis
    }

    private fun setupUseCases(config: JdcrCameraStartConfig): List<UseCase> {
        return mutableListOf<UseCase>().apply {
            config.apply {
                currentLensFacingBack = lensFacingBack
                if (previewConfig.enable) {
                    add(getPreview())
                    JdcrCameraLog.i("添加预览case")
                }
                if (captureConfig.enable) {
                    add(getCapture())
                    JdcrCameraLog.i("添加拍照case")
                }
                if (analysisConfig.enable) {
                    add(getImageAnalysis())
                    JdcrCameraLog.i("添加分析case")
                }
            }
        }
    }

    private fun startCameraInternal(list: List<UseCase>): Result<Boolean> {

        diagnostics?.cancel()
        lastOperation = JdcrCameraOperation.Open

        updateState(JdcrCameraState.IDLE)
        return runCatching {
            cameraProvider!!.apply {
                JdcrCameraLog.i("移除camera状态监听")
                camera?.cameraInfo?.cameraState?.removeObserver(cameraStateObserver)
                unbind(*boundUseCases.toTypedArray())
                camera =
                    bindToLifecycle(
                        lifecycleOwner,
                        getCameraSelector(),
                        *list.toTypedArray()
                    ).apply {
                        cameraInfo.cameraState.observe(lifecycleOwner, cameraStateObserver)
                    }
                boundUseCases = list
                diagnostics = PreviewDiagnostics(context, preview).also {
                    it.logBindDiagnostics(camera, getPreviewView(), currentLensFacingBack, list.size,
                        imageAnalysis?.targetRotation, useCaseDirectionDescription())
                }
            }
            JdcrCameraLog.i("启动相机,执行完成")
            true
        }.onFailure {
            val message = "启动相机,执行失败"
            JdcrCameraLog.e(message, it)
            updateState(JdcrCameraState.Error(JdcrCameraStateError.Unknown(message)))
        }
    }

    private fun checkStarted(config: JdcrCameraStartConfig): Boolean {
        if (isOpened() && config == this.config) {
            JdcrCameraLog.d("相机已启动,且配置相同,不执行启动操作")
            return true
        }
        return false
    }

    private val requests = CameraRequests()

    fun start(config: JdcrCameraStartConfig = JdcrCameraStartConfig.Capture): Result<Boolean> = runMain {
        if (checkStarted(config)) return@runMain Result.success(true)
        requests.replace()
        bind(config)
    }

    private fun bind(options: JdcrCameraStartConfig): Result<Boolean> {
        if (destroyed) return Result.failure(JdcrCameraException("相机已销毁"))
        if (cameraProvider == null) return Result.failure(JdcrCameraException("相机未初始化完成"))
        config = options.snapshot()
        val useCases = setupUseCases(config)
        clearPreviewViewState()
        return startCameraInternal(useCases)
    }

    suspend fun startAndWait(config: JdcrCameraStartConfig = JdcrCameraStartConfig.Capture): Result<Boolean> =
        withContext(Dispatchers.Main.immediate) {
            if (destroyed) return@withContext Result.failure(JdcrCameraException("相机已销毁"))
            if (checkStarted(config)) return@withContext Result.success(true)
            val snapshot = config.snapshot()
            requests.await { result ->
                val initial = withTimeoutOrNull(3000) {
                    select<Result<ProcessCameraProvider>> {
                        result.onAwait { Result.failure(JdcrCameraException("启动已结束")) }
                        initialized.onAwait { it }
                    }
                }
                when {
                    result.isCompleted -> result.await()
                    initial == null -> Result.failure(JdcrCameraException("相机未初始化完成"))
                    initial.isFailure -> Result.failure(initial.exceptionOrNull()!!)
                    else -> bind(snapshot)
                }
            }
        }

    fun capture(result: (Result<ImageProxy>) -> Unit) {
        JdcrCameraLog.i("执行拍照,返回ImageProxy")
        getCapture().takePicture(cameraExecutor, object : ImageCapture.OnImageCapturedCallback() {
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

        })
    }

    fun captureFile(
        context: Context,
        callback: (Result<Uri?>) -> Unit
    ) {
        val option = JdcrCameraUtils.getCacheOptions(context, !isBackFacing())
        JdcrCameraLog.i("执行拍照，返回Uri")
        getCapture().takePicture(
            option,
            cameraExecutor,
            object : ImageCapture.OnImageSavedCallback {
                override fun onImageSaved(outputFileResults: ImageCapture.OutputFileResults) {
                    JdcrCameraLog.d("拍照成功,结果:" + outputFileResults.savedUri.toString())
                    callback.invoke(Result.success(outputFileResults.savedUri))
                }

                override fun onError(exception: ImageCaptureException) {
                    JdcrCameraLog.e("拍照失败", exception)
                    callback.invoke(Result.failure(exception))
                }

            })
    }

    fun isOpened(): Boolean {
        return lastOperation is JdcrCameraOperation.Open && (stateFlow.value is JdcrCameraState.Opened)
    }

    fun isClosed(): Boolean {
        return lastOperation is JdcrCameraOperation.Close && (stateFlow.value is JdcrCameraState.Closed || stateFlow.value == JdcrCameraState.IDLE) && (camera == null && boundUseCases.isEmpty())
    }

    suspend fun switchAndWait(facingBack: Boolean? = null): Result<Boolean> =
        withContext(Dispatchers.Main.immediate) {
            if (destroyed) return@withContext Result.failure(JdcrCameraException("相机已销毁"))
            if (currentLensFacingBack == facingBack) return@withContext Result.success(true)
            val target = facingBack ?: !currentLensFacingBack
            if (boundUseCases.isEmpty()) return@withContext startAndWait(config.copy(lensFacingBack = target))
            requests.await {
                currentLensFacingBack = target
                config = config.copy(lensFacingBack = target)
                startCameraInternal(boundUseCases)
            }
        }

    fun changeRotationClockwise() {
        runMain {
            val nextRotation = when (requestedUiRotationDegrees) {
                JdcrCameraUIRotation.DEGREES_0 -> JdcrCameraUIRotation.DEGREES_90
                JdcrCameraUIRotation.DEGREES_90 -> JdcrCameraUIRotation.DEGREES_180
                JdcrCameraUIRotation.DEGREES_180 -> JdcrCameraUIRotation.DEGREES_270
                JdcrCameraUIRotation.DEGREES_270 -> JdcrCameraUIRotation.DEGREES_0
            }
            changeRotation(nextRotation)
        }
    }

    fun changeRotation(viewRotation: JdcrCameraUIRotation) {
        runMain {
            val oldRotation = requestedUiRotationDegrees
            JdcrCameraLog.i("触发手动旋转:old=${oldRotation.value}°,new=${viewRotation.value}°")
            if (viewRotation == requestedUiRotationDegrees) {
                JdcrCameraLog.i("忽略重复旋转请求:当前=${requestedUiRotationDegrees.value}°")
                return@runMain
            }
            requestedUiRotationDegrees = viewRotation
            val previewView = getPreviewView()
            val parent = previewView.parent as? ViewGroup

            // 先完成目标宽高布局,再提交角度。否则会短暂出现“旧尺寸 + 新角度”的黑边。
            previewView.doOnNextLayout {
                if (requestedUiRotationDegrees != viewRotation) return@doOnNextLayout
                previewView.scaleType = config.previewConfig.scaleType
                previewView.rotation = viewRotation.value
                uiRotationDegrees = viewRotation
                JdcrCameraLog.i(
                    "手动旋转已应用:" +
                        "old=${oldRotation.value}°,new=${viewRotation.value}°" +
                        ",viewRotation=${previewView.rotation}°" +
                        ",viewSize=${previewView.width}x${previewView.height}" +
                        ",layoutSize=${previewView.layoutParams.width}x${previewView.layoutParams.height}" +
                        ",parentSize=${parent?.width}x${parent?.height}" +
                        ",${useCaseDirectionDescription()}"
                )
            }
            JdcrCameraUtils.relayoutPreviewView(previewView, viewRotation)
            updateUseCaseRotation()
        }
    }

    /**
     * 将 UseCase 的 targetRotation 重新对齐到当前物理 display 方向。
     * 暂时保持既有行为,仅更新 Preview/Capture,不改 ImageAnalysis。
     * 方向诊断日志会明确记录两者是否一致,待问题设备验证后再决定是否同步 Analysis。
     */
    private fun updateUseCaseRotation() {
        val rotation = resolveDisplayRotation(getPreviewView())
        preview?.targetRotation = rotation
        capture?.targetRotation = rotation
        JdcrCameraLog.d("同步UseCase的targetRotation=" + rotationName(rotation) + "(仅Preview/Capture,跳过ImageAnalysis)")
    }

    private fun useCaseDirectionDescription(): String {
        val previewInfo = preview?.resolutionInfo
        val analysisInfo = imageAnalysis?.resolutionInfo
        return "preview(target=${preview?.targetRotation?.let(::rotationName)}," +
            "resolution=${previewInfo?.resolution},crop=${previewInfo?.cropRect}," +
            "rotation=${previewInfo?.rotationDegrees})," +
            "analysis(target=${imageAnalysis?.targetRotation?.let(::rotationName)}," +
            "resolution=${analysisInfo?.resolution},crop=${analysisInfo?.cropRect}," +
            "rotation=${analysisInfo?.rotationDegrees})," +
            "uiRotation=${uiRotationDegrees.value}°,后置=$currentLensFacingBack"
    }

    private fun clearPreviewViewState() {
        JdcrCameraLog.i("清扫预览视图状态")
        getPreviewView().apply {
            rotation = 0f
            layoutParams.width = ViewGroup.LayoutParams.MATCH_PARENT
            layoutParams.height = ViewGroup.LayoutParams.MATCH_PARENT
            requestLayout()
        }
        uiRotationDegrees = JdcrCameraUIRotation.DEGREES_0
        requestedUiRotationDegrees = JdcrCameraUIRotation.DEGREES_0
    }

    fun close(): Result<Boolean> = runMain {
        diagnostics?.cancel()
        diagnostics = null
        lastOperation = JdcrCameraOperation.Close
        requests.replace()
        if (!isClosed()) {
            camera?.cameraInfo?.cameraState?.removeObserver(cameraStateObserver)
            if (boundUseCases.isNotEmpty()) cameraProvider?.unbind(*boundUseCases.toTypedArray())
            boundUseCases = emptyList()
            camera = null
            updateState(JdcrCameraState.Closed)
        }
        Result.success(true)
    }

    suspend fun closeAndWait(): Result<Boolean> = close()

    fun isBackFacing(): Boolean {
        return currentLensFacingBack
    }

    fun getUIRotationDegrees(): JdcrCameraUIRotation {
        return requestedUiRotationDegrees
    }

    private fun updateState(state: JdcrCameraState) {
        stateFlow.value = state
        if (lastOperation == JdcrCameraOperation.Open) getOpenResult()?.let(requests::finish)
    }

    fun getStateFlow(): StateFlow<JdcrCameraState> {
        return stateFlow
    }

    fun getOpenResult(): Result<Boolean>? {
        val value = stateFlow.value
        return when {
            isOpened() -> Result.success(true)
            isClosed() -> Result.failure(JdcrCameraException("最后的操作是关闭"))
            value is JdcrCameraState.Error -> Result.failure(JdcrCameraException(value.error.toString()))
            else -> null
        }
    }

    fun getCloseResult(): Result<Boolean>? {
        val value = stateFlow.value
        return when {
            isClosed() -> Result.success(true)
            isOpened() -> Result.failure(JdcrCameraException("最后的操作是开启"))
            value is JdcrCameraState.Error -> Result.failure(JdcrCameraException(value.error.toString()))
            else -> null
        }
    }

    fun getImageAnalysisBitmapFlow(): SharedFlow<Bitmap> {
        return analysisImageFlow
    }

    fun onDestroy() = runMain {
        if (!destroyed) {
            destroyed = true
            initialized.complete(Result.failure(JdcrCameraException("相机已销毁")))
            close()
            cameraProvider = null
            imageAnalysis?.clearAnalyzer()
            camera = null
            capture = null
            cameraExecutor.shutdown()
        }
    }

}
