package com.seakernel.android.scoreapp.db

import android.database.sqlite.SQLiteDatabase
import androidx.room.RoomDatabase
import com.seakernel.android.scoreapp.database.AppDatabase
import com.seakernel.android.scoreapp.database.DatabaseExporter
import com.seakernel.android.scoreapp.database.entities.PlayerEntity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Backs up a database file and opens the copy with SQLite, as a later import would */
class DatabaseBackupExportTest {

    private lateinit var db: AppDatabase
    private lateinit var exportDir: File

    @Before
    fun setUp() {
        ExportTestData.delete()
        exportDir = File(ExportTestData.context.cacheDir, "export_test").apply {
            deleteRecursively()
            mkdirs()
        }
    }

    @After
    fun tearDown() {
        if (::db.isInitialized) db.close()
        ExportTestData.delete()
        exportDir.deleteRecursively()
    }

    @Test
    fun backupHasChangesStillInTheWriteAheadLog() {
        db = ExportTestData.open()
        ExportTestData.insert(db)
        val path = db.openHelper.writableDatabase.path!!
        // The database file on its own doesn't have the test data yet
        val fileAlone = File(path).copyTo(File(exportDir, "file-alone.db"))
        val playersInFile = openBackup(fileAlone).use { runCatching { it.count("players") }.getOrDefault(0L) }
        assertTrue("The test data should still be in the log", playersInFile < ExportTestData.PLAYERS)

        val backup = exportBackup()

        openBackup(backup).use { copy ->
            assertEquals("ok", copy.queryString("PRAGMA integrity_check"))
            assertEquals(AppDatabase.VERSION.toLong(), copy.queryLong("PRAGMA user_version"))
            assertEquals(1L, copy.queryLong("SELECT COUNT(*) FROM room_master_table"))
            assertEquals(ExportTestData.PLAYERS.toLong(), copy.count("players"))
            assertEquals(ExportTestData.GAMES.toLong(), copy.count("games"))
            assertEquals(3L, copy.count("game_player_entity"))
            assertEquals(ExportTestData.ROUNDS.toLong(), copy.count("rounds"))
            assertEquals(ExportTestData.SCORES.toLong(), copy.count("scores"))
            assertEquals(ExportTestData.TRICKY_GAME, copy.queryString("SELECT name FROM games WHERE uid = 1"))
        }
    }

    @Test
    fun backupIsAnUnchangedCopyOfTheDatabaseFile() {
        db = ExportTestData.open()
        ExportTestData.insert(db)

        val backup = exportBackup()

        // Once everything's checkpointed, the database file is exactly what was exported
        val path = db.openHelper.writableDatabase.path!!
        db.close()
        assertTrue(File(path).readBytes().contentEquals(backup.readBytes()))
    }

    @Test
    fun backupWorksWithoutWriteAheadLogging() {
        // Room uses a rollback journal on low-RAM devices
        db = ExportTestData.open(RoomDatabase.JournalMode.TRUNCATE)
        ExportTestData.insert(db)

        val backup = exportBackup()

        openBackup(backup).use { copy ->
            assertEquals("ok", copy.queryString("PRAGMA integrity_check"))
            assertEquals(AppDatabase.VERSION.toLong(), copy.queryLong("PRAGMA user_version"))
            assertEquals(ExportTestData.SCORES.toLong(), copy.count("scores"))
        }
    }

    @Test
    fun backupHasWritesThatLandAfterTheFirstCheckpoint() {
        db = ExportTestData.open()
        ExportTestData.insert(db)
        val exporter = DatabaseExporter(db.openHelper.writableDatabase)
        // Still in the log when the copy starts, until the backup's own connection checkpoints it
        exporter.afterCheckpoint = {
            db.playerDao().insertAll(arrayOf(PlayerEntity(0, "Late", archived = false)))
        }

        val backup = File(exportDir, "backup.db")
        backup.outputStream().use { exporter.exportBackup(it) }

        openBackup(backup).use { copy ->
            assertEquals("ok", copy.queryString("PRAGMA integrity_check"))
            assertEquals(ExportTestData.PLAYERS + 1L, copy.count("players"))
            assertEquals(1L, copy.queryLong("SELECT COUNT(*) FROM players WHERE name = 'Late'"))
        }
    }

    // Far more writes than the app makes, landing between the checkpoint and the copy
    @Test
    fun backupsTakenWhileWritingAreWholeAndUpToDate() {
        db = ExportTestData.open()
        ExportTestData.insert(db)

        val writing = AtomicBoolean(true)
        val writer = thread {
            var n = 0
            while (writing.get()) {
                db.playerDao().insertAll(arrayOf(PlayerEntity(0, "Writer ${n++}", archived = false)))
            }
        }
        try {
            repeat(20) { attempt ->
                val before = livePlayerCount()
                val backup = exportBackup("backup$attempt.db")
                val after = livePlayerCount()

                openBackup(backup).use { copy ->
                    assertEquals("ok", copy.queryString("PRAGMA integrity_check"))
                    val players = copy.count("players")
                    assertTrue("$before <= $players <= $after", players in before..after)
                }
            }
        } finally {
            writing.set(false)
            writer.join()
        }
    }

    private fun livePlayerCount(): Long =
        db.openHelper.writableDatabase.query("SELECT COUNT(*) FROM players").use { it.moveToFirst(); it.getLong(0) }

    private fun exportBackup(name: String = "backup.db"): File {
        val file = File(exportDir, name)
        file.outputStream().use { DatabaseExporter(db.openHelper.writableDatabase).exportBackup(it) }
        return file
    }

    // Opened for writing, since a database in WAL mode needs its log and shared memory files next to it
    private fun openBackup(file: File): SQLiteDatabase =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE)

    private fun SQLiteDatabase.queryString(sql: String): String =
        rawQuery(sql, null).use { it.moveToFirst(); it.getString(0) }

    private fun SQLiteDatabase.queryLong(sql: String): Long =
        rawQuery(sql, null).use { it.moveToFirst(); it.getLong(0) }

    private fun SQLiteDatabase.count(table: String) = queryLong("SELECT COUNT(*) FROM $table")
}
