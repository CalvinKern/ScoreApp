package com.seakernel.android.scoreapp.db

import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.seakernel.android.scoreapp.data.GameSettings
import com.seakernel.android.scoreapp.database.AppDatabase
import com.seakernel.android.scoreapp.database.entities.GameEntity
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.threeten.bp.ZoneId
import org.threeten.bp.ZonedDateTime

/** A game's date is when it was created, and lastPlayed moves when a score in it changes */
class GameDatesTest {

    private lateinit var db: AppDatabase

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(ApplicationProvider.getApplicationContext(), AppDatabase::class.java).build()
        db.openHelper.writableDatabase.apply {
            execSQL("INSERT INTO players (uid, name, archived) VALUES (1, 'Alice', 0)")
            execSQL("INSERT INTO games VALUES (1, 'Hearts', '$CREATED', 0, 0, 0, NULL, NULL, 0, 0, '$CREATED_UTC')")
            execSQL("INSERT INTO games VALUES (2, 'Other', '$CREATED', 0, 0, 0, NULL, NULL, 0, 0, '$CREATED_UTC')")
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
        assertEquals(CREATED_UTC, games.getValue(2).lastPlayed)
    }

    @Test
    fun lastPlayedIsStoredInUtcAndShownInTheDevicesTimeZone() {
        val game = db.gameDao().loadAllByIds(longArrayOf(1)).single()

        val settings = GameSettings(game, listOf())

        assertEquals(ZoneId.systemDefault(), settings.lastPlayed.zone)
        assertEquals(ZonedDateTime.parse(CREATED).toInstant(), settings.lastPlayed.toInstant())
        // Saved as it was read, and the created date keeps its time zone
        assertEquals(game, settings.toGameEntity())
    }

    @Test
    fun lastPlayedTimesHaveOneWidthSoTheirTextIsInTimeOrder() {
        val times = listOf(
            ZonedDateTime.parse("2026-11-01T01:30:00-06:00"), // Before the fall daylight saving change
            ZonedDateTime.parse("2026-11-01T01:10:00.5-07:00[America/Denver]"), // After it
            ZonedDateTime.parse("2026-11-01T09:10:00.123456789+01:00"),
        )

        val stored = times.map { it.format(GameSettings.LAST_PLAYED_FORMATTER) }

        assertEquals(
            listOf("2026-11-01T07:30:00.000Z", "2026-11-01T08:10:00.500Z", "2026-11-01T08:10:00.123Z"),
            stored,
        )
        assertEquals(listOf(0, 2, 1), stored.indices.sortedBy { stored[it] })
    }

    @Test
    fun theGameListIsInLastPlayedOrder() {
        db.roundDao().updateLastPlayedForScore(1, LATER)
        db.openHelper.writableDatabase.execSQL("UPDATE games SET date = '$LATER' WHERE uid = 2")

        assertEquals(listOf(1L, 2L), db.gameDao().getAllWithRoundCount().map { it.game.uid })
    }

    companion object {
        private const val CREATED = "2026-11-29T14:03:12.123-07:00[America/Denver]"
        private const val CREATED_UTC = "2026-11-29T21:03:12.123Z"
        private const val LATER = "2026-12-06T16:00:00.000Z"
    }
}
