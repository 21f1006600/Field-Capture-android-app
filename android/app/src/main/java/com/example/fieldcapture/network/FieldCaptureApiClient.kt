package com.example.fieldcapture.network

import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID

class FieldCaptureApiClient(
    private val baseUrl: String = "http://192.168.1.52:8765"
) {

    suspend fun checkHealth(): JSONObject =
        withContext(Dispatchers.IO) {
            val connection = openConnection("/health", "GET")

            try {
                readResponse(connection)
            } finally {
                connection.disconnect()
            }
        }

    suspend fun extractNameplate(
        bitmap: Bitmap
    ): JSONObject {
        return uploadImage(
            endpoint = "/api/extract/nameplate",
            bitmap = bitmap,
            fields = emptyMap()
        )
    }

    suspend fun extractDamage(
        bitmap: Bitmap,
        room: String,
        surface: String
    ): JSONObject {

        require(room.isNotBlank()) {
            "Room cannot be empty"
        }

        require(surface.isNotBlank()) {
            "Surface cannot be empty"
        }

        return uploadImage(
            endpoint = "/api/extract/damage",
            bitmap = bitmap,
            fields = mapOf(
                "room" to room,
                "surface" to surface
            )
        )
    }

    suspend fun extractNote(
        note: String
    ): JSONObject = withContext(Dispatchers.IO) {

        require(note.isNotBlank()) {
            "Note cannot be empty"
        }

        val connection = openConnection(
            "/api/extract/note",
            "POST"
        )

        try {
            connection.doOutput = true

            connection.setRequestProperty(
                "Content-Type",
                "application/json; charset=UTF-8"
            )

            val body = JSONObject()
                .put("note", note)
                .toString()
                .toByteArray(Charsets.UTF_8)

            connection.outputStream.use {
                it.write(body)
            }

            readResponse(connection)

        } finally {
            connection.disconnect()
        }
    }

    private suspend fun uploadImage(
        endpoint: String,
        bitmap: Bitmap,
        fields: Map<String, String>
    ): JSONObject = withContext(Dispatchers.IO) {

        val boundary = "FieldCapture-${UUID.randomUUID()}"

        val imageBytes = ByteArrayOutputStream().use { buffer ->

            val compressed = bitmap.compress(
                Bitmap.CompressFormat.JPEG,
                90,
                buffer
            )

            check(compressed) {
                "Failed to compress captured image"
            }

            buffer.toByteArray()
        }

        val connection = openConnection(
            endpoint,
            "POST"
        )

        try {
            connection.doOutput = true

            connection.setRequestProperty(
                "Content-Type",
                "multipart/form-data; boundary=$boundary"
            )

            DataOutputStream(
                connection.outputStream
            ).use { output ->

                fields.forEach { (name, value) ->

                    output.writeBytes("--$boundary\r\n")

                    output.writeBytes(
                        "Content-Disposition: form-data; " +
                            "name=\"$name\"\r\n"
                    )

                    output.writeBytes(
                        "Content-Type: text/plain; charset=UTF-8\r\n\r\n"
                    )

                    output.write(
                        value.toByteArray(Charsets.UTF_8)
                    )

                    output.writeBytes("\r\n")
                }

                output.writeBytes("--$boundary\r\n")

                output.writeBytes(
                    "Content-Disposition: form-data; " +
                        "name=\"file\"; filename=\"capture.jpg\"\r\n"
                )

                output.writeBytes(
                    "Content-Type: image/jpeg\r\n\r\n"
                )

                output.write(imageBytes)

                output.writeBytes("\r\n")
                output.writeBytes("--$boundary--\r\n")

                output.flush()
            }

            readResponse(connection)

        } finally {
            connection.disconnect()
        }
    }

    private fun openConnection(
        endpoint: String,
        method: String
    ): HttpURLConnection {

        val url = URL(
            baseUrl.trimEnd('/') + endpoint
        )

        return (url.openConnection() as HttpURLConnection).apply {

            requestMethod = method

            connectTimeout = 10000
            readTimeout = 60000

            useCaches = false
            instanceFollowRedirects = false

            setRequestProperty(
                "Accept",
                "application/json"
            )
        }
    }

    private fun readResponse(
        connection: HttpURLConnection
    ): JSONObject {

        val statusCode = connection.responseCode

        val responseStream =
            if (statusCode in 200..299) {
                connection.inputStream
            } else {
                connection.errorStream
            }

        val responseBody = responseStream
            ?.bufferedReader(Charsets.UTF_8)
            ?.use { it.readText() }
            .orEmpty()

        if (statusCode !in 200..299) {
            throw ApiException(
                statusCode = statusCode,
                message = responseBody.ifBlank {
                    "Backend request failed"
                }
            )
        }

        return JSONObject(responseBody)
    }
}

class ApiException(
    val statusCode: Int,
    message: String
) : Exception("HTTP $statusCode: $message")
