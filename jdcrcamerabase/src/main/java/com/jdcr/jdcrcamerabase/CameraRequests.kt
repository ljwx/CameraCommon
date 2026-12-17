package com.jdcr.jdcrcamerabase

import com.jdcr.jdcrcamerabase.exception.JdcrCameraException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Deferred

/** 主线程使用。每次等待绑定自己的结果，旧请求不能收到后续镜头的首帧状态。 */
internal class CameraRequests {
    private var pending: CompletableDeferred<Result<Boolean>>? = null

    fun replace() = finish(replaced())

    private fun replaced() = Result.failure<Boolean>(JdcrCameraException("操作已被关闭或新的启动替代"))

    fun finish(result: Result<Boolean>) {
        val waiting = pending
        pending = null
        waiting?.complete(result)
    }

    suspend fun await(start: suspend (Deferred<Result<Boolean>>) -> Result<Boolean>): Result<Boolean> {
        val previous = pending
        val waiting = CompletableDeferred<Result<Boolean>>()
        pending = waiting
        try {
            // 完成旧等待可能立即恢复主线程上的调用方，重入时以后发请求为准。
            previous?.complete(replaced())
            if (waiting.isCompleted) return waiting.await()
            val accepted = start(waiting)
            return if (accepted.isFailure) accepted else waiting.await()
        } finally {
            if (pending === waiting) pending = null
        }
    }
}
