package com.seakernel.android.scoreapp.database

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.sqlite.db.SupportSQLiteDatabase
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.io.OutputStream

/**
 * Writes the app's data out of the app: a backup, which is a plain copy of the database file, untouched so a later
 * import can check its schema version (user_version and room_master_table) and run Room's migrations on it.
 *
 * Only the app's own database is exported, not the analytics one in the same folder. Takes the open [database] and
 * writes to any stream, so it doesn't need the screen, and doesn't close the stream.
 */
class DatabaseExporter(private val database: SupportSQLiteDatabase) {

    /**
     * Copies the database file to [out]. Recent changes are still in the write-ahead log (WAL), so they're
     * checkpointed into the database file first, through Room's connection, which also empties the log.
     *
     * A write can land after that, and a checkpoint can't run inside a transaction on the same connection. So the copy
     * holds Room's write lock, which keeps any write from landing until it's done, and a connection of its own
     * checkpoints whatever landed in between (a passive checkpoint doesn't need the write lock). Only a read that's
     * still going on an older snapshot can keep that from finishing, and then it tries again.
     *
     * Without WAL (Room uses a rollback journal on low-RAM devices) there's no log, and the write lock alone keeps the
     * file whole.
     */
    @Throws(IOException::class)
    fun exportBackup(out: OutputStream) {
        val path = database.path ?: throw IOException("An in-memory database has no file to back up")
        val catchUp = if (database.isWriteAheadLoggingEnabled) openCheckpointConnection(path) else null
        try {
            database.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            repeat(BACKUP_ATTEMPTS) { attempt ->
                if (attempt > 0) Thread.sleep(BACKUP_RETRY_DELAY_MS)
                database.beginTransactionNonExclusive() // BEGIN IMMEDIATE: takes the write lock now, writes nothing
                try {
                    if (catchUp == null || catchUp.checkpointEverything()) {
                        // Only this process opens the database, so closing this file can't drop another one's locks
                        FileInputStream(File(path)).use { it.copyTo(out) }
                        out.flush()
                        return
                    }
                } finally {
                    database.endTransaction()
                }
            }
            throw IOException("Reads kept the database from being checkpointed for its backup")
        } finally {
            catchUp?.close()
        }
    }

    /**
     * A connection outside Room's, so it can checkpoint while Room's holds the write lock. It keeps the database as it
     * is: WAL, like Room's, and no locale table.
     */
    private fun openCheckpointConnection(path: String): SQLiteDatabase = SQLiteDatabase.openDatabase(
        path,
        null,
        SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.ENABLE_WRITE_AHEAD_LOGGING or
            SQLiteDatabase.NO_LOCALIZED_COLLATORS,
    )

    /** Whether every change in the log is now in the database file */
    private fun SQLiteDatabase.checkpointEverything(): Boolean =
        rawQuery("PRAGMA wal_checkpoint(PASSIVE)", null).use { cursor ->
            // The log's size and how much of it is in the database file, in frames
            cursor.moveToFirst() && cursor.getLong(1) == cursor.getLong(2)
        }

    companion object {
        const val BACKUP_MIME_TYPE = "application/vnd.sqlite3"

        private const val BACKUP_ATTEMPTS = 10
        private const val BACKUP_RETRY_DELAY_MS = 50L

        /** For the app's own database */
        fun forApp(context: Context) =
            DatabaseExporter(AppDatabase.getInstance(context).openHelper.writableDatabase)
    }
}
