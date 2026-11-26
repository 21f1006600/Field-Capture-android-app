package com.example.fieldcapture

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.ui.Modifier
import com.example.fieldcapture.device.MockGlassesManager
import com.example.fieldcapture.ui.FieldCaptureScreen
import com.example.fieldcapture.ui.theme.FieldCaptureTheme
import com.meta.wearable.dat.core.Wearables
import com.meta.wearable.dat.core.registration.RegistrationRequest

class MainActivity : ComponentActivity() {

    private val mockManager by lazy {
        MockGlassesManager(applicationContext)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        Wearables.handleIntent(intent, ::onRegistrationRequest)

        enableEdgeToEdge()

        setContent {
            FieldCaptureTheme {
                Scaffold(
                    modifier = Modifier.fillMaxSize()
                ) { innerPadding ->
                    FieldCaptureScreen(
                        manager = mockManager,
                        modifier = Modifier.padding(innerPadding)
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)

        Wearables.handleIntent(intent, ::onRegistrationRequest)
    }

    private fun onRegistrationRequest(
        request: RegistrationRequest
    ) {
        request.continueRegistration(this)
    }
}