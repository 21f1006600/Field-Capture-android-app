package com.example.fieldcapture.device

import android.content.Context
import android.util.Log
import com.meta.wearable.dat.mockdevice.MockDeviceKit
import com.meta.wearable.dat.mockdevice.api.GlassesModel
import com.meta.wearable.dat.mockdevice.api.MockDeviceKitConfig
import com.meta.wearable.dat.mockdevice.api.MockGlasses
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import com.meta.wearable.dat.mockdevice.api.camera.CameraFacing

class MockGlassesManager(context: Context) {

    private val kit =
        MockDeviceKit.getInstance(context.applicationContext)

    private var glasses: MockGlasses? = null

    suspend fun connect(): String =
        withContext(Dispatchers.Default) {

            glasses?.let {
                return@withContext it.deviceIdentifier.identifier
            }

            if (!kit.isEnabled) {
                kit.enable(
                    MockDeviceKitConfig(
                        initiallyRegistered = true,
                        initialPermissionsGranted = true
                    )
                )
            }

            val device = kit.pairGlasses(
                GlassesModel.RAYBAN_META
            ).getOrNull()
                ?: error("Failed to pair mock glasses")

            glasses = device

            try {
                device.powerOn()
                device.unfold()
                device.don()
                device.services.camera.setCameraFeed(CameraFacing.BACK)

                val id = device.deviceIdentifier.identifier

                Log.i(TAG, "Mock glasses paired: $id")

                id
            } catch (e: Exception) {
                kit.unpairDevice(device)
                glasses = null
                throw e
            }
        }

    suspend fun disconnect() =
        withContext(Dispatchers.Default) {

            glasses?.let { device ->
                kit.unpairDevice(device)
                glasses = null
            }

            Log.i(TAG, "Mock glasses unpaired")
        }

    private companion object {
        const val TAG = "MockGlassesManager"
    }
}