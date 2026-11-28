package com.example.fieldcapture.ui

import android.Manifest
import com.example.fieldcapture.network.FieldCaptureApiClient
import org.json.JSONObject
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.example.fieldcapture.device.MockGlassesManager
import com.example.fieldcapture.device.CameraSessionManager
import com.example.fieldcapture.quality.ImageQualityResult
import com.example.fieldcapture.voice.SpeechRecognitionManager
import com.example.fieldcapture.voice.VoiceCommand
import com.example.fieldcapture.voice.VoiceCommandParser
import com.example.fieldcapture.voice.VoiceCommandType
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException
import java.util.Locale

@Composable
fun FieldCaptureScreen(
    manager: MockGlassesManager,
    modifier: Modifier = Modifier
) {

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val cameraManager = remember {
        CameraSessionManager()
    }

    val speechManager = remember(context) {
        SpeechRecognitionManager(context)
    }

    DisposableEffect(cameraManager, speechManager) {
        onDispose {
            speechManager.release()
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

    val isListening by speechManager.isListening.collectAsState()
    val recognizedText by speechManager.recognizedText.collectAsState()
    val partialText by speechManager.partialText.collectAsState()
    val speechError by speechManager.error.collectAsState()

    var deviceId by remember {
        mutableStateOf<String?>(null)
    }

    var busy by remember {
        mutableStateOf(false)
    }

    var errorMessage by remember {
        mutableStateOf<String?>(null)
    }

    var microphoneGranted by remember {
        mutableStateOf(speechManager.hasPermission())
    }

    var voiceMessage by remember {
        mutableStateOf<String?>(null)
    }

    var voiceCommandError by remember {
        mutableStateOf<String?>(null)
    }

    var lastCommand by remember {
        mutableStateOf<VoiceCommand?>(null)
    }

    var captureContext by remember {
        mutableStateOf<VoiceCommand?>(null)
    }

    val inspectionNotes = remember {
        mutableStateListOf<String>()
    }

    val api = remember { FieldCaptureApiClient() }
    var backendStatus by remember { mutableStateOf("Checking...") }
    var healthAttempt by remember { mutableIntStateOf(0) }
    var photoAttempt by remember { mutableIntStateOf(0) }
    var photoResult by remember { mutableStateOf<JSONObject?>(null) }
    var photoError by remember { mutableStateOf<String?>(null) }
    var photoLoading by remember { mutableStateOf(false) }
    val noteResults = remember { mutableStateMapOf<Int, JSONObject>() }
    val noteErrors = remember { mutableStateMapOf<Int, String>() }
    val notePending = remember { mutableStateMapOf<Int, Boolean>() }

    LaunchedEffect(healthAttempt) {
        backendStatus = "Checking..."
        try {
            backendStatus = if (api.checkHealth().optString("status") == "healthy")
                "Connected" else "Unexpected backend response"
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { backendStatus = "Unavailable: ${e.message}" }
    }

    LaunchedEffect(capturedPhoto, qualityResult, captureContext, photoAttempt) {
        photoResult = null
        photoError = null
        photoLoading = false
        val photo = capturedPhoto ?: return@LaunchedEffect
        val command = captureContext ?: return@LaunchedEffect
        if (qualityResult?.accepted != true) return@LaunchedEffect
        photoLoading = true
        try {
            photoResult = when (command.type) {
                VoiceCommandType.CAPTURE_NAMEPLATE -> api.extractNameplate(photo)
                VoiceCommandType.CAPTURE_DAMAGE -> api.extractDamage(
                    photo, requireNotNull(command.room), requireNotNull(command.surface))
                else -> null
            }
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { photoError = e.message ?: "Extraction failed" }
        finally { photoLoading = false }
    }

    fun extractNoteAt(index: Int) {
        if (notePending[index] == true) return
        val note = inspectionNotes[index]
        notePending[index] = true
        noteErrors.remove(index)
        scope.launch {
            try { noteResults[index] = api.extractNote(note) }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { noteErrors[index] = e.message ?: "Note extraction failed" }
            finally { notePending.remove(index) }
        }
    }

    val sessionInactive =
        sessionStatus == "IDLE" ||
        sessionStatus == "STOPPED"

    val canCapture =
        streamStatus == "STREAMING" &&
        sessionStatus == "STARTED" &&
        !isCapturing &&
        !isAnalyzing && !photoLoading

    fun executeVoiceCommand(text: String) {

        val command = VoiceCommandParser.parse(text)

        lastCommand = command
        voiceMessage = null
        voiceCommandError = null

        when (command.type) {

            VoiceCommandType.CAPTURE_NAMEPLATE,
            VoiceCommandType.CAPTURE_DAMAGE -> {

                val cameraReady =
                    cameraManager.sessionStatus.value == "STARTED" &&
                    cameraManager.streamStatus.value == "STREAMING" &&
                    !cameraManager.isCapturing.value &&
                    !cameraManager.isAnalyzing.value && !photoLoading

                if (!cameraReady) {

                    voiceCommandError =
                        "Camera is not ready. Start the session " +
                            "or wait for the current capture to finish."

                    return
                }

                captureContext = command

                voiceMessage =
                    if (
                        command.type ==
                        VoiceCommandType.CAPTURE_NAMEPLATE
                    ) {
                        "Nameplate capture requested."
                    } else {
                        "Damage capture requested: " +
                            "${command.room}, ${command.surface}"
                    }

                cameraManager.capturePhoto()
            }

            VoiceCommandType.ADD_NOTE -> {

                command.note?.let { note ->

                    inspectionNotes.add(note)
                    extractNoteAt(inspectionNotes.lastIndex)

                    voiceMessage = "Inspection note added."
                }
            }

            VoiceCommandType.UNKNOWN -> {

                voiceCommandError =
                    command.error ?: "Unknown voice command"
            }
        }
    }

    val currentCommandHandler by rememberUpdatedState(
        newValue = { text: String ->
            executeVoiceCommand(text)
        }
    )

    fun startVoiceRecognition() {

        voiceMessage = null
        voiceCommandError = null
        lastCommand = null

        speechManager.startListening { text ->
            currentCommandHandler(text)
        }
    }

    val permissionLauncher =
        rememberLauncherForActivityResult(
            contract = ActivityResultContracts.RequestPermission()
        ) { granted ->

            microphoneGranted = granted

            if (granted) {

                startVoiceRecognition()

            } else {

                voiceCommandError =
                    "Microphone permission denied. " +
                        "Enable it in Android application settings."
            }
        }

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

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("AI Backend", style = MaterialTheme.typography.titleLarge)
                Text(backendStatus)
                OutlinedButton(onClick = { healthAttempt++ }, enabled = backendStatus != "Checking...") {
                    Text("Check Connection")
                }
            }
        }

        // Mock glasses connection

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

        // Voice command controls

        Card(
            modifier = Modifier.fillMaxWidth()
        ) {

            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {

                Text(
                    text = "Voice Commands",
                    style = MaterialTheme.typography.titleLarge
                )

                Text(
                    if (microphoneGranted) {
                        "Microphone permission granted"
                    } else {
                        "Microphone permission required"
                    }
                )

                Text(
                    if (speechManager.isAvailable()) {
                        "Speech recognition available"
                    } else {
                        "Speech recognition unavailable"
                    },
                    style = MaterialTheme.typography.bodySmall
                )

                Button(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = !isListening &&
                        !isCapturing &&
                        !isAnalyzing && !photoLoading,
                    onClick = {

                        microphoneGranted =
                            speechManager.hasPermission()

                        if (microphoneGranted) {

                            startVoiceRecognition()

                        } else {

                            permissionLauncher.launch(
                                Manifest.permission.RECORD_AUDIO
                            )
                        }
                    }
                ) {

                    Text(
                        if (isListening) {
                            "Listening..."
                        } else {
                            "Start Listening"
                        }
                    )
                }

                if (isListening) {

                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth()
                    )

                    Text("Speak your inspection command")

                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            speechManager.stopListening()
                        }
                    ) {
                        Text("Finish Speaking")
                    }

                    OutlinedButton(
                        modifier = Modifier.fillMaxWidth(),
                        onClick = {
                            speechManager.cancelListening()
                        }
                    ) {
                        Text("Cancel Listening")
                    }
                }

                if (partialText.isNotBlank()) {

                    Text(
                        text = "Listening: $partialText",
                        style = MaterialTheme.typography.bodyMedium
                    )
                }

                if (recognizedText.isNotBlank()) {

                    HorizontalDivider()

                    Text(
                        text = "Recognized Speech",
                        style = MaterialTheme.typography.titleMedium
                    )

                    Text(recognizedText)
                }

                lastCommand?.let { command ->

                    HorizontalDivider()

                    Text(
                        text = "Detected Command",
                        style = MaterialTheme.typography.titleMedium
                    )

                    Text(
                        when (command.type) {

                            VoiceCommandType.CAPTURE_NAMEPLATE ->
                                "Intent: Capture nameplate"

                            VoiceCommandType.CAPTURE_DAMAGE ->
                                "Intent: Capture damage"

                            VoiceCommandType.ADD_NOTE ->
                                "Intent: Add inspection note"

                            VoiceCommandType.UNKNOWN ->
                                "Intent: Unknown command"
                        }
                    )

                    command.room?.let {
                        Text("Room: $it")
                    }

                    command.surface?.let {
                        Text("Surface: $it")
                    }

                    command.note?.let {
                        Text("Note: $it")
                    }
                }

                voiceMessage?.let {

                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                voiceCommandError?.let {

                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                speechError?.let {

                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error
                    )
                }

                HorizontalDivider()

                Text(
                    text = "Supported Commands",
                    style = MaterialTheme.typography.titleMedium
                )

                Text("Capture nameplate")
                Text("Capture damage kitchen wall")
                Text("Note water leakage near window")

                Text(
                    text = "Audio source: Phone microphone",
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }

        // Camera session controls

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

                        captureContext = null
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

                        speechManager.cancelListening()
                        cameraManager.stopSession()
                    }
                ) {
                    Text("Stop Session")
                }

                HorizontalDivider()

                Button(
                    modifier = Modifier.fillMaxWidth(),
                    enabled = canCapture && !isListening,
                    onClick = {

                        captureContext = null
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

        // Captured photo and inspection metadata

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

                    captureContext?.let { command ->

                        HorizontalDivider()

                        Text(
                            text = "Inspection Context",
                            style = MaterialTheme.typography.titleMedium
                        )

                        Text(
                            when (command.type) {

                                VoiceCommandType.CAPTURE_NAMEPLATE ->
                                    "Capture type: Nameplate"

                                VoiceCommandType.CAPTURE_DAMAGE ->
                                    "Capture type: Damage"

                                else ->
                                    "Capture type: General"
                            }
                        )

                        command.room?.let {
                            Text("Room: $it")
                        }

                        command.surface?.let {
                            Text("Surface: $it")
                        }

                        Text("Capture source: Voice command")
                    }

                    if (isAnalyzing) {

                        LinearProgressIndicator(
                            modifier = Modifier.fillMaxWidth()
                        )

                        Text("Analyzing image quality...")
                    }

                    qualityResult?.let { result ->

                        QualityResultCard(result)
                    }

                    if (photoLoading) {
                        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                        Text("Extracting inspection fields with Gemini...")
                    }
                    photoResult?.let { ExtractionResultCard(it) }
                    photoError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = { photoAttempt++ }, enabled = !photoLoading) {
                            Text("Retry Extraction")
                        }
                    }
                    if (qualityResult?.accepted == true && captureContext == null) {
                        Text("General photo: use a nameplate or damage voice command for AI extraction.")
                    }

                    if (!isAnalyzing && qualityResult == null) {

                        Text(
                            text = "Quality assessment unavailable.",
                            color = MaterialTheme.colorScheme.error
                        )
                    }

                    Button(
                        modifier = Modifier.fillMaxWidth(),
                        enabled = canCapture && !isListening,
                        onClick = {

                            // Preserve existing inspection context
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
                        enabled = !isCapturing && !isAnalyzing && !photoLoading,
                        onClick = {

                            cameraManager.clearCapturedPhoto()
                            captureContext = null
                        }
                    ) {
                        Text("Discard Photo")
                    }
                }
            }
        }

        // Inspection notes

        Card(
            modifier = Modifier.fillMaxWidth()
        ) {

            Column(
                modifier = Modifier.padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {

                Text(
                    text = "Inspection Notes",
                    style = MaterialTheme.typography.titleLarge
                )

                Text("Total notes: ${inspectionNotes.size}")

                if (inspectionNotes.isEmpty()) {

                    Text(
                        "No inspection notes recorded yet."
                    )

                } else {

                    inspectionNotes.forEachIndexed { index, note ->

                        HorizontalDivider()

                        Text(
                            text = "Note ${index + 1}",
                            style = MaterialTheme.typography.titleMedium
                        )

                        Text(note)
                        if (notePending[index] == true) {
                            LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
                            Text("Structuring note...")
                        }
                        noteResults[index]?.let { ExtractionResultCard(it) }
                        noteErrors[index]?.let {
                            Text(it, color = MaterialTheme.colorScheme.error)
                            OutlinedButton(onClick = { extractNoteAt(index) }) { Text("Retry Note") }
                        }
                    }
                }

                Text(
                    text = "Notes are temporarily stored in memory.",
                    style = MaterialTheme.typography.bodySmall
                )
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

@Composable
private fun ExtractionResultCard(response: JSONObject) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("AI Extraction", style = MaterialTheme.typography.titleMedium)
            val type = response.optString("capture_type")
            Text("Type: $type")
            val fields = response.optJSONObject(type)
            if (fields != null) {
                val keys = fields.keys()
                while (keys.hasNext()) {
                    val key = keys.next()
                    val field = fields.optJSONObject(key) ?: continue
                    val value = if (field.isNull("value")) "Unknown" else field.optString("value")
                    val confidence = field.optDouble("confidence", 0.0) * 100
                    Text(key.replace('_', ' ').replaceFirstChar { it.uppercase() },
                        style = MaterialTheme.typography.titleSmall)
                    Text(value)
                    Text("Model confidence: ${formatMetric(confidence)}%")
                    if (!field.isNull("evidence")) Text("Evidence: ${field.optString("evidence")}")
                }
            }
            val warnings = response.optJSONArray("warnings")
            if (warnings != null) {
                for (i in 0 until warnings.length()) {
                    Text(warnings.optString(i), color = MaterialTheme.colorScheme.error)
                }
            }
            Text("Model: ${response.optString("model")}")
            Text("Backend extraction: ${formatMetric(response.optDouble("latency_ms", 0.0))} ms")
            Text("Confidence is model-reported, not independently calibrated.",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}
