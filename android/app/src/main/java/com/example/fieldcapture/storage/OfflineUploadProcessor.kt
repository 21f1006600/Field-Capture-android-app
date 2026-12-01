
package com.example.fieldcapture.storage

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.example.fieldcapture.network.ApiException
import com.example.fieldcapture.network.FieldCaptureApiClient
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.IOException

data class UploadSummary(
    val attempted: Int = 0,
    val completed: Int = 0,
    val pending: Int = 0,
    val failed: Int = 0
)

class OfflineUploadProcessor(
    private val repository: InspectionRepository,
    private val apiClient: FieldCaptureApiClient
) {

    private val mutex = Mutex()

    suspend fun recoverInterruptedUploads(): Int =
        mutex.withLock {
            repository.recoverInterruptedUploads()
        }

    suspend fun processPendingUploads(): UploadSummary =
        mutex.withLock {

            val records = repository.getPendingRecords()

            var attempted = 0
            var completed = 0
            var pending = 0
            var failed = 0

            for (record in records) {

                if (!repository.markProcessing(record.recordId)) {
                    continue
                }

                attempted++

                try {

                    val result = uploadRecord(record)

                    check(result.optBoolean("success")) {
                        "Backend extraction unsuccessful"
                    }

                    check(
                        result.optString("capture_type") ==
                            record.captureType
                    ) {
                        "Unexpected extraction type"
                    }

                    repository.markCompleted(
                        record.recordId,
                        result
                    )

                    completed++

                } catch (e: CancellationException) {

                    withContext(NonCancellable) {
                        repository.markFailed(
                            record.recordId,
                            "Upload interrupted",
                            true
                        )
                    }

                    throw e

                } catch (e: Exception) {

                    val retryable = isRetryable(e)

                    repository.markFailed(
                        recordId = record.recordId,
                        error = e.message
                            ?: "Unknown upload error",
                        retryable = retryable
                    )

                    if (retryable) {

                        pending++

                        // Avoid repeatedly contacting
                        // an unavailable backend.
                        break

                    } else {

                        failed++
                    }
                }
            }

            UploadSummary(
                attempted = attempted,
                completed = completed,
                pending = pending,
                failed = failed
            )
        }

    private suspend fun uploadRecord(
        record: InspectionRecord
    ): JSONObject {

        return when (record.captureType) {

            "nameplate" -> {

                val bitmap = loadBitmap(record)

                try {

                    apiClient.extractNameplate(bitmap)

                } finally {

                    bitmap.recycle()
                }
            }

            "damage" -> {

                val room = requireNotNull(record.room) {
                    "Damage record has no room"
                }

                val surface = requireNotNull(record.surface) {
                    "Damage record has no surface"
                }

                val bitmap = loadBitmap(record)

                try {

                    apiClient.extractDamage(
                        bitmap = bitmap,
                        room = room,
                        surface = surface
                    )

                } finally {

                    bitmap.recycle()
                }
            }

            "note" -> {

                val note = requireNotNull(
                    record.originalNote
                ) {
                    "Note record has no text"
                }

                apiClient.extractNote(note)
            }

            else -> {

                error(
                    "Unsupported capture type: " +
                        record.captureType
                )
            }
        }
    }

    private suspend fun loadBitmap(
        record: InspectionRecord
    ): Bitmap = withContext(Dispatchers.IO) {

        val path = requireNotNull(record.imagePath) {
            "Image path is missing"
        }

        BitmapFactory.decodeFile(path)
            ?: error("Unable to decode saved image")
    }

    private fun isRetryable(
        exception: Exception
    ): Boolean {

        return when (exception) {

            is ApiException -> {

                exception.statusCode == 408 ||
                    exception.statusCode == 429 ||
                    exception.statusCode in 500..599
            }

            is IOException -> true

            else -> false
        }
    }
}
