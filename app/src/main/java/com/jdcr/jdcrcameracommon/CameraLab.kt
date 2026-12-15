package com.jdcr.jdcrcameracommon

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import com.jdcr.jdcrcamerabase.*
import com.jdcr.jdcrcamerabase.config.*
import kotlinx.coroutines.*

class CameraLab : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val preview = JdcrCustomPreviewView(this, JdcrCameraPreviewConfig.getTest())
        val helper = JdcrCameraHelper(this, this, preview)
        setContent {
            val state by helper.getStateFlow().collectAsState()
            val scope = rememberCoroutineScope()
            var busy by remember { mutableStateOf(false) }
            var report by remember { mutableStateOf("点击开启，等待首帧后再拍摄") }
            fun run(block: suspend () -> Result<Boolean>) {
                if (busy) return
                busy = true
                scope.launch {
                    try {
                        report = withTimeoutOrNull(8000) { block().toString() } ?: "操作超时"
                    } catch (e: CancellationException) { throw e }
                    catch (e: Exception) { report = e.message ?: "调用失败" }
                    finally { busy = false }
                }
            }
            DisposableEffect(helper) { onDispose { helper.onDestroy() } }
            MaterialTheme {
                Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(16.dp)) {
                    Text("镜头控制 · ${state.desc} · ${if (helper.isBackFacing()) "后置" else "前置"}")
                    AndroidView({ preview }, Modifier.fillMaxWidth().height(280.dp))
                    Text(report)
                    Row {
                        Button({ run { helper.startAndWait() } }, enabled = !busy && !helper.isOpened()) { Text("开启") }
                        TextButton({ run { helper.switchAndWait() } }, enabled = !busy && helper.isOpened()) { Text("切换") }
                        TextButton({ run { helper.closeAndWait() } }, enabled = !busy && helper.isOpened()) { Text("关闭") }
                    }
                    if (helper.isOpened() && !busy) {
                        TextButton({ helper.changeRotationClockwise(); report = helper.getUIRotationDegrees().toString() }) { Text("旋转 90°") }
                        TextButton({
                            val bitmap = preview.capturePreviewBitmap()
                            report = bitmap?.let { "预览图 ${it.width} × ${it.height}" } ?: "尚无预览帧"
                        }) { Text("检查预览图") }
                        TextButton({ preview.startCapture() }) { Text("定格") }
                        TextButton({ preview.endCapture() }) { Text("解除定格") }
                        TextButton({
                            helper.capture { result -> result.onSuccess {
                                try { report = "内存图像 ${it.width} × ${it.height}" } finally { it.close() }
                            }.onFailure { report = it.toString() } }
                        }) { Text("拍照并释放帧") }
                        TextButton({
                            helper.captureFile(this@CameraLab) { report = it.toString() }
                        }) { Text("拍照到应用缓存") }
                    }
                    TextButton({ finish() }) { Text("退出并释放") }
                }
            }
        }
    }
}
