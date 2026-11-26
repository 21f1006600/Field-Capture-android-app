
package com.example.fieldcapture.device

import android.graphics.Bitmap
import android.os.SystemClock
import android.util.Log
import com.meta.wearable.dat.camera.Camera
import com.meta.wearable.dat.camera.Stream
import com.meta.wearable.dat.camera.addCamera
import com.meta.wearable.dat.camera.types.StreamConfiguration
import com.meta.wearable.dat.camera.types.StreamState
import com.meta.wearable.dat.camera.types.VideoQuality
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.selectors.AutoDeviceSelector
import com.meta.wearable.dat.core.session.DeviceSession
import com.meta.wearable.dat.core.session.DeviceSessionState
import com.meta.wearable.dat.core.types.Permission
import com.meta.wearable.dat.core.types.PermissionStatus
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class CameraSessionManager {

    private val scope = CoroutineScope(
        SupervisorJob() + Dispatchers.Main.immediate
    )

    private var session: DeviceSession? = null
    private var camera: Camera? = null
    private var stream: Stream? = null

    private var sessionJob: Job? = null
    private var sessionErrorJob: Job? = null
    private var streamJob: Job? = null
    private var streamErrorJob: Job? = null
    private var frameJob: Job? = null

    private val _sessionStatus = MutableStateFlow("IDLE")
    val sessionStatus = _sessionStatus.asStateFlow()

    private val _streamStatus = MutableStateFlow("STOPPED")
    val streamStatus = _streamStatus.asStateFlow()

    private val _frameCount = MutableStateFlow(0L)
    val frameCount = _frameCount.asStateFlow()

    private val _preview = MutableStateFlow<Bitmap?>(null)
    val preview = _preview.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    fun startSession() {
        if (session != null) return

        _error.value = null
        _frameCount.value = 0
        _preview.value = null
        _sessionStatus.value = "STARTING"

        Wearables.createSession(AutoDeviceSelector())
            .onSuccess { created ->

                session = created

                sessionErrorJob = scope.launch {
                    created.errors.collect { error ->
                        reportError(error.description)
                    }
                }

                sessionJob = scope.launch {
                    created.state.collect { state ->

                        _sessionStatus.value = state.name
                        Log.i(TAG, "Session state: $state")

                        when (state) {
                            DeviceSessionState.STARTED -> {
                                if (camera == null) {
                                    startCamera()
                                }
                            }

                            DeviceSessionState.STOPPED -> {
                                cleanup()
                            }

                            else -> Unit
                        }
                    }
                }

                created.start()
            }
            .onFailure { error, _ ->
                reportError(error.description)
                _sessionStatus.value = "IDLE"
            }
    }

    private suspend fun startCamera() {
        val current = session ?: return

        Wearables.checkPermissionStatus(Permission.CAMERA)
            .onSuccess { status ->

                if (status != PermissionStatus.Granted) {
                    reportError("DAT camera permission not granted")
                    stopSession()
                    return@onSuccess
                }

                if (session !== current ||
                    current.state.value != DeviceSessionState.STARTED
                ) {
                    return@onSuccess
                }

                current.addCamera(
                    StreamConfiguration(
                        videoQuality = VideoQuality.MEDIUM,
                        frameRate = 15,
                        compressVideo = false
                    )
                ).onSuccess { addedCamera ->

                    camera = addedCamera

                    val activeStream = addedCamera.stream
                    stream = activeStream

                    observeStream(activeStream)

                    activeStream.start()
                        .onFailure { error, _ ->
                            reportError(error.description)
                            stopSession()
                        }

                }.onFailure { error, _ ->
                    reportError(error.description)
                    stopSession()
                }

            }.onFailure { error, _ ->
                reportError(error.description)
                stopSession()
            }
    }

    private fun observeStream(activeStream: Stream) {

        streamJob = scope.launch {
            activeStream.state.collect { state ->
                _streamStatus.value = state.name
                Log.i(TAG, "Stream state: $state")

                if (state == StreamState.CLOSED) {
                    stopSession()
                }
            }
        }

        streamErrorJob = scope.launch {
            activeStream.errorStream.collect { error ->
                reportError(error.description)
            }
        }

        frameJob = scope.launch(Dispatchers.Default) {

            var count = 0L
            var lastPreviewTime = 0L

            activeStream.videoStream.collect { frame ->

                count++
                _frameCount.value = count

                val now = SystemClock.elapsedRealtime()

                if (!frame.isCompressed &&
                    now - lastPreviewTime >= 200L
                ) {
                    lastPreviewTime = now

                    try {
                        val bitmap =
                            FrameConverter.toGrayscaleBitmap(
                                frame.buffer,
                                frame.width,
                                frame.height
                            )

                        withContext(Dispatchers.Main.immediate) {
                            if (stream === activeStream &&
                                _sessionStatus.value != "STOPPING"
                            ) {
                                _preview.value = bitmap
                            }
                        }

                    } catch (e: CancellationException) {
                        throw e
                    } catch (e: Exception) {
                        Log.e(TAG, "Preview conversion failed", e)
                    }
                }

                if (count == 1L || count % 30L == 0L) {
                    Log.i(
                        TAG,
                        "Frame $count: " +
                            "${frame.width}x${frame.height}, " +
                            "bytes=${frame.buffer.remaining()}, " +
                            "compressed=${frame.isCompressed}"
                    )
                }
            }
        }
    }

    fun stopSession() {
        val current = session ?: return

        if (_sessionStatus.value == "STOPPING") return

        _sessionStatus.value = "STOPPING"
        current.stop()
    }

    private fun cleanup() {

        frameJob?.cancel()
        streamJob?.cancel()
        streamErrorJob?.cancel()
        sessionErrorJob?.cancel()
        sessionJob?.cancel()

        frameJob = null
        streamJob = null
        streamErrorJob = null
        sessionErrorJob = null
        sessionJob = null

        stream = null
        camera = null
        session = null

        _sessionStatus.value = "STOPPED"
        _streamStatus.value = "STOPPED"
        _preview.value = null

        Log.i(TAG, "Session resources released")
    }

    private fun reportError(message: String) {
        _error.value = message
        Log.e(TAG, message)
    }

    fun release() {
        session?.stop()
        cleanup()
        scope.cancel()
    }

    private companion object {
        const val TAG = "CameraSessionManager"
    }
}
