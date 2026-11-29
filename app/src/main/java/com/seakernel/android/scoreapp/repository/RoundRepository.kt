package com.seakernel.android.scoreapp.repository

import android.content.Context
import com.seakernel.android.scoreapp.data.GameSettings
import com.seakernel.android.scoreapp.data.Round
import com.seakernel.android.scoreapp.data.Score
import com.seakernel.android.scoreapp.database.AppDatabase
import com.seakernel.android.scoreapp.database.entities.RoundEntity
import com.seakernel.android.scoreapp.database.entities.ScoreEntity
import org.threeten.bp.ZonedDateTime

/**
 * Created by Calvin on 12/23/18.
 * Copyright © 2018 SeaKernel. All rights reserved.
 */
class RoundRepository(val context: Context) {
    private val database = AppDatabase.getInstance(context)
    private val roundDao = database.roundDao()

    fun getRoundIds(gameId: Long): List<Long> {
        return roundDao.getRoundIds(gameId)
    }

    /** Saves the round and its scores together, so a failure can't leave a round with missing scores */
    fun addOrUpdateRound(gameId: Long, round: Round): Round = database.runInTransaction<Round> {
        if (round.id == null) {
            createRound(gameId, round)
        } else {
            updateRound(gameId, round)
        }
    }
    fun insertScores(vararg scores: ScoreEntity) {
        roundDao.insertAll(arrayOf(*scores))
    }

    fun updateScore(score: Score): Score {
        roundDao.updateScore(score.id, score.value, score.input)
        roundDao.updateLastPlayedForScore(
            score.id,
            ZonedDateTime.now().format(GameSettings.DATE_FORMATTER)
        )
        return score.copy()
    }

    /** Saves the score's note (its metadata), leaving the rest of it as it is */
    fun updateNote(score: Score): Score {
        roundDao.updateScoreNote(score.id, score.metadata)
        return score.copy()
    }

    private fun updateRound(gameId: Long, round: Round): Round {
        roundDao.update(
            RoundEntity(
                round.id!!,
                gameId,
                round.dealer?.id, // No dealer is stored as null, 0 would break the players foreign key
                round.number
            )
        )
        roundDao.update(round.scores.map {
            ScoreEntity(
                it.id,
                it.player.id!!,
                round.id,
                it.value,
                it.metadata,
                it.input,
            )
        }.toTypedArray())
        return round.copy()
    }

    private fun createRound(gameId: Long, round: Round): Round {
        val roundId = roundDao.insertAll(
            arrayOf(
                RoundEntity(
                    0,
                    gameId,
                    round.dealer?.id, // No dealer is stored as null, 0 would break the players foreign key
                    round.number
                )
            )
        )[0]
        val scoreIds = roundDao.insertAll(round.scores.map {
            ScoreEntity(
                0,
                it.player.id!!,
                roundId,
                it.value,
                it.metadata,
                it.input,
            )
        }.toTypedArray())
        return round.copy(
            id = roundId,
            scores = round.scores.mapIndexed { index, score -> score.copy(id = scoreIds[index]) }
        )
    }

    /**
     * Saves a deleted round again, as a new round with new scores (keeping its number, dealer, scores and notes)
     *
     * @param replaceRoundId a round deleted in the same transaction, so the game is never left without a round
     */
    fun restoreRound(gameId: Long, round: Round, replaceRoundId: Long?): Round = database.runInTransaction<Round> {
        replaceRoundId?.let { roundDao.deleteRoundsById(longArrayOf(it)) }
        createRound(gameId, round)
    }

    fun deleteRounds(vararg roundIds: Long) {
        roundDao.deleteRoundsById(longArrayOf(*roundIds))
    }
}
