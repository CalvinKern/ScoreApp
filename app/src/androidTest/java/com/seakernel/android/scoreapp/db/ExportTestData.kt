package com.seakernel.android.scoreapp.db

import android.content.Context
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.test.core.app.ApplicationProvider
import com.seakernel.android.scoreapp.database.AppDatabase
import com.seakernel.android.scoreapp.database.entities.GameEntity
import com.seakernel.android.scoreapp.database.entities.GamePlayerJoin
import com.seakernel.android.scoreapp.database.entities.PlayerEntity
import com.seakernel.android.scoreapp.database.entities.RoundEntity
import com.seakernel.android.scoreapp.database.entities.ScoreEntity

/** A database file for the export tests, with the values that are hard to write out */
object ExportTestData {
    const val DB_NAME = "export_test"

    // Commas, quotes, line breaks, accents, and emoji
    const val TRICKY_PLAYER = "Zoë \"Ace\", Jr."
    const val EMOJI_PLAYER = "😀 Émilie"
    const val PLAIN_PLAYER = "Bob"
    const val TRICKY_GAME = "Hearts, \"Friday\"\r\nNight"
    const val TRICKY_NOTE = "Shot the moon,\nthen \"passed\""
    const val GAME_DATE = "2026-11-29T14:03:12.123-07:00[America/Denver]"
    const val LAST_PLAYED = "2026-12-01T09:30:00.000-07:00[America/Denver]"
    const val BIG_SCORE = 1.0E10
    const val SMALL_SCORE = 1.0E-7
    const val PLAYER_COLOR = -16776961 // Opaque blue, as an ARGB int

    const val PLAYERS = 3
    const val GAMES = 2
    const val ROUNDS = 3
    const val SCORES = 6

    val context: Context get() = ApplicationProvider.getApplicationContext()

    fun open(journalMode: RoomDatabase.JournalMode = RoomDatabase.JournalMode.WRITE_AHEAD_LOGGING): AppDatabase =
        Room.databaseBuilder(context, AppDatabase::class.java, DB_NAME)
            .setJournalMode(journalMode)
            .build()

    fun delete() {
        context.deleteDatabase(DB_NAME)
    }

    /** Ids are counted from 1, in the order below */
    fun insert(db: AppDatabase) {
        db.playerDao().insertAll(
            arrayOf(
                PlayerEntity(0, TRICKY_PLAYER, archived = false, color = PLAYER_COLOR),
                PlayerEntity(0, EMOJI_PLAYER, archived = true, color = null),
                PlayerEntity(0, PLAIN_PLAYER, archived = false),
            )
        )
        db.gameDao().insertAll(
            arrayOf(
                GameEntity(0, TRICKY_GAME, GAME_DATE, true, true, false, BIG_SCORE, null, true, true, LAST_PLAYED),
                GameEntity(0, "Rummy", GAME_DATE, false, false, true, null, 5, false, false, LAST_PLAYED),
            )
        )
        // Bob was in the first game and taken out of it, so his score stays without a seat
        db.gamePlayerDao().insertAll(
            arrayOf(GamePlayerJoin(1, 2, 0), GamePlayerJoin(1, 1, 1), GamePlayerJoin(2, 3, 0))
        )
        db.roundDao().insertAll(
            arrayOf(RoundEntity(0, 1, 1, 0), RoundEntity(0, 1, null, 0), RoundEntity(0, 2, null, 0))
        )
        db.roundDao().insertAll(
            arrayOf(
                ScoreEntity(0, 1, 1, BIG_SCORE, TRICKY_NOTE, "5000000000*2"),
                ScoreEntity(0, 2, 1, -2.5, "", null),
                ScoreEntity(0, 3, 1, 3.0, "", null),
                ScoreEntity(0, 1, 2, SMALL_SCORE, "", null),
                ScoreEntity(0, 2, 2, 0.1, "", "0.1"),
                ScoreEntity(0, 3, 3, 42.0, "", null),
            )
        )
    }
}
