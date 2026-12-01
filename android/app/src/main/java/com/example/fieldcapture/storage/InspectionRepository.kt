
package com.example.fieldcapture.storage

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class InspectionJob(
    val jobId: String,
    val propertyName: String,
    val createdAt: Long,
    val updatedAt: Long,
    val status: String
)

data class InspectionRecord(
    val recordId: String,
    val jobId: String,
    val captureType: String,
    val room: String?,
    val surface: String?,
    val imagePath: String?,
    val originalNote: String?,
    val voiceCommand: String?,
    val qualityJson: String?,
    val extractionJson: String?,
    val uploadStatus: String,
    val retryCount: Int,
    val lastError: String?,
    val createdAt: Long,
    val updatedAt: Long
)

class InspectionRepository(context: Context) {

    private val appContext = context.applicationContext
    private val helper = InspectionDatabase(appContext)

    private val imageDirectory =
        File(appContext.filesDir, "inspection_images")

    suspend fun createJob(
        propertyName: String
    ): InspectionJob = withContext(Dispatchers.IO) {

        require(propertyName.isNotBlank())

        val now = System.currentTimeMillis()

        val job = InspectionJob(
            UUID.randomUUID().toString(),
            propertyName.trim(),
            now,
            now,
            "ACTIVE"
        )

        helper.writableDatabase.insertOrThrow(
            "inspection_jobs",
            null,
            ContentValues().apply {
                put("job_id", job.jobId)
                put("property_name", job.propertyName)
                put("created_at", now)
                put("updated_at", now)
                put("status", job.status)
            }
        )

        job
    }

    suspend fun getJobs(): List<InspectionJob> =
        withContext(Dispatchers.IO) {

            helper.readableDatabase.query(
                "inspection_jobs",
                null,
                null,
                null,
                null,
                null,
                "created_at DESC"
            ).use { c ->

                buildList {
                    while (c.moveToNext()) {
                        add(
                            InspectionJob(
                                c.getString(
                                    c.getColumnIndexOrThrow("job_id")
                                ),
                                c.getString(
                                    c.getColumnIndexOrThrow("property_name")
                                ),
                                c.getLong(
                                    c.getColumnIndexOrThrow("created_at")
                                ),
                                c.getLong(
                                    c.getColumnIndexOrThrow("updated_at")
                                ),
                                c.getString(
                                    c.getColumnIndexOrThrow("status")
                                )
                            )
                        )
                    }
                }
            }
        }

    suspend fun saveCapture(
        jobId: String,
        captureType: String,
        bitmap: Bitmap,
        room: String? = null,
        surface: String? = null,
        voiceCommand: String? = null,
        qualityJson: JSONObject? = null
    ): String = withContext(Dispatchers.IO) {

        require(
            captureType == "nameplate" ||
                captureType == "damage"
        )

        if (captureType == "damage") {
            require(
                !room.isNullOrBlank() &&
                    !surface.isNullOrBlank()
            )
        }

        val id = UUID.randomUUID().toString()

        check(
            imageDirectory.isDirectory ||
                imageDirectory.mkdirs()
        )

        val file = File(imageDirectory, "$id.jpg")

        try {

            file.outputStream().use { output ->

                check(
                    bitmap.compress(
                        Bitmap.CompressFormat.JPEG,
                        95,
                        output
                    )
                )

                output.fd.sync()
            }

            insertRecord(
                id,
                jobId,
                captureType,
                room,
                surface,
                file.absolutePath,
                null,
                voiceCommand,
                qualityJson
            )

        } catch (e: Exception) {

            file.delete()
            throw e
        }

        id
    }

    suspend fun saveNote(
        jobId: String,
        note: String,
        voiceCommand: String? = null
    ): String = withContext(Dispatchers.IO) {

        require(note.isNotBlank())

        val id = UUID.randomUUID().toString()

        insertRecord(
            id,
            jobId,
            "note",
            null,
            null,
            null,
            note.trim(),
            voiceCommand,
            null
        )

        id
    }

