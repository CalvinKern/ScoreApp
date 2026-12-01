package com.seakernel.android.scoreapp.settings

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import android.os.Bundle
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.seakernel.android.scoreapp.database.DatabaseExporter
import com.seakernel.android.scoreapp.database.ExportFileNames
import com.seakernel.android.scoreapp.utility.AnalyticsConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.threeten.bp.LocalDateTime
import org.threeten.bp.ZonedDateTime
import timber.log.Timber
import java.io.FileNotFoundException
import java.io.IOException
import java.io.OutputStream

/** The files Settings can export the app's data to */
enum class DataExport(val mimeType: String, val analyticsName: String) {
    BACKUP(DatabaseExporter.BACKUP_MIME_TYPE, "backup"),
    SPREADSHEETS(DatabaseExporter.SPREADSHEETS_MIME_TYPE, "spreadsheets");

    fun fileName(time: LocalDateTime): String = when (this) {
        BACKUP -> ExportFileNames.backup(time)
        SPREADSHEETS -> ExportFileNames.spreadsheets(time)
    }

    fun write(exporter: DatabaseExporter, out: OutputStream) = when (this) {
        BACKUP -> exporter.exportBackup(out)
        SPREADSHEETS -> exporter.exportSpreadsheets(out, ZonedDateTime.now())
    }
}

/**
 * Writes exports to the files the user picked, off the main thread. It outlives the screen being recreated (like
 * rotating), which keeps the export going and holds its result until the new screen shows it.
 */
class DataExportViewModel(application: Application) : AndroidViewModel(application) {

    data class Result(val export: DataExport, val succeeded: Boolean)

    private var running = 0
    private val exporting = MutableLiveData(false)
    private val result = MutableLiveData<Result?>(null)

    fun isExporting(): LiveData<Boolean> = exporting

    /** The last export's result, until [resultShown] */
    fun getResult(): LiveData<Result?> = result

    fun resultShown() {
        result.value = null
    }

    fun export(export: DataExport, uri: Uri) {
        logEvent(AnalyticsConstants.Event.DATA_EXPORT_STARTED, export)
        running++
        exporting.value = true
        viewModelScope.launch {
            // Leaving Settings ends this scope, but the file is still finished (or removed), never left half written,
            // and its result logged. Only the message is lost, with the screen it was for.
            val succeeded = withContext(Dispatchers.IO + NonCancellable) {
                write(export, uri).also { succeeded ->
                    val event = if (succeeded) {
                        AnalyticsConstants.Event.DATA_EXPORT_SUCCEEDED
                    } else {
                        AnalyticsConstants.Event.DATA_EXPORT_FAILED
                    }
                    logEvent(event, export)
                }
            }
            running--
            exporting.value = running > 0
            result.value = Result(export, succeeded)
        }
    }

    private fun write(export: DataExport, uri: Uri): Boolean {
        val resolver = getApplication<Application>().contentResolver
        var opened = false
        return try {
            val out = openEmptied(resolver, uri)
            opened = true
            // Closing it can fail too, like a cloud provider that can't upload, so that's part of the export
            out.use { export.write(DatabaseExporter.forApp(getApplication()), it) }
            true
        } catch (e: Exception) {
            Timber.e(e, "Couldn't export the %s", export.analyticsName)
            FirebaseCrashlytics.getInstance().recordException(ExportFailure.of(export, e))
            // A file this started writing is broken, so it goes. One it couldn't open is left alone, since it can be
            // an older export the user picked to replace, but not an empty one the save dialog made for it.
            if (opened || isEmpty(resolver, uri)) deleteFile(resolver, uri)
            false
        }
    }

    /**
     * Opens the file to write from its start, emptied first. The user can pick an older export in the save dialog to
     * replace, and "w" doesn't empty it from Android 10, which would leave the end of a longer file after the new one
     * (and break a zip). "wt" does, but not every provider takes it.
     */
    private fun openEmptied(resolver: ContentResolver, uri: Uri): OutputStream {
        val out = try {
            resolver.openOutputStream(uri, "wt")
        } catch (e: IllegalArgumentException) {
            resolver.openOutputStream(uri, "w")
        } catch (e: FileNotFoundException) {
            resolver.openOutputStream(uri, "w")
        }
        return out ?: throw IOException("The file couldn't be opened")
    }

    private fun isEmpty(resolver: ContentResolver, uri: Uri): Boolean = try {
        resolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
            cursor.moveToFirst() && !cursor.isNull(0) && cursor.getLong(0) == 0L
        } ?: false
    } catch (e: Exception) {
        false
    }

    /** Which export, and nothing about the file or what's in it */
    private fun logEvent(event: String, export: DataExport) {
        FirebaseAnalytics.getInstance(getApplication()).logEvent(
            event,
            Bundle().apply { putString(AnalyticsConstants.Param.EXPORT_TYPE, export.analyticsName) },
        )
    }

    /** Removes a file that failed partway, so a broken backup isn't left behind */
    private fun deleteFile(resolver: ContentResolver, uri: Uri) {
        try {
            DocumentsContract.deleteDocument(resolver, uri)
        } catch (e: Exception) {
            Timber.w(e, "Couldn't delete the failed export")
        }
    }
}
