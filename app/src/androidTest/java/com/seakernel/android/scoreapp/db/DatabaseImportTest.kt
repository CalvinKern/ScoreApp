package com.seakernel.android.scoreapp.db

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.platform.app.InstrumentationRegistry
import com.seakernel.android.scoreapp.database.AppDatabase
import com.seakernel.android.scoreapp.database.DatabaseImporter
import com.seakernel.android.scoreapp.database.DatabaseImporter.Mode
import com.seakernel.android.scoreapp.database.DatabaseImporter.Reason
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import java.io.File

/** Imports backups into a database file, as Settings › Import Backup does */
class DatabaseImportTest {

    @get:Rule
    val migrationHelper = MigrationTestHelper(InstrumentationRegistry.getInstrumentation(), AppDatabase::class.java)

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var target: AppDatabase
    private lateinit var dir: File
    private lateinit var importer: DatabaseImporter

    private val db: SupportSQLiteDatabase get() = target.openHelper.writableDatabase

    @Before
    fun setUp() {
        listOf(TARGET, SOURCE, OLD_SOURCE).forEach { context.deleteDatabase(it) }
        dir = File(context.cacheDir, "import_test").apply { deleteRecursively(); mkdirs() }
        target = open(TARGET)
        importer = DatabaseImporter(context, db, File(dir, "work"), File(dir, "backups"))
    }

    @After
    fun tearDown() {
        target.close()
        listOf(TARGET, SOURCE, OLD_SOURCE).forEach { context.deleteDatabase(it) }
        dir.deleteRecursively()
    }

    @Test
    fun replaceMakesTheImportAllTheData() {
        insertAlice(db)
        val source = makeSource { insertBob(it) }

        importer.import(source.inputStream(), Mode.REPLACE)

        assertEquals(snapshotOf(source), snapshot(db))
    }

    @Test
    fun mergeWithoutClashesKeepsBothAndTheImportedIds() {
        insertAlice(db)
        val source = makeSource { insertBob(it, idOffset = 100) }

        importer.import(source.inputStream(), Mode.MERGE)

        assertEquals("Alice", db.string("SELECT name FROM players WHERE uid = 1"))
        assertEquals("Bob", db.string("SELECT name FROM players WHERE uid = 101"))
        assertEquals("Bob's game", db.string("SELECT name FROM games WHERE uid = 101"))
        assertEquals(101L, db.long("SELECT game_id FROM rounds WHERE uid = 101"))
        assertEquals(7.5, db.double("SELECT score FROM scores WHERE uid = 101"), 0.0)
        assertEquals(2L, db.long("SELECT COUNT(*) FROM players"))
        assertEquals(2L, db.long("SELECT COUNT(*) FROM scores"))
    }

    @Test
    fun mergeMovesClashingRowsAndTheirReferencesToNewIds() {
        insertAlice(db)
        val source = makeSource { insertBob(it) }

        importer.import(source.inputStream(), Mode.MERGE)

        // Alice keeps her id, and Bob, a new player whose id was taken, gets a new one
        assertEquals("Alice", db.string("SELECT name FROM players WHERE uid = 1"))
        val bob = db.long("SELECT uid FROM players WHERE name = 'Bob'")
        assertNotEquals(1L, bob)

        // The imported game, round and score have their own ids, and point at Bob's new id
        assertEquals("Bob's game", db.string("SELECT name FROM games WHERE uid = 1"))
        assertEquals(7.5, db.double("SELECT score FROM scores WHERE uid = 1"), 0.0)
        assertEquals(bob, db.long("SELECT player_id FROM scores WHERE uid = 1"))
        assertEquals(1L, db.long("SELECT COUNT(*) FROM game_player_entity WHERE gameId = 1 AND playerId = $bob"))

        // Alice's game and everything in it moved, and still fit together
        val aliceGame = db.long("SELECT uid FROM games WHERE name = \"Alice's game\"")
        assertNotEquals(1L, aliceGame)
        val aliceRound = db.long("SELECT uid FROM rounds WHERE game_id = $aliceGame")
        assertNotEquals(1L, aliceRound)
        assertEquals(1L, db.long("SELECT dealer_id FROM rounds WHERE uid = $aliceRound"))
        assertEquals(12.0, db.double("SELECT score FROM scores WHERE player_id = 1 AND round_id = $aliceRound"), 0.0)
        assertEquals(1L, db.long("SELECT COUNT(*) FROM game_player_entity WHERE gameId = $aliceGame AND playerId = 1"))
        assertForeignKeysHold()
        assertEquals(2L, db.long("SELECT COUNT(*) FROM scores"))
    }

