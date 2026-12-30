package com.seakernel.android.scoreapp

import com.seakernel.android.scoreapp.database.AppDatabase
import com.seakernel.android.scoreapp.database.ExportFileNames
import org.junit.Assert.assertEquals
import org.junit.Test
import org.threeten.bp.LocalDateTime
import java.util.Locale

class ExportFileNamesTest {

    private val time = LocalDateTime.of(2026, 11, 29, 14, 3, 12)

    @Test
    fun backupNameHasTheTimeAndSchemaVersion() {
        assertEquals("score_pad-20261129-140312-v13.db", ExportFileNames.backup(time, 13))
    }

    @Test
    fun spreadsheetNameHasTheTimeAndSchemaVersion() {
        assertEquals("score_pad-20261129-140312-v13-csv.zip", ExportFileNames.spreadsheets(time, 13))
    }

    @Test
    fun singleDigitsArePadded() {
        assertEquals(
            "score_pad-20260102-030405-v09.db",
            ExportFileNames.backup(LocalDateTime.of(2026, 1, 2, 3, 4, 5), 9),
        )
    }

    @Test
    fun usesTheAppsSchemaVersionByDefault() {
        assertEquals("score_pad-20261129-140312-v${AppDatabase.VERSION}.db", ExportFileNames.backup(time))
    }

    @Test
    fun hoursAre24HourClock() {
        assertEquals("score_pad-20261129-235959-v13.db", ExportFileNames.backup(LocalDateTime.of(2026, 11, 29, 23, 59, 59), 13))
    }

    @Test
    fun digitsStayAsciiInEveryLanguage() {
        val default = Locale.getDefault()
        try {
            for (tag in listOf("ar", "hi-IN", "fa", "th-TH-u-nu-thai")) {
                Locale.setDefault(Locale.forLanguageTag(tag))
                assertEquals(tag, "score_pad-20261129-140312-v13.db", ExportFileNames.backup(time, 13))
            }
        } finally {
            Locale.setDefault(default)
        }
    }
}
