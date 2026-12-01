
package com.example.fieldcapture.storage

import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.io.File

object JobExporter {

    fun export(
        job: InspectionJob,
        records: List<InspectionRecord>
    ): JSONObject {

        require(records.all { it.jobId == job.jobId }) {
            "Records must belong to the exported job"
        }

        val nameplates = JSONArray()
        val damages = JSONArray()
        val notes = JSONArray()
        val estimates = JSONArray()

        var completedCount = 0
        var pendingCount = 0
        var processingCount = 0
        var failedCount = 0

        records.forEach { record ->

            val extraction = parseJson(
                record.extractionJson
            )

            val recordJson = JSONObject()
                .put("record_id", record.recordId)
                .put("capture_type", record.captureType)
                .put("room", nullable(record.room))
                .put("surface", nullable(record.surface))
                .put(
                    "image_file",
                    nullable(
                        record.imagePath?.let {
                            File(it).name
                        }
                    )
                )
                .put(
                    "original_note",
                    nullable(record.originalNote)
                )
                .put(
                    "voice_command",
                    nullable(record.voiceCommand)
                )
                .put(
                    "quality",
                    parseJson(record.qualityJson)
                        ?: JSONObject.NULL
                )
                .put(
                    "extraction",
                    extraction ?: JSONObject.NULL
                )
                .put(
                    "upload_status",
                    record.uploadStatus
                )
                .put("retry_count", record.retryCount)
                .put(
                    "last_error",
                    nullable(record.lastError)
                )
                .put(
                    "created_at",
                    formatTimestamp(record.createdAt)
                )
                .put(
                    "updated_at",
                    formatTimestamp(record.updatedAt)
                )

            when (record.uploadStatus) {
                "COMPLETED" -> completedCount++
                "PENDING" -> pendingCount++
                "PROCESSING" -> processingCount++
                "FAILED" -> failedCount++
            }

            when (record.captureType) {

                "nameplate" -> {
                    nameplates.put(recordJson)
                }

                "damage" -> {

                    val lineItems =
                        if (
                            extraction != null &&
                            record.uploadStatus == "COMPLETED"
                        ) {
                            EstimateMapper.mapExtraction(
                                extraction
                            )
                        } else {
                            emptyList()
                        }

                    recordJson.put(
                        "estimate_line_items",
                        EstimateMapper.toJson(lineItems)
                    )

                    lineItems.forEach { item ->

                        val estimateJson = item.toJson()
                            .put(
                                "source_record_id",
                                record.recordId
                            )
                            .put(
                                "room",
                                nullable(record.room)
                            )
                            .put(
                                "surface",
                                nullable(record.surface)
                            )

                        estimates.put(estimateJson)
                    }

                    damages.put(recordJson)
                }

                "note" -> {
                    notes.put(recordJson)
                }
            }
        }

        val summary = JSONObject()
            .put("total_records", records.size)
            .put("nameplates", nameplates.length())
            .put("damage_captures", damages.length())
            .put("notes", notes.length())
            .put("completed_uploads", completedCount)
            .put("pending_uploads", pendingCount)
            .put("processing_uploads", processingCount)
            .put("failed_uploads", failedCount)
            .put("estimate_items", estimates.length())

        return JSONObject()
            .put("schema_version", "1.0")
            .put("application", "FieldCapture")
            .put("job_id", job.jobId)
            .put("property_name", job.propertyName)
            .put("status", job.status)
            .put(
                "created_at",
                formatTimestamp(job.createdAt)
            )
            .put(
                "updated_at",
                formatTimestamp(job.updatedAt)
            )
            .put(
                "exported_at",
                Instant.now().toString()
            )
            .put("summary", summary)
            .put("nameplates", nameplates)
            .put("damage_captures", damages)
            .put("inspection_notes", notes)
            .put("estimate_line_items", estimates)
            .put(
                "estimate_catalogue",
                EstimateMapper.catalogueAsJson()
            )
            .put(
                "disclaimer",
                "AI-generated observations and suggested " +
                    "repair activities require human review. " +
                    "Confidence scores are not calibrated. " +
                    "Unknown quantities and prices are not estimated."
            )
    }

    fun exportAsString(
        job: InspectionJob,
        records: List<InspectionRecord>
    ): String {
        return export(job, records).toString(2)
    }

    private fun parseJson(
        value: String?
    ): JSONObject? {

        if (value.isNullOrBlank()) {
            return null
        }

        return JSONObject(value)
    }

    private fun nullable(value: String?): Any {
        return value ?: JSONObject.NULL
    }

    private fun formatTimestamp(
        timestamp: Long
    ): String {
        return Instant.ofEpochMilli(timestamp).toString()
    }
}
