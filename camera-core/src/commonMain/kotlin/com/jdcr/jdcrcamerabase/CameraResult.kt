package com.jdcr.jdcrcamerabase

import com.jdcr.jdcrcamerabase.state.JdcrCameraState
import kotlinx.coroutines.CancellationException

internal inline fun <T> cameraResult(block: () -> T): Result<T> = try {
    Result.success(block())
} catch (cancel: CancellationException) {
    throw cancel
} catch (error: Exception) {
    Result.failure(error)
}

// 旧启动入口在系统未能启动会话时只发布 Error，不能把正常返回视为已经打开。
internal inline fun cameraStartResult(start: () -> JdcrCameraState): Result<Unit> = cameraResult {
    val state = start()
    check(state is JdcrCameraState.Opened) {
        (state as? JdcrCameraState.Error)?.error?.message ?: "相机会话未启动"
    }
}
