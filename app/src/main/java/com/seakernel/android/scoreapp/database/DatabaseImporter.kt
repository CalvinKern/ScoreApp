package com.seakernel.android.scoreapp.database

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.sqlite.db.SupportSQLiteDatabase
import com.seakernel.android.scoreapp.database.entities.GameEntity
import com.seakernel.android.scoreapp.database.entities.GamePlayerJoin
import com.seakernel.android.scoreapp.database.entities.PlayerEntity
import com.seakernel.android.scoreapp.database.entities.RoundEntity
import com.seakernel.android.scoreapp.database.entities.ScoreEntity
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream

/**
 * Reads a backup made by [DatabaseExporter.exportBackup] back into the app's database, either replacing everything
 * ([Mode.REPLACE]) or adding it to what's there ([Mode.MERGE]).
 *
 * The picked file is copied into [workDir] and checked there before anything changes: it has to be SQLite, pass
 * integrity_check, have Room's room_master_table and the app's tables, and be at most [AppDatabase.VERSION]. Older
 * ones are brought up to date with the app's migrations, on that copy. Room then opens it, which also checks its
 * schema matches the app's.
 *
 * Before changing anything, the current data is backed up to [backupDir], which [undoLastImport] restores.
 *
 * The rows are written through [target] (Room's own connection) in one transaction, so nothing is half imported if it
 * fails, and Room's database is never closed or swapped. Nothing observes the tables for changes: each screen reads
 * them when it's shown, so the game list has the imported games once Settings closes.
 */
