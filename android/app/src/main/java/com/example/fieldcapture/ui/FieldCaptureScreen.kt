
package com.example.fieldcapture.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.example.fieldcapture.device.MockGlassesManager
import com.example.fieldcapture.device.CameraSessionManager
import com.example.fieldcapture.quality.ImageQualityResult
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import java.util.Locale

@Composable
fun FieldCaptureScreen(
    manager: MockGlassesManager,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()

    val cameraManager = remember {
        CameraSessionManager()
    }

    DisposableEffect(cameraManager) {
        onDispose {
            cameraManager.release()
        }
    }

    val sessionStatus by cameraManager.sessionStatus.collectAsState()
    val streamStatus by cameraManager.streamStatus.collectAsState()
    val frameCount by cameraManager.frameCount.collectAsState()
    val cameraError by cameraManager.error.collectAsState()
    val preview by cameraManager.preview.collectAsState()
    val capturedPhoto by cameraManager.capturedPhoto.collectAsState()
    val isCapturing by cameraManager.isCapturing.collectAsState()
    val qualityResult by cameraManager.qualityResult.collectAsState()
    val isAnalyzing by cameraManager.isAnalyzing.collectAsState()

    var deviceId by remember {
        mutableStateOf<String?>(null)
    }

    var busy by remember {
        mutableStateOf(false)
    }

    var errorMessage by remember {
        mutableStateOf<String?>(null)
    }

    val sessionInactive =
        sessionStatus == "IDLE" ||
        sessionStatus == "STOPPED"

    val canCapture =
        streamStatus == "STREAMING" &&
        sessionStatus == "STARTED" &&
        !isCapturing &&
        !isAnalyzing

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {

        Text(
            text = "FieldCapture",
            style = MaterialTheme.typography.headlineLarge
        )

        Text("Hands-free field inspections")

        HorizontalDivider()

        Card(
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {

                Text(
                    text = "Mock Ray-Ban Meta",
                    style = MaterialTheme.typography.titleLarge
                )

                Text(
                    when {
                        busy -> "Processing..."
                        deviceId != null -> "Paired"
                        else -> "Not paired"
                    }
                )

                deviceId?.let {
                    Text(
                        text = "Device ID: $it",
                        style = MaterialTheme.typography.bodySmall
                    )
                }

                Button(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy && deviceId == null,
                    onClick = {
                        scope.launch {

                            busy = true
                            errorMessage = null

                            try {

                                deviceId = manager.connect()

                            } catch (e: CancellationException) {
                                throw e

                            } catch (e: Exception) {

                                errorMessage =
                                    e.message ?: "Pairing failed"

                            } finally {
                                busy = false
                            }
                        }
                    }
                ) {
                    Text("Connect Mock Glasses")
                }

                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy &&
                        deviceId != null &&
                        sessionInactive,
                    onClick = {
                        scope.launch {

                            busy = true
                            errorMessage = null

                            try {

                                manager.disconnect()
                                deviceId = null

                            } catch (e: CancellationException) {
                                throw e

                            } catch (e: Exception) {

                                errorMessage =
                                    e.message ?: "Disconnect failed"

                            } finally {
                                busy = false
                            }
                        }
                    }
                ) {
                    Text("Disconnect")
                }

                errorMessage?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        Card(
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {

                Text(
                    text = "Camera Session",
                    style = MaterialTheme.typography.titleLarge
                )

                Text("Session: $sessionStatus")
                Text("Stream: $streamStatus")
                Text("Frames received: $frameCount")

                if (streamStatus == "STREAMING") {
                    Text(
                        text = "Camera stream active",
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                preview?.let { bitmap ->

                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "Live camera preview",
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(
                                bitmap.width.toFloat() /
                                    bitmap.height.toFloat()
                            ),
                        contentScale = ContentScale.Fit
                    )
                }

                Button(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !busy &&
                        deviceId != null &&
                        sessionInactive,
                    onClick = {
                        cameraManager.startSession()
                    }
                ) {
                    Text("Start Session")
                }

                OutlinedButton(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !sessionInactive &&
                        sessionStatus != "STOPPING",
                    onClick = {
                        cameraManager.stopSession()
                    }
                ) {
                    Text("Stop Session")
                }

                HorizontalDivider()

                Button(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = canCapture,
                    onClick = {
                        cameraManager.capturePhoto()
                    }
                ) {
                    Text(
                        when {
                            isCapturing -> "Capturing..."
                            isAnalyzing -> "Analyzing..."
                            else -> "Capture Photo"
                        }
                    )
                }

                if (isCapturing || isAnalyzing) {

                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text(
                        if (isCapturing) {
                            "Capturing inspection photograph..."
                        } else {
                            "Running on-device quality checks..."
                        }
                    )
                }

                cameraError?.let {

                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        capturedPhoto?.let { bitmap ->

            Card(
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(
                    modifier = Modifier.padding(20.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {

                    Text(
                        text = "Captured Photo",
                        style = MaterialTheme.typography.titleLarge
                    )

                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "Captured inspection photo",
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(
                                bitmap.width.toFloat() /
                                    bitmap.height.toFloat()
                            ),
                        contentScale = ContentScale.Fit
                    )

                    Text(
                        "Resolution: ${bitmap.width} x ${bitmap.height}"
                    )

                    if (isAnalyzing) {

                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text("Analyzing image quality...")
                    }

                    qualityResult?.let { result ->
                        QualityResultCard(result)
                    }

                    if (!isAnalyzing && qualityResult == null) {
                        Text(
                            text = "Quality assessment unavailable.",
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = canCapture,
                        onClick = {
                            cameraManager.capturePhoto()
                        }
                    ) {
                        Text(
                            if (qualityResult?.accepted == false) {
                                "Retake Recommended"
                            } else {
                                "Retake Photo"
                            }
                        )
                    }

                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isCapturing && !isAnalyzing,
                        onClick = {
                            cameraManager.clearCapturedPhoto()
                        }
                    ) {
                        Text("Discard Photo")
                    }
                }
            }
        }

        Text(
            text = "Development Mode | Meta DAT 1.0.0",
            style = MaterialTheme.typography.bodySmall
        )
    }
}

@Composable
private fun QualityResultCard(
    result: ImageQualityResult
) {

    val containerColor =
        if (result.accepted) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.errorContainer
        }

    val contentColor =
        if (result.accepted) {
            MaterialTheme.colorScheme.onPrimaryContainer
        } else {
            MaterialTheme.colorScheme.onErrorContainer
        }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = containerColor,
            contentColor = contentColor
        )
    ) {

        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {

            Text(
                text = "Image Quality Assessment",
                style = MaterialTheme.typography.titleMedium
            )

            Text(
                text = if (result.accepted) {
                    "ACCEPTED"
                } else {
                    "RETAKE RECOMMENDED"
                },
                style = MaterialTheme.typography.headlineSmall
            )

            HorizontalDivider()

            Text(
                "Brightness: ${formatMetric(result.brightness)} / 255"
            )

            Text(
                "Sharpness: ${formatMetric(result.blurScore)}"
            )

            Text(
                "Edge density: ${formatMetric(result.edgeDensity * 100)}%"
            )

            Text(
                "Center edge density: " +
                    "${formatMetric(result.centerEdgeDensity * 100)}%"
            )

            HorizontalDivider()

            if (result.accepted) {

                Text("Lighting: Passed")
                Text("Sharpness: Passed")
                Text("Framing heuristic: Passed")

                Text(
                    "Photo passed the initial quality checks."
                )

            } else {

                Text(
                    text = "Detected Issues",
                    style = MaterialTheme.typography.titleMedium
                )

                result.issues.forEach { issue ->

                    val readableIssue = when (issue) {

                        "LOW_LIGHT" ->
                            "Insufficient lighting"

                        "OVEREXPOSED" ->
                            "Potential overexposure"

                        "BLURRY_IMAGE" ->
                            "Potentially blurry photograph"

                        "POSSIBLE_POOR_FRAMING" ->
                            "Possible poor framing"

                        else -> issue
                    }

                    Text("- $readableIssue")
                }

                HorizontalDivider()

                Text(
                    text = "Recommendations",
                    style = MaterialTheme.typography.titleMedium
                )

                result.recommendations.forEach { recommendation ->
                    Text("- $recommendation")
                }
            }

            Text(
                text = "Processed locally on device",
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

private fun formatMetric(value: Double): String {
    return String.format(Locale.US, "%.2f", value)
}