    @Test
    fun mergeMatchesPlayersByName() {
        insertAlice(db)
        // Another phone's Alice (a different id and color) playing Bob in Bob's game, and dealing its round
        val source = makeSource {
            insertBob(it, idOffset = 100)
            it.execSQL("INSERT INTO players (uid, name, archived, color) VALUES (7, 'Alice', 0, -16711936)")
            it.execSQL("INSERT INTO game_player_entity VALUES (101, 7, 1)")
            it.execSQL("UPDATE rounds SET dealer_id = 7 WHERE uid = 101")
            it.execSQL("INSERT INTO scores VALUES (102, 7, 101, 3.0, '', NULL)")
        }

        importer.import(source.inputStream(), Mode.MERGE)

        assertEquals(1L, db.long("SELECT COUNT(*) FROM players WHERE name = 'Alice'"))
        assertNull(db.string("SELECT color FROM players WHERE uid = 1")) // Alice's settings here stay
        assertEquals(1L, db.long("SELECT COUNT(*) FROM game_player_entity WHERE gameId = 101 AND playerId = 1"))
        assertEquals(1L, db.long("SELECT dealer_id FROM rounds WHERE uid = 101"))
        assertEquals(1L, db.long("SELECT player_id FROM scores WHERE uid = 102"))
        assertEquals(0L, db.long("SELECT COUNT(*) FROM players WHERE uid = 7"))
        assertForeignKeysHold()
    }

    @Test
    fun mergeMatchesPlayerNamesIgnoringCaseAndSpacesAround() {
        db.execSQL("INSERT INTO players (uid, name, archived, color) VALUES (1, 'alice', 0, NULL)")
        db.execSQL("INSERT INTO players (uid, name, archived, color) VALUES (2, 'Bob', 0, NULL)")
        // Another phone's "Alice" and "bob " (with a space the keyboard added), in Bob's game
        val source = makeSource {
            insertBob(it, idOffset = 100)
            it.execSQL("UPDATE players SET name = 'bob ' WHERE uid = 101")
            it.execSQL("INSERT INTO players (uid, name, archived, color) VALUES (7, 'Alice', 0, NULL)")
            it.execSQL("INSERT INTO game_player_entity VALUES (101, 7, 1)")
        }

        importer.import(source.inputStream(), Mode.MERGE)

        // No new players, and the names here stay as they are
        assertEquals(listOf("alice", "Bob"), db.query("SELECT name FROM players ORDER BY uid").use { c ->
            List(c.count) { c.moveToPosition(it); c.getString(0) }
        })
        assertEquals(2L, db.long("SELECT player_id FROM scores WHERE uid = 101"))
        assertEquals(1L, db.long("SELECT COUNT(*) FROM game_player_entity WHERE gameId = 101 AND playerId = 1"))
        assertForeignKeysHold()
    }

    @Test
    fun mergeKeepsTwoImportedPlayersWithOneNameApart() {
        db.execSQL("INSERT INTO players (uid, name, archived, color) VALUES (1, 'Bob', 0, NULL)")
        // Two Bobs in one game
        val source = makeSource {
            insertBob(it, idOffset = 100)
            it.execSQL("INSERT INTO players (uid, name, archived, color) VALUES (102, 'Bob', 0, NULL)")
            it.execSQL("INSERT INTO game_player_entity VALUES (101, 102, 1)")
            it.execSQL("INSERT INTO scores VALUES (102, 102, 101, 3.0, '', NULL)")
        }

        importer.import(source.inputStream(), Mode.MERGE)

        // The first Bob is the one here, and the second is added
        assertEquals(2L, db.long("SELECT COUNT(*) FROM players WHERE name = 'Bob'"))
        assertEquals(1L, db.long("SELECT player_id FROM scores WHERE uid = 101"))
        assertEquals(102L, db.long("SELECT player_id FROM scores WHERE uid = 102"))
        assertEquals(2L, db.long("SELECT COUNT(DISTINCT playerId) FROM game_player_entity WHERE gameId = 101"))
        assertForeignKeysHold()
    }

