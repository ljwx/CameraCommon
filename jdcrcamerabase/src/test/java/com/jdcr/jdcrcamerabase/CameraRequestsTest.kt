package com.jdcr.jdcrcamerabase

import com.jdcr.jdcrcamerabase.config.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class CameraRequestsTest {
    @Test fun matchingDirectionStillRequiresOpeningAfterCloseOrFailure() {
        // 新实例默认后摄，关闭后保留原方向，绑定失败也会保留尝试过的方向。
        assertEquals(true, lensSwitchTarget(currentBack = true, requestedBack = true, opened = false))
        assertEquals(false, lensSwitchTarget(currentBack = false, requestedBack = false, opened = false))
        assertNull(lensSwitchTarget(currentBack = false, requestedBack = false, opened = true))
    }

    @Test fun explicitChangeAndToggleStillSelectTheOtherLens() {
        for (opened in listOf(false, true)) {
            assertEquals(false, lensSwitchTarget(currentBack = true, requestedBack = false, opened = opened))
            assertEquals(true, lensSwitchTarget(currentBack = false, requestedBack = null, opened = opened))
        }
    }

    @Test fun replacementAndClose() = runBlocking {
        val requests = CameraRequests()
        val previous = async(start = CoroutineStart.UNDISPATCHED) { requests.await { Result.success(true) } }
        val next = async(start = CoroutineStart.UNDISPATCHED) { requests.await { Result.success(true) } }
        requests.finish(Result.success(true))
        assertTrue(previous.await().isFailure)
        assertTrue(next.await().isSuccess)
        val closing = async(start = CoroutineStart.UNDISPATCHED) { requests.await { Result.success(true) } }
        requests.replace()
        assertTrue(closing.await().isFailure)
    }

    @Test fun immediateRetryKeepsTheLatestRequest() = runBlocking {
        val requests = CameraRequests()
        val starts = mutableListOf<String>()
        val retry = async(Dispatchers.Unconfined) {
            assertTrue(requests.await { starts += "first"; Result.success(true) }.isFailure)
            requests.await { starts += "retry"; Result.success(true) }
        }
        val next = async(start = CoroutineStart.UNDISPATCHED) {
            requests.await { starts += "next"; Result.success(true) }
        }
        requests.finish(Result.success(true))
        assertEquals(listOf("first", "retry"), starts)
        assertTrue(next.await().isFailure)
        assertTrue(retry.await().isSuccess)
    }

    @Test fun immediateAndRejected() = runBlocking {
        val requests = CameraRequests()
        assertTrue(requests.await { requests.finish(Result.success(true)); Result.success(true) }.isSuccess)
        assertTrue(requests.await { Result.failure(IllegalStateException()) }.isFailure)
    }

    @Test fun independentOptions() {
        val selected = JdcrCameraStartConfig.Analysis
        val snapshot = selected.snapshot()
        selected.analysisConfig.enable = false
        selected.previewConfig.enable = false
        assertTrue(snapshot.analysisConfig.enable && snapshot.previewConfig.enable)
    }
}
