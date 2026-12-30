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
     * Drops rows that point at a row that isn't there, so they can't break the import: older versions of the app could
     * leave them behind, and deleting a game leaves its players' seats, which have no foreign key. A dealer who isn't a
     * player (0 in old games) becomes no dealer. It runs on the imported copy, and on the app's own data before a
     * merge, so merging changes those rows here too, and Undo can't bring them back.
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
     * Players are matched by name, ignoring case and spaces around it: an imported player with the same name as one
     * here is that player, whose name and color stay as they are, and the import's games and scores point to them. One
     * deleted here but not in the backup is recovered (deleting a player only archives them, keeping their scores),
     * unless another player here has their name. Other players are added, keeping their imported id when it's free.
     *
     * Games are added whole, or not at all: an imported game that's already here (the same id, name, and created date)
     * is skipped with its players' seats, rounds, and scores, and the game here stays exactly as it is. So merging an
     * older backup doesn't bring back rounds deleted since, or undo score changes. The created date is part of the
     * match because every phone numbers its games from 1, and two phones' game 3 can both be Hearts. A game deleted
     * here since the backup is missing, so it's added back, which recovers it.
     *
     * The rows that are added keep their imported ids, so exporting again gives the same ids. When one's id is taken
     * here, the row here moves to a new id (with everything that points to it) to make room.
     */
    private fun mergeIn(imported: Map<String, List<ContentValues>>) = inTransaction {
        val nextIds = TABLES_WITH_IDS.associateWith { table ->
            val inImport = imported.getValue(table).maxOfOrNull { it.getAsLong(ID) } ?: 0L
            maxOf(inImport, target.long("SELECT IFNULL(MAX(uid), 0) FROM $table")) + 1
        }.toMutableMap()
        fun newId(table: String): Long = nextIds.getValue(table).also { nextIds[table] = it + 1 }
        // Clears rows here that point at nothing: a deleted game's seats would be taken for the seats of an imported
        // game with its id
        removeOrphans(target)

        val playerIds = mergePlayers(imported.getValue(PlayerEntity.TABLE_NAME)) { newId(PlayerEntity.TABLE_NAME) }
        val rows = withPlayerIds(imported, playerIds)

        val gamesHere = mutableSetOf<Long>()
        val sameGame = listOf(GameEntity.COLUMN_NAME, GameEntity.COLUMN_CREATED)
        for (game in rows.getValue(GameEntity.TABLE_NAME)) {
            val id = game.getAsLong(ID)
            val sql = "SELECT ${sameGame.joinToString()} FROM ${GameEntity.TABLE_NAME} WHERE uid = ?"
            val here = target.query(sql, arrayOf(id))
                .use { c -> if (c.moveToFirst()) sameGame.indices.map { c.value(it) } else null }
            if (here == sameGame.map { game.get(it) }) {
                gamesHere += id
                continue
            }
            if (here != null) {
                val new = newId(GameEntity.TABLE_NAME)
                move(GameEntity.TABLE_NAME, ID, id, new)
                move(RoundEntity.TABLE_NAME, RoundEntity.COLUMN_GAME_ID, id, new)
                move(GamePlayerJoin.TABLE_NAME, GamePlayerJoin.COLUMN_GAME_ID, id, new)
            }
            target.insertRow(GameEntity.TABLE_NAME, game)
        }

        rows.getValue(GamePlayerJoin.TABLE_NAME)
            .filter { it.getAsLong(GamePlayerJoin.COLUMN_GAME_ID) !in gamesHere }
            .forEach { target.insertRow(GamePlayerJoin.TABLE_NAME, it) }
        val rounds = rows.getValue(RoundEntity.TABLE_NAME)
            .filter { it.getAsLong(RoundEntity.COLUMN_GAME_ID) !in gamesHere }
        add(rounds, RoundEntity.TABLE_NAME) { old ->
            val new = newId(RoundEntity.TABLE_NAME)
            move(RoundEntity.TABLE_NAME, ID, old, new)
            move(ScoreEntity.TABLE_NAME, ScoreEntity.COLUMN_ROUND_ID, old, new)
        }
        val roundIds = rounds.map { it.getAsLong(ID) }.toSet()
        val scores = rows.getValue(ScoreEntity.TABLE_NAME)
            .filter { it.getAsLong(ScoreEntity.COLUMN_ROUND_ID) in roundIds }
        add(scores, ScoreEntity.TABLE_NAME) { old ->
            move(ScoreEntity.TABLE_NAME, ID, old, newId(ScoreEntity.TABLE_NAME))
        }
    }

    /**
     * Adds the imported players that aren't here yet, and returns the id here of each imported player.
     *
     * Each player here stands in for at most one imported player, so a game never ends up with the same player twice
     * (when either side has two players with one name). A player here with the same id and name goes first, so merging
     * this device's own backup keeps its players. Otherwise a player who isn't deleted goes before one who is, so a
     * player deleted and then added again under the same name gets the import's games.
     */
    private fun mergePlayers(players: List<ContentValues>, newId: () -> Long): Map<Long, Long> {
        val archived = PlayerEntity.COLUMN_ARCHIVED
        val here = target.query(
            "SELECT uid, ${PlayerEntity.COLUMN_NAME}, $archived FROM ${PlayerEntity.TABLE_NAME} ORDER BY $archived, uid"
        ).use { c ->
            List(c.count) { c.moveToPosition(it); PlayerHere(c.getLong(0), c.getString(1), c.getLong(2) != 0L) }
        }
        val unmatched = here.toMutableList() // Players who aren't deleted first, then lowest id first
        val ids = mutableMapOf<Long, Long>()
        fun matchTo(sameAs: (importedId: Long, name: String, player: PlayerHere) -> Boolean) {
            for (row in players) {
                val importedId = row.getAsLong(ID)
                if (importedId in ids) continue
                val name = row.getAsString(PlayerEntity.COLUMN_NAME)
                val player = unmatched.find { sameAs(importedId, name, it) } ?: continue
                ids[importedId] = player.id
                unmatched -= player
            }
        }
        matchTo { importedId, name, player -> player.id == importedId && sameName(player.name, name) }
        matchTo { _, name, player -> sameName(player.name, name) }

        // Recovers a player deleted (archived) here but not in the backup, unless another player here has the name
        val active = here.filterNot { it.archived }
        for (row in players) {
            val player = here.find { it.id == ids[row.getAsLong(ID)] } ?: continue
            if (!player.archived || row.getAsLong(archived) != 0L) continue
            if (active.any { sameName(it.name, player.name) }) continue
            target.execSQL("UPDATE ${PlayerEntity.TABLE_NAME} SET $archived = 0 WHERE uid = ${player.id}")
        }

        val taken = here.map { it.id }.toSet()
        for (row in players) {
            val importedId = row.getAsLong(ID)
            if (importedId in ids) continue
            val id = if (importedId in taken) newId() else importedId
            ids[importedId] = id
            target.insertRow(PlayerEntity.TABLE_NAME, ContentValues(row).apply { put(ID, id) })
        }
        return ids
    }

    /** A player already in the app's data, for [mergePlayers] */
    private data class PlayerHere(val id: Long, val name: String, val archived: Boolean)

    /** Names typed on two phones: "alice" and "Alice ", with a space the keyboard added, are the same player */
    private fun sameName(a: String, b: String) = a.trim().equals(b.trim(), ignoreCase = true)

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

    /** Adds [rows] to [table], with [moveExisting] first moving a row here out of the way of one with its id */
    private fun add(rows: List<ContentValues>, table: String, moveExisting: (Long) -> Unit) {
        for (row in rows) {
            val id = row.getAsLong(ID)
            if (target.long("SELECT COUNT(*) FROM $table WHERE uid = $id") > 0) moveExisting(id)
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