    @Test
    fun mergingAnOlderBackupDoesNotDuplicateGamesPlayedSince() {
        insertAlice(db)
        db.execSQL("UPDATE games SET lastPlayed = '2026-12-05T17:00:00.000Z'")
        db.execSQL("UPDATE scores SET score = 20.0")
        val before = snapshot(db)
        // Made before the last score: the game was last played earlier, and the score was 12
        val source = makeSource { insertAlice(it) }

        importer.import(source.inputStream(), Mode.MERGE)

        assertEquals(before, snapshot(db))
    }

    @Test
    fun mergeKeepsAnotherPhonesGameWithTheSameIdAndNameApart() {
        insertAlice(db)
        // Another phone's game 1, also named Alice's game, created at another time, with a score of 30
        val source = makeSource {
            insertAlice(it)
            it.execSQL("UPDATE games SET date = '2026-10-01T19:00:00-06:00', lastPlayed = '2026-10-02T01:00:00.000Z'")
            it.execSQL("UPDATE scores SET score = 30.0")
        }

        importer.import(source.inputStream(), Mode.MERGE)

        // Both games are there: the imported one keeps its ids, and the one here moved with its round and score
        assertEquals(2L, db.long("SELECT COUNT(*) FROM games WHERE name = \"Alice's game\""))
        assertEquals(30.0, db.double("SELECT score FROM scores WHERE round_id = 1"), 0.0)
        val moved = db.long("SELECT uid FROM games WHERE date = '$DATE'")
        assertNotEquals(1L, moved)
        val movedRound = db.long("SELECT uid FROM rounds WHERE game_id = $moved")
        assertEquals(12.0, db.double("SELECT score FROM scores WHERE round_id = $movedRound"), 0.0)
        assertEquals(1L, db.long("SELECT COUNT(*) FROM players")) // Alice is the same player in both
        assertForeignKeysHold()
    }

    @Test
    fun mergeDoesNotBringBackRoundsDeletedFromAGameHere() {
        insertAlice(db)
        db.execSQL("INSERT INTO players (uid, name, archived, color) VALUES (2, 'Bob', 0, NULL)")
        val before = snapshot(db)
        // A backup from before Alice's game's second round was deleted, and Bob was taken out of the game
        val source = makeSource {
            insertAlice(it)
            it.execSQL("INSERT INTO players (uid, name, archived, color) VALUES (2, 'Bob', 0, NULL)")
            it.execSQL("INSERT INTO game_player_entity VALUES (1, 2, 1)")
            it.execSQL("INSERT INTO rounds VALUES (2, 1, NULL, 1)")
            it.execSQL("INSERT INTO scores VALUES (2, 1, 2, 3.0, '', NULL)")
            it.execSQL("INSERT INTO scores VALUES (3, 2, 1, 5.0, '', NULL)")
        }

        importer.import(source.inputStream(), Mode.MERGE)

        // Alice's game is here, so it stays as it is
        assertEquals(before, snapshot(db))
    }

    @Test
    fun mergeRecoversDeletedGamesAndPlayers() {
        insertAlice(db)
        insertBob(db, idOffset = 100)
        val source = makeSource {
            insertAlice(it)
            insertBob(it, idOffset = 100)
        }
        // Bob and his game were deleted since the backup, as the app deletes them: the player is archived, and only the
        // game's row is deleted (its rounds and scores go with it, and its seats are left behind)
        db.execSQL("UPDATE players SET archived = 1 WHERE uid = 101")
        db.execSQL("DELETE FROM games WHERE uid = 101")
        assertEquals(0L, db.long("SELECT COUNT(*) FROM rounds WHERE game_id = 101"))
        assertEquals(1L, db.long("SELECT COUNT(*) FROM game_player_entity WHERE gameId = 101"))

        importer.import(source.inputStream(), Mode.MERGE)

        // Everything is back as it was, ids and all
        assertEquals(snapshotOf(source), snapshot(db))
        assertForeignKeysHold()
    }

