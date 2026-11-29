package com.seakernel.android.scoreapp.database

import org.threeten.bp.LocalDateTime
import org.threeten.bp.format.DateTimeFormatter
import java.util.Locale

/**
 * Names for exported files, like score_pad-20261129-140312-v13.db: the app's name as users see it, the device's local
 * time (to the second, so two exports on the same day don't clash), and the schema version the file was written with.
 */
object ExportFileNames {
    private const val PREFIX = "score_pad"

    // Always ASCII digits, whatever the device's language
    private val TIME_FORMAT = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss", Locale.US)

    /** A backup: a copy of the database file */
    fun backup(time: LocalDateTime, schemaVersion: Int = AppDatabase.VERSION) = "${base(time, schemaVersion)}.db"

    /** The spreadsheet export: a zip of CSV files */
    fun spreadsheets(time: LocalDateTime, schemaVersion: Int = AppDatabase.VERSION) =
        "${base(time, schemaVersion)}-csv.zip"

    private fun base(time: LocalDateTime, schemaVersion: Int) =
        "$PREFIX-${TIME_FORMAT.format(time)}-v${String.format(Locale.US, "%02d", schemaVersion)}"
}
