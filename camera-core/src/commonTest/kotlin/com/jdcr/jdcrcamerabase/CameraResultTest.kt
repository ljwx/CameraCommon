package com.jdcr.jdcrcamerabase

import com.jdcr.jdcrcamerabase.state.JdcrCameraState as State
import com.jdcr.jdcrcamerabase.state.JdcrCameraStateError
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.test.runTest
import kotlin.test.*

class CameraResultTest {
    @Test fun startRequiresAnOpenedSession() {
        assertTrue(cameraStartResult { State.Opened }.isSuccess)
        assertTrue(cameraStartResult { State.Error(JdcrCameraStateError.Unknown()) }.isFailure)
        val missing = NoSuchElementException("镜头已断开")
        assertSame(missing, cameraStartResult { throw missing }.exceptionOrNull())
    }

    @Test fun captureFailurePreservesErrorTypeAndMessage() = runTest {
        val request = CompletableDeferred<ByteArray>()
        val error = IllegalStateException("未收到照片")
        request.completeExceptionally(error)
        val cause = cameraResult { request.await() }.exceptionOrNull()
        assertEquals(error.message, assertIs<IllegalStateException>(cause).message)
        val bytes = byteArrayOf(1)
        assertSame(bytes, cameraResult { bytes }.getOrThrow())
    }

    @Test fun unavailableDetectorIsDifferentFromNoQrCode() {
        val detector: (() -> List<String>)? = null
        val unavailable = cameraResult { checkNotNull(detector).invoke() }
        assertIs<IllegalStateException>(unavailable.exceptionOrNull())
        assertEquals(emptyList(), cameraResult { emptyList<String>() }.getOrThrow())
    }

    @Test fun closeCancellationAndFatalErrorsPropagate() = runTest {
        val request = CompletableDeferred<ByteArray>()
        request.cancel()
        assertFailsWith<CancellationException> { cameraResult { request.await() } }
        assertFailsWith<AssertionError> { cameraStartResult { throw AssertionError() } }
    }
}
