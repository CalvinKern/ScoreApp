package com.seakernel.android.scoreapp.db

import com.seakernel.android.scoreapp.database.AppDatabase
import com.seakernel.android.scoreapp.database.CsvWriter
import com.seakernel.android.scoreapp.database.DatabaseExporter
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.threeten.bp.ZoneOffset
import org.threeten.bp.ZonedDateTime
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipInputStream

/** Exports the spreadsheets zip, then unzips it and reads the CSV files back the way a spreadsheet app would */
class DatabaseSpreadsheetExportTest {

    private lateinit var db: AppDatabase
    private lateinit var files: Map<String, ByteArray>

    @Before
    fun setUp() {
        ExportTestData.delete()
        db = ExportTestData.open()
        ExportTestData.insert(db)
        val out = ByteArrayOutputStream()
        DatabaseExporter(db.openHelper.writableDatabase).exportSpreadsheets(out, EXPORTED_AT)
        files = unzip(out.toByteArray())
    }

    @After
    fun tearDown() {
        db.close()
        ExportTestData.delete()
    }

    @Test
    fun hasAFilePerTableAndNoneOfSqlitesAndroidsOrRooms() {
        assertEquals(
            setOf(
                "README.txt", "scores_with_names.csv",
                "game_player_entity.csv", "games.csv", "players.csv", "rounds.csv", "scores.csv",
            ),
            files.keys,
        )
    }

    @Test
    fun tablesAddedLaterAreIncluded() {
        db.openHelper.writableDatabase.execSQL("CREATE TABLE later_table (id INTEGER PRIMARY KEY, label TEXT)")
        db.openHelper.writableDatabase.execSQL("INSERT INTO later_table (label) VALUES ('new')")
        val out = ByteArrayOutputStream()
        DatabaseExporter(db.openHelper.writableDatabase).exportSpreadsheets(out, EXPORTED_AT)

        val later = unzip(out.toByteArray())
        assertEquals(listOf(listOf("id", "label"), listOf("1", "new")), csv(later.getValue("later_table.csv")))
        assertTrue(text(later.getValue("README.txt")).contains("later_table.csv (1 rows)"))
    }

    @Test
    fun eachTableFileHasItsColumnsAndEveryRow() {
        assertEquals(
            listOf("uid", "name", "date", "hasDealer", "showRounds", "reversedScoring", "maxScore", "maxRounds",
                "showRoundNotes", "useCalculator", "lastPlayed"),
            csv("games.csv").first(),
        )
        assertEquals(listOf("uid", "name", "archived", "color"), csv("players.csv").first())
        assertEquals(listOf("gameId", "playerId", "playerPosition"), csv("game_player_entity.csv").first())
        assertEquals(listOf("uid", "game_id", "dealer_id", "round_number"), csv("rounds.csv").first())
        assertEquals(
            listOf("uid", "player_id", "round_id", "score", "score_data", "score_input"),
            csv("scores.csv").first(),
        )

        // A header row, then the data
        assertEquals(ExportTestData.GAMES + 1, csv("games.csv").size)
        assertEquals(ExportTestData.PLAYERS + 1, csv("players.csv").size)
        assertEquals(3 + 1, csv("game_player_entity.csv").size)
        assertEquals(ExportTestData.ROUNDS + 1, csv("rounds.csv").size)
        assertEquals(ExportTestData.SCORES + 1, csv("scores.csv").size)
        assertEquals(ExportTestData.SCORES + 1, csv("scores_with_names.csv").size)
    }

    @Test
    fun valuesAreAsStored() {
        assertEquals(
            listOf("1", ExportTestData.TRICKY_GAME, ExportTestData.GAME_DATE, "1", "1", "0", "10000000000.0", "",
                "1", "1", ExportTestData.LAST_PLAYED),
            csv("games.csv")[1],
        )
        assertEquals(listOf("1", ExportTestData.TRICKY_PLAYER, "0", ExportTestData.PLAYER_COLOR.toString()), csv("players.csv")[1])
        assertEquals(listOf("2", ExportTestData.EMOJI_PLAYER, "1", ""), csv("players.csv")[2])
        assertEquals(listOf("2", "1", "", "0"), csv("rounds.csv")[2])
        assertEquals(
            listOf("1", "1", "1", "10000000000.0", ExportTestData.TRICKY_NOTE, "5000000000*2"),
            csv("scores.csv")[1],
        )
        assertEquals(listOf("4", "1", "2", "0.0000001", "", ""), csv("scores.csv")[4])
        assertEquals(listOf("5", "2", "2", "0.1", "", "0.1"), csv("scores.csv")[5])
    }