    @Test
    fun mergeMatchesAPlayerAddedAgainAfterBeingDeleted() {
        // Bob was deleted (archived), then added again under the same name
        db.execSQL("INSERT INTO players (uid, name, archived, color) VALUES (3, 'Bob', 1, NULL)")
        db.execSQL("INSERT INTO players (uid, name, archived, color) VALUES (20, 'Bob', 0, NULL)")
        // Another phone's Bob, in Bob's game
        val source = makeSource { insertBob(it, idOffset = 100) }

        importer.import(source.inputStream(), Mode.MERGE)

        // The game is the new Bob's, and the deleted one stays deleted
        assertEquals(20L, db.long("SELECT playerId FROM game_player_entity WHERE gameId = 101"))
        assertEquals(20L, db.long("SELECT player_id FROM scores WHERE uid = 101"))
        assertEquals(1L, db.long("SELECT archived FROM players WHERE uid = 3"))
        assertEquals(2L, db.long("SELECT COUNT(*) FROM players"))
        assertForeignKeysHold()
    }

    @Test
    fun mergeDoesNotRecoverADeletedPlayerWhoseNameIsTakenAgain() {
        insertAlice(db)
        val source = makeSource { insertAlice(it) }
        // Alice was deleted, then added again under the same name
        db.execSQL("UPDATE players SET archived = 1 WHERE uid = 1")
        db.execSQL("INSERT INTO players (uid, name, archived, color) VALUES (2, 'Alice', 0, NULL)")
        val before = snapshot(db)

        importer.import(source.inputStream(), Mode.MERGE)

        // Only one Alice in the list: her game is here already, and the deleted Alice stays deleted
        assertEquals(before, snapshot(db))
    }

    @Test
    fun mergeLeavesAPlayerDeletedHereAndInTheBackupDeleted() {
        insertAlice(db)
        db.execSQL("UPDATE players SET archived = 1")
        val before = snapshot(db)

        val source = makeSource {
            insertAlice(it)
            it.execSQL("UPDATE players SET archived = 1")
        }

        importer.import(source.inputStream(), Mode.MERGE)

        assertEquals(before, snapshot(db))
    }

    @Test
    fun anOlderBackupIsMigrated() {
        importer.import(oldBackup(File(dir, "old.db")).inputStream(), Mode.REPLACE)

        assertOldBackupsData()
    }

    @Test
    fun undoingToACopyFromAnOlderVersionMigratesIt() {
        insertAlice(db)
        importer.import(makeSource { insertBob(it, idOffset = 100) }.inputStream(), Mode.MERGE)
        // The app was updated since the import, so the copy from before it is an older version of the database
        val copy = importer.lastImportBackup()!!.file
        copy.delete()
        oldBackup(copy)

        assertTrue(importer.undoLastImport())

        assertOldBackupsData()
        assertEquals(1L, db.long("SELECT COUNT(*) FROM games"))
        assertNull(importer.lastImportBackup())
        assertForeignKeysHold()
    }

    @Test
    fun aNewerBackupIsRejectedWithNothingChanged() {
        insertAlice(db)
        val source = makeSource { insertBob(it) }
        SQLiteDatabase.openDatabase(source.path, null, SQLiteDatabase.OPEN_READWRITE).use {
            it.version = AppDatabase.VERSION + 1
        }
        assertRejected(source, Reason.TOO_NEW)
    }

    @Test
    fun garbageIsRejectedWithNothingChanged() {
        insertAlice(db)
        val garbage = File(dir, "garbage.db").apply { writeBytes(ByteArray(4096) { (it * 31).toByte() }) }
        assertRejected(garbage, Reason.NOT_A_BACKUP)
    }

