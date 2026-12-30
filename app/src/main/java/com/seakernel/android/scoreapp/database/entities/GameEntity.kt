package com.seakernel.android.scoreapp.database.entities

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Created by Calvin on 12/20/18.
 * Copyright © 2018 SeaKernel. All rights reserved.
 */
// The game list is ordered by when each game was last played, and the index lets it be read a page at a time
@Entity(tableName = GameEntity.TABLE_NAME, indices = [Index(GameEntity.COLUMN_LAST_PLAYED)])
data class GameEntity(
    @PrimaryKey(autoGenerate = true)
    @ColumnInfo(name = COLUMN_ID, index = true) var uid: Long,
    @ColumnInfo(name = COLUMN_NAME) var name: String,
    @ColumnInfo(name = COLUMN_CREATED) var created: String,
    @ColumnInfo(name = COLUMN_HAS_DEALER) var hasDealer: Boolean,
    @ColumnInfo(name = COLUMN_SHOW_ROUNDS) var showRounds: Boolean,
    @ColumnInfo(name = COLUMN_REVERSED_SCORING) var reversedScoring: Boolean,
    @ColumnInfo(name = COLUMN_MAX_SCORE) var maxScore: Double?,
    @ColumnInfo(name = COLUMN_MAX_ROUNDS) var maxRounds: Int?,
    @ColumnInfo(name = COLUMN_SHOW_ROUND_NOTES) var showRoundNotes: Boolean,
    @ColumnInfo(name = COLUMN_USE_CALCULATOR) var useCalculator: Boolean,
    @ColumnInfo(name = COLUMN_LAST_PLAYED) var lastPlayed: String,
) {
    companion object {
        const val TABLE_NAME = "games"
        const val COLUMN_ID = "uid"
        const val COLUMN_NAME = "name"

        /** When the game was created. Before version 14 it was when it was last played, so older games keep that. */
        const val COLUMN_CREATED = "date"
        const val COLUMN_HAS_DEALER = "hasDealer"
        const val COLUMN_SHOW_ROUNDS = "showRounds"
        const val COLUMN_REVERSED_SCORING = "reversedScoring"
        const val COLUMN_MAX_SCORE = "maxScore"
        const val COLUMN_MAX_ROUNDS = "maxRounds"
        const val COLUMN_SHOW_ROUND_NOTES = "showRoundNotes"
        const val COLUMN_USE_CALCULATOR = "useCalculator"

        /**
         * When a score in the game last changed, or when it was created, in UTC with the same width every time (see
         * GameSettings.LAST_PLAYED_FORMATTER), so ordering by it as text is ordering by time
         */
        const val COLUMN_LAST_PLAYED = "lastPlayed"

        const val ALL_COLUMNS =
            "$COLUMN_ID, $COLUMN_NAME, $COLUMN_CREATED, $COLUMN_HAS_DEALER, $COLUMN_SHOW_ROUNDS, $COLUMN_REVERSED_SCORING, $COLUMN_MAX_SCORE, $COLUMN_MAX_ROUNDS, $COLUMN_SHOW_ROUND_NOTES, $COLUMN_USE_CALCULATOR, $COLUMN_LAST_PLAYED"
    }
}
