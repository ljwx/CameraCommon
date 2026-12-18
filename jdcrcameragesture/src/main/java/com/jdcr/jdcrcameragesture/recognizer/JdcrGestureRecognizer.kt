package com.jdcr.jdcrcameragesture.recognizer

import com.google.mediapipe.tasks.components.containers.Category
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizerResult
import com.jdcr.jdcrcameragesture.JdcrGestureRecognizerHelper
import com.jdcr.jdcrcameragesture.data.GestureName
import com.jdcr.jdcrcameragesture.data.JdcrGestureName
import com.jdcr.jdcrcameragesture.exception.JdcrGestureException
import com.jdcr.jdcrcameragesture.data.GesturePosition
import com.jdcr.jdcrcameragesture.data.JdcrHandGestureResult
import com.jdcr.jdcrcameragesture.exception.JdcrNoneHandException
import com.jdcr.jdcrcameragesture.exception.JdcrUnrecognizedException

internal class JdcrGestureRecognizer(private val options: JdcrGestureRecognizerHelper.Options) {

    private val modelScore = options.modelMatchScore

    private val customRecognizer = options.customRecognizer

    private val maxHand = options.maxHand

    fun processRecognitionResult(
        result: GestureRecognizerResult,
    ): Result<JdcrHandGestureResult> {
        val gesture = result.gestures()
        if (gesture.isNullOrEmpty() || gesture[0].isNullOrEmpty()) {
            val message = "没有检测到手"
            return Result.failure(JdcrNoneHandException(404, message))
        }
        val internalResult = internalGesture(gesture, result.landmarks())
        if (internalResult.isSuccess || customRecognizer == null) {
            return internalResult
        }
        return customGesture(result.landmarks())
    }

    private fun internalGesture(
        gestures: List<List<Category>>,
        landmarks: List<List<NormalizedLandmark>>
    ): Result<JdcrHandGestureResult> {

        gestures.forEachIndexed { index, categories ->
            if (index >= maxHand) return@forEachIndexed
            val category = categories.firstOrNull() ?: return@forEachIndexed
            val name = category.categoryName()
            if (category.score() >= modelScore && name in options.allowGestures) {
                val position = landmarks.getOrNull(index)?.let(::handCenterNormalized)
                return Result.success(JdcrHandGestureResult(GestureName(name), position))
            }
        }

        if (customRecognizer == null) {
            val name = GestureName(JdcrGestureName.UNKNOWN)
            val position = landmarks.firstOrNull()?.let(::handCenterNormalized)
            return Result.success(JdcrHandGestureResult(name, position))
        }

        val message = "模型内置手势识别未匹配"
        return Result.failure(JdcrUnrecognizedException(301, message))
    }

    private fun customGesture(
        landmarks: List<List<NormalizedLandmark>>,
    ): Result<JdcrHandGestureResult> {
        if (landmarks.isEmpty()) {
            val message = "自定义识别器未检测到关节"
            return Result.failure(JdcrUnrecognizedException(401, message))
        }
        var firstHandResult: JdcrHandGestureResult? = null
        landmarks.forEachIndexed { index, oneLandmarks ->
            if (index < maxHand) {
                val result = handleOneHand(oneLandmarks)
                if (index == 0) {
                    firstHandResult = result.getOrNull()
                }
                result.onSuccess {
                    if (it.name.name != JdcrGestureName.UNKNOWN) {
                        return result
                    }
                }
            }
        }
        if (firstHandResult != null) {
            return Result.success(firstHandResult!!)
        }
        val msg = "自定义手势检测结束,没有结果"
        return Result.failure(JdcrGestureException(500, msg))
    }

    private fun handleOneHand(hand: List<NormalizedLandmark>): Result<JdcrHandGestureResult> {
        val gesture = customRecognizer?.recognize(hand)
        if (gesture?.isSuccess == true) {
            val name = gesture.getOrDefault(GestureName(JdcrGestureName.UNKNOWN))
            val position = handCenterNormalized(hand)
            return Result.success(JdcrHandGestureResult(name, position))
        } else {
            return Result.failure(JdcrGestureException(302, "自定义手势识别失败"))
        }
    }

    private fun handCenterNormalized(hand: List<NormalizedLandmark>): GesturePosition? {
        if (hand.isEmpty()) return null
        var sx = 0f
        var sy = 0f
        for (lm in hand) {
            sx += lm.x()
            sy += lm.y()
        }
        val n = hand.size
        val nx = sx / n
        val ny = sy / n
        return GesturePosition(nx, ny)
    }

}