    @Test
    fun anotherAppsDatabaseIsRejectedWithNothingChanged() {
        insertAlice(db)
        val other = File(dir, "other.db")
        SQLiteDatabase.openOrCreateDatabase(other, null).use {
            it.execSQL("CREATE TABLE notes (id INTEGER PRIMARY KEY, text TEXT)")
            it.version = 3
        }
        assertRejected(other, Reason.NOT_A_BACKUP)
    }

    @Test
    fun undoRestoresTheDataFromBeforeTheImportExactly() {
        insertAlice(db)
        db.execSQL("INSERT INTO players (uid, name, archived, color) VALUES (9, 'Zoë \"Ace\"', 1, -16776961)")
        val before = snapshot(db)
        assertNull(importer.lastImportBackup())

        importer.import(makeSource { insertBob(it) }.inputStream(), Mode.MERGE)
        assertNotEquals(before, snapshot(db))
        assertNotNull(importer.lastImportBackup())

        assertTrue(importer.undoLastImport())

        assertEquals(before, snapshot(db))
        assertNull(importer.lastImportBackup())
    }

    @Test
    fun onlyTheLatestBackupIsKept() {
        insertAlice(db)
        val source = makeSource { insertBob(it, idOffset = 100) }
        importer.import(source.inputStream(), Mode.REPLACE)
        val afterFirst = snapshot(db)
        Thread.sleep(5) // A different time for the second backup's name
        importer.import(source.inputStream(), Mode.MERGE)

        assertEquals(1, File(dir, "backups").listFiles()!!.size)
        importer.undoLastImport()
        assertEquals(afterFirst, snapshot(db))
    }

    // ---- Helpers ----

