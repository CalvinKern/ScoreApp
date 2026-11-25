package com.seakernel.android.scoreapp.database.daos

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import com.seakernel.android.scoreapp.database.entities.GameEntity
import com.seakernel.android.scoreapp.database.entities.RoundEntity
import com.seakernel.android.scoreapp.database.entities.ScoreEntity

/**
 * Created by Calvin on 12/23/18.
 * Copyright © 2018 SeaKernel. All rights reserved.
 */
@Dao
interface RoundDao {
    @Insert
    fun insertAll(rounds: Array<RoundEntity>): LongArray

    @Insert
    fun insertAll(scores: Array<ScoreEntity>): LongArray

    @Query("SELECT * FROM ${RoundEntity.TABLE_NAME} WHERE ${RoundEntity.COLUMN_ID} = :id")
    fun getRound(id: Long): RoundEntity

    @Query("SELECT ${RoundEntity.COLUMN_ID} FROM ${RoundEntity.TABLE_NAME} WHERE ${RoundEntity.COLUMN_GAME_ID} = :gameId ORDER BY ${RoundEntity.COLUMN_ROUND_NUMBER}, ${RoundEntity.COLUMN_ID}")
    fun getRoundIds(gameId: Long): List<Long>

    @Update(onConflict = OnConflictStrategy.REPLACE)
    fun update(round: RoundEntity)

    @Update(onConflict = OnConflictStrategy.REPLACE)
    fun update(score: Array<ScoreEntity>)

    @Query(
        """
        UPDATE ${ScoreEntity.TABLE_NAME}
        SET ${ScoreEntity.COLUMN_SCORE} = :score, ${ScoreEntity.COLUMN_SCORE_INPUT} = :input
        WHERE ${ScoreEntity.COLUMN_ID} = :id
    """
    )
    fun updateScore(id: Long, score: Double, input: String?)

    @Query(
        """
        UPDATE ${GameEntity.TABLE_NAME}
        SET ${GameEntity.COLUMN_LAST_PLAYED} = :date
        WHERE ${GameEntity.COLUMN_ID} = (
            SELECT ROUND_.${RoundEntity.COLUMN_GAME_ID}
            FROM ${RoundEntity.TABLE_NAME} AS ROUND_
            INNER JOIN ${ScoreEntity.TABLE_NAME} ON ${ScoreEntity.TABLE_NAME}.${ScoreEntity.COLUMN_ROUND_ID} = ROUND_.${RoundEntity.COLUMN_ID}
            WHERE ${ScoreEntity.TABLE_NAME}.${ScoreEntity.COLUMN_ID} = :scoreId
        )
    """
    )
    fun updateLastPlayedForScore(scoreId: Long, date: String)

    @Query(
        """
        UPDATE ${ScoreEntity.TABLE_NAME}
        SET ${ScoreEntity.COLUMN_SCORE_DATA} = :notes
        WHERE ${ScoreEntity.COLUMN_ID} = :id
    """
    )
    fun updateScoreNote(id: Long, notes: String)

    @Query("UPDATE ${RoundEntity.TABLE_NAME} SET ${RoundEntity.COLUMN_DEALER_ID} = :dealerId WHERE ${RoundEntity.COLUMN_ID} = :id")
    fun updateDealer(id: Long, dealerId: Long)

    @Query("DELETE FROM ${RoundEntity.TABLE_NAME} WHERE ${RoundEntity.COLUMN_ID} IN (:ids)")
    fun deleteRoundsById(ids: LongArray)
}
