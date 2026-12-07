package com.seakernel.android.scoreapp.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.seakernel.android.scoreapp.database.AppDatabase
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** The game list loads every game's players in one query, which has to give each game what its own query gives */
class GamePlayersTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        db.openHelper.writableDatabase.apply {
            execSQL("INSERT INTO players (uid, name, archived, color) VALUES (1, 'Alice', 0, NULL)")
            execSQL("INSERT INTO players (uid, name, archived, color) VALUES (2, 'Bob', 0, -65536)")
            execSQL("INSERT INTO players (uid, name, archived, color) VALUES (3, 'Deleted', 1, NULL)")
            execSQL("INSERT INTO players (uid, name, archived, color) VALUES (4, 'Zoë', 0, NULL)")
            for (game in 1..4) {
                execSQL(
                    "INSERT INTO games VALUES ($game, 'Game $game', '2026-12-06T10:00:00-07:00', 0, 0, 0, NULL, NULL, " +
                        "0, 0, '2026-12-06T17:0$game:00.000Z')"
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
        }
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun everyGamesPlayersAreEachGamesPlayersInSeatOrder() {
        val dao = db.gamePlayerDao()

        val all = dao.getPlayersForEveryGame().groupBy({ it.gameId }, { it.player })

        assertEquals(mapOf(1L to listOf(1L, 2L, 4L), 2L to listOf(1L, 4L)), all.mapValues { (_, p) -> p.map { it.uid } })
        for (game in 1L..4L) {
            assertEquals("game $game", dao.getPlayersForGame(game), all[game].orEmpty())
        }
    }
}
