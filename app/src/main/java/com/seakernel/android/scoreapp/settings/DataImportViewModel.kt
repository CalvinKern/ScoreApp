package com.seakernel.android.scoreapp.settings

import android.app.Application
import android.net.Uri
import android.os.Bundle
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.LiveData
import androidx.lifecycle.MutableLiveData
import androidx.lifecycle.viewModelScope
import com.google.firebase.analytics.FirebaseAnalytics
import com.google.firebase.crashlytics.FirebaseCrashlytics
import com.seakernel.android.scoreapp.database.DatabaseImporter
import com.seakernel.android.scoreapp.database.DatabaseImporter.ImportException
import com.seakernel.android.scoreapp.database.DatabaseImporter.Mode
import com.seakernel.android.scoreapp.utility.AnalyticsConstants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.io.IOException

/**
 * Imports a backup the user picked, or undoes the last import, off the main thread. Like [DataExportViewModel], it
 * outlives the screen being recreated, and a started import always finishes (it's one transaction either way).
 */
class DataImportViewModel(application: Application) : AndroidViewModel(application) {

    enum class Action(val analyticsName: String) { REPLACE("replace"), MERGE("merge"), UNDO("undo") }

    enum class Outcome(val analyticsName: String?) {
        SUCCEEDED(null), NOT_A_BACKUP("not_a_backup"), TOO_NEW("too_new"), FAILED("error")
    }

    data class Result(val action: Action, val outcome: Outcome)

    private val importer by lazy { DatabaseImporter.forApp(application) }
    private val working = MutableLiveData(false)
    private val result = MutableLiveData<Result?>(null)
    private val lastImportTime = MutableLiveData<Long?>(null)

    /** A file picked to import, kept while the user chooses Replace or Merge (and across rotation) */
    var pendingFile: Uri? = null

    init {
        refreshLastImport()
    }

    fun isWorking(): LiveData<Boolean> = working

    /** The last import's result, until [resultShown] */
    fun getResult(): LiveData<Result?> = result

    fun resultShown() {
        result.value = null
    }

    /** When the backup that undo restores was made, or null when there's nothing to undo */
    fun getLastImportTime(): LiveData<Long?> = lastImportTime

    fun import(uri: Uri, mode: Mode) {
        val action = if (mode == Mode.REPLACE) Action.REPLACE else Action.MERGE
        run(action) {
            val input = getApplication<Application>().contentResolver.openInputStream(uri)
                ?: throw IOException("The file couldn't be opened")
            input.use { importer.import(it, mode) }
        }
    }

    fun undoLastImport() = run(Action.UNDO) {
        if (!importer.undoLastImport()) throw IOException("There's no import to undo")
    }

    private fun run(action: Action, work: () -> Unit) {
        logEvent(AnalyticsConstants.Event.DATA_IMPORT_STARTED, action, null)
        working.value = true
        viewModelScope.launch {
            val outcome = withContext(Dispatchers.IO + NonCancellable) {
                val outcome = try {
                    work()
                    Outcome.SUCCEEDED
                } catch (e: ImportException) {
                    when (e.reason) {
                        DatabaseImporter.Reason.NOT_A_BACKUP -> Outcome.NOT_A_BACKUP
                        DatabaseImporter.Reason.TOO_NEW -> Outcome.TOO_NEW
                    }
                } catch (e: Exception) {
                    Timber.e(e, "Couldn't %s the backup", action.analyticsName)
                    FirebaseCrashlytics.getInstance().recordException(ExportFailure.ofImport(action.analyticsName, e))
                    Outcome.FAILED
                }
                val event = if (outcome == Outcome.SUCCEEDED) {
                    AnalyticsConstants.Event.DATA_IMPORT_SUCCEEDED
                } else {
                    AnalyticsConstants.Event.DATA_IMPORT_FAILED
                }
                logEvent(event, action, outcome.analyticsName)
                outcome
            }
            refreshLastImport()
            working.value = false
            result.value = Result(action, outcome)
        }
    }

    private fun refreshLastImport() {
        viewModelScope.launch {
            lastImportTime.value = withContext(Dispatchers.IO) { importer.lastImportBackup()?.madeAtMillis }
        }
    }

    /** Which action and why it failed, and nothing about the file */
    private fun logEvent(event: String, action: Action, failure: String?) {
        FirebaseAnalytics.getInstance(getApplication()).logEvent(
            event,
            Bundle().apply {
                putString(AnalyticsConstants.Param.IMPORT_MODE, action.analyticsName)
                failure?.let { putString(AnalyticsConstants.Param.IMPORT_FAILURE, it) }
            },
        )
    }
}
