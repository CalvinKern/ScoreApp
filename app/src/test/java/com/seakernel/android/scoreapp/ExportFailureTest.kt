package com.seakernel.android.scoreapp

import com.seakernel.android.scoreapp.settings.DataExport
import com.seakernel.android.scoreapp.settings.ExportFailure
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import java.io.FileNotFoundException
import java.io.IOException

class ExportFailureTest {

    private val fileName = "Calvin's games.db"

    @Test
    fun keepsTheTypesAndStackTracesButNotTheMessages() {
        val cause = FileNotFoundException("/storage/emulated/0/Download/$fileName: open failed: ENOSPC")
        val error = IOException("Couldn't write $fileName", cause)

        val failure = ExportFailure.of(DataExport.BACKUP, error)

        assertEquals("Couldn't export the backup: java.io.IOException", failure.message)
        assertArrayEquals(error.stackTrace, failure.stackTrace)
        assertEquals("java.io.FileNotFoundException", failure.cause?.message)
        assertArrayEquals(cause.stackTrace, failure.cause?.stackTrace)
        assertNull(failure.cause?.cause)
        assertFalse(failure.stackTraceToString().contains(fileName))
    }

    @Test
    fun namesTheExport() {
        assertEquals(
            "Couldn't export the spreadsheets: java.lang.IllegalStateException",
            ExportFailure.of(DataExport.SPREADSHEETS, IllegalStateException(fileName)).message,
        )
    }

    @Test
    fun stopsALoopingCauseChain() {
        val first = IOException(fileName)
        val second = IOException(fileName, first)
        first.initCause(second)

        var depth = 0
        var cause: Throwable? = ExportFailure.of(DataExport.BACKUP, first)
        while (cause != null) { depth++; cause = cause.cause }
        assertEquals(9, depth)
    }
}