class DatabaseImporter(
    private val context: Context,
    private val target: SupportSQLiteDatabase,
    private val workDir: File,
    private val backupDir: File,
    private val keepBackups: Int = 1,
) {
    enum class Mode { REPLACE, MERGE }

    /** Why a file couldn't be imported */
    class ImportException(val reason: Reason, cause: Throwable? = null) : IOException(reason.name, cause)

    enum class Reason {
        /** Not a Score Pad backup, or a damaged one */
        NOT_A_BACKUP,

        /** Made by a newer version of the app, which this one can't read */
        TOO_NEW,
    }

    /** A copy of the data from before an import */
    data class ImportBackup(val file: File, val madeAtMillis: Long)

    /** Imports [input], after backing up the current data. Throws [ImportException] for a file it can't import. */
    @Throws(IOException::class)
    fun import(input: InputStream, mode: Mode) {
        val rows = read(input)
        val backup = backUpCurrentData()
        try {
            when (mode) {
                Mode.REPLACE -> replaceWith(rows)
                Mode.MERGE -> mergeIn(rows)
            }
        } catch (e: Exception) {
            // Nothing changed, so the backup from before the last import that did is still the one to undo to
            backup.delete()
            throw e
        }
        pruneBackups()
    }

    /** The backup [undoLastImport] restores, if there is one */
    fun lastImportBackup(): ImportBackup? = backups().firstOrNull()

    /** Puts the data back as it was before the last import, and removes that backup. Returns false with none. */
    @Throws(IOException::class)
    fun undoLastImport(): Boolean {
        val backup = lastImportBackup() ?: return false
        replaceWith(backup.file.inputStream().use(::read))
        backup.file.delete()
        return true
    }

    // ---- Reading and checking the file ----

    /** Every row of the app's tables in [input], once it's checked and up to date */
    private fun read(input: InputStream): Map<String, List<ContentValues>> {
        workDir.mkdirs()
        val copy = File(workDir, IMPORT_FILE)
        deleteDatabaseFiles(copy)
        try {
            FileOutputStream(copy).use { input.copyTo(it) }
            check(copy)
            val db = try {
                // Runs the migrations, and checks the schema is the app's (Room's identity hash)
                Room.databaseBuilder(context, AppDatabase::class.java, copy.absolutePath)
                    .addMigrations(*AppDatabase.migrations())
                    .build()
                    .also { it.openHelper.writableDatabase }
            } catch (e: Exception) {
                throw ImportException(Reason.NOT_A_BACKUP, e)
            }
            try {
                val source = db.openHelper.writableDatabase
                removeOrphans(source)
                return TABLES.associateWith { table -> source.readRows(table) }
            } finally {
                db.close()
            }
        } finally {
            deleteDatabaseFiles(copy)
        }
    }

    private fun check(file: File) {
        val header = ByteArray(SQLITE_HEADER.size)
        val read = file.inputStream().use { it.read(header) }
        if (read != header.size || !header.contentEquals(SQLITE_HEADER)) throw ImportException(Reason.NOT_A_BACKUP)

        val db = try {
            SQLiteDatabase.openDatabase(
                file.path,
                null,
                SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.NO_LOCALIZED_COLLATORS,
            )
        } catch (e: Exception) {
            throw ImportException(Reason.NOT_A_BACKUP, e)
        }
        db.use {
            val version = try {
                if (db.string("PRAGMA integrity_check") != "ok") throw ImportException(Reason.NOT_A_BACKUP)
                val tables = db.rawQuery("SELECT name FROM sqlite_master WHERE type = 'table'", null).use { c ->
                    List(c.count) { c.moveToPosition(it); c.getString(0) }.toSet()
                }
                if (!tables.containsAll(TABLES + ROOM_MASTER_TABLE)) throw ImportException(Reason.NOT_A_BACKUP)
                db.version
            } catch (e: ImportException) {
                throw e
            } catch (e: Exception) {
                throw ImportException(Reason.NOT_A_BACKUP, e)
            }
            if (version > AppDatabase.VERSION) throw ImportException(Reason.TOO_NEW)
            if (version < 1) throw ImportException(Reason.NOT_A_BACKUP)
        }
    }

    /**
     * Drops rows that point at a row that isn't there, which older versions of the app could leave behind, so they
     * can't break the import. It's only the private copy that changes.
     */
    private fun removeOrphans(db: SupportSQLiteDatabase) {
        db.execSQL("DELETE FROM rounds WHERE game_id NOT IN (SELECT uid FROM games)")
        db.execSQL("UPDATE rounds SET dealer_id = NULL WHERE dealer_id NOT IN (SELECT uid FROM players)")
        db.execSQL(
            "DELETE FROM scores WHERE round_id NOT IN (SELECT uid FROM rounds) " +
                "OR player_id NOT IN (SELECT uid FROM players)"
        )
        db.execSQL(
            "DELETE FROM game_player_entity WHERE gameId NOT IN (SELECT uid FROM games) " +
                "OR playerId NOT IN (SELECT uid FROM players)"
        )
    }

    // ---- The backup from before an import ----

    private fun backUpCurrentData(): File {
        backupDir.mkdirs()
        val now = System.currentTimeMillis()
        val file = File(backupDir, "$BACKUP_PREFIX$now$BACKUP_SUFFIX")
        val partial = File(backupDir, "${file.name}.part")
        FileOutputStream(partial).use { DatabaseExporter(target).exportBackup(it) }
        if (!partial.renameTo(file)) {
            partial.delete()
            throw IOException("Couldn't save the backup from before the import")
        }
        return file
    }

    /** Newest first */
    private fun backups(): List<ImportBackup> =
        (backupDir.listFiles() ?: emptyArray())
            .mapNotNull { file ->
                file.name.removePrefix(BACKUP_PREFIX).removeSuffix(BACKUP_SUFFIX).toLongOrNull()
                    ?.takeIf { file.name.startsWith(BACKUP_PREFIX) && file.name.endsWith(BACKUP_SUFFIX) }
                    ?.let { ImportBackup(file, it) }
            }
            .sortedByDescending { it.madeAtMillis }

    private fun pruneBackups() {
        backups().drop(keepBackups).forEach { it.file.delete() }
    }

    // ---- Writing ----

    /** The import becomes all the data, ids and all */
    private fun replaceWith(rows: Map<String, List<ContentValues>>) = inTransaction {
        for (table in TABLES.reversed()) target.delete(table, null, null)
        for (table in TABLES) rows.getValue(table).forEach { target.insertRow(table, it) }
    }

    /**
     * Adds the import to the data that's there.
     *
     * Players are matched by name: an imported player with the same name as one here is that player, whose settings
     * (color, archived) stay as they are, and the import's games and scores point to them. Other players are added,
     * keeping their imported id when it's free.
     *
     * The other rows keep their imported ids, so exporting again gives the same ids. When an imported row's id is
     * already taken, it's either the same row, which is left as it is and not added again, or a different one, which
     * moves to a new id (with everything that points to it) to make room. Parents go first, so a child's parent ids are
     * already where they'll end up when it's compared. A row is the same as one in the import when it has the same id
     * and:
     * - a game: the same name and created date, since every phone numbers its games from 1 and two phones' game 3 can
     *   both be Hearts. Its settings stay as they are on this device.
     * - a round: the same game and round number. Its dealer stays as it is.
     * - a score: the same round and player. Its value and note stay as they are.
     * - a player's seat in a game (game_player_entity, keyed by game and player): the same game and player, so the
     *   seat on this device stays.
     */
    private fun mergeIn(imported: Map<String, List<ContentValues>>) = inTransaction {
        val nextIds = TABLES_WITH_IDS.associateWith { table ->
            val inImport = imported.getValue(table).maxOfOrNull { it.getAsLong(ID) } ?: 0L
            maxOf(inImport, target.long("SELECT IFNULL(MAX(uid), 0) FROM $table")) + 1
        }.toMutableMap()
        fun newId(table: String): Long = nextIds.getValue(table).also { nextIds[table] = it + 1 }

        val playerIds = mergePlayers(imported.getValue(PlayerEntity.TABLE_NAME)) { newId(PlayerEntity.TABLE_NAME) }
        val rows = withPlayerIds(imported, playerIds)
        merge(rows, GameEntity.TABLE_NAME, listOf(GameEntity.COLUMN_NAME, GameEntity.COLUMN_CREATED)) { old ->
            val new = newId(GameEntity.TABLE_NAME)
            move(GameEntity.TABLE_NAME, ID, old, new)
            move(RoundEntity.TABLE_NAME, RoundEntity.COLUMN_GAME_ID, old, new)
            move(GamePlayerJoin.TABLE_NAME, GamePlayerJoin.COLUMN_GAME_ID, old, new)
        }
        for (seat in rows.getValue(GamePlayerJoin.TABLE_NAME)) {
            target.insert(GamePlayerJoin.TABLE_NAME, SQLiteDatabase.CONFLICT_IGNORE, seat)
        }
        merge(rows, RoundEntity.TABLE_NAME, listOf(RoundEntity.COLUMN_GAME_ID, RoundEntity.COLUMN_ROUND_NUMBER)) { old ->
            val new = newId(RoundEntity.TABLE_NAME)
            move(RoundEntity.TABLE_NAME, ID, old, new)
            move(ScoreEntity.TABLE_NAME, ScoreEntity.COLUMN_ROUND_ID, old, new)
        }
        merge(rows, ScoreEntity.TABLE_NAME, listOf(ScoreEntity.COLUMN_ROUND_ID, ScoreEntity.COLUMN_PLAYER_ID)) { old ->
            move(ScoreEntity.TABLE_NAME, ID, old, newId(ScoreEntity.TABLE_NAME))
        }
    }

    /**
     * Adds the imported players that aren't here yet, and returns the id here of each imported player.
     *
     * Each player here stands in for at most one imported player, so a game never ends up with the same player twice
     * (when either side has two players with one name). A player here with the same id and name goes first, so merging
     * this device's own backup changes nothing.
     */
    private fun mergePlayers(players: List<ContentValues>, newId: () -> Long): Map<Long, Long> {
        val here = target.query("SELECT uid, name FROM ${PlayerEntity.TABLE_NAME} ORDER BY uid").use { c ->
            List(c.count) { c.moveToPosition(it); c.getLong(0) to c.getString(1) }
        }
        val unmatched = here.toMutableSet() // Lowest id first
        val ids = mutableMapOf<Long, Long>()
        fun matchTo(sameAs: (importedId: Long, name: String, player: Pair<Long, String>) -> Boolean) {
            for (row in players) {
                val importedId = row.getAsLong(ID)
                if (importedId in ids) continue
                val name = row.getAsString(PlayerEntity.COLUMN_NAME)
                val player = unmatched.find { sameAs(importedId, name, it) } ?: continue
                ids[importedId] = player.first
                unmatched -= player
            }
        }
        matchTo { importedId, name, (id, nameHere) -> id == importedId && nameHere == name }
        matchTo { _, name, (_, nameHere) -> nameHere == name }

        val taken = here.map { it.first }.toSet()
        for (row in players) {
            val importedId = row.getAsLong(ID)
            if (importedId in ids) continue
            val id = if (importedId in taken) newId() else importedId
            ids[importedId] = id
            target.insertRow(PlayerEntity.TABLE_NAME, ContentValues(row).apply { put(ID, id) })
        }
        return ids
    }

    /** The rows, with the imported player ids they point at changed to [playerIds] */
    private fun withPlayerIds(
        rows: Map<String, List<ContentValues>>,
        playerIds: Map<Long, Long>,
    ): Map<String, List<ContentValues>> {
        val columns = mapOf(
            GamePlayerJoin.TABLE_NAME to GamePlayerJoin.COLUMN_PLAYER_ID,
            RoundEntity.TABLE_NAME to RoundEntity.COLUMN_DEALER_ID,
            ScoreEntity.TABLE_NAME to ScoreEntity.COLUMN_PLAYER_ID,
        )
        return rows.mapValues { (table, tableRows) ->
            val column = columns[table] ?: return@mapValues tableRows
            tableRows.map { row ->
                val id = row.getAsLong(column) ?: return@map row // A round with no dealer
                ContentValues(row).apply { put(column, playerIds.getValue(id)) }
            }
        }
    }

    /**
     * Adds each of [table]'s imported rows. One whose id is taken by a row with the same [sameColumns] is the same row
     * and isn't added. Otherwise [moveExisting] moves the row that's there out of the way first.
     */
    private fun merge(
        rows: Map<String, List<ContentValues>>,
        table: String,
        sameColumns: List<String>,
        moveExisting: (Long) -> Unit,
    ) {
        for (row in rows.getValue(table)) {
            val id = row.getAsLong(ID)
            val existing = target.query("SELECT ${sameColumns.joinToString()} FROM $table WHERE uid = ?", arrayOf(id))
                .use { c -> if (c.moveToFirst()) sameColumns.indices.map { c.value(it) } else null }
            if (existing != null) {
                if (existing == sameColumns.map { row.get(it) }) continue
                moveExisting(id)
            }
            target.insertRow(table, row)
        }
    }

    private fun move(table: String, column: String, old: Long, new: Long) {
        target.execSQL("UPDATE $table SET $column = ? WHERE $column = ?", arrayOf(new, old))
    }

    private fun inTransaction(block: () -> Unit) {
        target.beginTransaction()
        try {
            // Rows point at ids that are moved or added later in the transaction, so they're only checked at the end
            // (when foreign keys are on)
            target.execSQL("PRAGMA defer_foreign_keys = ON")
            block()
            target.setTransactionSuccessful()
        } finally {
            target.endTransaction()
        }
    }

    // ---- Helpers ----

    private fun SupportSQLiteDatabase.insertRow(table: String, row: ContentValues) {
        insert(table, SQLiteDatabase.CONFLICT_ABORT, row)
    }

    private fun SupportSQLiteDatabase.readRows(table: String): List<ContentValues> =
        query("SELECT * FROM $table ORDER BY rowid").use { c ->
            val rows = ArrayList<ContentValues>(c.count)
            while (c.moveToNext()) {
                rows += ContentValues().apply {
                    for (i in 0 until c.columnCount) {
                        val name = c.getColumnName(i)
                        when (val value = c.value(i)) {
                            null -> putNull(name)
                            is Long -> put(name, value)
                            is Double -> put(name, value)
                            is ByteArray -> put(name, value)
                            else -> put(name, value.toString())
                        }
                    }
                }
            }
            rows
        }

    /** The value as SQLite stores it, so doubles keep every digit */
    private fun Cursor.value(column: Int): Any? = when (getType(column)) {
        Cursor.FIELD_TYPE_NULL -> null
        Cursor.FIELD_TYPE_INTEGER -> getLong(column)
        Cursor.FIELD_TYPE_FLOAT -> getDouble(column)
        Cursor.FIELD_TYPE_BLOB -> getBlob(column)
        else -> getString(column)
    }

    private fun SupportSQLiteDatabase.long(sql: String): Long = query(sql).use { it.moveToFirst(); it.getLong(0) }

    private fun SQLiteDatabase.string(sql: String): String? =
        rawQuery(sql, null).use { if (it.moveToFirst()) it.getString(0) else null }

    private fun deleteDatabaseFiles(file: File) {
        SQLiteDatabase.deleteDatabase(file)
    }

    companion object {
        private const val ID = "uid"
        private const val IMPORT_FILE = "import.db"
        private const val ROOM_MASTER_TABLE = "room_master_table"
        private const val BACKUP_PREFIX = "before-import-"
        private const val BACKUP_SUFFIX = ".db"
        private val SQLITE_HEADER = "SQLite format 3\u0000".toByteArray(Charsets.US_ASCII)

        /** Parents before children */
        private val TABLES = listOf(
            PlayerEntity.TABLE_NAME,
            GameEntity.TABLE_NAME,
            GamePlayerJoin.TABLE_NAME,
            RoundEntity.TABLE_NAME,
            ScoreEntity.TABLE_NAME,
        )
        private val TABLES_WITH_IDS = TABLES - GamePlayerJoin.TABLE_NAME

        /** For the app's own database, keeping the backup from before an import in its private files */
        fun forApp(context: Context) = DatabaseImporter(
            context,
            AppDatabase.getInstance(context).openHelper.writableDatabase,
            File(context.cacheDir, "import"),
            File(context.filesDir, "backups"),
        )
    }
}
