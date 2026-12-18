package com.jdcr.jdcrcamerabase

import com.jdcr.jdcrcamerabase.util.JdcrCameraUIRotation

/** 在主线程接收请求。连续点击以目标角度累加，布局完成后才更新实际角度。 */
internal class PreviewRotation {
    @Volatile
    var requested = JdcrCameraUIRotation.DEGREES_0
        private set

    @Volatile
    var applied = JdcrCameraUIRotation.DEGREES_0
        private set

    fun nextClockwise() = when (requested) {
        JdcrCameraUIRotation.DEGREES_0 -> JdcrCameraUIRotation.DEGREES_90
        JdcrCameraUIRotation.DEGREES_90 -> JdcrCameraUIRotation.DEGREES_180
        JdcrCameraUIRotation.DEGREES_180 -> JdcrCameraUIRotation.DEGREES_270
        JdcrCameraUIRotation.DEGREES_270 -> JdcrCameraUIRotation.DEGREES_0
    }

    private var pending: Request? = null
    class Request(val angle: JdcrCameraUIRotation)

    fun request(value: JdcrCameraUIRotation): Request? {
        if (requested == value) return null
        requested = value
        return Request(value).also { pending = it }
    }

    fun applyIfCurrent(request: Request, updateView: () -> Unit): Boolean {
        if (pending !== request) return false
        updateView()
        if (pending !== request) return false
        pending = null
        applied = request.angle
        return true
    }

    fun reset() {
        pending = null
        applied = JdcrCameraUIRotation.DEGREES_0
        requested = JdcrCameraUIRotation.DEGREES_0
    }
}
