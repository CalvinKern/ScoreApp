package com.seakernel.android.scoreapp.settings

import android.app.Application
import android.content.ContentResolver
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.seakernel.android.scoreapp.database.DatabaseExporter
import com.seakernel.android.scoreapp.database.ExportFileNames
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.threeten.bp.LocalDateTime
import org.threeten.bp.ZonedDateTime
import timber.log.Timber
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
        running++
        exporting.value = true
        viewModelScope.launch {
            // Leaving Settings ends this scope, but the file is still finished (or removed), never left half written
            val succeeded = withContext(Dispatchers.IO + NonCancellable) { write(export, uri) }
            running--
            exporting.value = running > 0
            result.value = Result(export, succeeded)
        }
    }

    private fun write(export: DataExport, uri: Uri): Boolean {
        val resolver = getApplication<Application>().contentResolver
        return try {
            val out = resolver.openOutputStream(uri, "w") ?: throw IOException("The file couldn't be opened")
            // Closing it can fail too, like a cloud provider that can't upload, so that's part of the export
            out.use { export.write(DatabaseExporter.forApp(getApplication()), it) }
            true
        } catch (e: Exception) {
            Timber.e(e, "Couldn't export the %s", export.analyticsName)
            FirebaseCrashlytics.getInstance().recordException(e)
            deleteFile(resolver, uri)
            false
        }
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
