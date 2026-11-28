package com.example.fieldcapture.voice

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.util.Log
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class SpeechRecognitionManager(context: Context) {

    private val appContext = context.applicationContext
    private var recognizer: SpeechRecognizer? = null

    private val _isListening = MutableStateFlow(false)
    val isListening = _isListening.asStateFlow()

    private val _recognizedText = MutableStateFlow("")
    val recognizedText = _recognizedText.asStateFlow()

    private val _partialText = MutableStateFlow("")
    val partialText = _partialText.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    fun isAvailable(): Boolean {
        return SpeechRecognizer.isRecognitionAvailable(appContext)
    }

    fun hasPermission(): Boolean {
        return ContextCompat.checkSelfPermission(
            appContext,
            Manifest.permission.RECORD_AUDIO
        ) == PackageManager.PERMISSION_GRANTED
    }

    fun startListening(
        onResult: (String) -> Unit
    ) {
        if (_isListening.value) return

        _error.value = null
        _recognizedText.value = ""
        _partialText.value = ""

        if (!hasPermission()) {
            reportError("Microphone permission is required")
            return
        }

        if (!isAvailable()) {
            reportError("Speech recognition is unavailable")
            return
        }

        try {
            recognizer?.destroy()

            recognizer = SpeechRecognizer.createSpeechRecognizer(
                appContext
            )

            recognizer?.setRecognitionListener(
                object : RecognitionListener {

                    override fun onReadyForSpeech(params: Bundle?) {
                        _isListening.value = true
                        Log.i(TAG, "Ready for speech")
                    }

                    override fun onBeginningOfSpeech() {
                        Log.i(TAG, "Speech detected")
                    }

                    override fun onRmsChanged(rmsdB: Float) {
                        // Audio intensity callback
                    }

                    override fun onBufferReceived(buffer: ByteArray?) {
                        // Raw audio is not stored
                    }

                    override fun onEndOfSpeech() {
                        Log.i(TAG, "Speech ended")
                    }

                    override fun onError(error: Int) {
                        _isListening.value = false
                        _partialText.value = ""

                        reportError(getErrorMessage(error))
                    }

                    override fun onResults(results: Bundle?) {
                        _isListening.value = false
                        _partialText.value = ""

                        val matches = results?.getStringArrayList(
                            SpeechRecognizer.RESULTS_RECOGNITION
                        )

                        val candidates = matches.orEmpty()
                            .map { it.trim() }
                            .filter { it.isNotBlank() }

                        val text = candidates.firstOrNull {
                            VoiceCommandParser.parse(it).type != VoiceCommandType.UNKNOWN
                        } ?: candidates.firstOrNull().orEmpty()

                        if (text.isBlank()) {
                            reportError("No speech recognized")
                            return
                        }

                        _recognizedText.value = text

                        Log.i(TAG, "Recognized speech")

                        onResult(text)
                    }

                    override fun onPartialResults(
                        partialResults: Bundle?
                    ) {
                        val matches =
                            partialResults?.getStringArrayList(
                                SpeechRecognizer.RESULTS_RECOGNITION
                            )

                        _partialText.value =
                            matches?.firstOrNull().orEmpty()
                    }

                    override fun onEvent(
                        eventType: Int,
                        params: Bundle?
                    ) {
                        // Additional recognition events
                    }
                }
            )

            val intent = Intent(
                RecognizerIntent.ACTION_RECOGNIZE_SPEECH
            ).apply {

                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                    RecognizerIntent.LANGUAGE_MODEL_FREE_FORM
                )

                putExtra(
                    RecognizerIntent.EXTRA_LANGUAGE,
                    "en-IN"
                )

                putExtra(
                    RecognizerIntent.EXTRA_PARTIAL_RESULTS,
                    true
                )

                putExtra(
                    RecognizerIntent.EXTRA_MAX_RESULTS,
                    3
                )

                // Best-effort hints; recognition services may ignore them.
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_COMPLETE_SILENCE_LENGTH_MILLIS, 1800L)
                putExtra(RecognizerIntent.EXTRA_SPEECH_INPUT_POSSIBLY_COMPLETE_SILENCE_LENGTH_MILLIS, 1200L)
            }

            _isListening.value = true

            recognizer?.startListening(intent)

            Log.i(TAG, "Speech recognition started")

        } catch (e: Exception) {
            _isListening.value = false

            reportError(
                e.message ?: "Failed to start speech recognition"
            )
        }
    }

    fun stopListening() {
        recognizer?.stopListening()
    }

    fun cancelListening() {
        recognizer?.cancel()

        _isListening.value = false
        _partialText.value = ""

        Log.i(TAG, "Speech recognition cancelled")
    }

    fun release() {
        recognizer?.cancel()
        recognizer?.destroy()
        recognizer = null

        _isListening.value = false
        _partialText.value = ""

        Log.i(TAG, "Speech recognition resources released")
    }

    private fun reportError(message: String) {
        _error.value = message
        Log.e(TAG, message)
    }

    private fun getErrorMessage(error: Int): String {
        return when (error) {

            SpeechRecognizer.ERROR_AUDIO ->
                "Microphone recording error"

            SpeechRecognizer.ERROR_CLIENT ->
                "Speech recognition client error"

            SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS ->
                "Microphone permission denied"

            SpeechRecognizer.ERROR_NETWORK ->
                "Network connection error"

            SpeechRecognizer.ERROR_NETWORK_TIMEOUT ->
                "Network request timed out"

            SpeechRecognizer.ERROR_NO_MATCH ->
                "Command not recognized. Please try again."

            SpeechRecognizer.ERROR_RECOGNIZER_BUSY ->
                "Speech recognizer is busy"

            SpeechRecognizer.ERROR_SERVER ->
                "Speech recognition service error"

            SpeechRecognizer.ERROR_SPEECH_TIMEOUT ->
                "No speech detected. Please try again."

            else ->
                "Speech recognition error: $error"
        }
    }

    private companion object {
        const val TAG = "SpeechRecognitionManager"
    }
}
