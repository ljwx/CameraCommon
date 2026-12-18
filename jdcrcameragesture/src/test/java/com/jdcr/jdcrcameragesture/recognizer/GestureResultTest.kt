package com.jdcr.jdcrcameragesture.recognizer

import com.google.mediapipe.tasks.components.containers.Category
import com.google.mediapipe.tasks.components.containers.Landmark
import com.google.mediapipe.tasks.components.containers.NormalizedLandmark
import com.google.mediapipe.tasks.vision.gesturerecognizer.GestureRecognizerResult
import com.jdcr.jdcrcameragesture.JdcrGestureRecognizerHelper
import com.jdcr.jdcrcameragesture.exception.JdcrNoneHandException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GestureResultTest {
    private val recognizer = JdcrGestureRecognizer(
        JdcrGestureRecognizerHelper.Options("", 3, 0.6f, setOf("Open"), null, null)
    )
    private val match = listOf(Category.create(0.6f, 0, "Open", ""))

    @Test
    fun keepsMatchWhenLandmarksAreMissing() {
        val low = listOf(Category.create(0.5f, 0, "Open", ""))
        val result = recognizer.processRecognitionResult(frame(low, emptyList(), match)).getOrThrow()
        assertEquals("Open", result.name.name)
        assertNull(result.position)
    }

    @Test
    fun emptyFirstHandKeepsNoHandSignal() {
        val result = recognizer.processRecognitionResult(frame(emptyList(), match))
        assertTrue(result.exceptionOrNull() is JdcrNoneHandException)
    }

    private fun frame(vararg hands: List<Category>) = object : GestureRecognizerResult() {
        override fun timestampMs() = 0L
        override fun gestures() = hands.toList()
        override fun handedness() = emptyList<List<Category>>()
        override fun landmarks() = emptyList<List<NormalizedLandmark>>()
        override fun worldLandmarks() = emptyList<List<Landmark>>()
    }
}
