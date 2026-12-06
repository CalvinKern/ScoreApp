package com.seakernel.android.scoreapp.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.seakernel.android.scoreapp.database.AppDatabase
import com.seakernel.android.scoreapp.database.entities.GameEntity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test

/** A game's date is when it was created, and lastPlayed moves when a score in it changes */
class GameDatesTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        db.openHelper.writableDatabase.apply {
            execSQL("INSERT INTO players (uid, name, archived) VALUES (1, 'Alice', 0)")
            execSQL("INSERT INTO games VALUES (1, 'Hearts', '$CREATED', 0, 0, 0, NULL, NULL, 0, 0, '$CREATED')")
            execSQL("INSERT INTO games VALUES (2, 'Other', '$CREATED', 0, 0, 0, NULL, NULL, 0, 0, '$CREATED')")
            execSQL("INSERT INTO rounds VALUES (1, 1, NULL, 0)")
            execSQL("INSERT INTO scores VALUES (1, 1, 1, 0.0, '', NULL)")
        }
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun aScoreChangeMovesOnlyItsGamesLastPlayed() {
        db.roundDao().updateLastPlayedForScore(1, LATER)

        val games = db.gameDao().loadAllByIds(longArrayOf(1, 2)).associateBy(GameEntity::uid)
        assertEquals(CREATED, games.getValue(1).created)
        assertEquals(LATER, games.getValue(1).lastPlayed)
        assertEquals(CREATED, games.getValue(2).lastPlayed)
    }

    @Test
    fun theGameListIsInLastPlayedOrder() {
        db.roundDao().updateLastPlayedForScore(1, LATER)
        db.openHelper.writableDatabase.execSQL("UPDATE games SET date = '$LATER' WHERE uid = 2")

        assertEquals(listOf(1L, 2L), db.gameDao().getAllWithRoundCount().map { it.game.uid })
    }

    companion object {
        private const val CREATED = "2026-11-29T14:03:12.123-07:00[America/Denver]"
        private const val LATER = "2026-12-06T09:00:00.000-07:00[America/Denver]"
    }
}
