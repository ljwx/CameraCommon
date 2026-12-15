package com.jdcr.jdcrcamerabase.util

import kotlin.math.abs

data class CameraCrop(val left: Int, val top: Int, val width: Int, val height: Int)

/** 按最终显示方向的宽高比计算传感器坐标，不在此处旋转像素。 */
fun cameraCrop(width: Int, height: Int, rotationDegrees: Int, targetRatio: Float? = null): CameraCrop {
    require(width > 0 && height > 0 && rotationDegrees % 90 == 0)
    val full = CameraCrop(0, 0, width, height)
    if (targetRatio == null) return full
    require(targetRatio.isFinite() && targetRatio > 0)
    val ratio = if (rotationDegrees % 180 != 0) 1f / targetRatio else targetRatio
    val current = width.toFloat() / height
    if (abs(current - ratio) <= 0.005f) return full
    val w = if (current > ratio) (height * ratio).toInt() else width
    val h = if (current < ratio) (width / ratio).toInt() else height
    require(w > 0 && h > 0)
    return CameraCrop((width - w) / 2, (height - h) / 2, w, h)
}

fun analysisRatio(base: Float?, centerCrop: Boolean, rotationDegrees: Int): Float? {
    if (base == null) return null
    require(base.isFinite() && base > 0 && rotationDegrees % 90 == 0)
    return if (centerCrop && rotationDegrees % 180 != 0) 1f / base else base
}
