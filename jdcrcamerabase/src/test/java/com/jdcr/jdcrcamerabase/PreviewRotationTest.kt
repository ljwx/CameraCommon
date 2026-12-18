package com.jdcr.jdcrcamerabase

import com.jdcr.jdcrcamerabase.util.JdcrCameraUIRotation.*
import org.junit.Assert.*
import org.junit.Test

class PreviewRotationTest {
    @Test fun rapidRequestsOnlyApplyTheCurrentLayout() {
        val rotation = PreviewRotation()
        val first = checkNotNull(rotation.request(rotation.nextClockwise()))
        assertNull(rotation.request(DEGREES_90))
        val second = checkNotNull(rotation.request(rotation.nextClockwise()))
        assertFalse(rotation.applyIfCurrent(first) { error("stale layout") })
        assertEquals(DEGREES_180, rotation.requested)
        assertTrue(rotation.applyIfCurrent(second) { assertEquals(DEGREES_0, rotation.applied) })
        assertEquals(DEGREES_180, rotation.applied)
        rotation.reset()
        assertFalse(rotation.applyIfCurrent(second) { error("closed preview") })
        assertEquals(DEGREES_0, rotation.applied)
    }

    @Test fun sameAngleAfterReopenRejectsPreviousLayout() {
        val rotation = PreviewRotation()
        val old = checkNotNull(rotation.request(DEGREES_90))
        rotation.reset()
        assertEquals(DEGREES_0, rotation.requested)
        val current = checkNotNull(rotation.request(DEGREES_90))
        assertFalse(rotation.applyIfCurrent(old) { error("跨会话布局") })
        assertTrue(rotation.applyIfCurrent(current) {})
        assertEquals(DEGREES_90, rotation.applied)
    }
}
