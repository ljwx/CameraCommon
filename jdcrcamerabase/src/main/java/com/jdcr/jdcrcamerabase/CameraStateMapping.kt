package com.jdcr.jdcrcamerabase

import androidx.camera.core.CameraState
import com.jdcr.jdcrcamerabase.state.*

internal fun CameraState.toSessionState(): JdcrCameraState {
    val failure = error
    if (failure != null) {
        val reason = when (failure.code) {
            CameraState.ERROR_STREAM_CONFIG -> JdcrCameraStateError.StreamConfigError()
            CameraState.ERROR_CAMERA_IN_USE -> JdcrCameraStateError.CameraInUse()
            CameraState.ERROR_MAX_CAMERAS_IN_USE -> JdcrCameraStateError.MaxCamerasInUse()
            CameraState.ERROR_OTHER_RECOVERABLE_ERROR -> JdcrCameraStateError.OtherRecoverableError()
            CameraState.ERROR_CAMERA_DISABLED -> JdcrCameraStateError.CameraDisabled()
            CameraState.ERROR_CAMERA_FATAL_ERROR -> JdcrCameraStateError.CameraFatalError()
            CameraState.ERROR_DO_NOT_DISTURB_MODE_ENABLED -> JdcrCameraStateError.DoNotDisturbModeEnabled()
            else -> JdcrCameraStateError.Unknown()
        }
        return JdcrCameraState.Error(reason)
    }
    return when (type) {
        CameraState.Type.PENDING_OPEN -> JdcrCameraState.Ready
        CameraState.Type.OPENING -> JdcrCameraState.Opening
        CameraState.Type.OPEN -> JdcrCameraState.Opened
        CameraState.Type.CLOSING -> JdcrCameraState.Closing
        CameraState.Type.CLOSED -> JdcrCameraState.Closed
    }
}
