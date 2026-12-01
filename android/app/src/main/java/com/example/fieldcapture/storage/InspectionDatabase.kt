
package com.example.fieldcapture.storage

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper

class InspectionDatabase(context: Context) : SQLiteOpenHelper(
    context.applicationContext,
    DATABASE_NAME,
    null,
    DATABASE_VERSION
) {

    override fun onConfigure(db: SQLiteDatabase) {
        super.onConfigure(db)
        db.setForeignKeyConstraintsEnabled(true)
    }

    override fun onCreate(db: SQLiteDatabase) {

        db.execSQL(
            """
            CREATE TABLE inspection_jobs (
                job_id TEXT PRIMARY KEY,
                property_name TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                status TEXT NOT NULL DEFAULT 'ACTIVE'
                    CHECK(status IN ('ACTIVE', 'COMPLETED'))
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE TABLE inspection_records (
                record_id TEXT PRIMARY KEY,
                job_id TEXT NOT NULL,
                capture_type TEXT NOT NULL
                    CHECK(capture_type IN (
                        'nameplate', 'damage', 'note'
                    )),
                room TEXT,
                surface TEXT,
                image_path TEXT,
                original_note TEXT,
                voice_command TEXT,
                quality_json TEXT,
                extraction_json TEXT,
                upload_status TEXT NOT NULL DEFAULT 'PENDING'
                    CHECK(upload_status IN (
                        'PENDING',
                        'PROCESSING',
                        'COMPLETED',
                        'FAILED'
                    )),
                retry_count INTEGER NOT NULL DEFAULT 0,
                last_error TEXT,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                FOREIGN KEY(job_id)
                    REFERENCES inspection_jobs(job_id)
                    ON DELETE CASCADE
            )
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE INDEX idx_records_job_id
            ON inspection_records(job_id)
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE INDEX idx_records_upload_status
            ON inspection_records(upload_status)
            """.trimIndent()
        )

        db.execSQL(
            """
            CREATE INDEX idx_records_created_at
            ON inspection_records(created_at)
            """.trimIndent()
        )
    }

    override fun onUpgrade(
        db: SQLiteDatabase,
        oldVersion: Int,
        newVersion: Int
    ) {
        throw IllegalStateException(
            "Database migration required: " +
                "$oldVersion to $newVersion"
        )
    }

    companion object {
        const val DATABASE_NAME = "fieldcapture.db"
        const val DATABASE_VERSION = 1

        const val TABLE_JOBS = "inspection_jobs"
        const val TABLE_RECORDS = "inspection_records"

        const val STATUS_PENDING = "PENDING"
        const val STATUS_PROCESSING = "PROCESSING"
        const val STATUS_COMPLETED = "COMPLETED"
        const val STATUS_FAILED = "FAILED"
    }
}