    private fun insertRecord(
        id: String,
        jobId: String,
        type: String,
        room: String?,
        surface: String?,
        image: String?,
        note: String?,
        command: String?,
        quality: JSONObject?
    ) {

        val db = helper.writableDatabase
        val now = System.currentTimeMillis()

        db.beginTransaction()

        try {

            check(
                db.update(
                    "inspection_jobs",
                    ContentValues().apply {
                        put("updated_at", now)
                    },
                    "job_id = ? AND status = 'ACTIVE'",
                    arrayOf(jobId)
                ) == 1
            ) {
                "Active job not found"
            }

            db.insertOrThrow(
                "inspection_records",
                null,
                ContentValues().apply {

                    put("record_id", id)
                    put("job_id", jobId)
                    put("capture_type", type)
                    put("room", room)
                    put("surface", surface)
                    put("image_path", image)
                    put("original_note", note)
                    put("voice_command", command)
                    put("quality_json", quality?.toString())
                    put("upload_status", "PENDING")
                    put("created_at", now)
                    put("updated_at", now)
                }
            )

            db.setTransactionSuccessful()

        } finally {

            db.endTransaction()
        }
    }

    suspend fun getRecords(
        jobId: String
    ): List<InspectionRecord> =
        withContext(Dispatchers.IO) {

            queryRecords(
                "job_id = ?",
                arrayOf(jobId)
            )
        }

    suspend fun getPendingRecords(): List<InspectionRecord> =
        withContext(Dispatchers.IO) {

            queryRecords(
                "upload_status = ?",
                arrayOf("PENDING")
            )
        }

    private fun queryRecords(
        selection: String,
        args: Array<String>
    ): List<InspectionRecord> {

        return helper.readableDatabase.query(
            "inspection_records",
            null,
            selection,
            args,
            null,
            null,
            "created_at ASC"
        ).use { c ->

            buildList {

                while (c.moveToNext()) {

                    fun str(name: String): String? =
                        c.getString(
                            c.getColumnIndexOrThrow(name)
                        )

                    fun long(name: String): Long =
                        c.getLong(
                            c.getColumnIndexOrThrow(name)
                        )

                    add(
                        InspectionRecord(
                            str("record_id")!!,
                            str("job_id")!!,
                            str("capture_type")!!,
                            str("room"),
                            str("surface"),
                            str("image_path"),
                            str("original_note"),
                            str("voice_command"),
                            str("quality_json"),
                            str("extraction_json"),
                            str("upload_status")!!,
                            c.getInt(
                                c.getColumnIndexOrThrow(
                                    "retry_count"
                                )
                            ),
                            str("last_error"),
                            long("created_at"),
                            long("updated_at")
                        )
                    )
                }
            }
        }
    }

    suspend fun markProcessing(
        recordId: String
    ): Boolean = withContext(Dispatchers.IO) {

        helper.writableDatabase.update(
            "inspection_records",
            ContentValues().apply {

                put("upload_status", "PROCESSING")

                put(
                    "updated_at",
                    System.currentTimeMillis()
                )
            },
            "record_id = ? AND upload_status IN ('PENDING','FAILED')",
            arrayOf(recordId)
        ) == 1
    }

    suspend fun markCompleted(
        recordId: String,
        result: JSONObject
    ): Unit = withContext(Dispatchers.IO) {

        require(result.optBoolean("success")) {
            "Extraction was not successful"
        }

        check(
            helper.writableDatabase.update(
                "inspection_records",
                ContentValues().apply {

                    put("upload_status", "COMPLETED")
                    put("extraction_json", result.toString())
                    putNull("last_error")

                    put(
                        "updated_at",
                        System.currentTimeMillis()
                    )
                },
                "record_id = ? AND upload_status = 'PROCESSING'",
                arrayOf(recordId)
            ) == 1
        )
    }

    suspend fun markFailed(
        recordId: String,
        error: String,
        retryable: Boolean
    ): Unit = withContext(Dispatchers.IO) {

        helper.writableDatabase.execSQL(
            """
            UPDATE inspection_records
            SET upload_status = ?,
                retry_count = retry_count + 1,
                last_error = ?,
                updated_at = ?
            WHERE record_id = ?
                AND upload_status = 'PROCESSING'
            """.trimIndent(),
            arrayOf(
                if (retryable) "PENDING" else "FAILED",
                error.take(1000),
                System.currentTimeMillis(),
                recordId
            )
        )
    }

    suspend fun recoverInterruptedUploads(): Int =
        withContext(Dispatchers.IO) {

            helper.writableDatabase.update(
                "inspection_records",
                ContentValues().apply {

                    put("upload_status", "PENDING")

                    put(
                        "last_error",
                        "Interrupted upload; retry required"
                    )

                    put(
                        "updated_at",
                        System.currentTimeMillis()
                    )
                },
                "upload_status = ?",
                arrayOf("PROCESSING")
            )
        }

    fun close() {
        helper.close()
    }
}
