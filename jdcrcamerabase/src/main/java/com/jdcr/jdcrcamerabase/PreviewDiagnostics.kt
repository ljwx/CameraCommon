package com.jdcr.jdcrcamerabase

import android.content.Context
import android.graphics.Matrix
import android.os.Build
import android.view.Surface
import android.view.ViewGroup
import androidx.camera.core.Camera
import androidx.camera.core.Preview
import androidx.camera.view.PreviewView
import com.jdcr.jdcrcamerabase.util.JdcrCameraLog

internal fun rotationName(rotation: Int): String {
    return when (rotation) {
        Surface.ROTATION_0 -> "ROTATION_0(0°)"
        Surface.ROTATION_90 -> "ROTATION_90(90°)"
        Surface.ROTATION_180 -> "ROTATION_180(180°)"
        Surface.ROTATION_270 -> "ROTATION_270(270°)"
        else -> "UNKNOWN($rotation)"
    }
}

internal class PreviewDiagnostics(private val context: Context, private val preview: Preview?) {
    private val callbacks = mutableListOf<Pair<PreviewView, Runnable>>()

    fun cancel() {
        callbacks.forEach { (view, task) -> view.removeCallbacks(task) }
        callbacks.clear()
    }

    fun logBindDiagnostics(
        camera: Camera?, previewView: PreviewView, currentLensFacingBack: Boolean,
        boundCount: Int, analysisTarget: Int?, description: String,
    ) {
        runCatching {
            val sensorRotation = camera?.cameraInfo?.sensorRotationDegrees

            // 多来源方向对比:定位是哪一层错位(view 所在 display / Activity 的 display / 配置方向)
            val viewDisplayRotation = previewView.display?.rotation
            val activityDisplayRotation =
                (context as? android.app.Activity)?.windowManager?.defaultDisplay?.rotation
            val viewContextDisplayRotation =
                (previewView.context as? android.app.Activity)?.windowManager?.defaultDisplay?.rotation
            val orientation = context.resources.configuration.orientation
            val orientationName = when (orientation) {
                android.content.res.Configuration.ORIENTATION_PORTRAIT -> "竖屏"
                android.content.res.Configuration.ORIENTATION_LANDSCAPE -> "横屏"
                else -> "未知($orientation)"
            }
            val previewTarget = preview?.targetRotation

            JdcrCameraLog.i(
                "相机绑定:设备=" + Build.MANUFACTURER + "/" + Build.MODEL +
                    ",sensorRotationDegrees=" + sensorRotation +
                    ",view.display.rotation=" + (viewDisplayRotation?.let { rotationName(it) } ?: "null") +
                    ",activity.display.rotation=" + (activityDisplayRotation?.let { rotationName(it) } ?: "null") +
                    ",viewCtx.display.rotation=" + (viewContextDisplayRotation?.let { rotationName(it) } ?: "null") +
                    ",configuration=" + orientationName +
                    ",后置=" + currentLensFacingBack +
                    ",绑定用例数=" + boundCount +
                    ",previewView=" + previewView.width + "x" + previewView.height +
                    ",layout=" + previewView.layoutParams.width + "x" + previewView.layoutParams.height +
                    ",$description"
            )
            if (previewTarget != null && analysisTarget != null && previewTarget != analysisTarget) {
                JdcrCameraLog.w(
                    "[方向诊断]绑定后Preview与ImageAnalysis的targetRotation不一致:" +
                        "preview=${rotationName(previewTarget)},analysis=${rotationName(analysisTarget)}"
                )
            }
            logViewHierarchyTransforms(previewView)
            // 渲染层的最终变换要等 surface 就绪+布局后才生效,多采样几次,一次跑够
            for (delay in listOf(800L, 2000L, 4000L)) {
                val task = Runnable { logPreviewRenderTransform(previewView, "${delay}ms") }
                callbacks.add(previewView to task)
                previewView.postDelayed(task, delay)
            }
        }.onFailure {
            JdcrCameraLog.e("打印相机绑定方向诊断失败", it)
        }
    }

