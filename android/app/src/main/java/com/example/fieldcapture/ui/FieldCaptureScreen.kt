package com.example.fieldcapture.ui

import android.Manifest
import com.example.fieldcapture.storage.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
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

    val api = remember { FieldCaptureApiClient() }
    val repository = remember(context) { InspectionRepository(context) }
    val processor = remember(repository, api) { OfflineUploadProcessor(repository, api) }
    var jobs by remember { mutableStateOf<List<InspectionJob>>(emptyList()) }
    var selectedId by remember { mutableStateOf<String?>(null) }
    var records by remember { mutableStateOf<List<InspectionRecord>>(emptyList()) }
    var propertyName by remember { mutableStateOf("") }
    var storageError by remember { mutableStateOf<String?>(null) }
    var initialized by remember { mutableStateOf(false) }
    var saving by remember { mutableStateOf(false) }
    var uploading by remember { mutableStateOf(false) }
    var backendStatus by remember { mutableStateOf("Checking...") }
    var healthAttempt by remember { mutableIntStateOf(0) }
    var photoAttempt by remember { mutableIntStateOf(0) }
    var savedPhoto by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    var savedRecordId by remember { mutableStateOf<String?>(null) }
    var photoError by remember { mutableStateOf<String?>(null) }
    val photoLoading = saving
    val photoResult = records.firstOrNull { it.recordId == savedRecordId }
        ?.extractionJson?.let { runCatching { JSONObject(it) }.getOrNull() }

    suspend fun refreshRecords() {
        val id = selectedId
        val loaded = if (id == null) emptyList() else repository.getRecords(id)
        if (selectedId == id) records = loaded
    }

    suspend fun uploadPending() {
        if (!initialized || uploading) return
        uploading = true
        try {
            processor.processPendingUploads()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { storageError = e.message ?: "Upload queue failed" }
        finally { uploading = false }
        refreshRecords()
    }

    LaunchedEffect(repository) {
        try {
            processor.recoverInterruptedUploads()
            jobs = repository.getJobs()
            selectedId = jobs.firstOrNull { it.status == "ACTIVE" }?.jobId
            refreshRecords()
            initialized = true
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { storageError = e.message ?: "Storage initialization failed" }
    }

    LaunchedEffect(initialized) {
        if (!initialized) return@LaunchedEffect
        while (true) {
            try { uploadPending() }
            catch (e: CancellationException) { throw e }
            catch (e: Exception) { storageError = e.message ?: "Queue refresh failed" }
            delay(30000)
        }
    }

    LaunchedEffect(healthAttempt) {
        backendStatus = "Checking..."
        try {
            backendStatus = if (api.checkHealth().optString("status") == "healthy")
                "Connected" else "Unexpected backend response"
            if (backendStatus == "Connected") uploadPending()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { backendStatus = "Unavailable: ${e.message}" }
    }

    LaunchedEffect(capturedPhoto, qualityResult, photoAttempt) {
        val photo = capturedPhoto ?: return@LaunchedEffect
        val command = captureContext ?: return@LaunchedEffect
        val quality = qualityResult ?: return@LaunchedEffect
        if (!quality.accepted || savedPhoto === photo) return@LaunchedEffect
        val jobId = selectedId ?: return@LaunchedEffect
        val type = when (command.type) {
            VoiceCommandType.CAPTURE_NAMEPLATE -> "nameplate"
            VoiceCommandType.CAPTURE_DAMAGE -> "damage"
            else -> return@LaunchedEffect
        }
        saving = true
        photoError = null
        try {
            val metrics = JSONObject()
                .put("accepted", quality.accepted)
                .put("brightness", quality.brightness)
                .put("blur_score", quality.blurScore)
                .put("edge_density", quality.edgeDensity)
                .put("center_edge_density", quality.centerEdgeDensity)
                .put("issues", JSONArray(quality.issues))
                .put("recommendations", JSONArray(quality.recommendations))
            savedRecordId = repository.saveCapture(jobId, type, photo,
                command.room, command.surface, command.rawText, metrics)
            savedPhoto = photo
            refreshRecords()
        } catch (e: CancellationException) { throw e }
        catch (e: Exception) { photoError = e.message ?: "Local save failed" }
        finally { saving = false }
        if (savedPhoto === photo) scope.launch { uploadPending() }
    }

    var exportJobId by remember { mutableStateOf<String?>(null) }
    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri ->
        if (uri != null) {
            val id = exportJobId
            scope.launch {
                try {
                    val job = repository.getJobs().first { it.jobId == id }
                    val json = JobExporter.exportAsString(job, repository.getRecords(job.jobId))
                    withContext(Dispatchers.IO) {
                        requireNotNull(context.contentResolver.openOutputStream(uri, "wt"))
                            .use { it.write(json.toByteArray(Charsets.UTF_8)) }
                    }
                    voiceMessage = "Job JSON exported"
                } catch (e: CancellationException) { throw e }
                catch (e: Exception) { storageError = e.message ?: "Export failed" }
            }
        }
    }

    val sessionInactive =
        sessionStatus == "IDLE" ||
        sessionStatus == "STOPPED"

    val canCapture =
        streamStatus == "STREAMING" &&
        sessionStatus == "STARTED" &&
        !isCapturing &&
        !isAnalyzing && !photoLoading && selectedId != null && initialized

    fun executeVoiceCommand(text: String) {

        val command = VoiceCommandParser.parse(text)

        lastCommand = command
        voiceMessage = null
        voiceCommandError = null

        if (!initialized || selectedId == null || saving) {
            voiceCommandError = "Create or select an inspection job first, and wait for local saves."
            return
        }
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

                savedRecordId = null
                photoError = null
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

                    val id = selectedId ?: return
                    saving = true
                    scope.launch {
                        try {
                            repository.saveNote(id, note, command.rawText)
                            refreshRecords()
                            voiceMessage = "Inspection note saved locally."
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { voiceCommandError = e.message ?: "Note save failed" }
                        finally { saving = false }
                        uploadPending()
                    }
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

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Inspection Jobs", style = MaterialTheme.typography.titleLarge)
                OutlinedTextField(value = propertyName, onValueChange = { propertyName = it },
                    label = { Text("Property / job name") }, modifier = Modifier.fillMaxWidth())
                Button(enabled = initialized && !saving && !isCapturing && !isAnalyzing && !isListening && propertyName.isNotBlank(), onClick = {
                    saving = true
                    scope.launch {
                        try {
                            val job = repository.createJob(propertyName)
                            jobs = repository.getJobs()
                            selectedId = job.jobId
                            savedRecordId = null
                            cameraManager.clearCapturedPhoto()
                            captureContext = null
                            propertyName = ""
                            refreshRecords()
                        } catch (e: CancellationException) { throw e }
                        catch (e: Exception) { storageError = e.message ?: "Job creation failed" }
                        finally { saving = false }
                    }
                }) { Text("Create Job") }
                jobs.forEach { job ->
                    OutlinedButton(enabled = job.status == "ACTIVE" && job.jobId != selectedId && !saving && !isCapturing && !isAnalyzing && !isListening,
                        onClick = {
                            selectedId = job.jobId
                            savedRecordId = null
                            cameraManager.clearCapturedPhoto()
                            captureContext = null
                            records = emptyList()
                            scope.launch { refreshRecords() }
                        }) { Text(if (job.jobId == selectedId) "Selected: ${job.propertyName}" else job.propertyName) }
                }
                Text("Saved: ${records.size} | Pending: ${records.count { it.uploadStatus == "PENDING" }} | Completed: ${records.count { it.uploadStatus == "COMPLETED" }} | Failed: ${records.count { it.uploadStatus == "FAILED" }}")
                OutlinedButton(enabled = initialized && !uploading, onClick = { scope.launch { uploadPending() } }) {
                    Text(if (uploading) "Uploading..." else "Retry Pending Uploads")
                }
                OutlinedButton(enabled = selectedId != null && !saving, onClick = {
                    exportJobId = selectedId
                    exportLauncher.launch("fieldcapture-${selectedId}.json")
                }) { Text("Export Job JSON") }
                storageError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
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
                        !isAnalyzing && !photoLoading && selectedId != null && initialized,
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
                        Text("Saving inspection locally...")
                    }
                    if (savedPhoto === bitmap) {
                        Text("Saved locally. Upload status: ${records.firstOrNull { it.recordId == savedRecordId }?.uploadStatus ?: "PENDING"}")
                        photoResult?.let { ExtractionResultCard(it) }
                    }
                    photoError?.let {
                        Text(it, color = MaterialTheme.colorScheme.error)
                        OutlinedButton(onClick = { photoAttempt++ }, enabled = !photoLoading) {
                            Text("Retry Local Save")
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
                        enabled = !isCapturing && !isAnalyzing && !photoLoading && selectedId != null && initialized,
                        onClick = {

                            cameraManager.clearCapturedPhoto()
                            captureContext = null
                        }
                    ) {
                        Text("Clear Preview (saved records retained)")
                    }
                }
            }
        }

        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Saved Inspection Records", style = MaterialTheme.typography.titleLarge)
                if (records.isEmpty()) Text("No records saved for this job.")
                records.forEach { record ->
                    HorizontalDivider()
                    Text("${record.captureType} | ${record.uploadStatus}", style = MaterialTheme.typography.titleMedium)
                    record.room?.let { Text("Room: $it") }
                    record.surface?.let { Text("Surface: $it") }
                    record.originalNote?.let { Text(it) }
                    record.lastError?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    record.extractionJson?.let { raw ->
                        val result = runCatching { JSONObject(raw) }.getOrNull()
                        if (result != null) {
                            ExtractionResultCard(result)
                            EstimateMapper.mapExtraction(result).forEach { item ->
                                Text("${item.code}: ${item.description} (review required)")
                            }
                        }
                    }
                }
                Text("Records are stored locally on this device.")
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
