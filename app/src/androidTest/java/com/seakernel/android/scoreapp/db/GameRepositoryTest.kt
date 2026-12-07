package com.seakernel.android.scoreapp.db

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.seakernel.android.scoreapp.database.AppDatabase
import com.seakernel.android.scoreapp.repository.GameRepository
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** GameRepository on a database of its own: the game list's counts, and saving a game's players */
class GameRepositoryTest {

    private val context: Context get() = ApplicationProvider.getApplicationContext()
    private lateinit var db: AppDatabase
    private lateinit var repository: GameRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(context, AppDatabase::class.java).build()
        repository = GameRepository(context, db)
        db.openHelper.writableDatabase.apply {
            execSQL("INSERT INTO players (uid, name, archived, color) VALUES (1, 'Alice', 0, NULL)")
            execSQL("INSERT INTO players (uid, name, archived, color) VALUES (2, 'Bob', 0, -65536)")
            execSQL("INSERT INTO players (uid, name, archived, color) VALUES (3, 'Deleted', 1, NULL)")
            execSQL("INSERT INTO players (uid, name, archived, color) VALUES (4, 'Zoë', 0, NULL)")
        }
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun theGameListCountsEachGamesPlayersAndRounds() {
        db.openHelper.writableDatabase.apply {
            // Played in the order 3, 1, 4, 2, so the list is 2, 4, 1, 3
            for ((game, minute) in listOf(1 to 2, 2 to 4, 3 to 1, 4 to 3)) {
                execSQL(
                    "INSERT INTO games VALUES ($game, 'Game $game', '2026-12-06T10:00:00-07:00', 0, 0, 0, NULL, NULL, " +
                        "0, 0, '2026-12-06T17:0$minute:00.000Z')"
                )
            }
            // Seats added out of order. Game 3's only player was deleted, and game 4 has no seats.
            execSQL("INSERT INTO game_player_entity VALUES (2, 4, 2)")
            execSQL("INSERT INTO game_player_entity VALUES (1, 2, 1)")
            execSQL("INSERT INTO game_player_entity VALUES (2, 1, 0)")
            execSQL("INSERT INTO game_player_entity VALUES (1, 1, 0)")
            execSQL("INSERT INTO game_player_entity VALUES (2, 3, 1)")
            execSQL("INSERT INTO game_player_entity VALUES (3, 3, 0)")
            execSQL("INSERT INTO game_player_entity VALUES (1, 4, 2)")
            execSQL("INSERT INTO rounds VALUES (1, 1, NULL, 0)")
            execSQL("INSERT INTO rounds VALUES (2, 1, NULL, 1)")
            execSQL("INSERT INTO rounds VALUES (3, 2, NULL, 0)")
        }

        val games = repository.loadAllGames()

        assertEquals(listOf(2L, 4L, 1L, 3L), games.map { it.id })
        // A deleted player isn't counted, so game 3 has none, and opening it sets up its players first
        assertEquals(mapOf(2L to 2, 4L to 0, 1L to 3, 3L to 0), games.associate { it.id to it.playerCount })
        assertEquals(mapOf(2L to 1, 4L to 0, 1L to 2, 3L to 0), games.associate { it.id to it.roundCount })
        // Each count matches the players opening the game loads
        for (game in games) {
            assertEquals("game ${game.id}", repository.loadGame(game.id!!)!!.players.size, game.playerCount)
        }
    }

    @Test
    fun savingAGameGivesDeletedPlayersSeatsAfterEveryoneElse() {
        db.openHelper.writableDatabase.apply {
            execSQL("INSERT INTO players (uid, name, archived, color) VALUES (5, 'Carol', 0, NULL)")
            execSQL(
                "INSERT INTO games VALUES (1, 'Hearts', '2026-12-06T10:00:00-07:00', 0, 0, 0, NULL, NULL, 0, 0, " +
                    "'2026-12-06T17:00:00.000Z')"
            )
            execSQL("INSERT INTO rounds VALUES (1, 1, NULL, 0)")
            // Alice, Bob, and Carol, then Bob is deleted. His seat (1) and score stay, hidden.
            for ((player, seat) in listOf(1 to 0, 2 to 1, 5 to 2)) {
                execSQL("INSERT INTO game_player_entity VALUES (1, $player, $seat)")
                execSQL("INSERT INTO scores (player_id, round_id, score, score_data) VALUES ($player, 1, 1.0, '')")
            }
            execSQL("UPDATE players SET archived = 1 WHERE uid = 2")
        }
        val settings = repository.loadGame(1)!!
        assertEquals(listOf("Alice", "Carol"), settings.players.map { it.name })

        // Carol moves to the first seat
        repository.updateGame(settings.copy(players = settings.players.reversed()))

        val seats = db.openHelper.readableDatabase
            .query("SELECT playerId, playerPosition FROM game_player_entity WHERE gameId = 1 ORDER BY playerPosition")
            .use { c -> List(c.count) { c.moveToPosition(it); c.getLong(0) to c.getInt(1) } }
        assertEquals(listOf(5L to 0, 1L to 1, 2L to 2), seats)
        // Bob, brought back (as merging a backup can), sits after everyone
        db.openHelper.writableDatabase.execSQL("UPDATE players SET archived = 0 WHERE uid = 2")
        assertEquals(listOf("Carol", "Alice", "Bob"), repository.loadGame(1)!!.players.map { it.name })
    }

    @Test
    fun theGameListIsEmptyWithNoGames() {
        assertEquals(listOf<Any>(), repository.loadAllGames())
    }
}