    /**
     * 一次打够:Preview 选定分辨率 + 需要的旋转(ResolutionInfo)、TextureView 实际变换矩阵、
     * PreviewView 当前显示帧的尺寸。这是“画面到底转没转、谁转的”的最终证据。
     */
    private fun logPreviewRenderTransform(previewView: PreviewView, tag: String) {
        runCatching {
            // 1. Preview 用例自己选定的分辨率 + 它判断需要旋转多少度
            val resInfo = preview?.resolutionInfo
            val resStr = if (resInfo != null) {
                "resolution=" + resInfo.resolution + ",rotationDegrees=" + resInfo.rotationDegrees
            } else {
                "resolutionInfo=null"
            }

            // 2. PreviewView 当前实际显示出来的帧(经过所有变换后用户看到的)
            val shown = previewView.bitmap
            val shownStr = if (shown != null) {
                val orient = if (shown.width >= shown.height) "横(正常)" else "竖(疑似被转)"
                "显示帧=" + shown.width + "x" + shown.height + "(" + orient + ")"
            } else {
                "显示帧=null"
            }

            // 3. 承载画面的 TextureView 的变换矩阵
            val texture =
                findChild(previewView) { it is android.view.TextureView } as? android.view.TextureView
            val textureStr = if (texture != null) {
                val m = android.graphics.Matrix()
                texture.getTransform(m)
                val v = FloatArray(9)
                m.getValues(v)
                val angle = Math.round(
                    Math.toDegrees(
                        Math.atan2(v[Matrix.MSKEW_X].toDouble(), v[Matrix.MSCALE_X].toDouble())
                    )
                )
                "TextureView=" + texture.width + "x" + texture.height +
                    ",估算旋转=" + angle + "°,scaleX=" + v[Matrix.MSCALE_X] +
                    ",scaleY=" + v[Matrix.MSCALE_Y] + ",skewX=" + v[Matrix.MSKEW_X] +
                    ",skewY=" + v[Matrix.MSKEW_Y]
            } else {
                val sv = findChild(previewView) { it is android.view.SurfaceView }
                if (sv != null) "渲染层=SurfaceView(无法取transform)" else "未找到Texture/SurfaceView"
            }

            JdcrCameraLog.i("预览渲染层诊断[$tag]:$resStr | $shownStr | $textureStr")
        }.onFailure {
            JdcrCameraLog.e("打印预览渲染层诊断失败[$tag]", it)
        }
    }

    private fun findChild(root: android.view.View, predicate: (android.view.View) -> Boolean): android.view.View? {
        if (predicate(root)) return root
        if (root is ViewGroup) {
            for (i in 0 until root.childCount) {
                findChild(root.getChildAt(i), predicate)?.let { return it }
            }
        }
        return null
    }

    /**
     * 从 previewView 向上逐级检查父 View 是否带 rotation/scale 变换。
     * COMPATIBLE(TextureView)预览会继承祖先 View 的变换,宿主容器若被旋转会导致预览整体歪。
     */
    private fun logViewHierarchyTransforms(start: android.view.View) {
        runCatching {
            val sb = StringBuilder("预览视图祖先transform诊断(从预览往上):")
            var v: android.view.View? = start
            var depth = 0
            var foundTransform = false
            while (v != null && depth < 15) {
                val hasTransform = v.rotation != 0f || v.rotationX != 0f || v.rotationY != 0f ||
                    v.scaleX != 1f || v.scaleY != 1f
                if (hasTransform) foundTransform = true
                if (hasTransform || depth == 0) {
                    sb.append("\n  [").append(depth).append("] ")
                        .append(v.javaClass.simpleName)
                        .append(" size=").append(v.width).append("x").append(v.height)
                        .append(" rotation=").append(v.rotation)
                        .append(" rotationX=").append(v.rotationX)
                        .append(" rotationY=").append(v.rotationY)
                        .append(" scaleX=").append(v.scaleX)
                        .append(" scaleY=").append(v.scaleY)
                        .append(if (hasTransform) "  <== 有变换!" else "")
                }
                v = v.parent as? android.view.View
                depth++
            }
            if (!foundTransform) sb.append("\n  (祖先链未发现 rotation/scale 变换)")
            JdcrCameraLog.i(sb.toString())
        }.onFailure {
            JdcrCameraLog.e("打印预览视图祖先transform失败", it)
        }
    }
}