    /** A backup at [file] from database version 12: Old Timer in Old game, with a score of 4 */
    private fun oldBackup(file: File): File {
        migrationHelper.createDatabase(OLD_SOURCE, 12).apply {
            execSQL("INSERT INTO players (uid, name, archived) VALUES (5, 'Old Timer', 0)")
            execSQL(
                "INSERT INTO games (uid, name, date, hasDealer, showRounds, reversedScoring, maxScore, maxRounds, " +
                    "showRoundNotes, useCalculator) VALUES (5, 'Old game', '$DATE', 0, 0, 0, NULL, NULL, 0, 0)"
            )
            execSQL("INSERT INTO game_player_entity VALUES (5, 5, 0)")
            execSQL("INSERT INTO rounds VALUES (5, 5, NULL, 0)")
            execSQL("INSERT INTO scores VALUES (5, 5, 5, 4.0, '', NULL)")
            close()
        }
        context.getDatabasePath(OLD_SOURCE).copyTo(file)
        assertEquals(12, SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READONLY).use { it.version })
        return file
    }

    /** [oldBackup]'s data is the data, brought up to the current version */
    private fun assertOldBackupsData() {
        assertEquals("Old Timer", db.string("SELECT name FROM players WHERE uid = 5"))
        assertNull(db.string("SELECT color FROM players WHERE uid = 5"))
        assertEquals(DATE_UTC, db.string("SELECT lastPlayed FROM games WHERE uid = 5"))
        assertEquals(4.0, db.double("SELECT score FROM scores WHERE uid = 5"), 0.0)
    }

    private fun assertRejected(file: File, reason: Reason) {
        val before = snapshot(db)
        try {
            importer.import(file.inputStream(), Mode.REPLACE)
            fail("The file should have been rejected")
        } catch (e: DatabaseImporter.ImportException) {
            assertEquals(reason, e.reason)
        }
        assertEquals(before, snapshot(db))
        assertNull(importer.lastImportBackup())
    }

    private fun assertForeignKeysHold() {
        db.query("PRAGMA foreign_key_check").use { assertEquals(0, it.count) }
        assertEquals(0L, db.long("SELECT COUNT(*) FROM game_player_entity WHERE gameId NOT IN (SELECT uid FROM games) OR playerId NOT IN (SELECT uid FROM players)"))
    }

    /** A backup file made by a database with [fill]'s data, closed so the file has all of it */
    private fun makeSource(fill: (SupportSQLiteDatabase) -> Unit): File {
        context.deleteDatabase(SOURCE)
        open(SOURCE).apply {
            fill(openHelper.writableDatabase)
            close()
        }
        return context.getDatabasePath(SOURCE).copyTo(File(dir, "source-${System.nanoTime()}.db"))
    }

    private fun open(name: String) = Room.databaseBuilder(context, AppDatabase::class.java, name).build()

    private fun snapshotOf(file: File): Map<String, List<List<Any?>>> =
        SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE).use { sqlite ->
            TABLES.associateWith { table ->
                sqlite.rawQuery("SELECT * FROM $table ORDER BY 1, 2", null).use { it.rows() }
            }
        }

    /** Every row of every table, as stored */
    private fun snapshot(db: SupportSQLiteDatabase): Map<String, List<List<Any?>>> =
        TABLES.associateWith { table -> db.query("SELECT * FROM $table ORDER BY 1, 2").use { it.rows() } }

    private fun android.database.Cursor.rows(): List<List<Any?>> {
        val rows = mutableListOf<List<Any?>>()
        while (moveToNext()) {
            rows += List(columnCount) { i ->
                when (getType(i)) {
                    android.database.Cursor.FIELD_TYPE_NULL -> null
                    android.database.Cursor.FIELD_TYPE_INTEGER -> getLong(i)
                    android.database.Cursor.FIELD_TYPE_FLOAT -> getDouble(i)
                    else -> getString(i)
                }
            }
        }
        return rows
    }

    private fun SupportSQLiteDatabase.string(sql: String): String? =
        query(sql).use { if (it.moveToFirst() && !it.isNull(0)) it.getString(0) else null }

    private fun SupportSQLiteDatabase.long(sql: String): Long = query(sql).use { it.moveToFirst(); it.getLong(0) }

    private fun SupportSQLiteDatabase.double(sql: String): Double = query(sql).use { it.moveToFirst(); it.getDouble(0) }

    companion object {
        private const val TARGET = "import_target"
        private const val SOURCE = "import_source"
        private const val OLD_SOURCE = "import_old_source"
        private const val DATE = "2026-11-29T14:03:12.123-07:00[America/Denver]"
        private const val DATE_UTC = "2026-11-29T21:03:12.123Z" // DATE as lastPlayed stores it
        private val TABLES = listOf("players", "games", "game_player_entity", "rounds", "scores")

        /** Alice (player 1) in her game (1), dealing round 1, with a score (1) of 12 */
        fun insertAlice(db: SupportSQLiteDatabase) {
            db.execSQL("INSERT INTO players (uid, name, archived, color) VALUES (1, 'Alice', 0, NULL)")
            db.execSQL(
                "INSERT INTO games VALUES (1, \"Alice's game\", '$DATE', 1, 1, 0, NULL, NULL, 0, 0, '$DATE_UTC')"
            )
            db.execSQL("INSERT INTO game_player_entity VALUES (1, 1, 0)")
            db.execSQL("INSERT INTO rounds VALUES (1, 1, 1, 0)")
            db.execSQL("INSERT INTO scores VALUES (1, 1, 1, 12.0, 'note', '12')")
        }

        /** Bob, his game, a round, and a score of 7.5, all with id 1 + [idOffset] */
        fun insertBob(db: SupportSQLiteDatabase, idOffset: Int = 0) {
            val id = 1 + idOffset
            db.execSQL("INSERT INTO players (uid, name, archived, color) VALUES ($id, 'Bob', 0, -65536)")
            db.execSQL("INSERT INTO games VALUES ($id, \"Bob's game\", '$DATE', 0, 0, 1, 100.0, 5, 1, 1, '$DATE_UTC')")
            db.execSQL("INSERT INTO game_player_entity VALUES ($id, $id, 0)")
            db.execSQL("INSERT INTO rounds VALUES ($id, $id, NULL, 0)")
            db.execSQL("INSERT INTO scores VALUES ($id, $id, $id, 7.5, '', NULL)")
        }
    }
}
