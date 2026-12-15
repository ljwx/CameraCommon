package com.jdcr.jdcrcameracommon

import android.os.Bundle
import android.view.View
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import com.jdcr.jdcrcamerabase.JdcrCameraHelper
import com.jdcr.jdcrcamerabase.JdcrCustomPreviewView
import com.jdcr.jdcrcamerabase.config.JdcrCameraPreviewConfig
import com.jdcr.jdcrcamerabase.config.JdcrCameraStartConfig
import com.jdcr.jdcrcamerabase.config.JdcrPreviewOuterBorder
import com.jdcr.jdcrcamerabase.util.JdcrCameraLog
import kotlinx.coroutines.launch

/**
 * 复现 lunar(RecognizeJsApiJdcr)集成方式:
 * - 普通 Activity + FrameLayout 容器(非 Compose)
 * - 浮窗小窗预览(带边框、有 margin)
 * - addView 后“立刻”用 Analysis(前置+预览+分析)启动,不等用户点按钮
 *
 * 目的:在 camerabase demo 里逼出 lunar 上“预览逆时针 90°、两侧黑边”的现象,
 * 方便不发 SDK 直接定位/修复。
 */
class MainActivity : ComponentActivity() {

    private var helper: JdcrCameraHelper? = null
    private var previewView: JdcrCustomPreviewView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        JdcrCameraLog.enable(true)

        val root = FrameLayout(this)
        setContentView(root)

        // 完全对齐 lunar 实测参数:openCamera CameraPreviewPosition(x=241,y=467,w=450,h=253)
        // 关键:这是“横向”窗口(450x253≈16:9),和之前 demo 的竖窗(240x320)方向相反
        val config = JdcrCameraPreviewConfig(
            w = 450f,
            h = 253f,
            x = 241f,
            y = 467f,
            outerRadiusTop = 16f,
            outerRadiusBottom = 16f,
            outerBorder = JdcrPreviewOuterBorder()
        )

        startLikeLunar(root, config)
    }

    /**
     * 严格对照 RecognizeJsApiJdcr.startHandRecognize 的顺序:
     * 创建 previewView -> INVISIBLE -> addView -> 设置 margin/requestLayout -> VISIBLE -> 立刻 startAndWait(Analysis)
     */
    private fun startLikeLunar(root: FrameLayout, config: JdcrCameraPreviewConfig) {
        val preview = JdcrCustomPreviewView(this, config)
        previewView = preview
        helper = JdcrCameraHelper(this, this, preview)

        preview.visibility = View.INVISIBLE
        root.addView(preview)
        preview.visibility = View.VISIBLE

        // 对应 startCamera(option):加完 view 立刻启动,不等布局/不等点击
        lifecycleScope.launch {
            val result = helper?.startAndWait(JdcrCameraStartConfig.Analysis)
            JdcrCameraLog.i("复现启动结果:$result")
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        helper?.onDestroy()
        helper = null
        previewView = null
    }
}
