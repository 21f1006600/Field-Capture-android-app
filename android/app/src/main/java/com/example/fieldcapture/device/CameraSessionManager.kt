
package com.example.fieldcapture.device

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.os.SystemClock
import android.util.Log
import com.example.fieldcapture.quality.ImageQualityAnalyzer
import com.example.fieldcapture.quality.ImageQualityResult
import com.meta.wearable.dat.camera.Camera
import com.meta.wearable.dat.camera.Stream
import com.meta.wearable.dat.camera.addCamera
import com.meta.wearable.dat.camera.types.PhotoData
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
    private var captureJob: Job? = null

    private val _sessionStatus = MutableStateFlow("IDLE")
    val sessionStatus = _sessionStatus.asStateFlow()

    private val _streamStatus = MutableStateFlow("STOPPED")
    val streamStatus = _streamStatus.asStateFlow()

    private val _frameCount = MutableStateFlow(0L)
    val frameCount = _frameCount.asStateFlow()

    private val _preview = MutableStateFlow<Bitmap?>(null)
    val preview = _preview.asStateFlow()

    private val _capturedPhoto = MutableStateFlow<Bitmap?>(null)
    val capturedPhoto = _capturedPhoto.asStateFlow()

    private val _isCapturing = MutableStateFlow(false)
    val isCapturing = _isCapturing.asStateFlow()

    private val _qualityResult =
        MutableStateFlow<ImageQualityResult?>(null)

    val qualityResult = _qualityResult.asStateFlow()

    private val _isAnalyzing = MutableStateFlow(false)
    val isAnalyzing = _isAnalyzing.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    fun startSession() {

        if (session != null) return

        _error.value = null
        _frameCount.value = 0
        _preview.value = null
        _capturedPhoto.value = null
        _qualityResult.value = null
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

    fun capturePhoto() {

        val activeStream = stream ?: return

        if (_streamStatus.value != "STREAMING") return
        if (_sessionStatus.value != "STARTED") return
        if (_isCapturing.value) return
        if (_isAnalyzing.value) return

        _isCapturing.value = true
        _error.value = null
        _capturedPhoto.value = null
        _qualityResult.value = null

        captureJob = scope.launch {

            try {

                activeStream.capturePhoto()
                    .onSuccess { photoData ->

                        val bitmap = withContext(Dispatchers.Default) {
                            decodePhoto(photoData)
                        }

                        if (stream !== activeStream ||
                            _sessionStatus.value != "STARTED"
                        ) {
                            return@onSuccess
                        }

                        if (bitmap == null) {

                            reportError(
                                "Failed to decode captured photo"
                            )

                            return@onSuccess
                        }

                        _capturedPhoto.value = bitmap

                        Log.i(
                            TAG,
                            "Photo captured: " +
                                "${bitmap.width}x${bitmap.height}"
                        )

                        _isAnalyzing.value = true
                        _isCapturing.value = false

                        val analysisStart =
                            SystemClock.elapsedRealtime()

                        val result = withContext(Dispatchers.Default) {
                            ImageQualityAnalyzer.analyze(bitmap)
                        }

                        val analysisTime =
                            SystemClock.elapsedRealtime() -
                                analysisStart

                        if (stream === activeStream &&
                            _sessionStatus.value == "STARTED"
                        ) {

                            _qualityResult.value = result

                            Log.i(
                                TAG,
                                "Quality analysis: " +
                                    "accepted=${result.accepted}, " +
                                    "brightness=${result.brightness}, " +
                                    "blurScore=${result.blurScore}, " +
                                    "edgeDensity=${result.edgeDensity}, " +
                                    "centerEdgeDensity=" +
                                    "${result.centerEdgeDensity}, " +
                                    "issues=${result.issues}, " +
                                    "latency=${analysisTime}ms"
                            )
                        }
                    }
                    .onFailure { error, _ ->
                        reportError(error.description)
                    }

            } catch (e: CancellationException) {
                throw e

            } catch (e: Exception) {

                reportError(
                    e.message ?: "Capture or quality analysis failed"
                )

            } finally {

                _isCapturing.value = false
                _isAnalyzing.value = false
            }
        }
    }

    private fun decodePhoto(photoData: PhotoData): Bitmap? {

        return when (photoData) {

            is PhotoData.Bitmap -> {
                photoData.bitmap
            }

            is PhotoData.HEIC -> {

                val buffer = photoData.data.duplicate()
                buffer.rewind()

                val bytes = ByteArray(buffer.remaining())
                buffer.get(bytes)

                BitmapFactory.decodeByteArray(
                    bytes,
                    0,
                    bytes.size
                )
            }
        }
    }

    fun clearCapturedPhoto() {

        if (_isCapturing.value || _isAnalyzing.value) return

        _capturedPhoto.value = null
        _qualityResult.value = null
    }

    fun stopSession() {

        val current = session ?: return

        if (_sessionStatus.value == "STOPPING") return

        _sessionStatus.value = "STOPPING"

        captureJob?.cancel()

        current.stop()
    }

    private fun cleanup() {

        captureJob?.cancel()
        frameJob?.cancel()
        streamJob?.cancel()
        streamErrorJob?.cancel()
        sessionErrorJob?.cancel()
        sessionJob?.cancel()

        captureJob = null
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
        _isCapturing.value = false
        _isAnalyzing.value = false

        Log.i(TAG, "Session resources released")
    }

    private fun reportError(message: String) {

        _error.value = message
        Log.e(TAG, message)
    }

    fun release() {

        session?.stop()
        cleanup()

        _capturedPhoto.value = null
        _qualityResult.value = null

        scope.cancel()
    }

    private companion object {
        const val TAG = "CameraSessionManager"
    }
}
