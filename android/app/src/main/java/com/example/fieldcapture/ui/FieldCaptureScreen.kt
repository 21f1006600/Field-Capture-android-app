package com.example.fieldcapture.ui

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.example.fieldcapture.device.MockGlassesManager
import kotlinx.coroutines.launch
import kotlinx.coroutines.CancellationException

@Composable
fun FieldCaptureScreen(
    manager: MockGlassesManager,
    modifier: Modifier = Modifier
) {
    val scope = rememberCoroutineScope()

    var deviceId by remember { mutableStateOf<String?>(null) }
    var busy by remember { mutableStateOf(false) }
    var errorMessage by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text(
            text = "FieldCapture",
            style = MaterialTheme.typography.headlineLarge
        )

        Text(
            text = "Hands-free field inspections",
            style = MaterialTheme.typography.bodyMedium
        )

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
                    text = when {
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
                    enabled = !busy && deviceId != null,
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
                                    e.message ?: "Disconnection failed"
                            } finally {
                                busy = false
                            }
                        }
                    }
                ) {
                    Text("Disconnect")
                }

                if (busy) {
                    LinearProgressIndicator(
                        modifier = Modifier.fillMaxWidth()
                    )
                }

                errorMessage?.let {
                    Text(
                        text = it,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }

        Text(
            text = "Development Mode | Meta DAT 1.0.0",
            style = MaterialTheme.typography.bodySmall
        )
    }
}