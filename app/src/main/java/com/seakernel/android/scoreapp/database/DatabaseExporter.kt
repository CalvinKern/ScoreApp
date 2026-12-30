package com.seakernel.android.scoreapp.database

import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import androidx.annotation.VisibleForTesting
import androidx.sqlite.db.SupportSQLiteDatabase
import org.threeten.bp.ZoneId
import org.threeten.bp.ZonedDateTime
import org.threeten.bp.format.DateTimeFormatter
import org.threeten.bp.format.DateTimeParseException
import java.io.File
import java.io.FileInputStream
import java.io.FilterOutputStream
import java.io.IOException
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Writes the app's data out of the app:
 * - A backup, which is a plain copy of the database file, untouched so a later import can check its schema version
 *   (user_version and room_master_table) and run Room's migrations on it.
 * - A spreadsheet export: a zip with a CSV file per table, for viewing only. It can't be imported.
 *
 * Only the app's own database is exported, not the analytics one in the same folder. Takes the open [database] and
 * writes to any stream, so it doesn't need the screen, and doesn't close the stream.
 */
class DatabaseExporter(private val database: SupportSQLiteDatabase) {

    /** Runs between the first checkpoint and taking the write lock, so a test can write in between */
    @VisibleForTesting
    internal var afterCheckpoint: () -> Unit = {}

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
        val path = database.path?.takeIf { it != IN_MEMORY_PATH }
            ?: throw IOException("An in-memory database has no file to back up")
        val catchUp = if (database.isWriteAheadLoggingEnabled) openCheckpointConnection(path) else null
        try {
            database.query("PRAGMA wal_checkpoint(TRUNCATE)").use { it.moveToFirst() }
            afterCheckpoint()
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
     * Writes a zip of CSV files to [out]: one per table, named after it, plus [SCORES_WITH_NAMES_FILE] (every score with
     * its game, round, and player names, and its game's times as they were where [exportedAt] is) and a README that
     * explains them. Tables are found as it exports, so ones added later are included. Each table's file mirrors it:
     * its column names, then its values as they're stored.
     *
     * Everything is read in one transaction, so all the files come from the same moment. It's read-only, but Android
     * runs it on Room's write connection, so the app's writes wait until the zip is written (the user is in Settings).
     */
    @Throws(IOException::class)
    fun exportSpreadsheets(out: OutputStream, exportedAt: ZonedDateTime) {
        // Closing the zip frees its compressor, and leaves [out] open for the caller
        ZipOutputStream(KeepOpen(out)).use { zip -> writeSpreadsheets(zip, exportedAt) }
        out.flush()
    }

    private fun writeSpreadsheets(zip: ZipOutputStream, exportedAt: ZonedDateTime) {
        database.beginTransactionReadOnly()
        try {
            val tables = tableNames()
            val rowCounts = tables.associateWith { count("SELECT COUNT(*) FROM ${quote(it)}") } +
                (SCORES_WITH_NAMES_FILE to count("SELECT COUNT(*) FROM ($SCORES_WITH_NAMES_SQL)"))

            zip.putNextEntry(ZipEntry(README_FILE))
            zip.write(readme(exportedAt, tables, rowCounts).toByteArray(Charsets.UTF_8))
            zip.closeEntry()

            zip.putNextEntry(ZipEntry(SCORES_WITH_NAMES_FILE))
            database.query(SCORES_WITH_NAMES_SQL).use {
                writeCsv(it, zip) { column, value ->
                    if (column in SCORES_WITH_NAMES_TIMES) localTime(value, exportedAt.zone) else value
                }
            }
            zip.closeEntry()

            for (table in tables) {
                zip.putNextEntry(ZipEntry("$table.csv"))
                database.query("SELECT * FROM ${quote(table)}").use { writeCsv(it, zip) }
                zip.closeEntry()
            }
        } finally {
            database.endTransaction()
        }
    }

    /** Passes everything through to [out] but doesn't close it */
    private class KeepOpen(out: OutputStream) : FilterOutputStream(out) {
        override fun write(b: ByteArray, off: Int, len: Int) = out.write(b, off, len)
        override fun close() = flush()
    }

    /** The app's tables, leaving out SQLite's, Android's, and Room's own */
    private fun tableNames(): List<String> = database.query(
        """
        SELECT name FROM sqlite_master
        WHERE type = 'table'
        AND name NOT LIKE 'sqlite\_%' ESCAPE '\'
        AND name NOT IN ('android_metadata', 'room_master_table')
        ORDER BY name
        """
    ).use { cursor -> List(cursor.count) { cursor.moveToPosition(it); cursor.getString(0) } }

    private fun count(sql: String): Long = database.query(sql).use { it.moveToFirst(); it.getLong(0) }

    /** Writes the cursor's rows, each value as stored unless [convert] (given the column's name) changes it */
    private fun writeCsv(
        cursor: Cursor,
        out: OutputStream,
        convert: (column: String, value: Any?) -> Any? = { _, value -> value },
    ) {
        val csv = CsvWriter(out)
        val columns = cursor.columnNames.toList()
        csv.writeRow(columns)
        while (cursor.moveToNext()) {
            csv.writeRow(List(cursor.columnCount) { column -> convert(columns[column], cursor.value(column)) })
        }
        csv.flush()
    }

    /**
     * A stored date and time as it was in [zone], like 2026-11-29 14:03:12, which spreadsheet apps read as a date and
     * time. Anything that isn't a date is left as it is.
     */
    private fun localTime(value: Any?, zone: ZoneId): Any? {
        val time = (value as? String)?.let {
            try {
                ZonedDateTime.parse(it)
            } catch (e: DateTimeParseException) {
                null
            }
        } ?: return value
        return time.withZoneSameInstant(zone).format(SPREADSHEET_TIME_FORMAT)
    }

    /** The value as SQLite stores it */
    private fun Cursor.value(column: Int): Any? = when (getType(column)) {
        Cursor.FIELD_TYPE_NULL -> null
        Cursor.FIELD_TYPE_INTEGER -> getLong(column)
        Cursor.FIELD_TYPE_FLOAT -> getDouble(column)
        Cursor.FIELD_TYPE_BLOB -> getBlob(column)
        else -> getString(column)
    }

    private fun quote(name: String) = "\"" + name.replace("\"", "\"\"") + "\""

    private fun readme(exportedAt: ZonedDateTime, tables: List<String>, rowCounts: Map<String, Long>): String {
        val fileList = (listOf(SCORES_WITH_NAMES_FILE) + tables).joinToString("\n") { name ->
            val (file, description) = if (name == SCORES_WITH_NAMES_FILE) {
                name to SCORES_WITH_NAMES_DESCRIPTION
            } else {
                "$name.csv" to (TABLE_DESCRIPTIONS[name] ?: "Another table in the app's database.")
            }
            "$file (${rowCounts[name]} rows)\n    $description"
        }
        return README_TEMPLATE
            .replace("{exported}", README_TIME_FORMAT.format(exportedAt))
            .replace("{version}", database.version.toString())
            .replace("{files}", fileList)
            .replace("{zone}", exportedAt.zone.id)
            .replace("\n", CsvWriter.LINE_END)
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
            // Whether it was blocked (it reports -1 for both counts then), the log's size, and how much of it is in the
            // database file, in frames
            cursor.moveToFirst() && cursor.getInt(0) == 0 && cursor.getLong(1) == cursor.getLong(2)
        }

    companion object {
        const val BACKUP_MIME_TYPE = "application/vnd.sqlite3"
        const val SPREADSHEETS_MIME_TYPE = "application/zip"

        const val README_FILE = "README.txt"
        const val SCORES_WITH_NAMES_FILE = "scores_with_names.csv"

        /**
         * Every score with the names of its game, player, and dealer, in the order the game shows them. Rounds are
         * numbered as the game shows them (1 is the first), ordered like it: by round_number, then uid. Seats count
         * from 1, and a player taken out of the game keeps their scores with no seat.
         *
         * No window functions: SQLite on Android 7 is too old for them.
         */
        private const val SCORES_WITH_NAMES_SQL = """
            SELECT
                g.uid AS game_id,
                g.name AS game_name,
                g.date AS game_created,
                g.lastPlayed AS game_last_played,
                (
                    SELECT COUNT(*) FROM rounds r2
                    WHERE r2.game_id = r.game_id
                    AND (r2.round_number < r.round_number OR (r2.round_number = r.round_number AND r2.uid <= r.uid))
                ) AS round,
                r.uid AS round_id,
                r.dealer_id,
                d.name AS dealer_name,
                s.player_id,
                p.name AS player_name,
                gp.playerPosition + 1 AS seat,
                s.uid AS score_id,
                s.score,
                s.score_input,
                s.score_data AS note
            FROM scores s
            JOIN rounds r ON r.uid = s.round_id
            JOIN games g ON g.uid = r.game_id
            LEFT JOIN players p ON p.uid = s.player_id
            LEFT JOIN players d ON d.uid = r.dealer_id
            LEFT JOIN game_player_entity gp ON gp.gameId = r.game_id AND gp.playerId = s.player_id
            ORDER BY g.uid, r.round_number, r.uid, gp.playerPosition IS NULL, gp.playerPosition, s.player_id
        """

        /** The columns of [SCORES_WITH_NAMES_SQL] written in the phone's time zone, see [localTime] */
        private val SCORES_WITH_NAMES_TIMES = setOf("game_created", "game_last_played")

        private const val SCORES_WITH_NAMES_DESCRIPTION =
            "Every score with its game, round, and player names, one score per row. The easiest place to start, " +
                "for filters and pivot tables. round counts from 1 in each game, and seat from 1 (empty for a " +
                "player taken out of the game). game_created and game_last_played are in the time zone this was " +
                "exported in ({zone}), like 2026-11-29 14:03:12, which spreadsheet apps read as dates and times. " +
                "The ids link each row to the other files."

        private val TABLE_DESCRIPTIONS = mapOf(
            "games" to "One row per game: its name, when it was created (date, in the time zone it was created in) " +
                "and last played (lastPlayed, in UTC), and its settings. Games from before schema version 14 have " +
                "no created date, so their date is when they were last played before that update.",
            "players" to "Everyone added as a player. archived is 1 for a player deleted from the list, who's " +
                "kept for the games they were in. color is empty for the seat's color.",
            "game_player_entity" to "Which players are in each game, and in which seat (playerPosition, 0 is first).",
            "rounds" to "One row per round. A game's rounds go in order of round_number, then uid.",
            "scores" to "One row per player per round: the score, what was typed for it (score_input), and the " +
                "player's note for the round (score_data).",
        )

        private val README_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss xxx", Locale.US)
        private val SPREADSHEET_TIME_FORMAT = DateTimeFormatter.ofPattern("yyyy-MM-dd HH:mm:ss", Locale.US)

        private val README_TEMPLATE = """
            |Score Pad spreadsheet export
            |============================
            |
            |Exported: {exported}
            |Database schema version: {version}
            |
            |These files are for looking at your games in a spreadsheet app. They can't be
            |imported back into Score Pad. To keep a backup you can restore, use Export Backup
            |in Score Pad's Settings, which saves a .db file.
            |
            |Files
            |-----
            |{files}
            |
            |Each file named after a table is a copy of that table in the app's database:
            |the column names in the first row, then the values as they're stored.
            |- uid is each row's id. The other id columns link the tables together.
            |- Settings that are on or off are 1 or 0.
            |- An empty cell is an empty value (null).
            |- Dates are ISO 8601 with the time zone, like 2026-11-29T14:03:12.123-07:00[America/Denver].
            |- Colors are ARGB color numbers.
            |- The files are UTF-8, with commas between values.
            |
            |How the tables link
            |-------------------
            |games -> rounds -> scores
            |    rounds.game_id is the uid of the round's game.
            |    scores.round_id is the uid of the score's round.
            |players <-> games, through game_player_entity
            |    gameId is a game's uid, and playerId a player's uid.
            |scores -> players
            |    scores.player_id is the uid of the score's player.
            |rounds -> players
            |    rounds.dealer_id is the uid of the round's dealer, empty for no dealer.
            |""".trimMargin()

        private const val BACKUP_ATTEMPTS = 10
        private const val IN_MEMORY_PATH = ":memory:"
        private const val BACKUP_RETRY_DELAY_MS = 50L

        /** For the app's own database */
        fun forApp(context: Context) =
            DatabaseExporter(AppDatabase.getInstance(context).openHelper.writableDatabase)
    }
}
