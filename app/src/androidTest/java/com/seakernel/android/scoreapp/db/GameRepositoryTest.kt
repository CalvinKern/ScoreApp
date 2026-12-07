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

/** GameRepository on a database of its own: the game list, and saving a game's players */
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
    fun theGameListHasEachGamesPlayersInSeatOrderAndItsRounds() {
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
        assertEquals(
            mapOf(
                2L to listOf("Alice", "Zoë"),
                4L to listOf(),
                1L to listOf("Alice", "Bob", "Zoë"),
                3L to listOf(),
            ),
            games.associate { it.id to it.players.map { p -> p.name } },
        )
        assertEquals(-65536, games.single { it.id == 1L }.players[1].color)
        assertEquals(mapOf(2L to 1, 4L to 0, 1L to 2, 3L to 0), games.associate { it.id to it.roundCount })
    }

    @Test
    fun theGameListIsEmptyWithNoGames() {
        assertEquals(listOf<Any>(), repository.loadAllGames())
    }
}
