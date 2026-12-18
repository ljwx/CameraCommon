package com.jdcr.jdcrcamerabase.util

import kotlin.test.*

class CropTest {
    @Test fun rotation() {
        assertEquals(CameraCrop(0, 0, 1920, 1080), cameraCrop(1920, 1080, 90, 9f / 16))
        assertEquals(CameraCrop(420, 0, 1080, 1080), cameraCrop(1920, 1080, 0, 1f))
        assertEquals(CameraCrop(0, 1, 4, 2), cameraCrop(4, 4, 270, 0.5f))
    }
    @Test fun previewRatio() {
        assertNull(analysisRatio(null, true, 90))
        assertEquals(0.5f, analysisRatio(2f, true, 270))
        assertEquals(2f, analysisRatio(2f, false, 90))
        assertEquals(2f, analysisRatio(2f, true, 180))
    }

    @Test fun portraitRotationUsesTheSameCropInBothDirections() {
        assertEquals(cameraCrop(1280, 720, 90, 0.75f), cameraCrop(1280, 720, 270, 0.75f))
    }

    @Test fun invalid() {
        assertFailsWith<IllegalArgumentException> { cameraCrop(100, 100, 0, Float.NaN) }
        assertFailsWith<IllegalArgumentException> { cameraCrop(100, 100, 45) }
    }
}