    @Test
    fun scoresWithNamesJoinsTheNames() {
        val rows = csv("scores_with_names.csv")
        assertEquals(
            listOf("game_id", "game_name", "game_created", "game_last_played", "round", "round_id", "dealer_id",
                "dealer_name", "player_id", "player_name", "seat", "score_id", "score", "score_input", "note"),
            rows.first(),
        )
        // Seat order in each round, and a player taken out of the game (Bob) last with no seat
        assertEquals(
            listOf(
                listOf("1", ExportTestData.TRICKY_GAME, ExportTestData.GAME_DATE, ExportTestData.LAST_PLAYED, "1", "1", "1",
                    ExportTestData.TRICKY_PLAYER, "2", ExportTestData.EMOJI_PLAYER, "1", "2", "-2.5", "", ""),
                listOf("1", ExportTestData.TRICKY_GAME, ExportTestData.GAME_DATE, ExportTestData.LAST_PLAYED, "1", "1", "1",
                    ExportTestData.TRICKY_PLAYER, "1", ExportTestData.TRICKY_PLAYER, "2", "1", "10000000000.0",
                    "5000000000*2", ExportTestData.TRICKY_NOTE),
                listOf("1", ExportTestData.TRICKY_GAME, ExportTestData.GAME_DATE, ExportTestData.LAST_PLAYED, "1", "1", "1",
                    ExportTestData.TRICKY_PLAYER, "3", ExportTestData.PLAIN_PLAYER, "", "3", "3.0", "", ""),
                listOf("1", ExportTestData.TRICKY_GAME, ExportTestData.GAME_DATE, ExportTestData.LAST_PLAYED, "2", "2", "", "", "2",
                    ExportTestData.EMOJI_PLAYER, "1", "5", "0.1", "0.1", ""),
                listOf("1", ExportTestData.TRICKY_GAME, ExportTestData.GAME_DATE, ExportTestData.LAST_PLAYED, "2", "2", "", "", "1",
                    ExportTestData.TRICKY_PLAYER, "2", "4", "0.0000001", "", ""),
                listOf("2", "Rummy", ExportTestData.GAME_DATE, ExportTestData.LAST_PLAYED, "1", "3", "", "", "3", ExportTestData.PLAIN_PLAYER,
                    "1", "6", "42.0", "", ""),
            ),
            rows.drop(1),
        )
    }

    @Test
    fun filesAreUtf8WithAByteOrderMarkAndCrlfLineEndings() {
        for (name in files.keys.filter { it.endsWith(".csv") }) {
            val bytes = files.getValue(name)
            assertEquals(name, listOf(0xEF, 0xBB, 0xBF), bytes.take(3).map { it.toInt() and 0xFF })
            val text = text(bytes)
            // Every line break outside a quoted value is CRLF
            assertTrue(name, text.endsWith("\r\n"))
            assertEquals(name, csv(bytes).size, text.split("\r\n").size - 1 - quotedLineBreaks(text))
        }
    }

    @Test
    fun readmeExplainsTheFiles() {
        val readme = text(files.getValue("README.txt"))
        assertTrue(readme.contains("Exported: 2026-11-29 14:03:12 -07:00"))
        assertTrue(readme.contains("Database schema version: ${AppDatabase.VERSION}"))
        assertTrue(readme.contains("can't be\r\nimported back into Score Pad"))
        assertTrue(readme.contains("scores_with_names.csv (${ExportTestData.SCORES} rows)"))
        for (table in listOf("games", "players", "game_player_entity", "rounds", "scores")) {
            assertTrue(table, readme.contains("$table.csv ("))
        }
        assertTrue(readme.contains("games -> rounds -> scores"))
        assertTrue(!readme.replace("\r\n", "").contains("\n"))
    }

    private fun csv(name: String) = csv(files.getValue(name))

    private fun text(bytes: ByteArray) = String(bytes, Charsets.UTF_8).removePrefix(CsvWriter.BYTE_ORDER_MARK)

    /** Line breaks inside quoted values, which are part of the value rather than a new row */
    private fun quotedLineBreaks(text: String): Int {
        var quoted = false
        var count = 0
        var i = 0
        while (i < text.length) {
            when {
                text[i] == '"' -> quoted = !quoted
                quoted && text.startsWith("\r\n", i) -> { count++; i++ }
            }
            i++
        }
        return count
    }

    private companion object {
        val EXPORTED_AT: ZonedDateTime = ZonedDateTime.of(2026, 11, 29, 14, 3, 12, 0, ZoneOffset.ofHours(-7))

        fun unzip(zip: ByteArray): Map<String, ByteArray> {
            val files = linkedMapOf<String, ByteArray>()
            ZipInputStream(ByteArrayInputStream(zip)).use { input ->
                while (true) {
                    val entry = input.nextEntry ?: break
                    files[entry.name] = input.readBytes()
                }
            }
            return files
        }

        /** Reads CSV as RFC 4180 describes it: quoted values can hold commas, line breaks, and doubled quotes */
        fun csv(bytes: ByteArray): List<List<String>> {
            val text = String(bytes, Charsets.UTF_8).removePrefix(CsvWriter.BYTE_ORDER_MARK)
            val rows = mutableListOf<List<String>>()
            var row = mutableListOf<String>()
            val field = StringBuilder()
            var quoted = false
            var i = 0
            while (i < text.length) {
                val c = text[i]
                when {
                    quoted && c == '"' && text.getOrNull(i + 1) == '"' -> { field.append('"'); i++ }
                    quoted && c == '"' -> quoted = false
                    quoted -> field.append(c)
                    c == '"' -> quoted = true
                    c == ',' -> { row.add(field.toString()); field.clear() }
                    c == '\r' && text.getOrNull(i + 1) == '\n' -> {
                        row.add(field.toString()); field.clear()
                        rows.add(row); row = mutableListOf()
                        i++
                    }
                    else -> field.append(c)
                }
                i++
            }
            assertTrue("The file should end with a line break", field.isEmpty() && row.isEmpty())
            return rows
        }
    }
}
